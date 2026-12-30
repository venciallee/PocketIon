import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// State `UE12_TURN_DIFF_REVIEW`: Native v2 Conversation Changes & Unified Diff Review
/// (Boards `107_iOS_Diff_本次会话改动`, `109_iOS_Diff_加载_失败_空`, `110_iOS_Diff_撤销文件`, `157_动效_展开_折叠`).
///
/// Surfaces strictly real-protocol capabilities ("Make Things Simple and Safe"):
/// - Floating glass top bar (`44pt` Back circle + centered `Conversation changes` + `40pt` `Go to file` glass pill)
/// - Summary strip (`N files · +A −D · since your first message`) + `4pt` proportional emerald/coral diff ratio bar
/// - Collapsible solid file cards (`PocketIonRadii.card`) (first file expanded by default, others collapsed; Board 157 springs)
///   with MIT Material Icon Theme file capsules (`34×28pt`), stable `⋯` menu (`Open file`, `Copy path`, and
///   live `.gitVcs`-only `Revert file`), and `#0B0C0E`/`#F6F7F9` unified diff wells with `2pt` leading stripes
/// - In-place `"N unchanged lines"` expansion when full file text can be fetched via `resolveEmbedResource`
/// - The system’s alert (`AlertWords.revertFile`) before the verified `store.discardDiffFile(at:)`
///   (`LanguageServerService/GitDiscard` / Companion Bridge `GitDiscardFile`, gated on `.gitVcs`, hidden on Cloud Direct).
public struct TurnDiffReviewViewController: View {
    private enum DiffRowKind {
        case context
        case addition
        case deletion
    }

    private struct DiffCodeRowSpec: Identifiable {
        let id: String
        let lineNumber: Int?
        let lineNumLabel: String
        let text: String
        let emphasizedSpan: String?
        let kind: DiffRowKind
    }

    private struct DiffFilePageSpec: Identifiable {
        let id: String
        let filePath: String
        let additions: Int
        let deletions: Int
        let hunkHeader: String
        let rows: [DiffCodeRowSpec]
    }

    /// One changed file in the list, from the verification fixture or the live host.
    private struct DiffFileItem: Identifiable {
        enum Content {
            case fixture(DiffFilePageSpec)
            case live(FilePatchDiff)
        }

        let id: String
        /// Path as the host reports it; used to open the single-file sheet and to discard changes.
        let sourcePath: String
        let displayPath: String
        let additions: Int
        let deletions: Int
        let content: Content

        var fileName: String {
            let base = (displayPath as NSString).lastPathComponent
            return base.isEmpty ? displayPath : base
        }

        /// Parent directory with a trailing `/`, or empty for a top-level file.
        var directory: String {
            let dir = (displayPath as NSString).deletingLastPathComponent
            return dir.isEmpty || dir == "." ? "" : (dir.hasSuffix("/") ? dir : dir + "/")
        }
    }

    private enum ReviewSheet: Identifiable {
        case goToFile
        case file(DiffFileItem)

        var id: String {
            switch self {
            case .goToFile: return "go-to-file"
            case .file(let file): return "file:\(file.id)"
            }
        }
    }

    @Bindable public var store: AntigravitySessionStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme

    @State private var expandedFileIds: Set<String> = []
    @State private var hasSeededInitialExpansion: Bool = false
    @State private var expandedGapKeys: Set<String> = []
    @State private var loadingGapKeys: Set<String> = []
    @State private var fullFileLinesByPath: [String: [String]] = [:]
    @State private var revertTarget: DiffFileItem? = nil
    @State private var presentedSheet: ReviewSheet? = nil
    @State private var scrollTargetFileId: String? = nil
    @State private var requestedFilePath: String? = nil
    /// What the bar and the screen's edges cover of the list, which runs under both.
    @State private var listInsets = EdgeInsets()
    /// `false` until the first load pass ends, so the first frame shows a skeleton, not "No changed files".
    @State private var hasFinishedInitialLoad: Bool = false
    /// The card whose Retry runs, and why it was there: the store forgets that when the new try starts.
    @State private var retriedContent: PageContent? = nil
    @State private var retriedFailure: DiffLoadFailure? = nil
    /// The grey rows have the room: files that came in the meantime wait with them.
    @State private var isShowingBars = false
    @State private var filesShowingLineBars: Set<String> = []

    private let verificationFiles: [DiffFilePageSpec] = [
        DiffFilePageSpec(
            id: "internal/middleware/ratelimit.go",
            filePath: "internal/middleware/ratelimit.go",
            additions: 96,
            deletions: 4,
            hunkHeader: "@@ -18,9 +18,27 @@ Allow",
            rows: [
                DiffCodeRowSpec(id: "18", lineNumber: 18, lineNumLabel: "18", text: "type bucket struct {", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "19", lineNumber: 19, lineNumLabel: "19", text: "    tokens float64", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "20", lineNumber: 20, lineNumLabel: "20", text: "    last   time.Time", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "21", lineNumber: 21, lineNumLabel: "21", text: "    mu     sync.Mutex", emphasizedSpan: "sync.Mutex", kind: .addition),
                DiffCodeRowSpec(id: "22", lineNumber: 22, lineNumLabel: "22", text: "}", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "23", lineNumber: 23, lineNumLabel: "23", text: "", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "24-del", lineNumber: 24, lineNumLabel: "24", text: "const ttl = 5 * time.Minute", emphasizedSpan: "5 * time.Minute", kind: .deletion),
                DiffCodeRowSpec(id: "24-add", lineNumber: 24, lineNumLabel: "24", text: "const ttl = cfg.BucketTTL", emphasizedSpan: "cfg.BucketTTL", kind: .addition),
                DiffCodeRowSpec(id: "25", lineNumber: 25, lineNumLabel: "25", text: "", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "26", lineNumber: 26, lineNumLabel: "26", text: "func (l *Limiter) Allow(tenant string) bool {", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "27", lineNumber: 27, lineNumLabel: "27", text: "    b := l.bucketFor(tenant)", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "28", lineNumber: 28, lineNumLabel: "28", text: "    b.mu.Lock(); defer b.mu.Unlock()", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "29", lineNumber: 29, lineNumLabel: "29", text: "    now := time.Now()", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "30", lineNumber: 30, lineNumLabel: "30", text: "    elapsed := now.Sub(b.last).Seconds()", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "31", lineNumber: 31, lineNumLabel: "31", text: "    b.tokens = min(l.burst, b.tokens+elapsed*l.rate)", emphasizedSpan: nil, kind: .addition)
            ]
        ),
        DiffFilePageSpec(
            id: "router/transfers.go",
            filePath: "router/transfers.go",
            additions: 18,
            deletions: 6,
            hunkHeader: "@@ -42,8 +42,20 @@ RegisterTransferRoutes",
            rows: [
                DiffCodeRowSpec(id: "43", lineNumber: 43, lineNumLabel: "43", text: "func RegisterTransferRoutes(r Router, lim *Limiter) {", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "44", lineNumber: 44, lineNumLabel: "44", text: "    r.Post(\"/transfers\", handleTransfer)", emphasizedSpan: nil, kind: .deletion),
                DiffCodeRowSpec(id: "45", lineNumber: 45, lineNumLabel: "45", text: "    r.Use(middleware.RateLimit(lim))", emphasizedSpan: "middleware.RateLimit(lim)", kind: .addition),
                DiffCodeRowSpec(id: "46", lineNumber: 46, lineNumLabel: "46", text: "    r.Post(\"/transfers\", handleTransfer)", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "47", lineNumber: 47, lineNumLabel: "47", text: "}", emphasizedSpan: nil, kind: .context)
            ]
        ),
        DiffFilePageSpec(
            id: "internal/middleware/ratelimit_test.go",
            filePath: "internal/middleware/ratelimit_test.go",
            additions: 10,
            deletions: 2,
            hunkHeader: "@@ -1,6 +1,14 @@ TestLimiterAllow",
            rows: [
                DiffCodeRowSpec(id: "10", lineNumber: 10, lineNumLabel: "10", text: "func TestLimiterAllow(t *testing.T) {", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "11", lineNumber: 11, lineNumLabel: "11", text: "    lim := NewLimiter(10, 2)", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "12", lineNumber: 12, lineNumLabel: "12", text: "    require.True(t, lim.Allow(\"tenant-acme\"))", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "13", lineNumber: 13, lineNumLabel: "13", text: "}", emphasizedSpan: nil, kind: .context)
            ]
        ),
        DiffFilePageSpec(
            id: "config/limits.yaml",
            filePath: "config/limits.yaml",
            additions: 4,
            deletions: 2,
            hunkHeader: "@@ -8,4 +8,6 @@ transfers:",
            rows: [
                DiffCodeRowSpec(id: "8", lineNumber: 8, lineNumLabel: "8", text: "transfers:", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "9-del", lineNumber: 9, lineNumLabel: "9", text: "  bucket_ttl: 5m", emphasizedSpan: "5m", kind: .deletion),
                DiffCodeRowSpec(id: "10-del", lineNumber: 10, lineNumLabel: "10", text: "  burst: 20", emphasizedSpan: "20", kind: .deletion),
                DiffCodeRowSpec(id: "9-add", lineNumber: 9, lineNumLabel: "9", text: "  bucket_ttl: 10m", emphasizedSpan: "10m", kind: .addition),
                DiffCodeRowSpec(id: "10-add", lineNumber: 10, lineNumLabel: "10", text: "  burst: 40", emphasizedSpan: "40", kind: .addition),
                DiffCodeRowSpec(id: "11", lineNumber: 11, lineNumLabel: "11", text: "  per_tenant: true", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "12", lineNumber: 12, lineNumLabel: "12", text: "  retry_after: 1s", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "13", lineNumber: 13, lineNumLabel: "13", text: "timeouts:", emphasizedSpan: nil, kind: .context)
            ]
        )
    ]

