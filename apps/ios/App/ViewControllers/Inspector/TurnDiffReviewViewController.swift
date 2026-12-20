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
        .onDisappear {
            store.isUiBusyForPreload = false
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

    #if canImport(UIKit)
    private enum TurnDiffRow {
        struct CodeLinePayload {
            let id: String
            let fileId: String
            let rowId: String
            let lineNumber: Int?
            let lineNumLabel: String
            let text: String
            let emphasizedSpan: String?
            let kind: DiffRowKind
            let isSelected: Bool
            let accessibilityId: String?
        }

        case summaryHeader(fileCount: Int, additions: Int, deletions: Int)
        case syncBanner
        case failureBanner(DiffLoadFailure)
        case fileHeader(file: DiffFileItem, index: Int, isExpanded: Bool)
        case hunkGap(
            id: String,
            header: String,
            hiddenCount: Int?,
            isExpanding: Bool,
            gapKey: String?,
            sourcePath: String?
        )
        case linesLoading(fileId: String)
        case linesMissing(fileId: String, showRetry: Bool)
        case codeLine(CodeLinePayload)
        case inlineComment(fileId: String, filePath: String, lineNumber: Int)
        case cardBottomCap(fileId: String)
        case cardSpacer(fileId: String)
        case tapLineHint

        var id: String {
            switch self {
            case .summaryHeader: return "summary-header"
            case .syncBanner: return "sync-banner"
            case .failureBanner: return "failure-banner"
            case .fileHeader(let file, _, _): return "file-header:\(file.id)"
            case .hunkGap(let id, _, _, _, _, _): return id
            case .linesLoading(let fileId): return "lines-loading:\(fileId)"
            case .linesMissing(let fileId, _): return "lines-missing:\(fileId)"
            case .codeLine(let payload): return payload.id
            case .inlineComment(let fileId, _, let lineNumber): return "comment:\(fileId):\(lineNumber)"
            case .cardBottomCap(let fileId): return "bottom-cap:\(fileId)"
            case .cardSpacer(let fileId): return "spacer:\(fileId)"
            case .tapLineHint: return "tap-line-hint"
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
            case .failureBanner(let failure):
                hasher.combine(2)
                hasher.combine(failure.kind)
                hasher.combine(failure.detail)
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
            case .linesLoading(let fileId):
                hasher.combine(5)
                hasher.combine(fileId)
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
                hasher.combine(payload.isSelected)
                hasher.combine(payload.accessibilityId)
            case .inlineComment(let fileId, let filePath, let lineNumber):
                // Deliberately exclude `commentDraft` so typing inside TextField never triggers snapshot reconfigure.
                hasher.combine(8)
                hasher.combine(fileId)
                hasher.combine(filePath)
                hasher.combine(lineNumber)
            case .cardBottomCap(let fileId):
                hasher.combine(9)
                hasher.combine(fileId)
            case .cardSpacer(let fileId):
                hasher.combine(10)
                hasher.combine(fileId)
            case .tapLineHint:
                hasher.combine(11)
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
        if isLoadingLiveDiffs {
            rows.append(.syncBanner)
        } else if let failure = liveLoadFailure {
            rows.append(.failureBanner(failure))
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
        rows.append(.tapLineHint)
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
                let isSelected = selectedLine?.fileId == file.id && selectedLine?.rowId == row.id
                let accessibilityId = (spec.filePath.hasSuffix("ratelimit.go") && row.lineNumber == 29)
                    ? "diff-line-29"
                    : nil
                rows.append(
                    .codeLine(
                        TurnDiffRow.CodeLinePayload(
                            id: "code:\(file.id):\(row.id)",
                            fileId: file.id,
                            rowId: row.id,
                            lineNumber: row.lineNumber,
                            lineNumLabel: row.lineNumber.map(String.init) ?? "",
                            text: row.text,
                            emphasizedSpan: row.emphasizedSpan,
                            kind: row.kind,
                            isSelected: isSelected,
                            accessibilityId: accessibilityId
                        )
                    )
                )
                if isSelected, !duoLayout.isPartiallyFolded, let lineNumber = row.lineNumber {
                    rows.append(.inlineComment(fileId: file.id, filePath: file.displayPath, lineNumber: lineNumber))
                }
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
            if liveDiff.lines.isEmpty && isLoadingLiveDiffs {
                rows.append(.linesLoading(fileId: file.id))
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
                                let isSelected = selectedLine?.fileId == file.id && selectedLine?.rowId == rowId
                                rows.append(
                                    .codeLine(
                                        TurnDiffRow.CodeLinePayload(
                                            id: "code:\(file.id):\(rowId)",
                                            fileId: file.id,
                                            rowId: rowId,
                                            lineNumber: item.lineNumber,
                                            lineNumLabel: String(item.lineNumber),
                                            text: item.text,
                                            emphasizedSpan: nil,
                                            kind: .context,
                                            isSelected: isSelected,
                                            accessibilityId: nil
                                        )
                                    )
                                )
                                if isSelected, !duoLayout.isPartiallyFolded {
                                    rows.append(.inlineComment(fileId: file.id, filePath: file.displayPath, lineNumber: item.lineNumber))
                                }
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
                        let isSelected = selectedLine?.fileId == file.id && selectedLine?.rowId == rowId
                        rows.append(
                            .codeLine(
                                TurnDiffRow.CodeLinePayload(
                                    id: "code:\(file.id):\(rowId)",
                                    fileId: file.id,
                                    rowId: rowId,
                                    lineNumber: line.displayLineNumber,
                                    lineNumLabel: line.displayLineNumber.map(String.init) ?? "",
                                    text: line.text,
                                    emphasizedSpan: line.wordHighlightRange,
                                    kind: rowKind,
                                    isSelected: isSelected,
                                    accessibilityId: nil
                                )
                            )
                        )
                        if isSelected, !duoLayout.isPartiallyFolded, let lineNumber = line.displayLineNumber {
                            rows.append(.inlineComment(fileId: file.id, filePath: file.displayPath, lineNumber: lineNumber))
                        }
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
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.bottom, PocketIonSpacing.s10)
        case .syncBanner:
            DiffSyncStrip(lang: lang)
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.bottom, PocketIonSpacing.s10)
        case .failureBanner(let failure):
            DiffRefreshFailedBanner(failure: failure, lang: lang, onRetry: retryLiveLoad)
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.bottom, PocketIonSpacing.s10)
        case .fileHeader(let file, let index, let isExpanded):
            collapsibleFileHeaderCard(file, index: index, isExpanded: isExpanded)
                .padding(.horizontal, PocketIonSpacing.s12)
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
            .padding(.horizontal, PocketIonSpacing.s12)
        case .linesLoading:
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
            .padding(.horizontal, PocketIonSpacing.s12)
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
                        Button(lang.t("Retry", "重试"), action: retryLiveLoad)
                            .buttonStyle(.bordered)
                            .buttonBorderShape(.capsule)
                            .padding(.horizontal, PocketIonSpacing.s16)
                            .padding(.bottom, PocketIonSpacing.s12)
                    }
                }
            }
            .padding(.horizontal, PocketIonSpacing.s12)
        case .inlineComment(_, let filePath, let lineNumber):
            diffCodeWellRow {
                inlineLineCommentCard(filePath: filePath, lineNumber: lineNumber)
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .padding(.vertical, PocketIonSpacing.s8)
            }
            .padding(.horizontal, PocketIonSpacing.s12)
        case .cardBottomCap:
            diffCardBottomCap
                .padding(.horizontal, PocketIonSpacing.s12)
        case .cardSpacer:
            Color.clear
                .frame(height: PocketIonSpacing.s8)
        case .tapLineHint:
            tapLineHintFooter
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.top, PocketIonSpacing.s10)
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
            scrollTargetRowId: scrollTargetFileId.map { "file-header:\($0)" },
            onConsumeScrollTarget: {
                scrollTargetFileId = nil
            },
            onTapCodeLine: { fileId, rowId, lineNumber in
                toggleLineSelection(LineSelection(fileId: fileId, rowId: rowId, lineNumber: lineNumber))
            },
            onUserScrollingChanged: { scrolling in
                store.isUiBusyForPreload = scrolling
            },
            structuralRowBuilder: { row in
                AnyView(structuralRowView(for: row))
            }
        )
        .ignoresSafeArea(.container, edges: .bottom)
    }
    #else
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
    #endif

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
        let inkMuted: UIColor
        let surfaceCode: UIColor
        let glassHairline: UIColor
        let selectionTint: UIColor
        let addRowBg: UIColor
        let delRowBg: UIColor
        let addAccent: UIColor
        let delAccent: UIColor
        let selectAccent: UIColor
        let addSign: UIColor
        let delSign: UIColor
        let selectLineNum: UIColor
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
                codeFont: .monospacedSystemFont(ofSize: 12.5, weight: .regular),
                inkLabel: resolve(AntigravityTheme.inkLabel),
                inkReading: resolve(AntigravityTheme.inkReading),
                inkMuted: resolve(AntigravityTheme.inkMuted),
                surfaceCode: resolve(AntigravityTheme.surfaceCode),
                glassHairline: resolve(AntigravityTheme.glassHairline),
                selectionTint: resolve(AntigravityTheme.surfaceSelectionTint),
                addRowBg: emeraldSwatch.withAlphaComponent(isDark ? 0.09 : 0.10),
                delRowBg: coralSwatch.withAlphaComponent(0.10),
                addAccent: emeraldSwatch,
                delAccent: coralSwatch,
                selectAccent: resolve(PocketIonAccentSlot.ionBlue.swatchColor),
                addSign: resolve(PocketIonAccentSlot.emerald.textColor),
                delSign: resolve(PocketIonAccentSlot.coral.textColor),
                selectLineNum: resolve(PocketIonAccentSlot.ionBlue.textColor),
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
    private struct TurnDiffCollectionView: UIViewControllerRepresentable {
        let rows: [TurnDiffRow]
        let isDark: Bool
        let lang: AppLanguage
        let reduceMotion: Bool
        let scrollTargetRowId: String?
        let onConsumeScrollTarget: @MainActor () -> Void
        let onTapCodeLine: @MainActor (String, String, Int) -> Void
        let onUserScrollingChanged: @MainActor (Bool) -> Void
        let structuralRowBuilder: @MainActor (TurnDiffRow) -> AnyView

        func makeUIViewController(context: Context) -> TurnDiffCollectionViewController {
            TurnDiffCollectionViewController()
        }

        func updateUIViewController(_ uiViewController: TurnDiffCollectionViewController, context: Context) {
            uiViewController.onTapCodeLine = onTapCodeLine
            uiViewController.onUserScrollingChanged = onUserScrollingChanged
            uiViewController.structuralRowBuilder = structuralRowBuilder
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
        private var currentIds: [String] = []
        private var currentIsDark: Bool = false
        private var isUserDrivingScroll: Bool = false

        var onTapCodeLine: (@MainActor (String, String, Int) -> Void)?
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
            collectionView.keyboardDismissMode = .interactive
            collectionView.delaysContentTouches = false
            collectionView.contentInset = UIEdgeInsets(top: 64, left: 0, bottom: 28, right: 0)
            collectionView.verticalScrollIndicatorInsets = UIEdgeInsets(top: 56, left: 0, bottom: 0, right: 0)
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
            var changedExistingIds: [String] = []

            for row in rows {
                let id = row.id
                guard nextRowsById[id] == nil else { continue }
                let fp = row.contentFingerprint(isDark: isDark, lang: lang)
                nextIds.append(id)
                nextRowsById[id] = row
                nextFingerprints[id] = fp
                if let oldFp = fingerprintsById[id], oldFp != fp {
                    changedExistingIds.append(id)
                }
            }

            let idsChanged = (nextIds != currentIds)
            currentIsDark = isDark
            rowsById = nextRowsById
            fingerprintsById = nextFingerprints

            if idsChanged || !changedExistingIds.isEmpty {
                currentIds = nextIds
                var snapshot = NSDiffableDataSourceSnapshot<Int, String>()
                snapshot.appendSections([0])
                snapshot.appendItems(nextIds, toSection: 0)
                if !changedExistingIds.isEmpty {
                    snapshot.reconfigureItems(changedExistingIds)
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

        func collectionView(_ collectionView: UICollectionView, shouldSelectItemAt indexPath: IndexPath) -> Bool {
            guard let rowId = dataSource.itemIdentifier(for: indexPath),
                  case .codeLine(let payload) = rowsById[rowId],
                  payload.lineNumber != nil else {
                return false
            }
            return true
        }

        func collectionView(_ collectionView: UICollectionView, didSelectItemAt indexPath: IndexPath) {
            collectionView.deselectItem(at: indexPath, animated: false)
            guard let rowId = dataSource.itemIdentifier(for: indexPath),
                  case .codeLine(let payload) = rowsById[rowId],
                  let lineNumber = payload.lineNumber else {
                return
            }
            onTapCodeLine?(payload.fileId, payload.rowId, lineNumber)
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
    /// pixel-for-pixel (`24pt`/`32pt` min height, `2pt`/`3pt` leading stripe, `36pt` right-aligned line number,
    /// `14pt` sign column, `12.5pt` monospaced syntax-highlighted `UILabel`, `1pt` side hairlines).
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

        private var accentWidthConstraint: NSLayoutConstraint!
        private var codeTopConstraint: NSLayoutConstraint!
        private var codeBottomConstraint: NSLayoutConstraint!
        private var minHeightConstraint: NSLayoutConstraint!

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
            signLabel.font = .monospacedSystemFont(ofSize: 12.5, weight: .semibold)
            signLabel.textAlignment = .left
            signLabel.numberOfLines = 1
            wellView.addSubview(signLabel)

            codeLabel.translatesAutoresizingMaskIntoConstraints = false
            codeLabel.numberOfLines = 0
            codeLabel.lineBreakMode = .byWordWrapping
            codeLabel.setContentCompressionResistancePriority(.required, for: .vertical)
            codeLabel.setContentHuggingPriority(.defaultLow, for: .horizontal)
            wellView.addSubview(codeLabel)

            accentWidthConstraint = leadingAccentView.widthAnchor.constraint(equalToConstant: 2)
            codeTopConstraint = codeLabel.topAnchor.constraint(equalTo: wellView.topAnchor, constant: 3)
            codeBottomConstraint = wellView.bottomAnchor.constraint(equalTo: codeLabel.bottomAnchor, constant: 3)
            minHeightConstraint = wellView.heightAnchor.constraint(greaterThanOrEqualToConstant: 24)
            minHeightConstraint.priority = UILayoutPriority(999)

            let horizontalInset = PocketIonSpacing.s12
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
                accentWidthConstraint,

                lineNumberLabel.leadingAnchor.constraint(equalTo: wellView.leadingAnchor),
                lineNumberLabel.widthAnchor.constraint(equalToConstant: 36),
                lineNumberLabel.firstBaselineAnchor.constraint(equalTo: codeLabel.firstBaselineAnchor),

                signLabel.leadingAnchor.constraint(equalTo: lineNumberLabel.trailingAnchor, constant: PocketIonSpacing.s10),
                signLabel.widthAnchor.constraint(equalToConstant: 14),
                signLabel.firstBaselineAnchor.constraint(equalTo: codeLabel.firstBaselineAnchor),

                codeLabel.leadingAnchor.constraint(equalTo: signLabel.trailingAnchor),
                codeLabel.trailingAnchor.constraint(equalTo: wellView.trailingAnchor, constant: -PocketIonSpacing.s12),
                codeTopConstraint,
                codeBottomConstraint,
            ])
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) {
            fatalError("init(coder:) has not been implemented")
        }

        func configure(payload: TurnDiffRow.CodeLinePayload, isDark: Bool) {
            let pal = TurnDiffSyntaxHighlightCache.shared.palette(isDark: isDark)
            let isSelected = payload.isSelected
            wellView.backgroundColor = pal.surfaceCode
            leftHairline.backgroundColor = pal.glassHairline
            rightHairline.backgroundColor = pal.glassHairline

            if isSelected {
                tintView.backgroundColor = pal.selectionTint
                leadingAccentView.backgroundColor = pal.selectAccent
                accentWidthConstraint.constant = 3
                codeTopConstraint.constant = 6
                codeBottomConstraint.constant = 6
                minHeightConstraint.constant = 32
            } else {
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
                accentWidthConstraint.constant = 2
                codeTopConstraint.constant = 3
                codeBottomConstraint.constant = 3
                minHeightConstraint.constant = 24
            }

            lineNumberLabel.text = payload.lineNumLabel
            lineNumberLabel.textColor = isSelected ? pal.selectLineNum : pal.inkMuted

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
            accessibilityTraits = payload.lineNumber != nil ? [.button] : []
        }
    }
}
#endif
