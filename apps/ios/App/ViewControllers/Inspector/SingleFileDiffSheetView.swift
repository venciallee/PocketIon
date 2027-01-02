import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// What changed in one file, or the whole file (`108_iOS_Diff_单文件`). Nothing is typed here, so it has Close; inside
/// another sheet it is a page with Back.
public struct SingleFileDiffSheetView: View {
    private enum DisplayMode: String, CaseIterable {
        case diff
        case content
    }

    @Bindable public var store: AntigravitySessionStore
    public let filePath: String
    public let stepIndex: Int?
    /// `false` when opened from the multi-file review page itself, so the sheet does not offer to go back there.
    public let showsReviewAllFiles: Bool
    /// `true` when pushed inside the Artifacts sheet's `NavigationStack` so back navigation returns to Artifacts.
    public let isEmbeddedInNavigationStack: Bool

    @Environment(\.dismiss) private var dismiss

    @State private var displayMode: DisplayMode = .diff
    @State private var remoteResource: ResolvedEmbedResource? = nil
    /// The way out starts a second load beside the first: the bars stay until the last one has ended.
    @State private var runningLoads = 0
    /// The grey rows have the room: lines that came in the meantime wait with them.
    @State private var isShowingBars = false
    /// `false` until the first load pass ends, so the first frame shows a skeleton, not an empty state.
    @State private var hasFinishedInitialLoad: Bool = false
    @State private var loadFailure: DiffLoadFailure? = nil
    /// Retry runs: its card stays, with a ring in the button.
    @State private var isRetrying: Bool = false
    @State private var didCopy: Bool = false
    @State private var copies = 0