    public init(store: AntigravitySessionStore) {
        self.store = store
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isVerify: Bool { store.isVerificationMode }

    private var turnScope: TurnDiffReviewScope? { store.activeTurnDiffReviewScope }

    private var scopedTurnState: ScopedTurnDiffState? {
        turnScope.map { store.scopedTurnDiffState(for: $0) }
    }

    private var liveDiffs: [FilePatchDiff] {
        guard !isVerify else { return [] }
        if let scoped = scopedTurnState {
            return scoped.diffs
        }
        return store.effectiveLiveTurnDiffs
    }

    private var fileItems: [DiffFileItem] {
        if isVerify {
            return verificationFiles.map { spec in
                DiffFileItem(
                    id: spec.id,
                    sourcePath: spec.filePath,
                    displayPath: spec.filePath,
                    additions: spec.additions,
                    deletions: spec.deletions,
                    content: .fixture(spec)
                )
            }
        }
        return liveDiffs.map { diff in
            DiffFileItem(
                id: diff.id,
                sourcePath: diff.filePath,
                displayPath: FilePatchDiff.cleanDisplayFilePath(diff.filePath),
                additions: diff.additions,
                deletions: diff.deletions,
                content: .live(diff)
            )
        }
    }

    /// Per-file discard is backed by verified Desktop `LanguageServerService/GitDiscard`
    /// (Companion Bridge `GitDiscardFile` fallback), gated on `.gitVcs` (hidden on Cloud Direct
    /// and always disabled in turn-scoped review because `GitDiscard` drops all uncommitted edits).
    private func canRevert(_ file: DiffFileItem) -> Bool {
        guard !isVerify,
              turnScope == nil,
              !store.isActiveSessionCloud,
              store.isCapabilitySupportedOnActiveHost(.gitVcs) else { return false }
        return store.activeTurnDiffs.contains { $0.filePath == file.sourcePath }
    }

    private var isLoadingLiveDiffs: Bool {
        guard !isVerify else { return false }
        if let scoped = scopedTurnState {
            return scoped.isLoading || !hasFinishedInitialLoad
        }
        return store.isLoadingTurnDiffs || !hasFinishedInitialLoad
    }

    private var liveLoadFailure: DiffLoadFailure? {
        guard !isVerify else { return nil }
        if let scoped = scopedTurnState {
            return scoped.isLoading ? nil : scoped.failure
        }
        guard !store.isLoadingTurnDiffs else { return nil }
        return store.turnDiffLoadFailure
    }

    private func retryLiveLoad() {
        let content = pageContent(fileItems)
        retriedContent = content == .bars ? nil : content
        retriedFailure = liveLoadFailure
        let activeScope = turnScope
        Task {
            await store.reachConversationComputer()
            if let activeScope {
                await store.loadScopedTurnDiff(for: activeScope, forceRefresh: true)
            } else {
                await store.loadLiveArtifactsAndDiffs(includeArtifacts: false, forceRefresh: true)
            }
            retriedContent = nil
            retriedFailure = nil
        }
    }

    private var computer: String { store.openConversationComputerName(lang) }

    private func pageContent(_ files: [DiffFileItem]) -> PageContent {
        let failure = liveLoadFailure
        let answered = isVerify || (!isLoadingLiveDiffs && failure == nil && store.canAskConversationComputer)
        return PageContent.of(
            hasContent: !files.isEmpty,
            answered: answered,
            refused: failure?.isRefusal == true,
            offline: !answered && store.isConversationComputerOffline && failure?.kind != .auth,
            failed: failure != nil
        ).orStays(retriedContent)
    }

    /// Nothing to review yet: grey rows, or why there is nothing.
    private func nothingToReview(_ content: PageContent) -> some View {
        ScrollView {
            PocketIonLoadingContent(
                isLoading: content == .bars,
                says: PocketIonComputerWords.connectingTo(computer, lang),
                wayOut: (PocketIonWords.retry(lang), retryLiveLoad),
                isShowing: $isShowingBars
            ) {
                DiffLoadingCard(lang: lang)
            } content: {
                stateCard(content)
            }
            .padding(.horizontal, PocketIonSpec.Distance.edge)
            .padding(.top, TopBarPolicy.contentTop())
        }
        .scrollBounceBehavior(.basedOnSize)
    }

    @ViewBuilder
    private func stateCard(_ content: PageContent) -> some View {
        switch content {
        case .refused, .offline, .failed:
            DiffLoadFailureView(
                store: store,
                failure: content == .offline ? nil : liveLoadFailure ?? retriedFailure,
                computer: computer,
                lang: lang,
                isWorking: retriedContent != nil,
                onRetry: retryLiveLoad
            )
        case .empty:
            PocketIonStateCard.noChangedFiles(lang)
        case .content, .noMatches, .bars:
            EmptyView()
        }
    }

    public var body: some View {
        let files = fileItems
        return ZStack(alignment: .top) {
            AntigravityTheme.canvasObsidian.ignoresSafeArea()

            VStack(spacing: 0) {
                if !files.isEmpty && !isShowingBars {
                    continuousDiffScroll(files)
                } else {
                    nothingToReview(pageContent(files))
                }
            }
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            changesBar(files)
        }
        .pocketIonAlert(
            $revertTarget,
            language: lang,
            words: { .revertFile(path: $0.sourcePath, language: lang) },
            onConfirm: revert
        )
        .sheet(item: $presentedSheet) { sheet in
            switch sheet {
            case .goToFile:
                GoToFileSheet(files: files, onPick: goToFile) { presentedSheet = nil } trailing: { file in
                    additionsDeletions(file, fontSize: 13)
                }
            case .file(let file):
                SingleFileDiffSheetView(store: store, filePath: file.sourcePath, showsReviewAllFiles: false)
            }
        }
        .onAppear {
            if isVerify {
                seedDefaultExpansionIfNeeded(files)
                return
            }
            if let scope = turnScope {
                requestedFilePath = scope.initialFocusFileUri
                scrollToRequestedFileIfListed()
                seedDefaultExpansionIfNeeded(fileItems)
                return
            }
            requestedFilePath = store.pendingSelectedDiffFilePath
            store.hydrateLiveTurnDiffsFromStepsIfEmpty()
            let selectedIndex = store.selectedDiffFileIndex
            if requestedFilePath == nil, selectedIndex > 0, store.activeTurnDiffs.indices.contains(selectedIndex) {
                requestedFilePath = store.activeTurnDiffs[selectedIndex].filePath
            }
            scrollToRequestedFileIfListed()
            seedDefaultExpansionIfNeeded(fileItems)
        }
        .onChange(of: store.pendingSelectedDiffFilePath) { _, _ in
            scrollToRequestedFileIfListed()
        }
        .onChange(of: liveDiffs.count) { _, _ in
            scrollToRequestedFileIfListed()
            seedDefaultExpansionIfNeeded(fileItems)
        }
        // Without a computer to ask the read ends at once and says nothing: it runs again when there is one.
        .task(id: store.canAskConversationComputer) {
            if !isVerify {
                if let scope = turnScope {
                    await store.loadScopedTurnDiff(for: scope)
                } else {
                    await store.loadLiveArtifactsAndDiffs(includeArtifacts: false)
                }
                scrollToRequestedFileIfListed()
                seedDefaultExpansionIfNeeded(fileItems)
            }
            hasFinishedInitialLoad = true
        }
        .onDisappear {
            store.isUiBusyForPreload = false
            store.clearTurnDiffReviewScope()
        }
    }

    private func seedDefaultExpansionIfNeeded(_ files: [DiffFileItem]) {
        guard !hasSeededInitialExpansion, !files.isEmpty else { return }
        hasSeededInitialExpansion = true
        if let targetId = scrollTargetFileId, files.contains(where: { $0.id == targetId }) {
            expandedFileIds.insert(targetId)
        } else if let first = files.first {
            expandedFileIds.insert(first.id)
        }
    }

    private func scrollToRequestedFileIfListed() {
        guard !isVerify, let path = store.pendingSelectedDiffFilePath ?? requestedFilePath else { return }
        let list = liveDiffs
        guard let index = list.firstIndex(where: { FilePatchDiff.matchesFilePath($0.filePath, path) }) else { return }
        requestedFilePath = nil
        if store.pendingSelectedDiffFilePath != nil {
            store.pendingSelectedDiffFilePath = nil
        }
        if turnScope == nil {
            store.selectedDiffFileIndex = index
        }
        let id = list[index].id
        expandedFileIds.insert(id)
        hasSeededInitialExpansion = true
        scrollTargetFileId = id
    }

    private func goToFile(_ file: DiffFileItem) {
        presentedSheet = nil
        expandedFileIds.insert(file.id)
        scrollTargetFileId = file.id
        if !isVerify, turnScope == nil, let storeIdx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == file.sourcePath }) {
            store.selectedDiffFileIndex = storeIdx
        }
    }

    /// Calls verified `store.discardDiffFile(at:)` (`LanguageServerService/GitDiscard` / Companion Bridge `GitDiscardFile`).
    private func revert(_ file: DiffFileItem) {
        guard turnScope == nil else { return }
        guard let idx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == file.sourcePath }) else { return }
        store.discardDiffFile(at: idx)
        if store.activeTurnDiffs.isEmpty {
            store.currentRoute = .chatAndComposer
        }
    }

    private func toggleFileExpanded(_ fileId: String) {
        let isCurrentlyExpanded = expandedFileIds.contains(fileId)
        let anim = isCurrentlyExpanded
            ? AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
            : AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
        withAnimation(anim) {
            if isCurrentlyExpanded {
                expandedFileIds.remove(fileId)
            } else {
                expandedFileIds.insert(fileId)
            }
        }
    }

    private func failureBanner(_ failure: DiffLoadFailure, isWorking: Bool) -> some View {
        DiffRefreshFailedBanner(
            failure: failure,
            store: store,
            computer: computer,
            lang: lang,
            isWorking: isWorking,
            onRetry: retryLiveLoad
        )
    }

    private func linesLoadingRow(fileId: String, isLoading: Bool) -> some View {
        diffCodeWellRow {
            DiffLinesLoadingRows(
                isLoading: isLoading,
                computer: computer,
                lang: lang,
                isShowing: Binding(
                    get: { filesShowingLineBars.contains(fileId) },
                    set: { isShowing in
                        filesShowingLineBars = isShowing
                            ? filesShowingLineBars.union([fileId])
                            : filesShowingLineBars.subtracting([fileId])
                    }
                ),
                onRetry: retryLiveLoad
            )
        }
    }

    // MARK: - 1. Page Bar (Board 107)

    /// Also shown in the inspector's column, which has no system bar.
    private func changesBar(_ files: [DiffFileItem]) -> some View {
        PocketIonPageBar(
            title: turnScope != nil ? PocketIonWords.turnChanges(lang) : lang.t("Conversation changes", "本次对话的改动"),
            keepsButtonsBesideSystemBar: true
        ) {
            AntigravityBackButton(
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                accessibilityLabel: PocketIonWords.back(lang),
                accessibilityIdentifier: "btn-back-from-diff"
            ) {
                store.clearTurnDiffReviewScope()
                store.currentRoute = .chatAndComposer
            }
        } trailing: {
            if files.count > 1 {
                AntigravityGlassIconButton(
                    systemImage: "list.bullet",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                    accessibilityLabel: lang.t("Go to file", "跳转到文件"),
                    accessibilityIdentifier: "diff-summary-pill"
                ) {
                    presentedSheet = .goToFile
                }
            }
        }
    }

    // MARK: - 3. Summary Header, Diff Bar & Collapsible File Cards (Board 107)

    #if canImport(UIKit)
    private enum TurnDiffRow {
        struct CodeLinePayload {
            let id: String
            let lineNumLabel: String
            let text: String
            let emphasizedSpan: String?
            let kind: DiffRowKind
            let accessibilityId: String?
        }

        case summaryHeader(fileCount: Int, additions: Int, deletions: Int)
        case syncBanner
        case failureBanner(DiffLoadFailure, isWorking: Bool)
        case fileHeader(file: DiffFileItem, index: Int, isExpanded: Bool)
        case hunkGap(
            id: String,
            header: String,
            hiddenCount: Int?,
            isExpanding: Bool,
            gapKey: String?,
            sourcePath: String?
        )
        case linesLoading(fileId: String, isLoading: Bool)
        case linesMissing(fileId: String, showRetry: Bool)
        case codeLine(CodeLinePayload)
        case cardBottomCap(fileId: String)
        case cardSpacer(fileId: String)

        var id: String {
            switch self {
            case .summaryHeader: return "summary-header"
            case .syncBanner: return "sync-banner"
            case .failureBanner: return "failure-banner"
            case .fileHeader(let file, _, _): return "file-header:\(file.id)"
            case .hunkGap(let id, _, _, _, _, _): return id
            case .linesLoading(let fileId, _): return "lines-loading:\(fileId)"
            case .linesMissing(let fileId, _): return "lines-missing:\(fileId)"
            case .codeLine(let payload): return payload.id
            case .cardBottomCap(let fileId): return "bottom-cap:\(fileId)"
            case .cardSpacer(let fileId): return "spacer:\(fileId)"
            }
        }

        var isCodeLine: Bool {
            if case .codeLine = self { return true }
            return false
        }

        func contentFingerprint(isDark: Bool, lang: AppLanguage) -> Int {
            var hasher = Hasher()
            hasher.combine(isDark)
            hasher.combine(lang.rawValue)
            switch self {
            case .summaryHeader(let count, let add, let del):
                hasher.combine(0)
                hasher.combine(count)
                hasher.combine(add)
                hasher.combine(del)
            case .syncBanner:
                hasher.combine(1)
            case .failureBanner(let failure, let isWorking):
                hasher.combine(2)
                hasher.combine(failure.kind)
                hasher.combine(failure.detail)
                hasher.combine(failure.isRefusal)
                hasher.combine(isWorking)
            case .fileHeader(let file, let index, let isExpanded):
                hasher.combine(3)
                hasher.combine(file.id)
                hasher.combine(file.displayPath)
                hasher.combine(file.additions)
                hasher.combine(file.deletions)
                hasher.combine(index)
                hasher.combine(isExpanded)
            case .hunkGap(let id, let header, let hiddenCount, let isExpanding, let gapKey, _):
                hasher.combine(4)
                hasher.combine(id)
                hasher.combine(header)
                hasher.combine(hiddenCount)
                hasher.combine(isExpanding)
                hasher.combine(gapKey)
            case .linesLoading(let fileId, let isLoading):
                hasher.combine(5)
                hasher.combine(fileId)
                hasher.combine(isLoading)
            case .linesMissing(let fileId, let showRetry):
                hasher.combine(6)
                hasher.combine(fileId)
                hasher.combine(showRetry)
            case .codeLine(let payload):
                hasher.combine(7)
                hasher.combine(payload.id)
                hasher.combine(payload.lineNumLabel)
                hasher.combine(payload.text)
                hasher.combine(payload.emphasizedSpan)
                hasher.combine(payload.kind == .addition ? 1 : (payload.kind == .deletion ? -1 : 0))
                hasher.combine(payload.accessibilityId)
            case .cardBottomCap(let fileId):
                hasher.combine(8)
                hasher.combine(fileId)
            case .cardSpacer(let fileId):
                hasher.combine(9)
                hasher.combine(fileId)
            }
            return hasher.finalize()
        }
    }

    private func buildFlatDiffRows(_ files: [DiffFileItem]) -> [TurnDiffRow] {
        let totalAdd = files.reduce(0) { $0 + max(0, $1.additions) }
        let totalDel = files.reduce(0) { $0 + max(0, $1.deletions) }
        var rows: [TurnDiffRow] = []
        rows.reserveCapacity(max(32, files.count * 24))

        rows.append(.summaryHeader(fileCount: files.count, additions: totalAdd, deletions: totalDel))
        if let failure = liveLoadFailure ?? retriedFailure {
            rows.append(.failureBanner(failure, isWorking: retriedFailure != nil))
        } else if isLoadingLiveDiffs {
            rows.append(.syncBanner)
        }

        for (index, file) in files.enumerated() {
            let isExpanded = expandedFileIds.contains(file.id)
            rows.append(.fileHeader(file: file, index: index, isExpanded: isExpanded))
            if isExpanded {
                appendFileDetailRows(for: file, into: &rows)
                rows.append(.cardBottomCap(fileId: file.id))
            }
            if index < files.count - 1 {
                rows.append(.cardSpacer(fileId: file.id))
            }
        }
        return rows
    }

    private func appendFileDetailRows(for file: DiffFileItem, into rows: inout [TurnDiffRow]) {
        switch file.content {
        case .fixture(let spec):
            rows.append(
                .hunkGap(
                    id: "gap:\(file.id):fixture-head",
                    header: spec.hunkHeader,
                    hiddenCount: FilePatchDiff.hiddenLineCountBeforeHunk(spec.hunkHeader, previousHeader: nil),
                    isExpanding: false,
                    gapKey: nil,
                    sourcePath: nil
                )
            )
            for row in spec.rows {
                let accessibilityId = (spec.filePath.hasSuffix("ratelimit.go") && row.lineNumber == 29)
                    ? "diff-line-29"
                    : nil
                rows.append(
                    .codeLine(
                        TurnDiffRow.CodeLinePayload(
                            id: "code:\(file.id):\(row.id)",
                            lineNumLabel: row.lineNumber.map(String.init) ?? "",
                            text: row.text,
                            emphasizedSpan: row.emphasizedSpan,
                            kind: row.kind,
                            accessibilityId: accessibilityId
                        )
                    )
                )
            }

        case .live(let liveDiff):
            if !liveDiff.hunkHeader.isEmpty && liveDiff.lines.first?.kind != .hunkHeader {
                rows.append(
                    .hunkGap(
                        id: "gap:\(file.id):live-head",
                        header: liveDiff.hunkHeader,
                        hiddenCount: FilePatchDiff.hiddenLineCountBeforeHunk(liveDiff.hunkHeader, previousHeader: nil),
                        isExpanding: false,
                        gapKey: nil,
                        sourcePath: nil
                    )
                )
            }
            let isLoadingLines = liveDiff.lines.isEmpty && isLoadingLiveDiffs
            if isLoadingLines || filesShowingLineBars.contains(file.id) {
                rows.append(.linesLoading(fileId: file.id, isLoading: isLoadingLines))
            } else if liveDiff.lines.isEmpty {
                rows.append(.linesMissing(fileId: file.id, showRetry: liveLoadFailure == nil && !isVerify))
            } else {
                let hiddenLineCounts = FilePatchDiff.hiddenLineCountsByHunkLineId(liveDiff.lines)
                for (lineIndex, line) in liveDiff.lines.enumerated() {
                    if line.kind == .hunkHeader {
                        let gapKey = "\(file.id)#\(line.id)"
                        let hiddenCount = hiddenLineCounts[line.id]
                        let isGapExpanded = expandedGapKeys.contains(gapKey)
                        let revealedLines = isGapExpanded
                            ? revealedContextLines(
                                filePath: file.sourcePath,
                                allDiffLines: liveDiff.lines,
                                hunkLineIndex: lineIndex,
                                hiddenCount: hiddenCount ?? 0
                            )
                            : []

                        if isGapExpanded && !revealedLines.isEmpty {
                            for item in revealedLines {
                                let rowId = "ctx-\(line.id)-\(item.lineNumber)"
                                rows.append(
                                    .codeLine(
                                        TurnDiffRow.CodeLinePayload(
                                            id: "code:\(file.id):\(rowId)",
                                            lineNumLabel: String(item.lineNumber),
                                            text: item.text,
                                            emphasizedSpan: nil,
                                            kind: .context,
                                            accessibilityId: nil
                                        )
                                    )
                                )
                            }
                            rows.append(
                                .hunkGap(
                                    id: "gap:\(file.id):\(line.id):post",
                                    header: line.text,
                                    hiddenCount: nil,
                                    isExpanding: false,
                                    gapKey: nil,
                                    sourcePath: nil
                                )
                            )
                        } else {
                            let canExpand = (hiddenCount ?? 0) > 0 && !isVerify
                            rows.append(
                                .hunkGap(
                                    id: "gap:\(file.id):\(line.id)",
                                    header: line.text,
                                    hiddenCount: hiddenCount,
                                    isExpanding: loadingGapKeys.contains(gapKey),
                                    gapKey: canExpand ? gapKey : nil,
                                    sourcePath: canExpand ? file.sourcePath : nil
                                )
                            )
                        }
                    } else {
                        let rowId = String(line.id)
                        let rowKind: DiffRowKind = line.kind == .addition
                            ? .addition
                            : (line.kind == .deletion ? .deletion : .context)
                        rows.append(
                            .codeLine(
                                TurnDiffRow.CodeLinePayload(
                                    id: "code:\(file.id):\(rowId)",
                                    lineNumLabel: line.displayLineNumber.map(String.init) ?? "",
                                    text: line.text,
                                    emphasizedSpan: line.wordHighlightRange,
                                    kind: rowKind,
                                    accessibilityId: nil
                                )
                            )
                        )
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func structuralRowView(for row: TurnDiffRow) -> some View {
        switch row {
        case .summaryHeader(let fileCount, let additions, let deletions):
            summaryHeaderStrip(fileCount: fileCount, additions: additions, deletions: deletions)
                .padding(.horizontal, PocketIonSpec.Distance.edge)
                .padding(.bottom, PocketIonSpacing.s12)
        case .syncBanner:
            DiffSyncStrip(computer: computer, lang: lang)
                .padding(.horizontal, PocketIonSpec.Distance.edge)
                .padding(.bottom, PocketIonSpacing.s12)
        case .failureBanner(let failure, let isWorking):
            failureBanner(failure, isWorking: isWorking)
                .padding(.horizontal, PocketIonSpec.Distance.edge)
                .padding(.bottom, PocketIonSpacing.s12)
        case .fileHeader(let file, let index, let isExpanded):
            collapsibleFileHeaderCard(file, index: index, isExpanded: isExpanded)
                .padding(.horizontal, PocketIonSpec.Distance.edge)
        case .hunkGap(_, let header, let hiddenCount, let isExpanding, let gapKey, let sourcePath):
            diffCodeWellRow {
                DiffHunkGapRow(
                    header: header,
                    hiddenLineCount: hiddenCount,
                    lang: lang,
                    isExpanding: isExpanding,
                    onExpand: (gapKey != nil && sourcePath != nil)
                        ? { expandGapInPlace(gapKey: gapKey!, filePath: sourcePath!) }
                        : nil
                )
            }
            .padding(.horizontal, PocketIonSpec.Distance.edge)
        case .linesLoading(let fileId, let isLoading):
            linesLoadingRow(fileId: fileId, isLoading: isLoading)
                .padding(.horizontal, PocketIonSpec.Distance.edge)
        case .linesMissing(_, let showRetry):
            diffCodeWellRow {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    Text(
                        lang.t(
                            "Line changes are unavailable for this file.",
                            "暂时无法显示此文件的逐行变更。"
                        )
                    )
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s12)
                    .padding(.bottom, showRetry ? 0 : PocketIonSpacing.s12)
                    if showRetry {
                        PocketIonCapsuleButton(
                            PocketIonWords.retry(lang),
                            role: .secondary,
                            size: .compact,
                            action: retryLiveLoad
                        )
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.bottom, PocketIonSpacing.s12)
                    }
                }
            }
            .padding(.horizontal, PocketIonSpec.Distance.edge)
        case .cardBottomCap:
            diffCardBottomCap
                .padding(.horizontal, PocketIonSpec.Distance.edge)
        case .cardSpacer:
            Color.clear
                .frame(height: PocketIonSpacing.s8)
        case .codeLine:
            EmptyView()
        }
    }

    private func continuousDiffScroll(_ files: [DiffFileItem]) -> some View {
        let rows = buildFlatDiffRows(files)
        return TurnDiffCollectionView(
            rows: rows,
            isDark: colorScheme == .dark,
            lang: lang,
            reduceMotion: reduceMotion,
            coveredInsets: listInsets,
            scrollTargetRowId: scrollTargetFileId.map { "file-header:\($0)" },
            onConsumeScrollTarget: {
                scrollTargetFileId = nil
            },
            onUserScrollingChanged: { scrolling in
                store.isUiBusyForPreload = scrolling
            },
            structuralRowBuilder: { row in
                AnyView(structuralRowView(for: row))
            }
        )
        .ignoresSafeArea(.container, edges: .vertical)
        .onGeometryChange(for: EdgeInsets.self) { $0.safeAreaInsets } action: { listInsets = $0 }
    }
    #else
    private func continuousDiffScroll(_ files: [DiffFileItem]) -> some View {
        let totalAdd = files.reduce(0) { $0 + max(0, $1.additions) }
        let totalDel = files.reduce(0) { $0 + max(0, $1.deletions) }

        return ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    summaryHeaderStrip(fileCount: files.count, additions: totalAdd, deletions: totalDel)
                        .padding(.bottom, PocketIonSpacing.s12)

                    if let failure = liveLoadFailure ?? retriedFailure {
                        failureBanner(failure, isWorking: retriedFailure != nil)
                            .padding(.bottom, PocketIonSpacing.s12)
                    } else if isLoadingLiveDiffs {
                        DiffSyncStrip(computer: computer, lang: lang)
                            .padding(.bottom, PocketIonSpacing.s12)
                    }

                    ForEach(Array(files.enumerated()), id: \.element.id) { index, file in
                        let isExpanded = expandedFileIds.contains(file.id)
                        collapsibleFileHeaderCard(file, index: index, isExpanded: isExpanded)
                            .id(file.id)

                        if isExpanded {
                            fileRows(file)

                            diffCardBottomCap
                        }

                        if index < files.count - 1 {
                            Color.clear
                                .frame(height: PocketIonSpacing.s8)
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpec.Distance.edge)
                .padding(.top, TopBarPolicy.contentTop())
                .padding(.bottom, PocketIonSpacing.s32)
            }
            .onChange(of: scrollTargetFileId) { _, target in
                guard let target else { return }
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    proxy.scrollTo(target, anchor: .top)
                }
                scrollTargetFileId = nil
            }
            .onAppear {
                guard let target = scrollTargetFileId else { return }
                scrollTargetFileId = nil
                Task { @MainActor in
                    proxy.scrollTo(target, anchor: .top)
                }
            }
        }
    }
    #endif

    private func summaryHeaderStrip(fileCount: Int, additions: Int, deletions: Int) -> some View {
        let formattedCount = TurnChangesFormatting.formatNumber(fileCount)
        let countText = fileCount == 1
            ? lang.t("1 file", "1 个文件")
            : lang.t("\(formattedCount) files", "\(formattedCount) 个文件")
        let scopeText = lang.t("since your first message", "自首条消息起")

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s4) {
                Text(countText)
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                if additions > 0 || deletions > 0 {
                    Text("·")
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    HStack(spacing: PocketIonSpacing.s4) {
                        Text(TurnChangesFormatting.formatAdditions(additions))
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                        Text(TurnChangesFormatting.formatDeletions(deletions))
                            .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    }
                    .pocketIonFont(.monoRegular)
                }
                if turnScope == nil {
                    Text("· \(scopeText)")
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }

                Spacer(minLength: 0)
            }

            PocketIonDiffRatioBar(additions: additions, deletions: deletions)
        }
    }

    private func collapsibleFileHeaderCard(_ file: DiffFileItem, index: Int, isExpanded: Bool) -> some View {
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: PocketIonRadii.card,
            bottomLeadingRadius: isExpanded ? 0 : PocketIonRadii.card,
            bottomTrailingRadius: isExpanded ? 0 : PocketIonRadii.card,
            topTrailingRadius: PocketIonRadii.card,
            style: .continuous
        )
        return VStack(alignment: .leading, spacing: 0) {
            fileCardHeader(file, index: index, isExpanded: isExpanded)
            if isExpanded {
                Rectangle()
                    .fill(AntigravityTheme.subtleDivider)
                    .frame(height: 1)
            }
        }
        .background(AntigravityTheme.surfaceCard)
        .clipShape(shape)
        .overlay(
            shape.strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
    }

    private var diffCardBottomCap: some View {
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: 0,
            bottomLeadingRadius: PocketIonRadii.card,
            bottomTrailingRadius: PocketIonRadii.card,
            topTrailingRadius: 0,
            style: .continuous
        )
        return Rectangle()
            .fill(AntigravityTheme.surfaceCode)
            .frame(height: PocketIonSpacing.s8)
            .clipShape(shape)
            .overlay(
                shape.strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
    }

    private func diffCodeWellRow<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        content()
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCode)
            .overlay(alignment: .leading) {
                Rectangle().fill(AntigravityTheme.glassHairline).frame(width: 1)
            }
            .overlay(alignment: .trailing) {
                Rectangle().fill(AntigravityTheme.glassHairline).frame(width: 1)
            }
    }

    private func fileCardHeader(_ file: DiffFileItem, index: Int, isExpanded: Bool) -> some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Button {
                toggleFileExpanded(file.id)
            } label: {
                HStack(spacing: PocketIonSpacing.s12) {
                    PocketIonFileIconCapsule(path: file.displayPath)

                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        Text(file.fileName)
                            .pocketIonFont(.subheadSemibold)
                            .monospaced()
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .truncationMode(.middle)

                        if !file.directory.isEmpty {
                            Text(file.directory)
                                .pocketIonFont(.monoSmall)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .truncationMode(.head)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    additionsDeletions(file, fontSize: 13)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            // Stable `Menu` anchor (zero dynamic `.id` / `.animation` per SKILL.md §4)
            Menu {
                Section {
                    Button {
                        presentedSheet = .file(file)
                    } label: {
                        Label(lang.t("Open file", "打开文件"), systemImage: "arrow.up.right")
                    }

                    Button {
                        #if canImport(UIKit)
                        UIPasteboard.general.string = file.displayPath
                        #endif
                        store.postActionFeedback(.copied(what: "Path", "路径"))
                    } label: {
                        Label(lang.t("Copy path", "复制路径"), systemImage: "doc.on.doc")
                    }
                }

                if canRevert(file) {
                    Section {
                        Button(role: .destructive) {
                            revertTarget = file
                        } label: {
                            Label(lang.t("Revert file", "还原此文件"), systemImage: "arrow.uturn.backward")
                        }
                    }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: 32, height: 32)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel(lang.t("More actions for \(file.fileName)", "\(file.fileName) 的更多操作"))
            .accessibilityIdentifier("btn-file-menu-\(index)")

            Button {
                toggleFileExpanded(file.id)
            } label: {
                Image(systemName: "chevron.down")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .rotationEffect(.degrees(isExpanded ? 180 : 0))
                    .animation(AntigravityMotion.chevronRotate(reduceMotion: reduceMotion), value: isExpanded)
                    .frame(width: 28, height: 32)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Toggle \(file.fileName)", "展开或收起 \(file.fileName)"))
            .accessibilityValue(isExpanded ? lang.t("Expanded", "已展开") : lang.t("Collapsed", "已收起"))
            .accessibilityIdentifier("btn-open-file-\(index)")
        }
        .padding(.leading, PocketIonSpacing.s12)
        .padding(.trailing, PocketIonSpacing.s8)
        .frame(minHeight: PocketIonSpacing.listRowHeightSingle)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-file-header-\(index)")
    }

    @ViewBuilder
    private func additionsDeletions(_ file: DiffFileItem, fontSize: CGFloat) -> some View {
        if file.additions > 0 || file.deletions > 0 {
            HStack(spacing: PocketIonSpacing.s8) {
                Text("+\(file.additions)")
                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                Text("−\(file.deletions)")
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
            }
            .font(.system(size: fontSize, design: .monospaced))
        }
    }

    // MARK: - 4. Diff Hunks, In-Place Context Expansion & Code Lines

    @ViewBuilder
    private func fileRows(_ file: DiffFileItem) -> some View {
        switch file.content {
        case .fixture(let spec):
            diffCodeWellRow {
                DiffHunkGapRow(
                    header: spec.hunkHeader,
                    hiddenLineCount: FilePatchDiff.hiddenLineCountBeforeHunk(spec.hunkHeader, previousHeader: nil),
                    lang: lang
                )
            }
            ForEach(spec.rows) { row in
                codeRow(
                    lineNumber: row.lineNumber,
                    text: row.text,
                    emphasizedSpan: row.emphasizedSpan,
                    kind: row.kind,
                    accessibilityId: (spec.filePath.hasSuffix("ratelimit.go") && row.lineNumber == 29)
                        ? "diff-line-29"
                        : nil
                )
            }
        case .live(let liveDiff):
            liveFileRows(liveDiff, file: file)
        }
    }

    @ViewBuilder
    private func liveFileRows(_ liveDiff: FilePatchDiff, file: DiffFileItem) -> some View {
        if !liveDiff.hunkHeader.isEmpty && liveDiff.lines.first?.kind != .hunkHeader {
            diffCodeWellRow {
                DiffHunkGapRow(
                    header: liveDiff.hunkHeader,
                    hiddenLineCount: FilePatchDiff.hiddenLineCountBeforeHunk(liveDiff.hunkHeader, previousHeader: nil),
                    lang: lang
                )
            }
        }

        let isLoadingLines = liveDiff.lines.isEmpty && isLoadingLiveDiffs
        if isLoadingLines || filesShowingLineBars.contains(file.id) {
            linesLoadingRow(fileId: file.id, isLoading: isLoadingLines)
        } else if liveDiff.lines.isEmpty {
            diffCodeWellRow {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    Text(
                        lang.t(
                            "Line changes are unavailable for this file.",
                            "暂时无法显示此文件的逐行变更。"
                        )
                    )
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s12)
                    .padding(.bottom, (liveLoadFailure == nil && !isVerify) ? 0 : PocketIonSpacing.s12)
                    if liveLoadFailure == nil && !isVerify {
                        PocketIonCapsuleButton(
                            PocketIonWords.retry(lang),
                            role: .secondary,
                            size: .compact,
                            action: retryLiveLoad
                        )
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.bottom, PocketIonSpacing.s12)
                    }
                }
            }
        } else {
            let hiddenLineCounts = FilePatchDiff.hiddenLineCountsByHunkLineId(liveDiff.lines)
            ForEach(Array(liveDiff.lines.enumerated()), id: \.element.id) { lineIndex, line in
                if line.kind == .hunkHeader {
                    let gapKey = "\(file.id)#\(line.id)"
                    let hiddenCount = hiddenLineCounts[line.id]
                    let isGapExpanded = expandedGapKeys.contains(gapKey)
                    let revealedLines = isGapExpanded
                        ? revealedContextLines(
                            filePath: file.sourcePath,
                            allDiffLines: liveDiff.lines,
                            hunkLineIndex: lineIndex,
                            hiddenCount: hiddenCount ?? 0
                        )
                        : []

                    if isGapExpanded && !revealedLines.isEmpty {
                        ForEach(revealedLines, id: \.lineNumber) { item in
                            codeRow(
                                lineNumber: item.lineNumber,
                                text: item.text,
                                emphasizedSpan: nil,
                                kind: .context,
                                accessibilityId: nil
                            )
                        }
                        diffCodeWellRow {
                            DiffHunkGapRow(
                                header: line.text,
                                hiddenLineCount: nil,
                                lang: lang
                            )
                        }
                    } else {
                        diffCodeWellRow {
                            DiffHunkGapRow(
                                header: line.text,
                                hiddenLineCount: hiddenCount,
                                lang: lang,
                                isExpanding: loadingGapKeys.contains(gapKey),
                                onExpand: (hiddenCount ?? 0) > 0 && !isVerify
                                    ? { expandGapInPlace(gapKey: gapKey, filePath: file.sourcePath) }
                                    : nil
                            )
                        }
                    }
                } else {
                    let rowKind: DiffRowKind = line.kind == .addition
                        ? .addition
                        : (line.kind == .deletion ? .deletion : .context)
                    codeRow(
                        lineNumber: line.displayLineNumber,
                        text: line.text,
                        emphasizedSpan: line.wordHighlightRange,
                        kind: rowKind,
                        accessibilityId: nil
                    )
                }
            }
        }
    }

    private func expandGapInPlace(gapKey: String, filePath: String) {
        if fullFileLinesByPath[filePath] != nil {
            withAnimation(AntigravityMotion.expandHeight(reduceMotion: reduceMotion)) {
                _ = expandedGapKeys.insert(gapKey)
            }
            return
        }
        guard !loadingGapKeys.contains(gapKey) else { return }
        loadingGapKeys.insert(gapKey)
        Task {
            defer { loadingGapKeys.remove(gapKey) }
            let cached = store.cachedEmbedResource(for: filePath)?.textContent
            let text: String?
            if let cached, !cached.isEmpty {
                text = cached
            } else {
                text = await store.resolveEmbedResource(uri: filePath)?.textContent
            }
            guard let text, !text.isEmpty else { return }
            let lines = text.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n")
            fullFileLinesByPath[filePath] = lines
            withAnimation(AntigravityMotion.expandHeight(reduceMotion: reduceMotion)) {
                _ = expandedGapKeys.insert(gapKey)
            }
        }
    }

    private func revealedContextLines(
        filePath: String,
        allDiffLines: [DiffLine],
        hunkLineIndex: Int,
        hiddenCount: Int
    ) -> [(lineNumber: Int, text: String)] {
        guard hiddenCount > 0, let allLines = fullFileLinesByPath[filePath], !allLines.isEmpty else { return [] }
        let nextNewLine: Int? = allDiffLines[(hunkLineIndex + 1)...].first(where: { $0.newLineNumber != nil })?.newLineNumber
        guard let endExclusive = nextNewLine, endExclusive > 1 else { return [] }
        let startLine = max(1, endExclusive - hiddenCount)
        let upper = min(endExclusive - 1, allLines.count)
        guard startLine <= upper else { return [] }
        return (startLine...upper).map { num in
            (lineNumber: num, text: allLines[num - 1])
        }
    }

    private func codeRow(
        lineNumber: Int?,
        text: String,
        emphasizedSpan: String?,
        kind: DiffRowKind,
        accessibilityId: String?
    ) -> some View {
        let tone: DiffUnifiedCodeLineRow.LineTone = {
            switch kind {
            case .addition: return .addition
            case .deletion: return .deletion
            case .context: return .context
            }
        }()

        return diffCodeWellRow {
            DiffUnifiedCodeLineRow(
                lineNumberLabel: lineNumber.map(String.init) ?? "",
                tone: tone,
                code: highlightedCode(text, kind: kind, emphasizedSpan: emphasizedSpan)
            )
            .modifier(OptionalAccessibilityIdentifier(id: accessibilityId))
        }
    }

    // MARK: - Cached Lightweight Syntax Highlighting (Dark & Light Adaptive)

    private func highlightedCode(
        _ line: String,
        kind: DiffRowKind,
        emphasizedSpan: String?
    ) -> AttributedString {
        let kindTag: Int8 = (kind == .deletion) ? -1 : ((kind == .addition) ? 1 : 0)
        return TurnDiffSyntaxHighlightCache.shared.highlight(
            line: line,
            kindTag: kindTag,
            emphasizedSpan: emphasizedSpan,
            isDark: colorScheme == .dark
        )
    }
}

