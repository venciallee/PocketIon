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
    @State private var isLoadingRemote: Bool = false
    /// `false` until the first load pass ends, so the first frame shows a skeleton, not an empty state.
    @State private var hasFinishedInitialLoad: Bool = false
    @State private var loadFailure: DiffLoadFailure? = nil
    @State private var didCopy: Bool = false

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

    private var additionsCount: Int {
        if let ca = matchedCodeAction, ca.additions > 0 || ca.deletions > 0 {
            return ca.additions
        }
        if let patch = matchedLivePatch {
            return patch.additions
        }
        return resolvedDiffLines.filter { $0.kind == .addition }.count
    }

    private var deletionsCount: Int {
        if let ca = matchedCodeAction, ca.additions > 0 || ca.deletions > 0 {
            return ca.deletions
        }
        if let patch = matchedLivePatch {
            return patch.deletions
        }
        return resolvedDiffLines.filter { $0.kind == .deletion }.count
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
        .task(id: "\(filePath)#\(stepIndex ?? -1)") {
            await loadIfNeeded(forceTurnDiffReload: false)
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
                    showCopied()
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

    private func showCopied() {
        AntigravityHaptics.selection()
        didCopy = true
        Task {
            try? await Task.sleep(for: .seconds(PocketIonSpec.Wait.say))
            didCopy = false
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

    private func loadIfNeeded(forceTurnDiffReload: Bool) async {
        defer { hasFinishedInitialLoad = true }
        guard !store.isVerificationMode else { return }
        loadFailure = nil
        if let idx = stepIndex,
           (!hasValidFilePath || (resolvedDiffLines.isEmpty && resolvedTextContent == nil)) {
            isLoadingRemote = true
            _ = await store.repairStepDetailIfNeeded(stepIndex: idx)
            isLoadingRemote = false
        }
        if isBinaryMediaFile {
            if resolvedRichResource == nil && hasValidFilePath {
                isLoadingRemote = true
                if let fetched = await store.resolveEmbedResource(uri: effectiveFilePath) {
                    remoteResource = fetched
                }
                isLoadingRemote = false
            }
            return
        }
        if resolvedDiffLines.isEmpty && (forceTurnDiffReload || store.activeTurnDiffs.isEmpty) {
            isLoadingRemote = true
            await store.loadLiveArtifactsAndDiffs(forceRefresh: forceTurnDiffReload)
            isLoadingRemote = false
        }
        if resolvedDiffLines.isEmpty && resolvedTextContent == nil && resolvedRichResource == nil && hasValidFilePath {
            isLoadingRemote = true
            if let fetched = await store.resolveEmbedResource(uri: effectiveFilePath) {
                remoteResource = fetched
            }
            isLoadingRemote = false
        }
        if resolvedDiffLines.isEmpty && resolvedTextContent == nil && resolvedRichResource == nil {
            loadFailure = store.turnDiffLoadFailure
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
        if mode == .diff && !diffLines.isEmpty {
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
        } else if resolvedRichResource != nil && hasValidFilePath {
            MarkdownAgentEmbedCardView(
                src: effectiveFilePath,
                explicitTitle: fileName,
                kind: embedKind,
                isStreamingIncomplete: false,
                store: store
            )
            .accessibilityIdentifier("single-file-rich-preview")
        } else if isLoadingRemote || store.isLoadingTurnDiffs || isAwaitingFirstLoad {
            PocketIonSheetSection {
                DiffSkeletonRows(rowCount: 16, seed: 3)
                    .background(AntigravityTheme.surfaceCode)
            }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(PocketIonWords.loading(lang.t("file changes", "文件变更"), lang))
                .accessibilityIdentifier("single-file-loading-skeleton")
        } else if let loadFailure {
            DiffLoadFailureView(
                failure: loadFailure,
                computerName: store.openConversationComputerName(lang),
                lang: lang,
                title: loadFailure.kind == .other
                    ? PocketIonWords.couldnt(lang.t("load this file’s changes", "加载这个文件的变更"), lang)
                    : nil
            ) {
                Task { await loadIfNeeded(forceTurnDiffReload: true) }
            }
        } else {
            emptyDetailView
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
                .font(.system(size: 11, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkMuted.opacity(0.7))
                .frame(width: 36, alignment: .trailing)
                .padding(.trailing, PocketIonSpacing.s12)

            Text(text.isEmpty ? " " : text)
                .font(.system(size: 13, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkLabel)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.trailing, PocketIonSpacing.s14)
        .padding(.vertical, 2.5)
        .frame(minHeight: 22)
    }

    private var emptyDetailView: some View {
        PocketIonStateCard(
            style: .plain,
            title: fileName,
            message: PocketIonComputerWords.fill(
                isBinaryMediaFile
                    ? lang.t("{name} didn’t send a preview of this file.", "{name} 没有返回此文件的预览。")
                    : lang.t("{name} didn’t send the line changes for this step.", "{name} 没有返回此步骤的逐行变更。"),
                store.openConversationComputerName(lang),
                lang
            ),
            actionTitle: canRetryPreview ? PocketIonWords.retry(lang) : nil,
            onAction: canRetryPreview ? { Task { await loadIfNeeded(forceTurnDiffReload: true) } } : nil
        )
        .frame(maxWidth: .infinity)
        .padding(.top, PocketIonSpacing.s32)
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
            AntigravityHaptics.selection()
            store.selectedDiffFilePath = displayPath
            store.presentedSheet = nil
            dismiss()
            store.currentRoute = .turnDiffReview
        }
    }

    private func copyText(_ text: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
    }
}
