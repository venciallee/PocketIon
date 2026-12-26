import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Native v2 Single-File Diff & Full-File Content Sheet (`108_iOS_Diff_单文件`):
/// - Floating iOS 26 Liquid Glass sheet (`r=44pt`, omit solid `.presentationBackground` on partial detents)
/// - Compact header: MIT Material Icon Theme file capsule (`34×28pt`) + mono filename + `dir · +A −D`
///   + glass-nested Copy circle & `Done` pill (with compact Back circle when pushed in Artifacts `NavigationStack`)
/// - Left-aligned `Diff` / `File` capsule mode toggle pills (`30pt`, active inverted monochrome)
/// - Full-bleed `#0B0C0E` / `#F6F7F9` code canvas with `2pt` leading emerald/coral diff bars.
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
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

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

        VStack(spacing: 0) {
            fileSheetHeader(
                diffLines: diffLines,
                textContent: textContent,
                mode: mode,
                canToggle: canToggle,
                hasCopyable: hasCopyable
            )

            if canToggle {
                modeToggleRow(mode: mode)
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.bottom, PocketIonSpacing.s12)
            }

            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)

            contentBody(diffLines: diffLines, textContent: textContent, mode: mode)

            if showsReviewAllFiles && totalChangedFilesCount > 1 {
                Rectangle()
                    .fill(AntigravityTheme.subtleDivider)
                    .frame(height: 1)
                openFullReviewFooter
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: !isEmbeddedInNavigationStack)
        #if os(iOS)
        .toolbar(.hidden, for: .navigationBar)
        #endif
        .task(id: "\(filePath)#\(stepIndex ?? -1)") {
            await loadIfNeeded(forceTurnDiffReload: false)
        }
        .accessibilityIdentifier("sheet-single-file-diff")
    }

    // MARK: - 1. Board 108 Compact File Header & Diff/File Mode Pills

    private func fileSheetHeader(
        diffLines: [DiffLine],
        textContent: String?,
        mode: DisplayMode,
        canToggle: Bool,
        hasCopyable: Bool
    ) -> some View {
        HStack(spacing: PocketIonSpacing.s10) {
            if isEmbeddedInNavigationStack {
                PocketIonSheetNestedIconButton(
                    systemImage: "chevron.left",
                    diameter: 36,
                    iconSize: 15,
                    iconWeight: .semibold,
                    accessibilityLabel: lang.t("Back", "返回"),
                    accessibilityIdentifier: "btn-single-file-back"
                ) {
                    dismiss()
                }
            }

            PocketIonFileIconCapsule(path: displayPath.isEmpty ? filePath : displayPath)

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(fileName)
                    .font(.system(size: 15, weight: .semibold, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.middle)

                headerMetadataSubtitle(diffLines: diffLines)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            HStack(spacing: PocketIonSpacing.s6) {
                if hasCopyable {
                    PocketIonSheetNestedIconButton(
                        systemImage: didCopy ? "checkmark" : "doc.on.doc",
                        diameter: 36,
                        iconSize: 14,
                        iconWeight: .semibold,
                        iconTint: didCopy ? PocketIonAccentSlot.emerald.textColor : AntigravityTheme.inkSecondary,
                        accessibilityLabel: didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"),
                        accessibilityIdentifier: "btn-single-file-copy"
                    ) {
                        copyText(buildCopyablePayload(mode: mode, diffLines: diffLines, textContent: textContent))
                        withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                            didCopy = true
                        }
                        Task { @MainActor in
                            try? await Task.sleep(for: .milliseconds(1500))
                            withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                                didCopy = false
                            }
                        }
                    }
                }

                if !isEmbeddedInNavigationStack {
                    PocketIonSheetNestedPillButton(
                        PocketIonWords.done(lang),
                        height: 36,
                        accessibilityIdentifier: "btn-single-file-done"
                    ) {
                        store.presentedSheet = nil
                        dismiss()
                    }
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s14)
        .padding(.top, isEmbeddedInNavigationStack ? PocketIonSpacing.s12 : PocketIonSpacing.s16)
        .padding(.bottom, PocketIonSpacing.s12)
    }

    @ViewBuilder
    private func headerMetadataSubtitle(diffLines: [DiffLine]) -> some View {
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
            if !parentDirectory.isEmpty {
                Text(parentDirectory)
                    .font(.system(size: 13, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.head)
            }

            if adds > 0 || dels > 0 {
                if !parentDirectory.isEmpty {
                    Text("·")
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                if adds > 0 {
                    Text("+\(adds)")
                        .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                }
                if dels > 0 {
                    Text("−\(dels)")
                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                }
            } else if let vf = matchedViewFile, !isBinaryMediaFile {
                if !parentDirectory.isEmpty {
                    Text("·")
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                Text("L\(vf.startLine)–\(vf.endLine)")
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        }
        .font(.system(size: 13, design: .monospaced))
        .lineLimit(1)
    }

    private func modeToggleRow(mode currentMode: DisplayMode) -> some View {
        HStack(spacing: PocketIonSpacing.s4) {
            modePillButton(title: lang.t("Diff", "变更"), mode: .diff, currentMode: currentMode)
            modePillButton(title: lang.t("File", "全文"), mode: .content, currentMode: currentMode)
            Spacer(minLength: 0)
        }
    }

    private func modePillButton(title: String, mode: DisplayMode, currentMode: DisplayMode) -> some View {
        let isSelected = currentMode == mode
        return Button {
            guard currentMode != mode else { return }
            AntigravityHaptics.selection()
            withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                displayMode = mode
            }
        } label: {
            Text(title)
                .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                .foregroundStyle(isSelected ? AntigravityTheme.pillActiveForeground : AntigravityTheme.inkSecondary)
                .padding(.horizontal, PocketIonSpacing.s14)
                .frame(height: 30)
                .background(
                    Capsule()
                        .fill(isSelected ? AntigravityTheme.pillActiveBackground : Color.clear)
                )
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityIdentifier("btn-single-file-mode-\(mode.rawValue)")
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
            ScrollView(.vertical) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(diffLines) { line in
                        diffLineRow(line, hiddenLineCount: hiddenLineCounts[line.id])
                    }
                }
                .padding(.vertical, PocketIonSpacing.s6)
            }
            .background(AntigravityTheme.surfaceCode)
        } else if mode == .content, let text = textContent {
            let lines = text.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n")
            let startLineOffset = max(1, matchedViewFile?.startLine ?? 1)
            ScrollView(.vertical) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(lines.enumerated()), id: \.offset) { idx, lineText in
                        plainCodeLineRow(lineNumber: startLineOffset + idx, text: lineText)
                    }
                }
                .padding(.vertical, PocketIonSpacing.s6)
            }
            .background(AntigravityTheme.surfaceCode)
        } else if resolvedRichResource != nil && hasValidFilePath {
            ScrollView(.vertical) {
                MarkdownAgentEmbedCardView(
                    src: effectiveFilePath,
                    explicitTitle: fileName,
                    kind: embedKind,
                    isStreamingIncomplete: false,
                    store: store
                )
                .padding(PocketIonSpacing.s16)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            .accessibilityIdentifier("single-file-rich-preview")
        } else if isLoadingRemote || store.isLoadingTurnDiffs || isAwaitingFirstLoad {
            DiffSkeletonRows(rowCount: 16, seed: 3)
                .padding(.top, PocketIonSpacing.s8)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .background(AntigravityTheme.surfaceCode)
                .clipped()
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
        VStack(spacing: PocketIonSpacing.s12) {
            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                VStack(spacing: PocketIonSpacing.s10) {
                    PocketIonFileIconCapsule(path: displayPath.isEmpty ? filePath : displayPath)

                    Text(fileName)
                        .font(.system(size: 15, weight: .semibold, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)

                    if let ca = matchedCodeAction, ca.hasMeaningfulDescription {
                        Text(ca.description)
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .multilineTextAlignment(.center)
                    }

                    Text(PocketIonComputerWords.fill(
                        isBinaryMediaFile
                            ? lang.t("{name} didn’t send a preview of this file.", "{name} 没有返回此文件的预览。")
                            : lang.t("{name} didn’t send the line changes for this step.", "{name} 没有返回此步骤的逐行变更。"),
                        store.openConversationComputerName(lang),
                        lang
                    ))
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .multilineTextAlignment(.center)

                    if isBinaryMediaFile && hasValidFilePath && !store.isVerificationMode {
                        PocketIonCapsuleButton(
                            PocketIonWords.retry(lang),
                            systemImage: "arrow.clockwise",
                            role: .prominent,
                            size: .regular
                        ) {
                            Task { await loadIfNeeded(forceTurnDiffReload: true) }
                        }
                    }

                    if hasValidFilePath {
                        PocketIonCapsuleButton(
                            didCopy ? lang.t("Copied path", "已复制路径") : lang.t("Copy file path", "复制文件路径"),
                            systemImage: didCopy ? "checkmark" : "doc.on.doc",
                            role: .secondary,
                            size: .regular
                        ) {
                            copyText(displayPath)
                            withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                                didCopy = true
                            }
                        }
                    } else if showsReviewAllFiles && totalChangedFilesCount > 0 {
                        PocketIonCapsuleButton(
                            lang.t("Review changed files", "查看变更文件"),
                            systemImage: "rectangle.stack",
                            role: .prominent,
                            size: .regular
                        ) {
                            store.presentedSheet = nil
                            dismiss()
                            store.currentRoute = .turnDiffReview
                        }
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(PocketIonSpacing.s20)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, PocketIonSpacing.s20)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }

    private var openFullReviewFooter: some View {
        Button {
            AntigravityHaptics.selection()
            store.selectedDiffFilePath = displayPath
            store.presentedSheet = nil
            dismiss()
            store.currentRoute = .turnDiffReview
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                Text(
                    lang.t(
                        "Review all \(totalChangedFilesCount) changed files",
                        "审查全部 \(totalChangedFilesCount) 个变更文件"
                    )
                )
                .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                .foregroundStyle(AntigravityTheme.inkReading)
                Image(systemName: "chevron.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .frame(maxWidth: .infinity)
            .frame(height: 46)
            .background(AntigravityTheme.surfaceCard)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("btn-single-file-open-full-review")
    }

    private func copyText(_ text: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
    }
}