@MainActor
private final class TurnDiffSyntaxHighlightCache {
    static let shared = TurnDiffSyntaxHighlightCache()

    private final class Box: NSObject {
        let value: AttributedString
        init(_ value: AttributedString) { self.value = value }
    }

    private let cache: NSCache<NSString, Box> = {
        let c = NSCache<NSString, Box>()
        c.countLimit = 2_000
        return c
    }()

    #if canImport(UIKit)
    private let uiKitCache: NSCache<NSString, NSAttributedString> = {
        let c = NSCache<NSString, NSAttributedString>()
        c.countLimit = 3_000
        return c
    }()

    fileprivate struct UIKitPalette {
        let codeFont: UIFont
        let inkLabel: UIColor
        let inkReading: UIColor
        let inkLineNumber: UIColor
        let surfaceCode: UIColor
        let glassHairline: UIColor
        let addRowBg: UIColor
        let delRowBg: UIColor
        let addAccent: UIColor
        let delAccent: UIColor
        let addSign: UIColor
        let delSign: UIColor
        let syntaxString: UIColor
        let syntaxKeyword: UIColor
        let syntaxType: UIColor
        let syntaxNumber: UIColor
        let addWordBg: UIColor
        let delWordBg: UIColor

        static func make(isDark: Bool) -> UIKitPalette {
            let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
            func resolve(_ color: Color) -> UIColor {
                UIColor(color).resolvedColor(with: traits)
            }
            let emeraldSwatch = resolve(PocketIonAccentSlot.emerald.swatchColor)
            let coralSwatch = resolve(PocketIonAccentSlot.coral.swatchColor)
            return UIKitPalette(
                codeFont: .monospacedSystemFont(ofSize: 13, weight: .regular),
                inkLabel: resolve(AntigravityTheme.inkLabel),
                inkReading: resolve(AntigravityTheme.inkReading),
                inkLineNumber: resolve(AntigravityTheme.inkMuted).withAlphaComponent(0.7),
                surfaceCode: resolve(AntigravityTheme.surfaceCode),
                glassHairline: resolve(AntigravityTheme.glassHairline),
                addRowBg: emeraldSwatch.withAlphaComponent(isDark ? 0.09 : 0.10),
                delRowBg: coralSwatch.withAlphaComponent(0.10),
                addAccent: emeraldSwatch,
                delAccent: coralSwatch,
                addSign: resolve(PocketIonAccentSlot.emerald.textColor),
                delSign: resolve(PocketIonAccentSlot.coral.textColor),
                syntaxString: resolve(AntigravityTheme.syntaxString),
                syntaxKeyword: resolve(AntigravityTheme.syntaxKeyword),
                syntaxType: resolve(AntigravityTheme.syntaxType),
                syntaxNumber: resolve(AntigravityTheme.syntaxNumber),
                addWordBg: emeraldSwatch.withAlphaComponent(isDark ? 0.28 : 0.22),
                delWordBg: coralSwatch.withAlphaComponent(isDark ? 0.30 : 0.22)
            )
        }
    }

