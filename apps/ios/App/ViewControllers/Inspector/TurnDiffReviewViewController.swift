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
/// - Collapsible solid `r=18pt` file cards (first file expanded by default, others collapsed; Board 157 springs)
///   with MIT Material Icon Theme file capsules (`34×28pt`), stable `⋯` menu (`Open file`, `Copy path`, and
///   live `.gitVcs`-only `Revert file`), and `#0B0C0E`/`#F6F7F9` unified diff wells with `2pt` leading stripes
/// - In-place `"N unchanged lines"` expansion when full file text can be fetched via `resolveEmbedResource`
/// - Board 110 floating Liquid Glass confirmation dialog wired to verified `store.discardDiffFile(at:)`
///   (`LanguageServerService/GitDiscard` / Companion Bridge `GitDiscardFile`, gated on `.gitVcs`, hidden on Cloud Direct)
/// - On-demand tap-any-line inline comment composer sending directly to agent via `SendUserCascadeMessage`.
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

    /// The tapped row. Keyed by row id, because a deleted and an added line can share a line number.
    private struct LineSelection: Equatable {
        let fileId: String
        let rowId: String
        let lineNumber: Int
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
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout

    @State private var expandedFileIds: Set<String> = []
    @State private var hasSeededInitialExpansion: Bool = false
    @State private var expandedGapKeys: Set<String> = []
    @State private var loadingGapKeys: Set<String> = []
    @State private var fullFileLinesByPath: [String: [String]] = [:]
    @State private var selectedLine: LineSelection? = nil
    @State private var commentDraft: String = ""
    @State private var revertTarget: DiffFileItem? = nil
    @State private var presentedSheet: ReviewSheet? = nil
    @State private var scrollTargetFileId: String? = nil
    @State private var requestedFilePath: String? = nil
    /// `false` until the first load pass ends, so the first frame shows a skeleton, not "No changed files".
    @State private var hasFinishedInitialLoad: Bool = false

    private static let verificationLine29DefaultDraft =
        "Use l.clock.Now() — inject the clock so tests stay deterministic."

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
                DiffCodeRowSpec(id: "9", lineNumber: 9, lineNumLabel: "9", text: "  bucket_ttl: 5m", emphasizedSpan: "5m", kind: .deletion),
                DiffCodeRowSpec(id: "10", lineNumber: 10, lineNumLabel: "10", text: "  bucket_ttl: 10m", emphasizedSpan: "10m", kind: .addition)
            ]
        )
    ]

    public init(store: AntigravitySessionStore) {
        self.store = store
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isVerify: Bool { store.isVerificationMode }

    private var liveDiffs: [FilePatchDiff] {
        guard !isVerify else { return [] }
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
    /// (Companion Bridge `GitDiscardFile` fallback), gated on `.gitVcs` (hidden on Cloud Direct).
    private func canRevert(_ file: DiffFileItem) -> Bool {
        guard !isVerify,
              !store.isActiveSessionCloud,
              store.isCapabilitySupportedOnActiveHost(.gitVcs) else { return false }
        return store.activeTurnDiffs.contains { $0.filePath == file.sourcePath }
    }

    private var isLoadingLiveDiffs: Bool {
        !isVerify && (store.isLoadingTurnDiffs || !hasFinishedInitialLoad)
    }

    private var liveLoadFailure: DiffLoadFailure? {
        guard !isVerify, !store.isLoadingTurnDiffs else { return nil }
        return store.turnDiffLoadFailure
    }

    private func retryLiveLoad() {
        Task { await store.loadLiveArtifactsAndDiffs(includeArtifacts: false, forceRefresh: true) }
    }

    public var body: some View {
        let files = fileItems
        return ZStack(alignment: .top) {
            AntigravityTheme.canvasObsidian.ignoresSafeArea()

            VStack(spacing: 0) {
                if !files.isEmpty {
                    if duoLayout.isPartiallyFolded,
                       let activeLine = selectedLine,
                       let activeFile = files.first(where: { $0.id == activeLine.fileId }) {
                        AntigravityDuoFoldedSplitContainer {
                            continuousDiffScroll(files)
                        } secondary: {
                            inlineLineCommentCard(
                                filePath: activeFile.displayPath,
                                lineNumber: activeLine.lineNumber
                            )
                            .padding(.horizontal, PocketIonSpacing.s14)
                            .padding(.vertical, PocketIonSpacing.s10)
                            .antigravityReadableContentWidth()
                        }
                    } else {
                        continuousDiffScroll(files)
                    }
                } else if isLoadingLiveDiffs {
                    ScrollView {
                        DiffLoadingCard(lang: lang, rowCount: 3)
                            .padding(.horizontal, PocketIonSpacing.s12)
                            .padding(.top, 64)
                    }
                } else if let failure = liveLoadFailure {
                    DiffLoadFailureView(failure: failure, lang: lang, onRetry: retryLiveLoad)
                        .padding(.top, 52)
                } else {
                    DiffEmptyStateCard(lang: lang)
                        .padding(.top, 52)
                }
            }

            floatingTopBar(files)
        }
        .pocketIonConfirmDialog(
            isPresented: Binding(
                get: { revertTarget != nil },
                set: { if !$0 { revertTarget = nil } }
            ),
            title: lang.t("Revert file changes?", "还原此文件的更改？"),
            message: lang.t(
                "— discards uncommitted edits in this file on the connected host.",
                "— 将丢弃已连接主机上此文件的未提交更改。"
            ),
            highlightedCodePrefix: revertTarget?.fileName,
            confirmTitle: lang.t("Revert file", "还原文件"),
            confirmRole: .destructive,
            cancelTitle: lang.t("Cancel", "取消"),
            onConfirm: {
                if let target = revertTarget {
                    revert(target)
                }
                revertTarget = nil
            },
            onCancel: {
                revertTarget = nil
            }
        )
        .sheet(item: $presentedSheet) { sheet in
            switch sheet {
            case .goToFile:
                goToFileSheet(files)
            case .file(let file):
                SingleFileDiffSheetView(store: store, filePath: file.sourcePath, showsReviewAllFiles: false)
                    .antigravityLiquidGlassSheet(detents: [.fraction(0.86), .large], dragIndicator: .visible)
            }
        }
        .onAppear {
            if isVerify {
                seedDefaultExpansionIfNeeded(files)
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
        .onChange(of: store.activeTurnDiffs.count) { _, _ in
            scrollToRequestedFileIfListed()
            seedDefaultExpansionIfNeeded(fileItems)
        }
        .task {
            if !isVerify {
                await store.loadLiveArtifactsAndDiffs(includeArtifacts: false)
                scrollToRequestedFileIfListed()
                seedDefaultExpansionIfNeeded(fileItems)
            }
            hasFinishedInitialLoad = true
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
        store.selectedDiffFileIndex = index
        let id = list[index].id
        expandedFileIds.insert(id)
        hasSeededInitialExpansion = true
        scrollTargetFileId = id
    }

    private func goToFile(_ file: DiffFileItem) {
        AntigravityHaptics.selection()
        presentedSheet = nil
        expandedFileIds.insert(file.id)
        scrollTargetFileId = file.id
        if !isVerify, let storeIdx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == file.sourcePath }) {
            store.selectedDiffFileIndex = storeIdx
        }
    }

    /// Calls verified `store.discardDiffFile(at:)` (`LanguageServerService/GitDiscard` / Companion Bridge `GitDiscardFile`).
    private func revert(_ file: DiffFileItem) {
        guard let idx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == file.sourcePath }) else { return }
        store.discardDiffFile(at: idx)
        if store.activeTurnDiffs.isEmpty {
            store.currentRoute = .chatAndComposer
        }
    }

    private func toggleFileExpanded(_ fileId: String) {
        AntigravityHaptics.selection()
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

    private func toggleLineSelection(_ selection: LineSelection) {
        AntigravityHaptics.selection()
        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
            if selectedLine == selection {
                selectedLine = nil
            } else {
                selectedLine = selection
                if isVerify && selection.lineNumber == 29 && commentDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    commentDraft = Self.verificationLine29DefaultDraft
                } else if !isVerify {
                    commentDraft = ""
                }
            }
        }
    }

    private func sendLineComment(filePath: String, lineNumber: Int) {
        let trimmed = commentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        store.addDiffComment(filePath: filePath, lineNumber: lineNumber, text: trimmed)
        store.composerDraftText = "\(filePath):\(lineNumber) — \(trimmed)"
        store.sendCurrentDraft()
        withAnimation(AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)) {
            commentDraft = ""
            selectedLine = nil
        }
        store.currentRoute = .chatAndComposer
    }

    // MARK: - 1. Floating Top Bar (Board 107)

    private func floatingTopBar(_ files: [DiffFileItem]) -> some View {
        AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                AntigravityGlassIconButton(
                    systemImage: "chevron.left",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: 18,
                    iconWeight: .semibold,
                    accessibilityLabel: lang.t("Back", "返回"),
                    accessibilityIdentifier: "btn-back-from-diff"
                ) {
                    AntigravityHaptics.selection()
                    store.currentRoute = .chatAndComposer
                }

                Text(lang.t("Conversation changes", "本次会话改动"))
                    .pocketIonFont(.headline, maxPointSize: 20)
                    .fontWeight(.bold)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity)

                if files.count > 1 {
                    AntigravityGlassCapsuleButton(
                        title: lang.t("Go to file", "跳转文件"),
                        leadingSystemImage: "list.bullet",
                        height: 40,
                        accessibilityIdentifier: "diff-summary-pill"
                    ) {
                        AntigravityHaptics.selection()
                        presentedSheet = .goToFile
                    }
                } else {
                    Color.clear
                        .frame(
                            width: PocketIonMetrics.GlassControl.iconButtonSize,
                            height: PocketIonMetrics.GlassControl.iconButtonSize
                        )
                }
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s4)
        }
        .antigravityTopChromeBackdrop(fadeHeight: 10)
    }

    // MARK: - 2. Go-to-File Sheet (Board 107 & 153)

    private func goToFileSheet(_ files: [DiffFileItem]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            PocketIonSheetHeaderBar(
                title: lang.t("Go to file", "跳转到文件"),
                closeAccessibilityLabel: lang.t("Close", "关闭"),
                closeAccessibilityIdentifier: "btn-close-go-to-file",
                onClose: { presentedSheet = nil }
            )
            .padding(.top, PocketIonSpacing.s12)
            .padding(.bottom, PocketIonSpacing.s8)

            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(files.enumerated()), id: \.element.id) { index, file in
                        Button {
                            goToFile(file)
                        } label: {
                            HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                                PocketIonFileIconCapsule(path: file.displayPath)

                                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                                    Text(file.fileName)
                                        .font(.system(size: 14, weight: .semibold, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                        .truncationMode(.middle)
                                    if !file.directory.isEmpty {
                                        Text(file.directory)
                                            .font(.system(size: 11.5, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                            .lineLimit(1)
                                            .truncationMode(.head)
                                    }
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)

                                additionsDeletions(file, fontSize: 12.5)
                            }
                            .padding(.leading, PocketIonSpacing.rowLeadingInset)
                            .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                            .frame(minHeight: 54)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("diff-file-row-\(index)")

                        if index < files.count - 1 {
                            PocketIonInsetDivider()
                        }
                    }
                }
                .background(AntigravityTheme.surfaceCard)
                .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 20, style: .continuous)
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                )
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.bottom, PocketIonSpacing.s24)
            }
            .antigravitySoftVerticalScrollEdges()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-file-switcher")
        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
    }

    // MARK: - 3. Summary Header, Diff Bar & Collapsible File Cards (Board 107)

    private func continuousDiffScroll(_ files: [DiffFileItem]) -> some View {
        let totalAdd = files.reduce(0) { $0 + max(0, $1.additions) }
        let totalDel = files.reduce(0) { $0 + max(0, $1.deletions) }

        return ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    summaryHeaderStrip(fileCount: files.count, additions: totalAdd, deletions: totalDel)
                        .padding(.bottom, PocketIonSpacing.s10)

                    if isLoadingLiveDiffs {
                        DiffSyncStrip(lang: lang)
                            .padding(.bottom, PocketIonSpacing.s10)
                    } else if let failure = liveLoadFailure {
                        DiffRefreshFailedBanner(failure: failure, lang: lang, onRetry: retryLiveLoad)
                            .padding(.bottom, PocketIonSpacing.s10)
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

                    tapLineHintFooter
                        .padding(.top, PocketIonSpacing.s10)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.top, 64)
                .padding(.bottom, PocketIonSpacing.s28)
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

    private func summaryHeaderStrip(fileCount: Int, additions: Int, deletions: Int) -> some View {
        let countText = fileCount == 1
            ? lang.t("1 file", "1 个文件")
            : lang.t("\(fileCount) files", "\(fileCount) 个文件")
        let scopeText = lang.t("since your first message", "自首条消息以来")

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            HStack(spacing: PocketIonSpacing.s6) {
                Text(countText)
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                if additions > 0 || deletions > 0 {
                    Text("·")
                    HStack(spacing: PocketIonSpacing.s4) {
                        Text("+\(additions)")
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                        Text("−\(deletions)")
                            .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    }
                    .font(.system(size: 13, design: .monospaced))
                }
                Text("· \(scopeText)")
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.tail)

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
        HStack(spacing: PocketIonSpacing.s10) {
            Button {
                toggleFileExpanded(file.id)
            } label: {
                HStack(spacing: PocketIonSpacing.s10) {
                    PocketIonFileIconCapsule(path: file.displayPath)

                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        Text(file.fileName)
                            .font(.system(size: 14, weight: .semibold, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .truncationMode(.middle)

                        if !file.directory.isEmpty {
                            Text(file.directory)
                                .font(.system(size: 11.5, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .truncationMode(.head)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    additionsDeletions(file, fontSize: 12.5)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            // Stable `Menu` anchor (zero dynamic `.id` / `.animation` per SKILL.md §4)
            Menu {
                Button {
                    AntigravityHaptics.selection()
                    presentedSheet = .file(file)
                } label: {
                    Label(lang.t("Open file", "打开文件"), systemImage: "arrow.up.right")
                }

                Button {
                    AntigravityHaptics.selection()
                    #if canImport(UIKit)
                    UIPasteboard.general.string = file.displayPath
                    #endif
                } label: {
                    Label(lang.t("Copy path", "复制路径"), systemImage: "doc.on.doc")
                }

                if canRevert(file) {
                    Divider()
                    Button(role: .destructive) {
                        revertTarget = file
                    } label: {
                        Label(lang.t("Revert file", "还原此文件"), systemImage: "arrow.uturn.backward")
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
            .accessibilityLabel(lang.t("Toggle \(file.fileName)", "展开或折叠 \(file.fileName)"))
            .accessibilityValue(isExpanded ? lang.t("Expanded", "已展开") : lang.t("Collapsed", "已折叠"))
            .accessibilityIdentifier("btn-open-file-\(index)")
        }
        .padding(.leading, PocketIonSpacing.s12)
        .padding(.trailing, PocketIonSpacing.s8)
        .frame(minHeight: 54)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-file-header-\(index)")
    }

    @ViewBuilder
    private func additionsDeletions(_ file: DiffFileItem, fontSize: CGFloat) -> some View {
        if file.additions > 0 || file.deletions > 0 {
            HStack(spacing: PocketIonSpacing.s4) {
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
                selectableCodeRow(
                    file: file,
                    rowId: row.id,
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

        if liveDiff.lines.isEmpty && isLoadingLiveDiffs {
            diffCodeWellRow {
                VStack(alignment: .leading, spacing: 0) {
                    HStack(spacing: PocketIonSpacing.s6) {
                        PocketIonRingSpinner(isLoading: true, size: 12, respectsShowDelay: false)
                        Text(lang.t("Fetching line changes…", "正在获取逐行变更…"))
                            .pocketIonFont(.caption1, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s10)
                    .padding(.bottom, PocketIonSpacing.s4)
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("diff-file-lines-loading")
                    DiffSkeletonRows(rowCount: 4, seed: 2)
                }
            }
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
                        Button(lang.t("Retry", "重试"), action: retryLiveLoad)
                            .buttonStyle(.bordered)
                            .buttonBorderShape(.capsule)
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
                            selectableCodeRow(
                                file: file,
                                rowId: "ctx-\(line.id)-\(item.lineNumber)",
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
                    selectableCodeRow(
                        file: file,
                        rowId: String(line.id),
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

    /// A code row plus, when it is the tapped row, the inline comment composer under it.
    @ViewBuilder
    private func selectableCodeRow(
        file: DiffFileItem,
        rowId: String,
        lineNumber: Int?,
        text: String,
        emphasizedSpan: String?,
        kind: DiffRowKind,
        accessibilityId: String?
    ) -> some View {
        let isSelected = selectedLine?.fileId == file.id && selectedLine?.rowId == rowId
        let tone: DiffUnifiedCodeLineRow.LineTone = {
            switch kind {
            case .addition: return .addition
            case .deletion: return .deletion
            case .context: return .context
            }
        }()

        diffCodeWellRow {
            Button {
                if let lineNumber {
                    toggleLineSelection(LineSelection(fileId: file.id, rowId: rowId, lineNumber: lineNumber))
                }
            } label: {
                DiffUnifiedCodeLineRow(
                    lineNumberLabel: lineNumber.map(String.init) ?? "",
                    tone: tone,
                    code: highlightedCode(text, kind: kind, emphasizedSpan: emphasizedSpan),
                    isSelected: isSelected
                )
            }
            .buttonStyle(.plain)
            .modifier(OptionalAccessibilityIdentifier(id: accessibilityId))
        }

        if isSelected, !duoLayout.isPartiallyFolded, let lineNumber {
            diffCodeWellRow {
                inlineLineCommentCard(filePath: file.displayPath, lineNumber: lineNumber)
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .padding(.vertical, PocketIonSpacing.s8)
                    .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
    }

    private func inlineLineCommentCard(filePath: String, lineNumber: Int) -> some View {
        let canSend = !commentDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return PocketIonGroupedCard(cornerRadius: PocketIonRadii.card, isHighlighted: true) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                HStack {
                    Text(lang.t("Line \(lineNumber)", "第 \(lineNumber) 行"))
                        .pocketIonFont(.monoSmall, maxPointSize: 15)
                        .fontWeight(.semibold)
                        .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)

                    Spacer()

                    Button {
                        AntigravityHaptics.selection()
                        withAnimation(AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)) {
                            selectedLine = nil
                        }
                    } label: {
                        Image(systemName: "xmark")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .frame(width: 28, height: 28)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Close comment", "关闭评论"))
                    .accessibilityIdentifier("btn-close-line-comment")
                }

                TextField(
                    lang.t("Ask agent about this line…", "针对此行向智能体提问或提出建议…"),
                    text: $commentDraft,
                    axis: .vertical
                )
                .lineLimit(1...4)
                .pocketIonFont(.subhead, maxPointSize: 17)
                .foregroundStyle(AntigravityTheme.inkReading)
                .accessibilityIdentifier("line-comment-input")

                HStack {
                    Spacer()

                    PocketIonCapsuleButton(
                        lang.t("Send to agent", "发送给智能体"),
                        systemImage: "arrow.up",
                        role: .prominent,
                        size: .compact,
                        accessibilityIdentifier: "btn-send-to-agent"
                    ) {
                        sendLineComment(filePath: filePath, lineNumber: lineNumber)
                    }
                    .disabled(!canSend)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s14)
            .padding(.vertical, PocketIonSpacing.s12)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("line-comment-composer")
    }

    private var tapLineHintFooter: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            Image(systemName: "text.bubble")
                .font(.system(size: 12))
            Text(
                lang.t(
                    "Tap any line to comment and send to agent",
                    "轻点任意代码行即可评论并发送给智能体"
                )
            )
            .pocketIonFont(.caption1, maxPointSize: 15)
        }
        .foregroundStyle(AntigravityTheme.inkMuted)
        .frame(maxWidth: .infinity)
        .padding(.vertical, PocketIonSpacing.s16)
        .padding(.horizontal, PocketIonSpacing.s16)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("diff-tap-line-hint")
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