    public init(
        store: AntigravitySessionStore,
        filePath: String,
        stepIndex: Int? = nil,
        showsReviewAllFiles: Bool = true,
        isEmbeddedInNavigationStack: Bool = false
    ) {
        self.store = store
        self.filePath = filePath
        self.stepIndex = stepIndex
        self.showsReviewAllFiles = showsReviewAllFiles
        self.isEmbeddedInNavigationStack = isEmbeddedInNavigationStack
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var effectiveFilePath: String {
        if let ca = matchedStep?.codeAction, ca.hasResolvedFilePath {
            return ca.targetFileUri
        }
        if let vf = matchedStep?.viewFile, !CodeActionPayload.isPlaceholderUri(vf.fileUri) {
            return vf.fileUri
        }
        return filePath
    }

    private var hasValidFilePath: Bool {
        !CodeActionPayload.isPlaceholderUri(effectiveFilePath)
    }

    private var embedKind: MarkdownEmbedKind {
        MarkdownEmbedKind.detect(from: effectiveFilePath)
    }

    private var isBinaryMediaFile: Bool {
        embedKind.isBinaryRichPreview
    }

    private var displayPath: String {
        guard hasValidFilePath else { return "" }
        return FilePatchDiff.cleanDisplayFilePath(effectiveFilePath)
    }

    private var fileName: String {
        guard hasValidFilePath else { return lang.t("File change", "文件变更") }
        let base = (displayPath as NSString).lastPathComponent
        return base.isEmpty ? displayPath : base
    }

    private var parentDirectory: String {
        guard hasValidFilePath else { return "" }
        let dir = (displayPath as NSString).deletingLastPathComponent
        if dir.isEmpty || dir == "." { return "" }
        return dir.hasSuffix("/") ? dir : "\(dir)/"
    }

    private var matchedStep: CascadeStep? {
        if let idx = stepIndex,
           let exact = store.activeSteps.first(where: { $0.stepIndex == idx }) {
            return exact
        }
        guard !CodeActionPayload.isPlaceholderUri(filePath) else { return nil }
        return store.activeSteps.last(where: { step in
            if let ca = step.codeAction, ca.hasResolvedFilePath, FilePatchDiff.matchesFilePath(ca.targetFileUri, filePath) {
                return true
            }
            if let vf = step.viewFile, FilePatchDiff.matchesFilePath(vf.fileUri, filePath) {
                return true
            }
            return false
        })
    }

    private var matchedCodeAction: CodeActionPayload? {
        if let ca = matchedStep?.codeAction {
            return ca
        }
        guard hasValidFilePath else { return nil }
        return store.activeSteps.reversed().compactMap(\.codeAction).first(where: {
            $0.hasResolvedFilePath && FilePatchDiff.matchesFilePath($0.targetFileUri, effectiveFilePath)
        })
    }

    private var matchedViewFile: ViewFilePayload? {
        if let vf = matchedStep?.viewFile {
            return vf
        }
        guard hasValidFilePath else { return nil }
        return store.activeSteps.reversed().compactMap(\.viewFile).first(where: {
            FilePatchDiff.matchesFilePath($0.fileUri, effectiveFilePath)
        })
    }

    private var matchedLivePatch: FilePatchDiff? {
        guard hasValidFilePath else { return nil }
        let candidates = store.isVerificationMode ? store.activeTurnDiffs : store.effectiveLiveTurnDiffs
        return candidates.first(where: { FilePatchDiff.matchesFilePath($0.filePath, effectiveFilePath) })
    }

    private var stepParsedDiffLines: [DiffLine] {
        guard let ca = matchedCodeAction, !ca.diffPreviewLines.isEmpty else { return [] }
        return FilePatchDiff.parseUnifiedDiffLines(ca.diffPreviewLines, startLineHint: ca.startLine)
    }

    private var resolvedDiffLines: [DiffLine] {
        if !stepParsedDiffLines.isEmpty {
            return stepParsedDiffLines
        }
        if let patch = matchedLivePatch, !patch.lines.isEmpty {
            return patch.lines
        }
        return []
    }

    private var resolvedTextContent: String? {
        if let content = matchedCodeAction?.fileContent, !content.isEmpty {
            return content
        }
        if let content = matchedViewFile?.fileContent, !content.isEmpty {
            return content
        }
        if hasValidFilePath,
           let cached = store.cachedEmbedResource(for: effectiveFilePath)?.textContent,
           !cached.isEmpty {
            return cached
        }
        if let text = remoteResource?.textContent, !text.isEmpty {
            return text
        }
        return nil
    }

    private var resolvedRichResource: ResolvedEmbedResource? {
        let candidate: ResolvedEmbedResource? = {
            if let remoteResource { return remoteResource }
            if hasValidFilePath, let cached = store.cachedEmbedResource(for: effectiveFilePath) {
                return cached
            }
            return nil
        }()
        guard let res = candidate else { return nil }
        let isPlayable = res.binaryData != nil || res.source == .directNetwork
        if (res.isImage && isPlayable)
            || (res.isVideo && isPlayable)
            || (res.isAudio && isPlayable)
            || (res.isPDF && res.binaryData != nil)
            || (res.isDocument && res.binaryData?.isEmpty == false) {
            return res
        }
        return nil
    }

    private var totalChangedFilesCount: Int {
        store.isVerificationMode ? store.activeTurnDiffs.count : store.effectiveLiveTurnDiffs.count
    }

    private func effectiveMode(diffLines: [DiffLine], textContent: String?) -> DisplayMode {
        if !diffLines.isEmpty && (displayMode == .diff || textContent == nil) {
            return .diff
        }
        if textContent != nil {
            return .content
        }
        return .diff
    }

    private func buildCopyablePayload(
        mode: DisplayMode,
        diffLines: [DiffLine],
        textContent: String?
    ) -> String {
        if mode == .diff, !diffLines.isEmpty {
            return diffLines.map { line in
                switch line.kind {
                case .addition: return "+\(line.text)"
                case .deletion: return "-\(line.text)"
                case .hunkHeader: return line.text
                case .context: return " \(line.text)"
                }
            }.joined(separator: "\n")
        }
        if let text = textContent, !text.isEmpty {
            return text
        }
        return displayPath
    }

    public var body: some View {
        let diffLines = resolvedDiffLines
        let textContent = resolvedTextContent
        let canToggle = !diffLines.isEmpty && textContent != nil
        let mode = effectiveMode(diffLines: diffLines, textContent: textContent)
        let hasCopyable = !diffLines.isEmpty || !(textContent?.isEmpty ?? true) || !displayPath.isEmpty

        Group {
            if showsReviewAllFiles && totalChangedFilesCount > 1 {
                sheet(diffLines: diffLines, textContent: textContent, mode: mode, canToggle: canToggle, hasCopyable: hasCopyable) {
                    openFullReviewButton
                }
            } else {
                sheet(diffLines: diffLines, textContent: textContent, mode: mode, canToggle: canToggle, hasCopyable: hasCopyable) {
                    EmptyView()
                }
            }
        }
        // Without a computer to ask the read ends at once and says nothing: it runs again when there is one.
        .task(id: "\(filePath)#\(stepIndex ?? -1)#\(store.canAskConversationComputer)") {
            await load(isRetry: false)
        }
        .task(id: copies) {
            guard copies > 0 else { return }
            do {
                try await Task.sleep(for: .milliseconds(PocketIonSpec.Toast.plain))
                didCopy = false
            } catch {
                return // Copied again: the next run takes the check away.
            }
        }
        .accessibilityIdentifier("sheet-single-file-diff")
    }

    // MARK: - 1. The sheet

    private func sheet<Pinned: View>(
        diffLines: [DiffLine],
        textContent: String?,
        mode: DisplayMode,
        canToggle: Bool,
        hasCopyable: Bool,
        @ViewBuilder pinned: () -> Pinned
    ) -> some View {
        PocketIonModalSheet(
            .form,
            header: .title(
                fileName,
                subtitle: parentDirectory.isEmpty ? nil : parentDirectory,
                wayOut: isEmbeddedInNavigationStack ? .back : .close
            ),
            action: hasCopyable
                ? .init(
                    didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"),
                    systemImage: didCopy ? "checkmark" : "doc.on.doc"
                ) {
                    copyText(buildCopyablePayload(mode: mode, diffLines: diffLines, textContent: textContent))
                    didCopy = true
                    copies += 1
                }
                : nil,
            identifiers: .init(
                close: "btn-single-file-done",
                back: "btn-single-file-back",
                action: "btn-single-file-copy"
            ),
            onClose: { store.presentedSheet = nil }
        ) {
            if canToggle {
                PocketIonSheetTabs(
                    [
                        .init(.diff, identifier: "btn-single-file-mode-diff") { _ in lang.t("Diff", "变更") },
                        .init(.content, identifier: "btn-single-file-mode-content") { _ in lang.t("File", "全文") }
                    ],
                    selection: Binding(get: { mode }, set: { displayMode = $0 }),
                    identifier: "single-file-mode"
                )
            }
            contentBody(diffLines: diffLines, textContent: textContent, mode: mode)
        } pinned: {
            pinned()
        }
    }

    @ViewBuilder
    private func changedLines(diffLines: [DiffLine]) -> some View {
        let adds: Int = {
            if let ca = matchedCodeAction, ca.additions > 0 || ca.deletions > 0 { return ca.additions }
            if let patch = matchedLivePatch { return patch.additions }
            return diffLines.reduce(0) { $0 + ($1.kind == .addition ? 1 : 0) }
        }()
        let dels: Int = {
            if let ca = matchedCodeAction, ca.additions > 0 || ca.deletions > 0 { return ca.deletions }
            if let patch = matchedLivePatch { return patch.deletions }
            return diffLines.reduce(0) { $0 + ($1.kind == .deletion ? 1 : 0) }
        }()
        HStack(spacing: PocketIonSpacing.s4) {
            if adds > 0 || dels > 0 {
                if adds > 0 {
                    Text("+\(adds)")
                        .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                }
                if dels > 0 {
                    Text("−\(dels)")
                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                }
            } else if let vf = matchedViewFile, !isBinaryMediaFile {
                Text("L\(vf.startLine)–\(vf.endLine)")
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        }
        .pocketIonFont(.monoSmall)
        .lineLimit(1)
        .accessibilityIdentifier("single-file-totals")
    }

    // MARK: - 2. Load Pipeline

    private func load(isRetry: Bool) async {
        defer { hasFinishedInitialLoad = true }
        guard !store.isVerificationMode else { return }
        runningLoads += 1
        defer { runningLoads -= 1 }
        if isRetry { await store.reachConversationComputer() }
        if let idx = stepIndex,
           (!hasValidFilePath || (resolvedDiffLines.isEmpty && resolvedTextContent == nil)) {
            _ = await store.repairStepDetailIfNeeded(stepIndex: idx)
        }
        if isBinaryMediaFile {
            if resolvedRichResource == nil && hasValidFilePath {
                loadFailure = await readFile()
            }
            return
        }
        if resolvedDiffLines.isEmpty && (isRetry || store.activeTurnDiffs.isEmpty) {
            await store.loadLiveArtifactsAndDiffs(forceRefresh: isRetry)
        }
        var refusal: DiffLoadFailure?
        if resolvedDiffLines.isEmpty && resolvedTextContent == nil && resolvedRichResource == nil && hasValidFilePath {
            refusal = await readFile()
        }
        if resolvedDiffLines.isEmpty && resolvedTextContent == nil && resolvedRichResource == nil {
            loadFailure = refusal ?? store.turnDiffLoadFailure
        } else {
            loadFailure = nil
        }
    }

    /// Why the file was refused. Without that, nothing came because there is nothing: `noLinesCard`.
    private func readFile() async -> DiffLoadFailure? {
        let (file, failure) = await store.readFile(effectiveFilePath)
        if let file { remoteResource = file }
        guard let failure, failure.kind == .signIn else { return nil }
        return DiffLoadFailure(kind: .auth, detail: failure.detail, listFailure: failure)
    }

    private func retryLoad() {
        // The way out under the grey bars starts the wait anew. Only a card stays.
        isRetrying = !isWaitingForFile
        Task {
            await load(isRetry: true)
            isRetrying = false
        }
    }

    private var isAwaitingFirstLoad: Bool {
        !hasFinishedInitialLoad && !store.isVerificationMode
    }

    // MARK: - 3. Full-Bleed Code Canvas (Board 108)

    @ViewBuilder
    private func contentBody(
        diffLines: [DiffLine],
        textContent: String?,
        mode: DisplayMode
    ) -> some View {
        if isShowingBars || !hasContent(diffLines: diffLines, textContent: textContent, mode: mode) {
            waitingOrNothing(hasContent: hasContent(diffLines: diffLines, textContent: textContent, mode: mode))
        } else if mode == .diff && !diffLines.isEmpty {
            let hiddenLineCounts = FilePatchDiff.hiddenLineCountsByHunkLineId(diffLines)
            PocketIonSheetSection(lang.t("Changes", "变更")) {
                ForEach(diffLines) { line in
                    diffLineRow(line, hiddenLineCount: hiddenLineCounts[line.id])
                        .background(AntigravityTheme.surfaceCode)
                }
            } trailing: {
                changedLines(diffLines: diffLines)
            }
        } else if mode == .content, let text = textContent {
            let lines = text.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n")
            let startLineOffset = max(1, matchedViewFile?.startLine ?? 1)
            PocketIonSheetSection(lang.t("Whole file", "全文")) {
                ForEach(Array(lines.enumerated()), id: \.offset) { idx, lineText in
                    plainCodeLineRow(lineNumber: startLineOffset + idx, text: lineText)
                        .background(AntigravityTheme.surfaceCode)
                }
            } trailing: {
                changedLines(diffLines: diffLines)
            }
        } else {
            MarkdownAgentEmbedCardView(
                src: effectiveFilePath,
                explicitTitle: fileName,
                kind: embedKind,
                isStreamingIncomplete: false,
                store: store
            )
            .accessibilityIdentifier("single-file-rich-preview")
        }
    }

    private func hasContent(diffLines: [DiffLine], textContent: String?, mode: DisplayMode) -> Bool {
        (mode == .diff && !diffLines.isEmpty)
            || (mode == .content && textContent != nil)
            || (resolvedRichResource != nil && hasValidFilePath)
    }

    private func waitingOrNothing(hasContent: Bool) -> some View {
        PocketIonLoadingContent(
            isLoading: isWaitingForFile && !hasContent,
            says: PocketIonComputerWords.connectingTo(computer, lang),
            wayOut: (PocketIonWords.retry(lang), retryLoad),
            isShowing: $isShowingBars
        ) {
            PocketIonSheetSection {
                DiffSkeletonRows()
                    .padding(.vertical, PocketIonSpacing.s8)
                    .background(AntigravityTheme.surfaceCode)
            }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(PocketIonWords.loading(lang.t("the changes of this file", "此文件的变更"), lang))
                .accessibilityAddTraits(.updatesFrequently)
                .accessibilityIdentifier("single-file-loading-skeleton")
        } content: {
            if !hasContent { nothingToShow }
        }
        .frame(maxWidth: .infinity, alignment: .top)
    }

    private var computer: String { store.openConversationComputerName(lang) }

    private var isWaitingForFile: Bool {
        !isRetrying && (runningLoads > 0 || store.isLoadingTurnDiffs || isAwaitingFirstLoad || store.isConnectingNow)
    }

    /// Why there are no lines: the computer can't be reached, it failed, or there are none for this file.
    @ViewBuilder
    private var nothingToShow: some View {
        if loadFailure != nil || store.isConversationComputerOffline {
            DiffLoadFailureView(
                store: store,
                failure: loadFailure,
                computer: computer,
                lang: lang,
                what: lang.t("load this file’s changes", "加载这个文件的变更"),
                place: .sheet,
                isWorking: isRetrying,
                onRetry: retryLoad
            )
        } else {
            noLinesCard
        }
    }

    @ViewBuilder
    private func diffLineRow(_ line: DiffLine, hiddenLineCount: Int?) -> some View {
        if line.kind == .hunkHeader {
            DiffHunkGapRow(header: line.text, hiddenLineCount: hiddenLineCount, lang: lang)
        } else {
            let tone: DiffUnifiedCodeLineRow.LineTone = line.kind == .addition
                ? .addition
                : (line.kind == .deletion ? .deletion : .context)
            DiffUnifiedCodeLineRow(
                lineNumberLabel: line.displayLineNumber.map(String.init) ?? "",
                tone: tone,
                code: AttributedString(line.text.isEmpty ? " " : line.text)
            )
        }
    }

    private func plainCodeLineRow(lineNumber: Int, text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 0) {
            Text("\(lineNumber)")
                .pocketIonFont(.caption2)
                .monospaced()
                .foregroundStyle(AntigravityTheme.inkMuted.opacity(0.7))
                .frame(width: 36, alignment: .trailing)
                .padding(.trailing, PocketIonSpacing.s12)

            Text(text.isEmpty ? " " : text)
                .pocketIonFont(.monoRegular)
                .foregroundStyle(AntigravityTheme.inkLabel)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.trailing, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s2)
        .frame(minHeight: 22)
    }

    /// The computer answered and gave no lines for this file. Its path is copied with the button in the header.
    private var noLinesCard: some View {
        PocketIonStateCard(
            title: fileName,
            message: noLinesMessage,
            actionTitle: canRetryPreview ? PocketIonWords.retry(lang) : nil,
            place: .sheet,
            isWorking: isRetrying,
            actionIdentifier: "btn-single-file-no-lines",
            onAction: canRetryPreview ? { retryLoad() } : nil
        )
        .accessibilityIdentifier("single-file-no-lines")
    }

    private var noLinesMessage: String {
        PocketIonComputerWords.fill(
            isBinaryMediaFile
                ? lang.t("{name} didn’t send a preview of this file.", "{name} 没有返回此文件的预览。")
                : lang.t("{name} didn’t send the line changes for this step.", "{name} 没有返回此步骤的逐行变更。"),
            computer,
            lang
        )
    }

    private var canRetryPreview: Bool {
        isBinaryMediaFile && hasValidFilePath && !store.isVerificationMode
    }

    private var openFullReviewButton: some View {
        PocketIonSheetPinnedButton(
            lang.t(
                "Review all \(totalChangedFilesCount) changed files",
                "审查全部 \(totalChangedFilesCount) 个变更文件"
            ),
            accessibilityIdentifier: "btn-single-file-open-full-review"
        ) {
            let presentedViaStore = store.presentedSheet != nil
            store.clearTurnDiffReviewScope()
            store.selectedDiffFilePath = displayPath
            store.dismissSheetAndNavigate(to: .turnDiffReview)
            if !presentedViaStore {
                dismiss()
            }
        }
    }

    private func copyText(_ text: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
    }
}