    private lazy var darkPalette = UIKitPalette.make(isDark: true)
    private lazy var lightPalette = UIKitPalette.make(isDark: false)

    fileprivate func palette(isDark: Bool) -> UIKitPalette {
        isDark ? darkPalette : lightPalette
    }

    func highlightUIKit(
        line: String,
        kindTag: Int8,
        emphasizedSpan: String?,
        isDark: Bool
    ) -> NSAttributedString {
        let pal = palette(isDark: isDark)
        guard !line.isEmpty else {
            return NSAttributedString(
                string: " ",
                attributes: [.font: pal.codeFont, .foregroundColor: pal.inkLabel]
            )
        }
        let key = "\(isDark ? 1 : 0)|\(kindTag)|\(emphasizedSpan ?? "")|\(line)" as NSString
        if let hit = uiKitCache.object(forKey: key) {
            return hit
        }

        let highlightRange: Range<String.Index>? = {
            guard let span = emphasizedSpan, !span.isEmpty else { return nil }
            return line.range(of: span)
        }()

        let plainAttrs: [NSAttributedString.Key: Any] = [
            .font: pal.codeFont,
            .foregroundColor: pal.inkLabel
        ]
        let result = NSMutableAttributedString()
        var idx = line.startIndex
        var plainStart: String.Index? = nil

        func flushPlain(upTo end: String.Index) {
            guard let start = plainStart, start < end else {
                plainStart = nil
                return
            }
            result.append(NSAttributedString(string: String(line[start..<end]), attributes: plainAttrs))
            plainStart = nil
        }

        while idx < line.endIndex {
            if let hr = highlightRange, idx == hr.lowerBound {
                flushPlain(upTo: idx)
                result.append(NSAttributedString(
                    string: String(line[hr]),
                    attributes: [
                        .font: pal.codeFont,
                        .foregroundColor: pal.inkReading,
                        .backgroundColor: kindTag < 0 ? pal.delWordBg : pal.addWordBg
                    ]
                ))
                idx = hr.upperBound
                continue
            }

            let ch = line[idx]
            if ch == "\"" {
                flushPlain(upTo: idx)
                var end = line.index(after: idx)
                while end < line.endIndex && line[end] != "\"" {
                    end = line.index(after: end)
                }
                if end < line.endIndex {
                    end = line.index(after: end)
                }
                result.append(NSAttributedString(
                    string: String(line[idx..<end]),
                    attributes: [.font: pal.codeFont, .foregroundColor: pal.syntaxString]
                ))
                idx = end
                continue
            }

            if ch.isLetter || ch == "_" {
                var end = idx
                while end < line.endIndex && (line[end].isLetter || line[end].isNumber || line[end] == "_") {
                    end = line.index(after: end)
                }
                let token = String(line[idx..<end])
                if Self.keywords.contains(token) {
                    flushPlain(upTo: idx)
                    result.append(NSAttributedString(
                        string: token,
                        attributes: [.font: pal.codeFont, .foregroundColor: pal.syntaxKeyword]
                    ))
                } else if Self.types.contains(token) {
                    flushPlain(upTo: idx)
                    result.append(NSAttributedString(
                        string: token,
                        attributes: [.font: pal.codeFont, .foregroundColor: pal.syntaxType]
                    ))
                } else if plainStart == nil {
                    plainStart = idx
                }
                idx = end
                continue
            }

            if ch.isNumber {
                flushPlain(upTo: idx)
                var end = line.index(after: idx)
                while end < line.endIndex && (line[end].isNumber || line[end] == ".") {
                    end = line.index(after: end)
                }
                result.append(NSAttributedString(
                    string: String(line[idx..<end]),
                    attributes: [.font: pal.codeFont, .foregroundColor: pal.syntaxNumber]
                ))
                idx = end
                continue
            }

            if plainStart == nil {
                plainStart = idx
            }
            idx = line.index(after: idx)
        }
        flushPlain(upTo: line.endIndex)
        let immutable = NSAttributedString(attributedString: result)
        uiKitCache.setObject(immutable, forKey: key)
        return immutable
    }
    #endif

