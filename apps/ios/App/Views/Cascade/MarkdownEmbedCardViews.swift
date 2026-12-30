import AVFoundation
import PDFKit
import SwiftUI
import UIKit
import AntigravityData

// MARK: - Addresses

/// An address in a reply can be a `data:` one, megabytes long, and views are made many times while a reply arrives:
/// telling its kind must not read all of it.
internal extension String {
    /// The start in small letters, enough for every scheme.
    var addressHead: String { String(prefix(24)).lowercased() }

    var isDataAddress: Bool { addressHead.hasPrefix("data:") }

    var isWebAddress: Bool {
        let head = addressHead
        return head.hasPrefix("https://") || head.hasPrefix("http://")
    }

    /// Without the blanks around it; the usual address has none and isn't copied.
    var trimmedAddress: String {
        let blanks = CharacterSet.whitespacesAndNewlines
        guard let first = unicodeScalars.first, let last = unicodeScalars.last,
              blanks.contains(first) || blanks.contains(last)
        else { return self }
        return trimmingCharacters(in: blanks)
    }
}

// MARK: - Files in one surface

/// Files one after another share a surface: the phone's own list. A row opens its file.
internal struct MarkdownFileGroupView: View {
    struct File: Equatable, Sendable {
        let src: String
        let title: String?
        let kind: MarkdownEmbedKind
        let isStreamingIncomplete: Bool
    }

    let files: [File]
    let store: AntigravitySessionStore?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(files.indices, id: \.self) { index in
                if index > 0 {
                    Rectangle()
                        .fill(AntigravityTheme.glassHairline)
                        .frame(height: 1)
                        .padding(.leading, MarkdownSurfaceMetrics.separatorInset)
                        .accessibilityHidden(true)
                }
                MarkdownAgentEmbedCardView(
                    src: files[index].src,
                    explicitTitle: files[index].title,
                    kind: files[index].kind,
                    isStreamingIncomplete: files[index].isStreamingIncomplete,
                    store: store,
                    isRow: true
                )
            }
        }
        .markdownSurface()
    }
}

/// What a file is, for the line under its name: "Go · 1,840 lines".
internal enum MarkdownFileDetail: Equatable, Sendable {
    case lines(Int, hasMore: Bool)
    case pages(Int)
    case bytes(Int)

    func text(_ language: AppLanguage) -> String {
        switch self {
        case .lines(let count, let hasMore):
            let number = count.formatted() + (hasMore ? "+" : "")
            return count == 1 && !hasMore ? language.t("1 line", "1 行") : language.t("\(number) lines", "\(number) 行")
        case .pages(let count):
            return count == 1 ? language.t("1 page", "1 页") : language.t("\(count) pages", "\(count) 页")
        case .bytes(let count):
            return ByteCountFormatter.string(fromByteCount: Int64(count), countStyle: .file)
        }
    }

    /// Reads the whole file; call it off the main thread.
    static func read(_ resource: ResolvedEmbedResource) -> MarkdownFileDetail? {
        if let data = resource.binaryData, resource.isPDF {
            guard let count = PDFDocument(data: data)?.pageCount, count > 0 else { return .bytes(data.count) }
            return .pages(count)
        }
        if let text = resource.textContent, !text.isEmpty {
            var lines = 1
            var last: UInt8 = 0
            for byte in text.utf8 {
                if last == 0x0A { lines += 1 }
                last = byte
            }
            return .lines(lines, hasMore: resource.hasMoreRemoteBytes)
        }
        guard let data = resource.binaryData else { return nil }
        if resource.isDocument, let count = OfficePageCount.read(data) { return .pages(count) }
        return .bytes(data.count)
    }

    /// "Go", "PDF", "Word".
    static func typeName(of path: String, language: AppLanguage) -> String {
        if path.isDataAddress {
            let type = path.prefix(64).dropFirst(5).prefix { $0 != ";" && $0 != "," }
            let subtype = type.split(separator: "/").last?.split(separator: "+").first.map(String.init) ?? ""
            return subtype.isEmpty || subtype == "plain" ? language.t("File", "文件") : subtype.uppercased()
        }
        let fileExtension = (ResolvedEmbedResource.normalizePath(path) as NSString).pathExtension.lowercased()
        switch fileExtension {
        case "pdf": return "PDF"
        case "doc", "docx", "rtf": return "Word"
        case "xls", "xlsx": return "Excel"
        case "ppt", "pptx": return "PowerPoint"
        case "pages": return "Pages"
        case "numbers": return "Numbers"
        case "key": return "Keynote"
        case "svg": return "SVG"
        default: break
        }
        let kind = FileTypeIconResolver.resolve(path, isDirectory: false)
        if kind != .generic { return kind.accessibleLabel }
        return fileExtension.isEmpty ? language.t("File", "文件") : fileExtension.uppercased()
    }
}

@MainActor
private enum MarkdownFileDetailCache {
    private static var details: [String: MarkdownFileDetail] = [:]
    private static var order: [String] = []
    private static let capacity = 128

    static func key(_ resource: ResolvedEmbedResource) -> String {
        "\(resource.uri.utf8.count > 512 ? String(resource.uri.hashValue) : resource.uri)|\(resource.textContent?.utf8.count ?? 0)|\(resource.binaryData?.count ?? 0)"
    }

    static func detail(for key: String) -> MarkdownFileDetail? { details[key] }

