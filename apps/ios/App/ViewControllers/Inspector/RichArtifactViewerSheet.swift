import SwiftUI
import AntigravityData
#if canImport(PDFKit)
import PDFKit
#endif
#if canImport(WebKit)
import WebKit
#endif
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Unified Full-Screen Zoom Transition

private struct PocketIonZoomDestinationModifier<SourceID: Hashable>: ViewModifier {
    let sourceID: SourceID
    let namespace: Namespace.ID

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isReducedMotionVisible: Bool = false

    func body(content: Content) -> some View {
        #if os(iOS)
        if #available(iOS 18.0, *), !reduceMotion {
            content
                .navigationTransition(.zoom(sourceID: sourceID, in: namespace))
        } else if #available(iOS 27.0, *) {
            content
                .navigationTransition(.crossFade)
        } else {
            content
                .opacity(reduceMotion ? (isReducedMotionVisible ? 1 : 0) : 1)
                .onAppear {
                    guard reduceMotion else { return }
                    withAnimation(.easeInOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)) {
                        isReducedMotionVisible = true
                    }
                }
        }
        #else
        content
        #endif
    }
}

/// The card that a full-screen viewer grows out of, for a viewer that is presented by the screen around the card.
public struct PocketIonZoomSource: Hashable, Sendable {
    let id: String
    let namespace: Namespace.ID
}

private struct PocketIonFadingCoverModifier<Value: Equatable>: ViewModifier {
    let value: Value

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content.transaction(value: value) { transaction in
            if reduceMotion, #unavailable(iOS 27.0) { transaction.disablesAnimations = true }
        }
    }
}

public extension View {
    /// Before iOS 27 a cover only slides. Under Reduce Motion it comes without that, and what is on it fades in. `value`
    /// is what the cover is presented by.
    func pocketIonCoverFadesUnderReduceMotion<Value: Equatable>(value: Value) -> some View {
        modifier(PocketIonFadingCoverModifier(value: value))
    }

    /// Marks an inline card or attachment chip as the source of an iOS 18+ interactive
    /// `.navigationTransition(.zoom)` full-screen preview.
    @ViewBuilder
    func pocketIonZoomTransitionSource<ID: Hashable>(
        id: ID,
        in namespace: Namespace.ID?
    ) -> some View {
        #if os(iOS)
        if #available(iOS 18.0, *), let namespace {
            self.matchedTransitionSource(id: id, in: namespace)
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// Applies the shared iOS 18+ interactive zoom-out shrink transition on a full-screen viewer,
    /// falling back to a fade when Reduce Motion is enabled: the system's from iOS 27 on, before that our own of 200 ms.
    func pocketIonZoomTransitionDestination<ID: Hashable>(
        sourceID: ID,
        in namespace: Namespace.ID
    ) -> some View {
        modifier(PocketIonZoomDestinationModifier(sourceID: sourceID, namespace: namespace))
    }

    func pocketIonZoomTransitionDestination(from source: PocketIonZoomSource) -> some View {
        pocketIonZoomTransitionDestination(sourceID: source.id, in: source.namespace)
    }
}

/// Native v2 Artifact Viewer (`105_iOS_Artifact_查看器`):
/// - `PocketIonFullScreenFrame`: Close or Back, the title over the name of the conversation, Share
/// - `vN · time ago` metadata header + generous `20pt` reading margins for Markdown documents
/// - Copy floats at the bottom right. There are no versions: no verified RPC gives their history.
/// - Full native rich viewers preserved for PDF (`PDFKit`), Jupyter (`.ipynb`), Image annotation,
///   Video (`AVKit`), Generative UI / URL (`WKWebView`), and Unsupported formats.
public struct RichArtifactViewerSheet: View {
    @Bindable private var store: AntigravitySessionStore
    private let artifactPath: String
    private let isEmbeddedInNavigationStack: Bool