    private static let keywords: Set<String> = [
        "type", "struct", "const", "func", "defer", "return", "if", "else", "for",
        "var", "let", "private", "public", "import", "package", "class", "val", "fun"
    ]
    private static let types: Set<String> = [
        "float64", "string", "bool", "int", "Time", "Mutex", "Limiter", "Router", "String", "Int", "Bool"
    ]

    func highlight(
        line: String,
        kindTag: Int8,
        emphasizedSpan: String?,
        isDark: Bool
    ) -> AttributedString {
        guard !line.isEmpty else { return AttributedString(" ") }
        let key = "\(isDark ? 1 : 0)|\(kindTag)|\(emphasizedSpan ?? "")|\(line)" as NSString
        if let hit = cache.object(forKey: key) {
            return hit.value
        }

        let highlightRange: Range<String.Index>? = {
            guard let span = emphasizedSpan, !span.isEmpty else { return nil }
            return line.range(of: span)
        }()

        var result = AttributedString()
        var idx = line.startIndex
        var plainStart: String.Index? = nil

        func flushPlain(upTo end: String.Index) {
            guard let start = plainStart, start < end else {
                plainStart = nil
                return
            }
            var seg = AttributedString(line[start..<end])
            seg.swiftUI.foregroundColor = AntigravityTheme.inkLabel
            result.append(seg)
            plainStart = nil
        }

        while idx < line.endIndex {
            if let hr = highlightRange, idx == hr.lowerBound {
                flushPlain(upTo: idx)
                var seg = AttributedString(line[hr])
                seg.swiftUI.foregroundColor = AntigravityTheme.inkReading
                seg.swiftUI.backgroundColor = kindTag < 0
                    ? PocketIonAccentSlot.coral.swatchColor.opacity(isDark ? 0.30 : 0.22)
                    : PocketIonAccentSlot.emerald.swatchColor.opacity(isDark ? 0.28 : 0.22)
                result.append(seg)
                idx = hr.upperBound
                continue
            }

            let ch = line[idx]
            if ch == "\"" {
                flushPlain(upTo: idx)
                var end = line.index(after: idx)
                while end < line.endIndex && line[end] != "\"" {
                    end = line.index(after: end)
                }
                if end < line.endIndex {
                    end = line.index(after: end)
                }
                var seg = AttributedString(line[idx..<end])
                seg.swiftUI.foregroundColor = AntigravityTheme.syntaxString
                result.append(seg)
                idx = end
                continue
            }

            if ch.isLetter || ch == "_" {
                var end = idx
                while end < line.endIndex && (line[end].isLetter || line[end].isNumber || line[end] == "_") {
                    end = line.index(after: end)
                }
                let token = String(line[idx..<end])
                if Self.keywords.contains(token) {
                    flushPlain(upTo: idx)
                    var seg = AttributedString(token)
                    seg.swiftUI.foregroundColor = AntigravityTheme.syntaxKeyword
                    result.append(seg)
                } else if Self.types.contains(token) {
                    flushPlain(upTo: idx)
                    var seg = AttributedString(token)
                    seg.swiftUI.foregroundColor = AntigravityTheme.syntaxType
                    result.append(seg)
                } else if plainStart == nil {
                    plainStart = idx
                }
                idx = end
                continue
            }

            if ch.isNumber {
                flushPlain(upTo: idx)
                var end = line.index(after: idx)
                while end < line.endIndex && (line[end].isNumber || line[end] == ".") {
                    end = line.index(after: end)
                }
                var seg = AttributedString(line[idx..<end])
                seg.swiftUI.foregroundColor = AntigravityTheme.syntaxNumber
                result.append(seg)
                idx = end
                continue
            }

            if plainStart == nil {
                plainStart = idx
            }
            idx = line.index(after: idx)
        }
        flushPlain(upTo: line.endIndex)
        cache.setObject(Box(result), forKey: key)
        return result
    }
}