    static func store(_ detail: MarkdownFileDetail, for key: String) {
        if details.updateValue(detail, forKey: key) == nil {
            order.append(key)
            if order.count > capacity { details.removeValue(forKey: order.removeFirst()) }
        }
    }
}

// MARK: - `<agent-embed>`: a page, a picture, a video, a sound or a file

/// The thing itself. A page is live and as tall as it is, up to a third of the screen; it never scrolls in here.
internal struct MarkdownAgentEmbedCardView: View {
    let src: String
    let explicitTitle: String?
    let kind: MarkdownEmbedKind
    let isStreamingIncomplete: Bool
    let store: AntigravitySessionStore?
    /// A row of a surface it shares with other files.
    let isRow: Bool

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @Environment(\.antigravityOpenEmbedFullScreen) private var parentOpenEmbedFullScreen
    @Environment(\.antigravityIsScrollingActive) private var envIsScrollingActive
    @State private var known: Known?
    @State private var didTry: Bool
    /// Set if the sign-in was the reason why there is nothing.
    @State private var refusal: EmbedSignInRefusal?
    @State private var webViewHeight: CGFloat
    @State private var isPageReady: Bool
    @State private var didPageFail = false
    /// Defers cold `WKWebView` instantiation while the enclosing list is actively flinging.
    @State private var isWebViewMountReady = false
    /// Of the page itself, for the fade at its end.
    @State private var pageColor = AntigravityTheme.canvasObsidian
    @State private var fileDetail: MarkdownFileDetail?
    @State private var showsFullScreen = false
    @Namespace private var fullScreenZoomNamespace

    private static let fullScreenZoomSourceID = "embed-fullscreen-card"

    private var detectedDesignArtifact: DesignCanvasArtifactDescriptor? {
        guard !isRow, !src.isDataAddress else { return nil }
        return DesignCanvasSessionController.detect(
            path: src,
            title: explicitTitle,
            contentHint: known?.resource.textContent
        )
    }

    private var usesZoomTransition: Bool {
        detectedDesignArtifact != nil || (presentation != .picture && known?.resource.isImage != true)
    }

    private func isParentScrollingActive() -> Bool {
        if let envIsScrollingActive, envIsScrollingActive() {
            return true
        }
        return store?.isUiBusyForPreload == true
    }

    private func openFullScreen() {
        if let parentOpenEmbedFullScreen {
            parentOpenEmbedFullScreen(
                EmbedFullScreenPresentation(
                    title: name,
                    src: src,
                    resolved: known?.resource,
                    zoomSource: usesZoomTransition
                        ? PocketIonZoomSource(id: Self.fullScreenZoomSourceID, namespace: fullScreenZoomNamespace)
                        : nil
                )
            )
        } else {
            showsFullScreen = true
        }
    }

    enum Presentation {
        case page
        case picture
        case video
        case sound
        case diagram
        case file
        case onComputerOnly
    }

    /// What was loaded, and what it is to be shown as: told once, since that reads its whole address.
    struct Known {
        let resource: ResolvedEmbedResource
        let presentation: Presentation

        init(_ resource: ResolvedEmbedResource) {
            self.resource = resource
            let isPlayable = resource.binaryData != nil || resource.source == .directNetwork
            if (resource.isHTML || resource.isSVG) && resource.textContent != nil {
                presentation = .page
            } else if resource.isImage && isPlayable {
                presentation = .picture
            } else if resource.isVideo && isPlayable {
                presentation = .video
            } else if resource.isAudio && isPlayable {
                presentation = .sound
            } else if resource.source == .directNetwork {
                presentation = .page
            } else if resource.isMermaid && resource.textContent?.isEmpty == false {
                presentation = .diagram
            } else {
                presentation = .file
            }
        }
    }

    /// The caption line under what comes, so a loading surface is as tall as both.
    private static let captionHeight: CGFloat = 26

    init(
        src: String,
        explicitTitle: String?,
        kind: MarkdownEmbedKind,
        isStreamingIncomplete: Bool,
        store: AntigravitySessionStore?,
        isRow: Bool = false
    ) {
        let address = src.trimmedAddress
        self.src = address
        self.explicitTitle = explicitTitle
        self.kind = kind
        self.isStreamingIncomplete = isStreamingIncomplete
        self.store = store
        self.isRow = isRow

        let known = isStreamingIncomplete ? nil : Self.known(address, store: store)
        self._known = State(initialValue: known)
        self._didTry = State(initialValue: known != nil)
        let height = InlineEmbedHeightCache.height(for: Self.heightKey(address)) ?? 0
        self._webViewHeight = State(initialValue: height)
        self._isPageReady = State(initialValue: height >= 40)
        self._fileDetail = State(
            initialValue: known.flatMap { MarkdownFileDetailCache.detail(for: MarkdownFileDetailCache.key($0.resource)) }
        )
    }

    /// What is there without asking the computer.
    private static func known(_ address: String, store: AntigravitySessionStore?) -> Known? {
        guard !address.isEmpty else { return nil }
        if address.isDataAddress { return MarkdownDataAddressCache.known(address) }
        if address.isWebAddress {
            return Known(ResolvedEmbedResource(
                uri: address,
                mimeType: ResolvedEmbedResource.inferredMimeType(for: address),
                source: .directNetwork
            ))
        }
        return store?.cachedEmbedResource(for: address).map(Known.init)
    }