    @State private var showRawNotebook: Bool = false
    @State private var commentDraft: String = ""
    @State private var selectedRegion: CGRect? = nil
    @State private var dragStart: CGPoint? = nil
    @State private var imageCanvasSize: CGSize = CGSize(width: 340, height: 300)
    @State private var resolvedResource: ResolvedEmbedResource? = nil
    /// Why nothing of the artifact can be shown, if that is so. `nil` until a read of the computer has ended.
    @State private var readFailure: SheetListFailure? = nil
    /// The card whose Retry runs.
    @State private var retriedContent: PageContent? = nil
    @State private var didCopy: Bool = false
    @State private var sharedText: String?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.pocketIonSheetPop) private var sheetPop
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(
        store: AntigravitySessionStore,
        artifactPath: String,
        isEmbeddedInNavigationStack: Bool = false
    ) {
        self.store = store
        self.artifactPath = artifactPath
        self.isEmbeddedInNavigationStack = isEmbeddedInNavigationStack
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var artifact: ArtifactSnapshot? {
        store.activeArtifacts.first(where: { $0.artifactPath == artifactPath })
            ?? store.conversationOverview.artifacts.first(where: { $0.artifactPath == artifactPath })
    }

    private var headerTitle: String {
        let raw = artifact?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return raw.isEmpty ? lang.t("Artifact viewer", "产物查看器") : raw
    }

    private var headerSubtitle: String {
        let conv = store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !conv.isEmpty { return conv }
        if let art = artifact {
            return FilePatchDiff.cleanDisplayFilePath(art.artifactPath)
        }
        return ""
    }

    private var copyableText: String {
        guard let art = artifact else { return "" }
        let trimmed = art.content.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return art.content }
        if let text = resolvedResource?.textContent, !text.isEmpty { return text }
        return art.artifactPath
    }

    private var showsFloatingCopyDock: Bool {
        guard let art = artifact else { return false }
        switch art.kind {
        case .implementationPlan, .walkthrough, .taskList, .jupyterNotebook:
            return !copyableText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        default:
            return false
        }
    }

    public var body: some View {
        PocketIonFullScreenFrame(
            title: headerTitle,
            subtitle: headerSubtitle,
            isPushed: isEmbeddedInNavigationStack,
            // It is opened in a sheet, which closes by a swipe itself.
            swipeToClose: .never,
            closeIdentifier: "btn-artifact-viewer-close",
            shareIdentifier: "btn-artifact-viewer-share",
            accessibilityIdentifier: "sheet_rich_artifact_viewer",
            onClose: {
                if isEmbeddedInNavigationStack, let sheetPop {
                    sheetPop()
                    return
                }
                if !isEmbeddedInNavigationStack {
                    store.presentedSheet = nil
                }
                dismiss()
            },
            onShare: copyableText.isEmpty ? nil : { sharedText = copyableText },
            bottomBar: {
                if showsFloatingCopyDock {
                    PocketIonFullScreenTextActions(
                        language: lang,
                        didCopy: didCopy,
                        copyIdentifier: "btn-artifact-viewer-copy",
                        onCopy: { copyArtifactText(copyableText) }
                    )
                }
            }
        ) {
            viewerContent
        }
        // As far from the grabber as the header of every other page of a sheet: the bar is a page's and has less above it.
        .safeAreaPadding(.top, PocketIonPopupSpec.edge - (PocketIonSpec.Bar.height - PocketIonSpec.Button.bar) / 2)
        .sharesText($sharedText)
        .pageNow()
        // Without a computer to ask the read ends at once and says nothing: it runs again when there is one.
        .task(id: "\(artifactPath)#\(store.canAskConversationComputer)") {
            await loadResource()
        }
    }

    private func loadResource() async {
        guard let art = artifact else { return }
        let needsRemote = art.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || art.kind == .imageAsset
            || art.kind == .videoAsset
            || art.kind == .pdfDocument
        guard needsRemote else { return }
        // Without a computer to ask, what the phone has stored can still come. That nothing came then says nothing.
        let asksComputer = store.canAskConversationComputer
        readFailure = nil
        let (file, failure) = await store.readFile(art.artifactPath)
        guard !Task.isCancelled else { return }
        if let file { resolvedResource = file }
        if asksComputer || failure?.isGoogleSignIn == true {
            readFailure = failure ?? SheetListFailure(kind: file == nil ? .noAnswer : .other)
        }
    }

    private func retryLoad() {
        let card = missingContent
        retriedContent = card == .bars ? nil : card
        Task {
            await store.reachConversationComputer()
            await loadResource()
            retriedContent = nil
        }
    }

    private var missingContent: PageContent {
        PageContent.of(
            hasContent: false,
            answered: false,
            offline: store.isConversationComputerOffline,
            failure: readFailure
        ).orStays(retriedContent)
    }