private struct OptionalAccessibilityIdentifier: ViewModifier {
    let id: String?

    @ViewBuilder
    func body(content: Content) -> some View {
        if let id {
            content.accessibilityIdentifier(id)
        } else {
            content
        }
    }
}

#if canImport(UIKit)
extension TurnDiffReviewViewController {
    /// The first diff page spent most of its opening freeze creating these generic types on the main
    /// thread. The runtime keeps them once created, so touching them off the main thread is enough.
    private static let listTypeWarmup = Task.detached(priority: .utility) {
        let types: [Any.Type] = [
            UICollectionView.CellRegistration<DiffCodeLineCollectionCell, String>.self,
            UICollectionView.CellRegistration<UICollectionViewCell, String>.self,
            UICollectionViewDiffableDataSource<Int, String>.self,
            NSDiffableDataSourceSnapshot<Int, String>.self,
            UIHostingConfiguration<AnyView, EmptyView>.self,
        ]
        _ = types.map(ObjectIdentifier.init)
    }

    /// Runs once per process; later calls do nothing.
    static func warmUpListTypes() {
        _ = listTypeWarmup
    }

    private struct TurnDiffCollectionView: UIViewControllerRepresentable {
        let rows: [TurnDiffRow]
        let isDark: Bool
        let lang: AppLanguage
        let reduceMotion: Bool
        let coveredInsets: EdgeInsets
        let scrollTargetRowId: String?
        let onConsumeScrollTarget: @MainActor () -> Void
        let onUserScrollingChanged: @MainActor (Bool) -> Void
        let structuralRowBuilder: @MainActor (TurnDiffRow) -> AnyView