    private static func heightKey(_ address: String) -> String {
        address.utf8.count > 512 ? "embed|\(address.utf8.count)|\(address.hashValue)" : "embed|\(address)"
    }

    /// Rows of the phone's own file list. Known from the name, before anything is loaded.
    nonisolated static func isFile(src: String, title: String?, kind: MarkdownEmbedKind) -> Bool {
        switch kind {
        case .pdf, .document, .markdown, .generic:
            if src.isDataAddress { return true }
            return !src.isWebAddress
                && ResolvedEmbedResource.fileCategory(for: src) != .mermaid
                && MarkdownDesktopOnlyLinkKind.detect(destination: src, label: title) == nil
        case .htmlWidget, .image, .svg, .video, .audio, .webURL, .sidecar:
            return false
        }
    }

    // MARK: Names

    /// The file's name; an address on the web has its title, data has only what it is.
    private var name: String {
        if src.isDataAddress {
            if let explicitTitle, !explicitTitle.isEmpty { return explicitTitle }
            return MarkdownFileDetail.typeName(of: src, language: lang)
        }
        let fileName = src.isWebAddress ? "" : ResolvedEmbedResource.fileName(for: src)
        return fileName.isEmpty
            ? AntigravityMarkdownParser.humanReadableEmbedTitle(src: src, explicitTitle: explicitTitle)
            : fileName
    }

    private var isWaiting: Bool { isStreamingIncomplete || !didTry }

    private var presentation: Presentation {
        if isRow { return .file }
        if let known { return known.presentation }
        switch kind {
        case .htmlWidget, .svg, .webURL: return .page
        case .image: return .picture
        case .video: return .video
        case .audio: return .sound
        case .sidecar: return .onComputerOnly
        case .pdf, .document, .markdown, .generic:
            if src.isDataAddress { return .file }
            if MarkdownDesktopOnlyLinkKind.detect(destination: src, label: explicitTitle) != nil { return .onComputerOnly }
            return ResolvedEmbedResource.fileCategory(for: src) == .mermaid ? .diagram : .file
        }
    }

    // MARK: Body

    var body: some View {
        let base = content
            .pocketIonZoomTransitionSource(
                id: Self.fullScreenZoomSourceID,
                in: usesZoomTransition ? fullScreenZoomNamespace : nil
            )
            .onChange(of: src) { _, newSource in
                known = isStreamingIncomplete ? nil : Self.known(newSource, store: store)
                didTry = known != nil
                webViewHeight = InlineEmbedHeightCache.height(for: Self.heightKey(newSource)) ?? 0
                isPageReady = webViewHeight >= 40
                didPageFail = false
                isWebViewMountReady = false
                fileDetail = nil
                refusal = nil
            }
            .onChange(of: webViewHeight) { _, height in
                if height >= 40 { isPageReady = true }
                InlineEmbedHeightCache.setHeight(height, for: Self.heightKey(src))
            }
            .task(id: LoadKey(src: src, isStreamingIncomplete: isStreamingIncomplete)) {
                guard !isStreamingIncomplete else { return }
                await load()
                await readDetail()
            }

        let withMenu = Group {
            if !src.isEmpty, !src.isDataAddress {
                base.contextMenu { pathMenu }
            } else {
                base
            }
        }

        if parentOpenEmbedFullScreen != nil && detectedDesignArtifact == nil {
            withMenu
        } else {
            withMenu
                .fullScreenCover(isPresented: $showsFullScreen) {
                    Group {
                        if let designArtifact = detectedDesignArtifact {
                            DesignCanvasModalView(
                                descriptor: designArtifact,
                                store: store,
                                initialResolved: known?.resource
                            )
                        } else {
                            EmbedFullScreenModalView(title: name, src: src, resolved: known?.resource, store: store)
                        }
                    }
                    .modifier(OptionalZoomDestinationModifier(
                        enabled: usesZoomTransition,
                        sourceID: Self.fullScreenZoomSourceID,
                        namespace: fullScreenZoomNamespace
                    ))
                }
        }
    }

    private struct LoadKey: Equatable {
        let src: String
        let isStreamingIncomplete: Bool
    }