    /// Stands where the artifact will be: a ring while it is fetched, then why it isn't there.
    private var waitForResource: some View {
        let computer = store.openConversationComputerName(lang)
        let content = missingContent
        return PocketIonLoadingContent(
            isLoading: content == .bars,
            says: PocketIonComputerWords.connectingTo(computer, lang),
            wayOut: (PocketIonWords.retry(lang), retryLoad)
        ) {
            PocketIonRingSpinner(
                size: PocketIonSpec.Ring.alone,
                label: PocketIonWords.loading(lang.t("the artifact", "产物"), lang)
            )
        } content: {
            LoadFailedCard(
                store: store,
                content: content,
                computer: computer,
                what: lang.t("load the artifact", "加载产物"),
                failure: readFailure,
                place: .sheet,
                isWorking: retriedContent != nil,
                retryIdentifier: "btn-artifact-retry",
                onRetry: retryLoad
            )
            .accessibilityIdentifier("artifact-load-failed")
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var viewerContent: some View {
        Group {
            if let art = artifact {
                switch art.kind {
                case .pdfDocument:
                    pdfArtifactView(art)
                case .jupyterNotebook:
                    jupyterArtifactView(art)
                case .imageAsset:
                    imageAnnotationArtifactView(art)
                case .videoAsset:
                    videoArtifactView(art)
                case .generativeUIHTML, .urlBookmark:
                    webArtifactView(art)
                case .unsupportedAsset:
                    unsupportedArtifactView(art)
                default:
                    markdownDocumentView(art)
                }
            } else {
                PocketIonStateCard(
                    title: lang.t("Artifact not found", "未找到产物"),
                    message: FilePatchDiff.cleanDisplayFilePath(artifactPath),
                    place: .sheet
                )
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // MARK: - Markdown Document Viewer (Board 105)

    private func markdownDocumentView(_ art: ArtifactSnapshot) -> some View {
        let effectiveContent = art.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? (resolvedResource?.textContent ?? "")
            : art.content
        return Group {
            if effectiveContent.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                waitForResource
            } else {
                // The frame already keeps the bar and the buttons clear.
                AntigravityMarkdownDocumentView(
                    markdown: effectiveContent,
                    variant: .assistant,
                    store: store,
                    horizontalPadding: PocketIonSpacing.s20,
                    topInset: TopBarPolicy.contentTop(),
                    bottomInset: PocketIonSpacing.s16,
                    headerFooterFingerprint: art.version.hashValue ^ art.updatedAt.hashValue
                ) {
                    TimedText(["v\(max(1, art.version))"], art.updatedAt, lang)
                        .pocketIonFont(.caption1, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.bottom, PocketIonSpacing.s8)
                }
            }
        }
    }

    // MARK: - PDF Viewer (`PDFKit`)

    private func pdfArtifactView(_ art: ArtifactSnapshot) -> some View {
        VStack(spacing: PocketIonSpacing.s12) {
            #if canImport(PDFKit) && canImport(UIKit)
            if let resolvedData = resolvedResource?.binaryData, !resolvedData.isEmpty {
                SandboxedPDFPreviewView(data: resolvedData)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            } else if !art.content.isEmpty {
                PDFKitDocumentContainer(base64OrPath: art.content, fallbackTitle: art.title)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            } else {
                waitForResource
            }
            #else
            Text(lang.t("PDF preview: \(art.title)", "PDF 预览：\(art.title)"))
                .foregroundStyle(AntigravityTheme.inkReading)
            #endif

            HStack(spacing: PocketIonSpacing.s8) {
                ArtifactCommentField(example: lang.t("Comment or quote PDF passage…", "评论或引用 PDF 段落…"), text: $commentDraft)

                PocketIonCapsuleButton(
                    lang.t("Quote", "引用"),
                    role: .prominent,
                    size: .regular
                ) {
                    let quote = commentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    store.quoteDiffLinesToComposer(
                        filePath: art.artifactPath,
                        startLine: 1,
                        endLine: 1,
                        snippet: quote.isEmpty ? art.title : quote
                    )
                    commentDraft = ""
                    store.presentedSheet = nil
                    dismiss()
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, TopBarPolicy.contentTop())
        .padding(.bottom, PocketIonSpacing.s16)
    }

    // MARK: - Jupyter Notebook (`.ipynb`) Viewer

    private func jupyterArtifactView(_ art: ArtifactSnapshot) -> some View {
        VStack(spacing: PocketIonSpacing.s12) {
            HStack(spacing: PocketIonSpacing.s4) {
                notebookModePill(title: PocketIonWords.preview(lang), isSelected: !showRawNotebook) {
                    showRawNotebook = false
                }
                notebookModePill(title: lang.t("Raw JSON", "原始 JSON"), isSelected: showRawNotebook) {
                    showRawNotebook = true
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, TopBarPolicy.contentTop())

            if showRawNotebook {
                ScrollView {
                    Text(art.content)
                        .pocketIonFont(.monoSmall)
                        .foregroundStyle(AntigravityTheme.inkLabel)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.bottom, PocketIonSpacing.s16)
                }
            } else if let doc = JupyterNotebookDocument.parse(jsonString: art.content) {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                        HStack {
                            Label(lang.t("Kernel: \(doc.kernelName)", "内核：\(doc.kernelName)"), systemImage: "cpu")
                                .pocketIonFont(.monoSmall, maxPointSize: 15)
                                .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                            Spacer()
                            Text(lang.t("\(doc.cells.count) cells", "\(doc.cells.count) 个单元格"))
                                .pocketIonFont(.caption1, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        ForEach(Array(doc.cells.enumerated()), id: \.element.id) { idx, cell in
                            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                                    HStack {
                                        Text(cell.cellType == .code ? "In [\(cell.executionCount.map(String.init) ?? " ")]:" : "Markdown #\(idx + 1)")
                                            .pocketIonFont(.monoSmall)
                                            .fontWeight(.bold)
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                        Spacer()
                                        Button(lang.t("Comment", "评论")) {
                                            store.quoteDiffLinesToComposer(
                                                filePath: art.artifactPath,
                                                startLine: idx + 1,
                                                endLine: idx + 1,
                                                snippet: String(cell.source.prefix(240))
                                            )
                                            store.presentedSheet = nil
                                            dismiss()
                                        }
                                        .pocketIonFont(.caption1, maxPointSize: 14)
                                        .fontWeight(.semibold)
                                        .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                                    }
                                    Text(cell.source)
                                        .pocketIonFont(cell.cellType == .code ? .monoSmall : .subhead)
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .padding(PocketIonSpacing.s12)
                                        .background(
                                            AntigravityTheme.surfaceCode,
                                            in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                                        )
                                    ForEach(cell.outputs) { out in
                                        if let errVal = out.errorValue {
                                            Text("\(out.errorName ?? lang.t("Error", "错误")): \(errVal)")
                                                .pocketIonFont(.monoSmall)
                                                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                        } else if let txt = out.text, !txt.isEmpty {
                                            Text(txt)
                                                .pocketIonFont(.monoSmall)
                                                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                                        }
                                    }
                                }
                                .padding(PocketIonSpacing.s12)
                            }
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.bottom, PocketIonSpacing.s16)
                }
            } else {
                PocketIonStateCard(
                    title: PocketIonWords.couldnt(lang.t("open the notebook", "打开 Notebook"), lang),
                    message: lang.t("The file isn’t a complete notebook. Open it on your computer.", "这个文件不是完整的 Notebook。请在电脑上打开。"),
                    place: .sheet
                )
            }
        }
    }

    private func notebookModePill(title: String, isSelected: Bool, action: @escaping () -> Void) -> some View {
        Button {
            if !isSelected { AntigravityHaptics.changed() }
            withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                action()
            }
        } label: {
            Text(title)
                .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                .foregroundStyle(isSelected ? AntigravityTheme.pillActiveForeground : AntigravityTheme.inkSecondary)
                .padding(.horizontal, PocketIonSpacing.s16)
                .frame(minHeight: PocketIonSpec.Button.chip)
                .background(
                    Capsule()
                        .fill(isSelected ? AntigravityTheme.pillActiveBackground : Color.clear)
                )
        }
        .buttonStyle(.plain)
    }

    // MARK: - Fullscreen Image + Drag-to-Select Region Commenting (Zero GeometryReader)

    private func imageAnnotationArtifactView(_ art: ArtifactSnapshot) -> some View {
        let existingComments = store.imageRegionComments.filter { $0.artifactPath == art.artifactPath }
        let decodedImage: UIImage? = {
            #if canImport(UIKit)
            if let data = resolvedResource?.binaryData, let img = UIImage(data: data) {
                return img
            }
            let trimmed = art.content.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty,
               let data = Data(base64Encoded: trimmed, options: .ignoreUnknownCharacters),
               let img = UIImage(data: data) {
                return img
            }
            return nil
            #else
            return nil
            #endif
        }()
        let canvasW = max(1, imageCanvasSize.width)
        let canvasH = max(1, imageCanvasSize.height)

        return VStack(spacing: PocketIonSpacing.s12) {
            ZStack(alignment: .topLeading) {
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                            .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                    .overlay {
                        #if canImport(UIKit)
                        if let decodedImage {
                            Image(uiImage: decodedImage)
                                .resizable()
                                .scaledToFit()
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
                        } else if !store.isVerificationMode {
                            waitForResource
                        } else {
                            VStack(spacing: PocketIonSpacing.s8) {
                                AntigravityIconBadge(systemName: "photo.fill", slot: .violet)
                                Text(art.title)
                                    .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                Text(lang.t("Drag across image to annotate a specific region", "在图片上拖动以标注特定区域"))
                                    .pocketIonFont(.caption1, maxPointSize: 15)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                        }
                        #else
                        Text(art.title)
                        #endif
                    }

                ForEach(existingComments) { item in
                    Rectangle()
                        .stroke(PocketIonAccentSlot.amber.swatchColor, lineWidth: 2)
                        .background(PocketIonAccentSlot.amber.swatchColor.opacity(0.16))
                        .frame(
                            width: item.normalizedWidth * canvasW,
                            height: item.normalizedHeight * canvasH
                        )
                        .offset(
                            x: item.normalizedX * canvasW,
                            y: item.normalizedY * canvasH
                        )
                }

                if let rect = selectedRegion {
                    Rectangle()
                        .stroke(PocketIonAccentSlot.ionBlue.swatchColor, lineWidth: 2)
                        .background(PocketIonAccentSlot.ionBlue.swatchColor.opacity(0.18))
                        .frame(width: rect.width, height: rect.height)
                        .offset(x: rect.minX, y: rect.minY)
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 300)
            .onGeometryChange(for: CGSize.self) { proxy in
                proxy.size
            } action: { newSize in
                if newSize.width > 0 && newSize.height > 0 {
                    imageCanvasSize = newSize
                }
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 8)
                    .onChanged { value in
                        if dragStart == nil { dragStart = value.startLocation }
                        let start = dragStart ?? value.startLocation
                        let x = min(start.x, value.location.x)
                        let y = min(start.y, value.location.y)
                        let w = abs(value.location.x - start.x)
                        let h = abs(value.location.y - start.y)
                        selectedRegion = CGRect(x: x, y: y, width: max(12, w), height: max(12, h))
                    }
                    .onEnded { _ in
                        dragStart = nil
                    }
            )

            HStack(spacing: PocketIonSpacing.s8) {
                ArtifactCommentField(example: lang.t("Comment on selected region…", "评论所选区域…"), text: $commentDraft)

                PocketIonCapsuleButton(
                    lang.t("Add", "添加"),
                    role: .prominent,
                    size: .regular
                ) {
                    let body = commentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !body.isEmpty else { return }
                    let rect = selectedRegion ?? CGRect(x: 40, y: 40, width: 120, height: 80)
                    store.addImageRegionComment(
                        ImageRegionComment(
                            artifactPath: art.artifactPath,
                            normalizedX: Double(rect.minX / canvasW),
                            normalizedY: Double(rect.minY / canvasH),
                            normalizedWidth: Double(rect.width / canvasW),
                            normalizedHeight: Double(rect.height / canvasH),
                            body: body
                        )
                    )
                    commentDraft = ""
                    selectedRegion = nil
                }
            }

            if !existingComments.isEmpty {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                        ForEach(existingComments) { item in
                            PocketIonGroupedCard(cornerRadius: PocketIonRadii.codeBlock) {
                                Text(lang.t(
                                    "Region (\(Int(item.normalizedX * 100))%, \(Int(item.normalizedY * 100))%): \(item.body)",
                                    "区域（\(Int(item.normalizedX * 100))%, \(Int(item.normalizedY * 100))%）：\(item.body)"
                                ))
                                .pocketIonFont(.footnote, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(PocketIonSpacing.s12)
                            }
                        }
                    }
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, TopBarPolicy.contentTop())
        .padding(.bottom, PocketIonSpacing.s16)
    }

    // MARK: - Video Artifact Player (`AVKit`)

    private func videoArtifactView(_ art: ArtifactSnapshot) -> some View {
        VStack(spacing: PocketIonSpacing.s12) {
            #if canImport(AVKit) && canImport(UIKit)
            if let data = resolvedResource?.binaryData, !data.isEmpty {
                SandboxedVideoPlayerView(
                    binaryData: data,
                    remoteURL: nil,
                    fileNameHint: art.title.isEmpty ? art.artifactPath : art.title
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            } else if let remoteURL = URL(string: art.content),
                      (art.content.lowercased().hasPrefix("http://") || art.content.lowercased().hasPrefix("https://")) {
                SandboxedVideoPlayerView(
                    binaryData: nil,
                    remoteURL: remoteURL,
                    fileNameHint: art.title
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            } else {
                waitForResource
            }
            #else
            Text(lang.t("Video preview is available on iOS.", "视频预览仅在 iOS 上可用。"))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            #endif
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, TopBarPolicy.contentTop())
        .padding(.bottom, PocketIonSpacing.s16)
    }

    // MARK: - Generative UI / URL Artifact Sandboxed WebView

    private func webArtifactView(_ art: ArtifactSnapshot) -> some View {
        let effectiveContent = !art.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? art.content
            : (resolvedResource?.textContent ?? "")
        return Group {
            if effectiveContent.isEmpty {
                waitForResource
            } else {
                #if canImport(WebKit) && canImport(UIKit)
                SandboxedArtifactWebView(htmlOrUrl: effectiveContent, isDarkMode: colorScheme == .dark)
                    .padding(.top, TopBarPolicy.contentTop())
                    .ignoresSafeArea(edges: .bottom)
                #else
                ScrollView {
                    Text(effectiveContent)
                        .pocketIonFont(.monoRegular)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.top, TopBarPolicy.contentTop())
                }
                #endif
            }
        }
    }

    private func unsupportedArtifactView(_ art: ArtifactSnapshot) -> some View {
        ScrollView {
            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    HStack(spacing: PocketIonSpacing.s12) {
                        AntigravityIconBadge(systemName: "doc.questionmark.fill", slot: .neutral)
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                            Text(art.title)
                                .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                                .foregroundStyle(AntigravityTheme.inkReading)
                            if let rawKind = art.rawKindName, !rawKind.isEmpty {
                                Text(lang.t("Format: \(rawKind)", "格式：\(rawKind)"))
                                    .pocketIonFont(.monoSmall, maxPointSize: 14)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                        }
                        Spacer()
                    }
                    if !art.summary.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        Text(art.summary)
                            .pocketIonFont(.subhead, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkLabel)
                    }
                    Text(art.artifactPath)
                        .pocketIonFont(.monoSmall, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(PocketIonSpacing.s12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(
                            AntigravityTheme.surfaceCode,
                            in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                        )
                    Text(lang.t(
                        "This app can’t preview this kind of file yet. Open it on your computer or update PocketIon.",
                        "暂不支持预览这种文件。请在电脑上打开，或更新 PocketIon。"
                    ))
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkMuted)

                    #if canImport(UIKit)
                    PocketIonCapsuleButton(
                        didCopy ? PocketIonWords.copied(lang.t("Path", "路径"), lang) : lang.t("Copy artifact path", "复制产物路径"),
                        systemImage: didCopy ? "checkmark" : "doc.on.doc",
                        role: .prominent,
                        size: .regular,
                        isFullWidth: true
                    ) {
                        copyArtifactText(art.artifactPath)
                    }
                    #endif
                }
                .padding(PocketIonSpacing.s16)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, TopBarPolicy.contentTop())
            .padding(.bottom, PocketIonSpacing.s24)
        }
    }

    private func copyArtifactText(_ text: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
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

/// Where a comment on a document or a picture is written.
private struct ArtifactCommentField: View {
    let example: String
    @Binding var text: String

    var body: some View {
        TextField(example, text: $text, prompt: Text(example).foregroundStyle(AntigravityTheme.inkMuted))
            .pocketIonFont(.subhead, maxPointSize: 17)
            .foregroundStyle(AntigravityTheme.inkReading)
            .tint(AntigravityTheme.accentPeriwinkle)
            .padding(.horizontal, PocketIonSpacing.s16)
            .frame(minHeight: PocketIonMetrics.Button.regularHeight)
            .background(AntigravityTheme.surfaceCard, in: Capsule())
            .overlay(Capsule().strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))
    }
}

#if canImport(PDFKit) && canImport(UIKit)
private struct PDFKitDocumentContainer: UIViewRepresentable {
    let base64OrPath: String
    let fallbackTitle: String

    func makeUIView(context: Context) -> PDFView {
        let view = PDFView()
        view.autoScales = true
        view.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        if let data = Data(base64Encoded: base64OrPath), let doc = PDFDocument(data: data) {
            view.document = doc
        } else if let url = URL(string: base64OrPath), url.isFileURL, let doc = PDFDocument(url: url) {
            view.document = doc
        }
        return view
    }

    func updateUIView(_ uiView: PDFView, context: Context) {}
}
#endif

#if canImport(WebKit) && canImport(UIKit)
private struct SandboxedArtifactWebView: UIViewRepresentable {
    let htmlOrUrl: String
    let isDarkMode: Bool
    @Environment(\.openURL) private var openURL

    func makeCoordinator() -> Coordinator {
        Coordinator(onExternalLink: { url in
            openURL(url)
        })
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.navigationDelegate = context.coordinator
        webView.uiDelegate = context.coordinator
        webView.isOpaque = false
        webView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        webView.scrollView.backgroundColor = .clear
        loadContent(into: webView, coordinator: context.coordinator)
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        context.coordinator.onExternalLink = { url in
            openURL(url)
        }
        loadContent(into: uiView, coordinator: context.coordinator)
    }

    private func loadContent(into webView: WKWebView, coordinator: Coordinator) {
        let signature = "\(isDarkMode)|\(htmlOrUrl)"
        guard coordinator.lastLoadedSignature != signature else { return }
        coordinator.lastLoadedSignature = signature
        let trimmed = htmlOrUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if let url = URL(string: trimmed),
           let scheme = url.scheme?.lowercased(),
           (scheme == "https" || scheme == "http"),
           url.host?.isEmpty == false {
            coordinator.allowedRemoteURL = url
            webView.load(URLRequest(url: url))
        } else {
            coordinator.allowedRemoteURL = nil
            let wrapped = AntigravityEmbedHTMLWrapper.wrapHTML(htmlOrUrl, isDarkMode: isDarkMode)
            webView.loadHTMLString(wrapped, baseURL: URL(string: "https://antigravity.local/"))
        }
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate {
        var lastLoadedSignature: String = ""
        var allowedRemoteURL: URL? = nil
        var onExternalLink: @MainActor (URL) -> Void

        init(onExternalLink: @escaping @MainActor (URL) -> Void) {
            self.onExternalLink = onExternalLink
        }

        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction
        ) async -> WKNavigationActionPolicy {
            let isMainFrame = navigationAction.targetFrame?.isMainFrame ?? true
            let decision = CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: navigationAction.request.url,
                isMainFrame: isMainFrame,
                isUserLinkTap: navigationAction.navigationType == .linkActivated,
                allowedRemoteURL: allowedRemoteURL
            )
            switch decision {
            case .allowInWebView:
                return .allow
            case .openExternally:
                if let url = navigationAction.request.url {
                    onExternalLink(url)
                }
                return .cancel
            case .block:
                return .cancel
            }
        }

        func webView(
            _ webView: WKWebView,
            createWebViewWith configuration: WKWebViewConfiguration,
            for navigationAction: WKNavigationAction,
            windowFeatures: WKWindowFeatures
        ) -> WKWebView? {
            if navigationAction.navigationType == .linkActivated,
               let url = navigationAction.request.url,
               CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                   url: url,
                   isMainFrame: true,
                   isUserLinkTap: true,
                   allowedRemoteURL: allowedRemoteURL
               ) == .openExternally {
                onExternalLink(url)
            }
            return nil
        }
    }
}
#endif