        func makeUIViewController(context: Context) -> TurnDiffCollectionViewController {
            TurnDiffCollectionViewController()
        }

        func updateUIViewController(_ uiViewController: TurnDiffCollectionViewController, context: Context) {
            uiViewController.onUserScrollingChanged = onUserScrollingChanged
            uiViewController.structuralRowBuilder = structuralRowBuilder
            uiViewController.setCoveredInsets(top: coveredInsets.top, bottom: coveredInsets.bottom)
            uiViewController.apply(
                rows: rows,
                isDark: isDark,
                lang: lang,
                reduceMotion: reduceMotion,
                scrollTargetRowId: scrollTargetRowId,
                onConsumeScrollTarget: onConsumeScrollTarget
            )
        }
    }

    /// Native UIKit `UICollectionView` backing `TurnDiffReviewViewController` so large multi-file diffs
    /// recycle pure-UIKit `DiffCodeLineCollectionCell`s (cached `NSAttributedString` syntax highlighting,
    /// zero per-row SwiftUI layout/button overhead) and scroll at native 60/120fps.
    @MainActor
    private final class TurnDiffCollectionViewController: UIViewController, UICollectionViewDelegate {
        private var collectionView: UICollectionView!
        private var dataSource: UICollectionViewDiffableDataSource<Int, String>!
        private var rowsById: [String: TurnDiffRow] = [:]
        private var fingerprintsById: [String: Int] = [:]
        private var reuseKindById: [String: Bool] = [:]
        private var currentIds: [String] = []
        private var currentIsDark: Bool = false
        private var isUserDrivingScroll: Bool = false

        var onUserScrollingChanged: (@MainActor (Bool) -> Void)?
        var structuralRowBuilder: (@MainActor (TurnDiffRow) -> AnyView)?

        override func viewDidLoad() {
            super.viewDidLoad()
            view.backgroundColor = .clear

            let itemSize = NSCollectionLayoutSize(
                widthDimension: .fractionalWidth(1.0),
                heightDimension: .estimated(26)
            )
            let item = NSCollectionLayoutItem(layoutSize: itemSize)
            let group = NSCollectionLayoutGroup.vertical(layoutSize: itemSize, subitems: [item])
            let section = NSCollectionLayoutSection(group: group)
            section.interGroupSpacing = 0

            let layout = UICollectionViewCompositionalLayout(section: section)
            collectionView = UICollectionView(frame: .zero, collectionViewLayout: layout)
            collectionView.translatesAutoresizingMaskIntoConstraints = false
            collectionView.backgroundColor = .clear
            collectionView.alwaysBounceVertical = true
            collectionView.allowsSelection = false
            collectionView.keyboardDismissMode = .interactive
            collectionView.delaysContentTouches = false
            // The bar isn't part of UIKit's safe area, so the page passes both insets.
            collectionView.contentInsetAdjustmentBehavior = .never
            setCoveredInsets(top: 0, bottom: 0)
            collectionView.selfSizingInvalidation = .enabledIncludingConstraints
            collectionView.delegate = self

            view.addSubview(collectionView)
            NSLayoutConstraint.activate([
                collectionView.topAnchor.constraint(equalTo: view.topAnchor),
                collectionView.bottomAnchor.constraint(equalTo: view.bottomAnchor),
                collectionView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
                collectionView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            ])

            let codeLineRegistration = UICollectionView.CellRegistration<DiffCodeLineCollectionCell, String> { [weak self] cell, _, rowId in
                guard let self, case .codeLine(let payload) = self.rowsById[rowId] else { return }
                cell.configure(payload: payload, isDark: self.currentIsDark)
            }

            let structuralRegistration = UICollectionView.CellRegistration<UICollectionViewCell, String> { [weak self] cell, _, rowId in
                guard let self, let row = self.rowsById[rowId], let builder = self.structuralRowBuilder else { return }
                cell.backgroundConfiguration = UIBackgroundConfiguration.clear()
                cell.contentConfiguration = UIHostingConfiguration {
                    builder(row)
                }
                .margins(.all, 0)
                .background(.clear)
            }

            dataSource = UICollectionViewDiffableDataSource<Int, String>(collectionView: collectionView) { [weak self] collectionView, indexPath, rowId in
                guard let self, let row = self.rowsById[rowId] else {
                    return collectionView.dequeueConfiguredReusableCell(using: structuralRegistration, for: indexPath, item: rowId)
                }
                if row.isCodeLine {
                    return collectionView.dequeueConfiguredReusableCell(using: codeLineRegistration, for: indexPath, item: rowId)
                }
                return collectionView.dequeueConfiguredReusableCell(using: structuralRegistration, for: indexPath, item: rowId)
            }
        }

        /// A list that stands at its top stays there when the bar gets taller or shorter.
        func setCoveredInsets(top: CGFloat, bottom: CGFloat) {
            loadViewIfNeeded()
            let insets = UIEdgeInsets(top: top + TopBarPolicy.contentTop(), left: 0, bottom: bottom + 28, right: 0)
            let previousTop = collectionView.contentInset.top
            guard collectionView.contentInset != insets else { return }
            let isAtTop = collectionView.contentOffset.y <= -previousTop + 1
            collectionView.contentInset = insets
            collectionView.verticalScrollIndicatorInsets = UIEdgeInsets(top: top, left: 0, bottom: bottom, right: 0)
            if isAtTop {
                collectionView.contentOffset.y = -insets.top
            }
        }

        override func viewWillDisappear(_ animated: Bool) {
            super.viewWillDisappear(animated)
            if isUserDrivingScroll {
                isUserDrivingScroll = false
                onUserScrollingChanged?(false)
            }
        }

        func apply(
            rows: [TurnDiffRow],
            isDark: Bool,
            lang: AppLanguage,
            reduceMotion: Bool,
            scrollTargetRowId: String?,
            onConsumeScrollTarget: @escaping @MainActor () -> Void
        ) {
            loadViewIfNeeded()

            var nextIds: [String] = []
            nextIds.reserveCapacity(rows.count)
            var nextRowsById: [String: TurnDiffRow] = Dictionary(minimumCapacity: rows.count)
            var nextFingerprints: [String: Int] = Dictionary(minimumCapacity: rows.count)
            var nextReuseKinds: [String: Bool] = Dictionary(minimumCapacity: rows.count)

            for row in rows {
                let id = row.id
                guard nextRowsById[id] == nil else { continue }
                let fp = row.contentFingerprint(isDark: isDark, lang: lang)
                nextIds.append(id)
                nextRowsById[id] = row
                nextFingerprints[id] = fp
                nextReuseKinds[id] = row.isCodeLine
            }

            let previousFingerprints = fingerprintsById
            let previousReuseKinds = reuseKindById
            let changePlan = CollectionSnapshotChangePlan.plan(
                newIds: nextIds,
                previousReuseKindById: previousReuseKinds,
                newReuseKindById: nextReuseKinds
            ) { id in
                guard let oldFp = previousFingerprints[id],
                      let newFp = nextFingerprints[id] else {
                    return false
                }
                return oldFp != newFp
            }

            let idsChanged = (nextIds != currentIds)
            currentIsDark = isDark
            rowsById = nextRowsById
            fingerprintsById = nextFingerprints
            reuseKindById = nextReuseKinds

            if idsChanged || !changePlan.isEmpty {
                currentIds = nextIds
                var snapshot = NSDiffableDataSourceSnapshot<Int, String>()
                snapshot.appendSections([0])
                snapshot.appendItems(nextIds, toSection: 0)
                if !changePlan.reloadIds.isEmpty {
                    snapshot.reloadItems(changePlan.reloadIds)
                }
                if !changePlan.reconfigureIds.isEmpty {
                    snapshot.reconfigureItems(changePlan.reconfigureIds)
                }
                dataSource.apply(snapshot, animatingDifferences: false)
            }

            if let targetId = scrollTargetRowId,
               let targetIndex = currentIds.firstIndex(of: targetId) {
                let indexPath = IndexPath(item: targetIndex, section: 0)
                collectionView.scrollToItem(at: indexPath, at: .top, animated: !reduceMotion)
                Task { @MainActor in
                    onConsumeScrollTarget()
                }
            }
        }