    @ViewBuilder
    private var pathMenu: some View {
        if !src.isEmpty, !src.isDataAddress {
            Button {
                MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(src))
            } label: {
                Label(lang.t("Copy path", "复制路径"), systemImage: "doc.on.doc")
            }
        }
    }

    @ViewBuilder
    private var content: some View {
        if let designArtifact = detectedDesignArtifact {
            DesignCanvasArtifactCardView(
                descriptor: designArtifact,
                store: store,
                onOpen: { showsFullScreen = true }
            )
        } else {
            switch presentation {
            case .file:
                if isRow { fileRow } else { fileRow.markdownSurface() }
            case .onComputerOnly:
                MarkdownUnavailableRow(
                    name: AntigravityMarkdownParser.humanReadableEmbedTitle(src: src, explicitTitle: explicitTitle),
                    reason: lang.t("Opens on your computer only", "只能在电脑上打开"),
                    onRetry: nil
                )
            case .page, .picture, .video, .sound, .diagram:
                if let known {
                    loaded(known.resource)
                } else if isWaiting, presentation == .video, let ratio = InlineVideoRatioCache.ratio(for: src) {
                    InlineVideoLayout(ratio: ratio, maxInlineHeight: maxInlineHeight, below: Self.captionHeight) {
                        GeometryReader { MarkdownLoadingSurface(name: name, height: $0.size.height) }
                    }
                } else if isWaiting {
                    MarkdownLoadingSurface(name: name, height: loadingHeight)
                } else {
                    MarkdownUnavailableRow(
                        name: name,
                        reason: MarkdownHostNotice.reason(store: store, language: lang, refusal: refusal),
                        onRetry: store == nil ? nil : { retry() }
                    )
                }
            }
        }
    }

    private var loadingHeight: CGFloat {
        switch presentation {
        case .page: return displayedPage.height + Self.captionHeight
        case .video: return CGFloat(InlineEmbedSizingPolicy.unknownVideoHeight) + Self.captionHeight
        case .sound: return 60
        case .diagram: return 220
        case .picture, .file, .onComputerOnly: return 96
        }
    }

    @ViewBuilder
    private func loaded(_ resource: ResolvedEmbedResource) -> some View {
        switch presentation {
        case .page:
            page(resource)
        case .picture:
            if let data = resource.binaryData {
                VStack(alignment: .leading, spacing: 0) {
                    InlineEmbedImageView(
                        cacheKey: "embed-img:\(Self.heightKey(src)):\(data.count)",
                        binaryData: data,
                        name: name,
                        onTap: { openFullScreen() }
                    )
                    MarkdownCaption(text: name)
                }
            } else {
                MarkdownImageBlockView(alt: name, src: src, title: nil, store: store)
            }
        case .video:
            VStack(alignment: .leading, spacing: 0) {
                InlineVideoPosterCardView(
                    title: name,
                    address: src,
                    maxInlineHeight: maxInlineHeight,
                    binaryData: resource.binaryData,
                    remoteURL: resource.source == .directNetwork ? URL(string: resource.uri) : nil,
                    onTapPlay: { openFullScreen() }
                )
                MarkdownCaption(text: name)
            }
        case .sound:
            VStack(alignment: .leading, spacing: 0) {
                InlineAudioPlayerCardView(
                    title: name,
                    binaryData: resource.binaryData,
                    remoteURL: resource.source == .directNetwork ? URL(string: resource.uri) : nil
                )
                MarkdownCaption(text: name)
            }
        case .diagram:
            MarkdownMermaidCardView(source: resource.textContent ?? "")
        case .file, .onComputerOnly:
            EmptyView()
        }
    }

    // MARK: Page

    /// The tallest a page or a video may be in a reply: a third of the window.
    private var maxInlineHeight: Int {
        InlineEmbedSizingPolicy.maxInlineHeight(
            viewportHeight: Self.viewportHeight,
            isCompactVertical: duoLayout.isPartiallyFolded || !duoLayout.isRegularVertical,
            isExpandedWorkbench: duoLayout.isExpandedWorkbench
        )
    }

    private var displayedPage: (height: CGFloat, isCut: Bool) {
        let metrics = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight: webViewHeight >= 40 ? Double(webViewHeight) : nil,
            maxInlineHeight: maxInlineHeight,
            minInlineHeight: InlineEmbedSizingPolicy.defaultMinInlineHeight
        )
        return (CGFloat(metrics.displayHeight), metrics.isTruncated)
    }

    private static var viewportHeight: Double {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = scenes
            .first { $0.activationState == .foregroundActive }?
            .windows.first(where: \.isKeyWindow)
            ?? scenes.first?.windows.first
        let height = Double(window?.bounds.height ?? 0)
        return height.isFinite && height > 0 ? height : 0
    }

    @ViewBuilder
    private func page(_ resource: ResolvedEmbedResource) -> some View {
        if didPageFail {
            MarkdownUnavailableRow(
                name: name,
                reason: PocketIonWords.couldnt(lang.t("load this page", "加载这个页面"), lang),
                onRetry: { didPageFail = false }
            )
        } else {
            let shown = displayedPage
            let html = resource.textContent.map {
                WrappedEmbedHTMLCache.wrappedDocument(
                    rawContent: $0,
                    isSVG: resource.isSVG,
                    isDarkMode: colorScheme == .dark,
                    scaleToFitWidth: true
                )
            }
            let remoteURL = html == nil ? URL(string: resource.uri) : nil
            let scrollingNow = isParentScrollingActive()
            let hasWarmWebView = SandboxedHTMLWidgetWebView.hasWarmEntry(
                htmlContent: html,
                remoteURL: remoteURL,
                entrySourceURI: resource.uri,
                boundHostID: store?.activeHost.id,
                scaleToFitWidth: true,
                isDarkMode: colorScheme == .dark
            )
            let shouldMountWebView = isWebViewMountReady || hasWarmWebView || !scrollingNow
            VStack(alignment: .leading, spacing: 0) {
                Group {
                    if shouldMountWebView {
                        SandboxedHTMLWidgetWebView(
                            htmlContent: html,
                            remoteURL: remoteURL,
                            entrySourceURI: resource.uri,
                            store: store,
                            allowInternalScroll: false,
                            scaleToFitWidth: true,
                            isDarkMode: colorScheme == .dark,
                            isScrollingActive: { isParentScrollingActive() },
                            onSettled: { didLoad in
                                isPageReady = didLoad
                                didPageFail = !didLoad
                            },
                            onPageColor: { pageColor = $0 },
                            measuredHeight: $webViewHeight
                        )
                    } else {
                        MarkdownLoadingSurface(name: name, height: shown.height, isAnimated: false)
                    }
                }
                .frame(height: shown.height)
                .task(id: "\(Self.heightKey(src))|\(colorScheme == .dark)") {
                    if shouldMountWebView {
                        isWebViewMountReady = true
                        return
                    }
                    for _ in 0..<8 {
                        try? await Task.sleep(nanoseconds: 90_000_000)
                        guard !Task.isCancelled else { return }
                        if !isParentScrollingActive() { break }
                    }
                    guard !Task.isCancelled else { return }
                    isWebViewMountReady = true
                }
                .overlay {
                    if shouldMountWebView && !isPageReady {
                        MarkdownLoadingSurface(name: name, height: shown.height, isAnimated: !scrollingNow)
                    }
                }
                .overlay(alignment: .bottom) {
                    if shown.isCut && isPageReady {
                        // Over the page, not a mask on it: the page keeps its own layer.
                        LinearGradient(
                            colors: [pageColor.opacity(0), pageColor],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                        .frame(height: 36)
                        .allowsHitTesting(false)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: PocketIonSpec.Corner.reply, style: .continuous))
                if shown.isCut {
                    MarkdownFootLine(
                        text: name,
                        accessibilityLabel: lang.t("Expand \(name)", "展开 \(name)"),
                        accessibilityIdentifier: "embed-expand",
                        onExpand: { openFullScreen() }
                    )
                } else {
                    MarkdownCaption(text: name)
                }
            }
        }
    }

    // MARK: File

    private var isMissing: Bool { known == nil && !isWaiting }

    private var fileSubtitle: String {
        if isMissing { return MarkdownHostNotice.reason(store: store, language: lang, refusal: refusal) }
        let type = MarkdownFileDetail.typeName(of: src, language: lang)
        guard let fileDetail else { return type }
        return type + " · " + fileDetail.text(lang)
    }

    @ViewBuilder
    private var fileIcon: some View {
        switch src.isDataAddress ? nil : ResolvedEmbedResource.fileCategory(for: src) {
        case .pdf:
            Image(systemName: "doc.fill")
                .font(.system(size: 20))
                .foregroundStyle(PocketIonAccentSlot.coral.glyphColor)
        case .document:
            Image(systemName: "doc.fill")
                .font(.system(size: 20))
                .foregroundStyle(PocketIonAccentSlot.ionBlue.glyphColor)
        default:
            AntigravityFileIconView(path: src.isDataAddress ? "" : src, size: 22, style: .bare)
        }
    }

    @ViewBuilder
    private var fileRow: some View {
        if isMissing {
            MarkdownSurfaceRow(title: name, subtitle: fileSubtitle, icon: { fileIcon }) {
                if store != nil {
                    Button(action: retry) {
                        Text(PocketIonWords.retry(lang))
                            .markdownText(.cell, weight: .medium)
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .fixedSize()
                            .frame(minWidth: 44, minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        } else if let resource = known?.resource, resource.isDocument, let data = resource.binaryData, !data.isEmpty {
            QuickLookDocumentLauncher(
                data: data,
                fileName: ResolvedEmbedResource.shareableFileName(
                    for: src,
                    mimeType: resource.mimeType,
                    fallbackTitle: name
                )
            ) { openRow }
        } else {
            Button {
                openFullScreen()
            } label: {
                openRow
            }
            .buttonStyle(.pocketIonRow)
        }
    }

    private var openRow: some View {
        MarkdownSurfaceRow(title: name, subtitle: fileSubtitle, icon: { fileIcon }) {
            MarkdownRowChevron()
        }
    }

    // MARK: Loading

    private func retry() {
        Task {
            await load()
            await readDetail()
        }
    }

    private func load() async {
        guard known == nil, !src.isEmpty else {
            didTry = true
            return
        }
        didTry = false
        let address = src
        let fetched: ResolvedEmbedResource?
        var refused: EmbedSignInRefusal?
        if address.isDataAddress {
            fetched = await Task.detached(priority: .userInitiated) {
                ResolvedEmbedResource.decodeDataURI(address)
            }.value
        } else {
            do {
                fetched = try await store?.loadEmbedResource(uri: address)
            } catch {
                fetched = nil
                refused = error as? EmbedSignInRefusal
            }
        }
        guard !Task.isCancelled else { return }
        refusal = refused
        known = fetched.map(Known.init)
        if address.isDataAddress, let known { MarkdownDataAddressCache.keep(known, for: address) }
        didTry = true
    }

    /// Lines or pages for a file's second line, read once and off the main thread.
    private func readDetail() async {
        guard presentation == .file, let resource = known?.resource else { return }
        let key = MarkdownFileDetailCache.key(resource)
        if let known = MarkdownFileDetailCache.detail(for: key) {
            fileDetail = known
            return
        }
        let detail = await Task.detached(priority: .utility) { MarkdownFileDetail.read(resource) }.value
        guard !Task.isCancelled, let detail else { return }
        MarkdownFileDetailCache.store(detail, for: key)
        fileDetail = detail
    }
}

/// `data:` addresses already decoded, so a reused cell shows its content at once.
@MainActor
private enum MarkdownDataAddressCache {
    private final class Entry {
        let known: MarkdownAgentEmbedCardView.Known
        init(_ known: MarkdownAgentEmbedCardView.Known) { self.known = known }
    }

    private static let cache: NSCache<NSString, Entry> = {
        let cache = NSCache<NSString, Entry>()
        cache.countLimit = 24
        cache.totalCostLimit = 16 * 1024 * 1024
        return cache
    }()

    private static func key(_ address: String) -> NSString {
        "\(address.utf8.count)|\(address.hashValue)" as NSString
    }

    static func known(_ address: String) -> MarkdownAgentEmbedCardView.Known? {
        cache.object(forKey: key(address))?.known
    }

    static func keep(_ known: MarkdownAgentEmbedCardView.Known, for address: String) {
        cache.setObject(Entry(known), forKey: key(address), cost: address.utf8.count * 2)
    }
}

// MARK: - Picture

/// Checks the thumbnail cache on init, so a reused cell doesn't flash, and decodes a miss off the main thread.
internal struct InlineEmbedImageView: View {
    let cacheKey: String
    let binaryData: Data
    let name: String
    let onTap: () -> Void

    nonisolated private static let maxPixelSide: CGFloat = 960
    private static let maxHeight: CGFloat = 360

    @Environment(\.appLanguage) private var lang
    @State private var image: UIImage?
    @State private var didFail = false

    init(
        cacheKey: String,
        binaryData: Data,
        name: String,
        onTap: @escaping () -> Void
    ) {
        self.cacheKey = cacheKey
        self.binaryData = binaryData
        self.name = name
        self.onTap = onTap
        self._image = State(
            initialValue: AntigravityImageCache.cachedThumbnail(cacheKey: cacheKey, maxPixelSide: Self.maxPixelSide)
        )
    }

    private var heightKey: String { "pic|\(cacheKey)" }

    var body: some View {
        Group {
            if let image {
                let shape = RoundedRectangle(cornerRadius: PocketIonSpec.Corner.reply, style: .continuous)
                Button {
                    onTap()
                } label: {
                    MarkdownPictureLayout(maxWidth: image.size.width, maxHeight: Self.maxHeight) {
                        Image(uiImage: image)
                            .resizable()
                            .scaledToFit()
                            .clipShape(shape)
                            .contentShape(shape)
                    }
                }
                .buttonStyle(.pocketIonRow)
                .accessibilityLabel(lang.t("Preview image \(name)", "预览图片 \(name)"))
                .onGeometryChange(for: CGFloat.self) { proxy in
                    proxy.size.height
                } action: { [heightKey = heightKey] height in
                    InlineEmbedHeightCache.setHeight(height, for: heightKey)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else if didFail {
                MarkdownUnavailableRow(
                    name: name,
                    reason: PocketIonWords.couldnt(lang.t("open this picture", "打开这张图片"), lang),
                    onRetry: nil
                )
            } else {
                MarkdownLoadingSurface(name: name, height: InlineEmbedHeightCache.height(for: heightKey) ?? 96)
            }
        }
        .task(id: cacheKey) {
            let maxSide = Self.maxPixelSide
            if let hit = AntigravityImageCache.cachedThumbnail(cacheKey: cacheKey, maxPixelSide: maxSide) {
                image = hit
                didFail = false
                return
            }
            let data = binaryData
            let decoded = await Task.detached(priority: .userInitiated) {
                AntigravityImageCache.decodeDownsampledThumbnail(binaryData: data, maxPixelSide: maxSide)
            }.value
            guard !Task.isCancelled else { return }
            if let decoded {
                AntigravityImageCache.storeThumbnail(decoded, cacheKey: cacheKey, maxPixelSide: maxSide)
                image = decoded
                didFail = false
            } else {
                didFail = true
            }
        }
    }
}

// MARK: - Video and sound

/// Bounded `@MainActor` cache for extracted inline video poster frames and formatted durations
/// so scrolling back across video cards never re-writes multi-MB MP4s to `/tmp` or re-runs `AVAssetImageGenerator`.
@MainActor
private enum InlineVideoPosterCache {
    final class Entry: NSObject {
        let image: UIImage?
        let durationText: String?
        init(image: UIImage?, durationText: String?) {
            self.image = image
            self.durationText = durationText
        }
    }

    private static let cache: NSCache<NSString, Entry> = {
        let c = NSCache<NSString, Entry>()
        c.countLimit = 48
        c.totalCostLimit = 12 * 1024 * 1024
        return c
    }()

    static func entry(for key: String) -> Entry? {
        cache.object(forKey: key as NSString)
    }

    static func store(image: UIImage?, durationText: String?, for key: String) {
        let cost: Int = {
            guard let cg = image?.cgImage else { return 4_096 }
            return max(4_096, cg.bytesPerRow * cg.height)
        }()
        cache.setObject(Entry(image: image, durationText: durationText), forKey: key as NSString, cost: cost)
    }
}

/// The width of a video by its height. Kept apart from the pictures, which are few and leave when memory is short:
/// a video that comes back into view has its height at once.
@MainActor
private enum InlineVideoRatioCache {
    private static var ratios: [String: Double] = [:]
    private static var order: [String] = []
    private static let maxEntries = 128

    private static func key(_ address: String) -> String {
        address.utf8.count > 512 ? "\(address.utf8.count)|\(address.hashValue)" : address
    }

    static func ratio(for address: String) -> Double? { ratios[key(address)] }

    static func setRatio(_ ratio: Double, for address: String) {
        let key = key(address)
        if ratios.updateValue(ratio, forKey: key) == nil {
            order.append(key)
            if order.count > maxEntries { ratios.removeValue(forKey: order.removeFirst()) }
        }
    }
}

/// As wide as the reply, and as tall as the video's proportions say, within the limits of a page.
private struct InlineVideoLayout: Layout {
    let ratio: Double?
    let maxInlineHeight: Int
    /// Room for the caption, where one view stands for both.
    var below: CGFloat = 0

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions().width
        let height = InlineEmbedSizingPolicy.videoHeight(
            width: Double(width),
            aspectRatio: ratio,
            maxInlineHeight: maxInlineHeight
        )
        return CGSize(width: width, height: CGFloat(height) + below)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for subview in subviews { subview.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size)) }
    }
}

/// The video's first picture, Play in the middle and how long it is. Tapping opens the player.
internal struct InlineVideoPosterCardView: View {
    let title: String
    let address: String
    let maxInlineHeight: Int
    let binaryData: Data?
    let remoteURL: URL?
    let onTapPlay: () -> Void

    @Environment(\.appLanguage) private var lang
    @State private var posterImage: UIImage?
    @State private var durationText: String?
    @State private var ratio: Double?

    private var posterCacheKey: String {
        "\(title)|\(binaryData?.count ?? 0)|\(remoteURL?.absoluteString ?? "")"
    }

    init(
        title: String,
        address: String,
        maxInlineHeight: Int,
        binaryData: Data?,
        remoteURL: URL?,
        onTapPlay: @escaping () -> Void
    ) {
        self.title = title
        self.address = address
        self.maxInlineHeight = maxInlineHeight
        self.binaryData = binaryData
        self.remoteURL = remoteURL
        self.onTapPlay = onTapPlay
        let key = "\(title)|\(binaryData?.count ?? 0)|\(remoteURL?.absoluteString ?? "")"
        let cached = InlineVideoPosterCache.entry(for: key)
        self._posterImage = State(initialValue: cached?.image)
        self._durationText = State(initialValue: cached?.durationText)
        self._ratio = State(initialValue: InlineVideoRatioCache.ratio(for: address))
    }

    var body: some View {
        Button {
            onTapPlay()
        } label: {
            let shape = RoundedRectangle(cornerRadius: PocketIonSpec.Corner.reply, style: .continuous)
            InlineVideoLayout(ratio: ratio, maxInlineHeight: maxInlineHeight) { Color.black }
                .overlay {
                    if let posterImage {
                        Image(uiImage: posterImage)
                            .resizable()
                            .scaledToFill()
                    }
                }
                // Keeps Play and the time readable on a light picture.
                .overlay { Color.black.opacity(posterImage == nil ? 0 : 0.18) }
                .overlay {
                    Image(systemName: "play.fill")
                        .font(.system(size: 22))
                        .foregroundStyle(.white)
                        .offset(x: 1.5)
                        .frame(width: 52, height: 52)
                        .background(.white.opacity(0.18), in: Circle())
                }
                .overlay(alignment: .bottomTrailing) {
                    if let durationText {
                        Text(verbatim: durationText)
                            .pocketIonFont(.caption1)
                            .monospacedDigit()
                            .foregroundStyle(.white.opacity(0.85))
                            .padding(.trailing, PocketIonSpacing.s12)
                            .padding(.bottom, PocketIonSpacing.s12)
                    }
                }
                .clipShape(shape)
                .contentShape(shape)
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityLabel(lang.t("Play video \(title)", "播放视频 \(title)"))
        .accessibilityValue(durationText ?? "")
        .task(id: posterCacheKey) {
            let key = posterCacheKey
            ratio = InlineVideoRatioCache.ratio(for: address)
            if let cached = InlineVideoPosterCache.entry(for: key) {
                posterImage = cached.image
                durationText = cached.durationText
                return
            }
            let data = binaryData
            let url = remoteURL
            let hint = title
            let extracted = await Task.detached(priority: .utility) { () -> (UIImage?, String?) in
                var tempURL: URL?
                let assetURL: URL?
                if let url {
                    assetURL = url
                } else if let data, !data.isEmpty {
                    let ext = (hint as NSString).pathExtension.lowercased()
                    let safeExt = ["mp4", "mov", "m4v", "webm"].contains(ext) ? ext : "mp4"
                    let tmp = FileManager.default.temporaryDirectory
                        .appendingPathComponent("agy-thumb-\(UUID().uuidString).\(safeExt)")
                    if (try? data.write(to: tmp, options: .atomic)) != nil {
                        tempURL = tmp
                        assetURL = tmp
                    } else {
                        assetURL = nil
                    }
                } else {
                    assetURL = nil
                }
                defer {
                    if let tempURL { try? FileManager.default.removeItem(at: tempURL) }
                }
                guard let assetURL else { return (nil, nil) }
                let asset = AVURLAsset(url: assetURL)
                let durSec = (try? await asset.load(.duration)).map { CMTimeGetSeconds($0) }
                let formattedDur: String? = {
                    guard let s = durSec, s.isFinite && s > 0 else { return nil }
                    return PocketIonTime.clock(Int(s.rounded()))
                }()
                let generator = AVAssetImageGenerator(asset: asset)
                generator.appliesPreferredTrackTransform = true
                generator.maximumSize = CGSize(width: 720, height: 720)
                let cgImage = try? await generator.image(at: CMTime(seconds: 0.2, preferredTimescale: 600)).image
                return (cgImage.map(UIImage.init(cgImage:)), formattedDur)
            }.value
            guard !Task.isCancelled else { return }
            InlineVideoPosterCache.store(image: extracted.0, durationText: extracted.1, for: key)
            posterImage = extracted.0
            durationText = extracted.1
            // The picture is already turned the way it is seen.
            if let size = extracted.0?.size, size.width > 0, size.height > 0 {
                let seen = Double(size.width / size.height)
                InlineVideoRatioCache.setRatio(seen, for: address)
                ratio = seen
            }
        }
    }
}

/// A 60 pt surface: Play, bars that fill as it plays, the time.
internal struct InlineAudioPlayerCardView: View {
    let title: String
    let binaryData: Data?
    let remoteURL: URL?

    @Environment(\.appLanguage) private var lang
    @State private var player: AVPlayer? = nil
    @State private var tempFileURL: URL? = nil
    @State private var timeObserver: Any? = nil
    @State private var isPlaying: Bool = false
    @State private var currentTime: Double = 0
    @State private var duration: Double = 0

    private static let barHeights: [CGFloat] = [
        6, 10, 14, 9, 18, 22, 12, 8, 16, 20, 10, 14, 24,
        12, 8, 18, 14, 9, 20, 12, 7, 15, 10, 18, 8, 12
    ]

    private var progressFraction: Double {
        guard duration > 0 else { return 0 }
        return min(1, max(0, currentTime / duration))
    }

    private var displayedTimeText: String {
        let secs = isPlaying || currentTime > 0 ? currentTime : duration
        return PocketIonTime.clock(Int(secs.rounded()))
    }

    var body: some View {
        HStack(spacing: PocketIonSpacing.s12) {
            Button {
                togglePlayback()
            } label: {
                Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                    .offset(x: isPlaying ? 0 : 1)
                    .frame(width: 36, height: 36)
                    .background(AntigravityTheme.monochromeCTABackground, in: Circle())
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .padding(-4)
            .accessibilityLabel(
                isPlaying ? lang.t("Pause \(title)", "暂停 \(title)") : lang.t("Play \(title)", "播放 \(title)")
            )

            let played = Int((progressFraction * Double(Self.barHeights.count)).rounded())
            // ui-standard-allow: ios-space audio waveform bar pitch
            HStack(spacing: 3) {
                ForEach(Self.barHeights.indices, id: \.self) { index in
                    Capsule()
                        .fill(
                            index < played ? AntigravityTheme.inkReading : AntigravityTheme.inkUnplayed
                        )
                        .frame(width: 3, height: Self.barHeights[index])
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .clipped()
            .contentShape(Rectangle())
            .onTapGesture { togglePlayback() }
            .accessibilityHidden(true)

            Text(verbatim: displayedTimeText)
                .markdownText(.footnote)
                .monospacedDigit()
                .foregroundStyle(AntigravityTheme.inkMuted)
                .fixedSize()
        }
        .padding(.leading, PocketIonSpacing.s12)
        .padding(.trailing, PocketIonSpacing.s16)
        .frame(minHeight: 60)
        .markdownSurface()
        .onDisappear {
            teardownPlayer()
        }
    }

    private func togglePlayback() {
        if player == nil {
            preparePlayer()
        }
        guard let player else { return }
        if isPlaying {
            player.pause()
            isPlaying = false
        } else {
            if duration > 0 && currentTime >= duration - 0.1 {
                player.seek(to: .zero)
                currentTime = 0
            }
            player.play()
            isPlaying = true
        }
    }

    private func preparePlayer() {
        let itemURL: URL?
        if let remoteURL {
            itemURL = remoteURL
        } else if let binaryData, !binaryData.isEmpty {
            let ext = (title as NSString).pathExtension.lowercased()
            let safeExt = ["mp3", "wav", "m4a", "aac", "ogg", "caf"].contains(ext) ? ext : "m4a"
            let tmp = FileManager.default.temporaryDirectory
                .appendingPathComponent("agy-audio-\(UUID().uuidString).\(safeExt)")
            if (try? binaryData.write(to: tmp, options: .atomic)) != nil {
                tempFileURL = tmp
                itemURL = tmp
            } else {
                itemURL = nil
            }
        } else {
            itemURL = nil
        }
        guard let itemURL else { return }
        let newPlayer = AVPlayer(url: itemURL)
        player = newPlayer
        let interval = CMTime(seconds: 0.2, preferredTimescale: 600)
        timeObserver = newPlayer.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak newPlayer] time in
            Task { @MainActor in
                let cur = CMTimeGetSeconds(time)
                if cur.isFinite { currentTime = cur }
                if let dur = newPlayer?.currentItem?.duration {
                    let durSec = CMTimeGetSeconds(dur)
                    if durSec.isFinite && durSec > 0 {
                        duration = durSec
                        if cur >= durSec - 0.05 {
                            isPlaying = false
                        }
                    }
                }
            }
        }
    }

    private func teardownPlayer() {
        if let observer = timeObserver, let player {
            player.removeTimeObserver(observer)
        }
        timeObserver = nil
        player?.pause()
        player = nil
        isPlaying = false
        if let url = tempFileURL {
            try? FileManager.default.removeItem(at: url)
            tempFileURL = nil
        }
    }
}

private struct OptionalZoomDestinationModifier<SourceID: Hashable>: ViewModifier {
    let enabled: Bool
    let sourceID: SourceID
    let namespace: Namespace.ID

    @ViewBuilder
    func body(content: Content) -> some View {
        if enabled {
            content.pocketIonZoomTransitionDestination(sourceID: sourceID, in: namespace)
        } else {
            content
        }
    }
}