        func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
            if !isUserDrivingScroll {
                isUserDrivingScroll = true
                onUserScrollingChanged?(true)
            }
        }

        func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
            if !decelerate && isUserDrivingScroll {
                isUserDrivingScroll = false
                onUserScrollingChanged?(false)
            }
        }

        func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
            if isUserDrivingScroll {
                isUserDrivingScroll = false
                onUserScrollingChanged?(false)
            }
        }
    }

    /// Pure UIKit recycled unified diff code line cell matching `DiffUnifiedCodeLineRow` + `diffCodeWellRow`
    /// pixel-for-pixel (`24pt` min height, `2pt` leading stripe, `36pt` right-aligned line number,
    /// `14pt` sign column, `13pt` monospaced syntax-highlighted `UILabel`, `1pt` side hairlines).
    @MainActor
    private final class DiffCodeLineCollectionCell: UICollectionViewCell {
        private let wellView = UIView()
        private let tintView = UIView()
        private let leftHairline = UIView()
        private let rightHairline = UIView()
        private let leadingAccentView = UIView()
        private let lineNumberLabel = UILabel()
        private let signLabel = UILabel()
        private let codeLabel = UILabel()

        override init(frame: CGRect) {
            super.init(frame: frame)
            backgroundColor = .clear
            contentView.backgroundColor = .clear

            wellView.translatesAutoresizingMaskIntoConstraints = false
            wellView.isOpaque = true
            contentView.addSubview(wellView)

            tintView.translatesAutoresizingMaskIntoConstraints = false
            tintView.isUserInteractionEnabled = false
            wellView.addSubview(tintView)

            leftHairline.translatesAutoresizingMaskIntoConstraints = false
            leftHairline.isUserInteractionEnabled = false
            wellView.addSubview(leftHairline)

            rightHairline.translatesAutoresizingMaskIntoConstraints = false
            rightHairline.isUserInteractionEnabled = false
            wellView.addSubview(rightHairline)

            leadingAccentView.translatesAutoresizingMaskIntoConstraints = false
            leadingAccentView.isUserInteractionEnabled = false
            wellView.addSubview(leadingAccentView)

            lineNumberLabel.translatesAutoresizingMaskIntoConstraints = false
            lineNumberLabel.font = .monospacedSystemFont(ofSize: 11, weight: .regular)
            lineNumberLabel.textAlignment = .right
            lineNumberLabel.numberOfLines = 1
            wellView.addSubview(lineNumberLabel)

            signLabel.translatesAutoresizingMaskIntoConstraints = false
            signLabel.font = .monospacedSystemFont(ofSize: 13, weight: .regular)
            signLabel.textAlignment = .left
            signLabel.numberOfLines = 1
            wellView.addSubview(signLabel)

            codeLabel.translatesAutoresizingMaskIntoConstraints = false
            codeLabel.numberOfLines = 0
            codeLabel.lineBreakMode = .byWordWrapping
            codeLabel.setContentCompressionResistancePriority(.required, for: .vertical)
            codeLabel.setContentHuggingPriority(.defaultLow, for: .horizontal)
            wellView.addSubview(codeLabel)

            let minHeightConstraint = wellView.heightAnchor.constraint(greaterThanOrEqualToConstant: 24)
            minHeightConstraint.priority = UILayoutPriority(999)

            let horizontalInset = PocketIonSpec.Distance.edge
            NSLayoutConstraint.activate([
                wellView.topAnchor.constraint(equalTo: contentView.topAnchor),
                wellView.bottomAnchor.constraint(equalTo: contentView.bottomAnchor),
                wellView.leadingAnchor.constraint(equalTo: contentView.leadingAnchor, constant: horizontalInset),
                wellView.trailingAnchor.constraint(equalTo: contentView.trailingAnchor, constant: -horizontalInset),
                minHeightConstraint,

                tintView.topAnchor.constraint(equalTo: wellView.topAnchor),
                tintView.bottomAnchor.constraint(equalTo: wellView.bottomAnchor),
                tintView.leadingAnchor.constraint(equalTo: wellView.leadingAnchor),
                tintView.trailingAnchor.constraint(equalTo: wellView.trailingAnchor),

                leftHairline.topAnchor.constraint(equalTo: wellView.topAnchor),
                leftHairline.bottomAnchor.constraint(equalTo: wellView.bottomAnchor),
                leftHairline.leadingAnchor.constraint(equalTo: wellView.leadingAnchor),
                leftHairline.widthAnchor.constraint(equalToConstant: 1),

                rightHairline.topAnchor.constraint(equalTo: wellView.topAnchor),
                rightHairline.bottomAnchor.constraint(equalTo: wellView.bottomAnchor),
                rightHairline.trailingAnchor.constraint(equalTo: wellView.trailingAnchor),
                rightHairline.widthAnchor.constraint(equalToConstant: 1),

                leadingAccentView.topAnchor.constraint(equalTo: wellView.topAnchor),
                leadingAccentView.bottomAnchor.constraint(equalTo: wellView.bottomAnchor),
                leadingAccentView.leadingAnchor.constraint(equalTo: wellView.leadingAnchor),
                leadingAccentView.widthAnchor.constraint(equalToConstant: 2),

                lineNumberLabel.leadingAnchor.constraint(equalTo: wellView.leadingAnchor),
                lineNumberLabel.widthAnchor.constraint(equalToConstant: 36),
                lineNumberLabel.firstBaselineAnchor.constraint(equalTo: codeLabel.firstBaselineAnchor),

                signLabel.leadingAnchor.constraint(equalTo: lineNumberLabel.trailingAnchor, constant: PocketIonSpacing.s8),
                signLabel.widthAnchor.constraint(equalToConstant: 14),
                signLabel.firstBaselineAnchor.constraint(equalTo: codeLabel.firstBaselineAnchor),

                codeLabel.leadingAnchor.constraint(equalTo: signLabel.trailingAnchor),
                codeLabel.trailingAnchor.constraint(equalTo: wellView.trailingAnchor, constant: -PocketIonSpacing.s12),
                codeLabel.topAnchor.constraint(equalTo: wellView.topAnchor, constant: 3),
                wellView.bottomAnchor.constraint(equalTo: codeLabel.bottomAnchor, constant: 3),
            ])
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) {
            fatalError("init(coder:) has not been implemented")
        }

        func configure(payload: TurnDiffRow.CodeLinePayload, isDark: Bool) {
            let pal = TurnDiffSyntaxHighlightCache.shared.palette(isDark: isDark)
            wellView.backgroundColor = pal.surfaceCode
            leftHairline.backgroundColor = pal.glassHairline
            rightHairline.backgroundColor = pal.glassHairline

            switch payload.kind {
            case .addition:
                tintView.backgroundColor = pal.addRowBg
                leadingAccentView.backgroundColor = pal.addAccent
            case .deletion:
                tintView.backgroundColor = pal.delRowBg
                leadingAccentView.backgroundColor = pal.delAccent
            case .context:
                tintView.backgroundColor = .clear
                leadingAccentView.backgroundColor = .clear
            }

            lineNumberLabel.text = payload.lineNumLabel
            lineNumberLabel.textColor = pal.inkLineNumber

            let signText: String
            switch payload.kind {
            case .addition:
                signText = "+"
                signLabel.textColor = pal.addSign
            case .deletion:
                signText = "−"
                signLabel.textColor = pal.delSign
            case .context:
                signText = ""
                signLabel.textColor = .clear
            }
            signLabel.text = signText

            let kindTag: Int8 = (payload.kind == .deletion) ? -1 : ((payload.kind == .addition) ? 1 : 0)
            codeLabel.attributedText = TurnDiffSyntaxHighlightCache.shared.highlightUIKit(
                line: payload.text,
                kindTag: kindTag,
                emphasizedSpan: payload.emphasizedSpan,
                isDark: isDark
            )

            isAccessibilityElement = true
            accessibilityIdentifier = payload.accessibilityId
            accessibilityLabel = "\(payload.lineNumLabel) \(signText) \(payload.text)"
            accessibilityTraits = []
        }
    }
}
#endif

extension TurnDiffReviewViewController {
    /// All changed files, to jump to one (Board 107 & 153). Typing looks in the whole path.
    private struct GoToFileSheet<Trailing: View>: View {
        @Environment(\.appLanguage) private var lang

        let files: [DiffFileItem]
        let onPick: (DiffFileItem) -> Void
        let onClose: () -> Void
        @ViewBuilder let trailing: (DiffFileItem) -> Trailing

        @State private var query = ""

        /// With the number each file has in the whole list, which its name for the UI tests is made of.
        private var found: [(index: Int, file: DiffFileItem)] {
            let typed = query.trimmingCharacters(in: .whitespacesAndNewlines)
            let all = files.enumerated().map { (index: $0.offset, file: $0.element) }
            return typed.isEmpty ? all : all.filter { $0.file.displayPath.localizedCaseInsensitiveContains(typed) }
        }

        var body: some View {
            let found = found
            PocketIonModalSheet(
                .list,
                header: .search(lang.t("Go to file", "跳转到文件"), text: $query),
                state: found.isEmpty
                    ? .empty(
                        title: PocketIonWords.noMatches(query.trimmingCharacters(in: .whitespacesAndNewlines), lang),
                        message: lang.t("Try another word.", "换个词试试。")
                    )
                    : .content,
                identifiers: .init(close: "btn-close-go-to-file"),
                onClose: onClose
            ) {
                PocketIonSheetSection {
                    ForEach(found, id: \.file.id) { index, file in
                        Button {
                            onPick(file)
                        } label: {
                            PocketIonListRow(
                                leading: .fileIcon(path: file.displayPath),
                                title: file.fileName,
                                subtitle: file.directory.isEmpty ? nil : file.directory,
                                subtitleIsMonospaced: true
                            ) {
                                trailing(file)
                            }
                        }
                        .buttonStyle(.pocketIonRow)
                        .accessibilityIdentifier("diff-file-row-\(index)")
                    }
                }
            }
            .accessibilityIdentifier("diff-file-switcher")
        }
    }
}
