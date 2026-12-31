import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif
#if canImport(WebKit)
import WebKit
#endif
#if canImport(AVKit)
import AVKit
#endif
#if canImport(AVFoundation)
import AVFoundation
#endif
#if canImport(PDFKit)
import PDFKit
#endif
#if canImport(QuickLook)
import QuickLook
#endif

// MARK: - Inline WebView Height & Offline Mermaid Render Caches (Smooth Chat Scrolling)

/// Bounded `@MainActor` cache of measured inline WebView heights so reused chat cells
/// mount at their exact height on Frame 0 instead of jumping from `260pt` during scroll.
@MainActor
internal enum InlineEmbedHeightCache {
    private static var storage: [String: CGFloat] = [:]
    private static var order: [String] = []
    private static let maxEntries = 128

    static func height(for key: String) -> CGFloat? {
        storage[key]
    }

    static func setHeight(_ height: CGFloat, for key: String) {
        guard height.isFinite && height >= 40 else { return }
        if storage[key] == nil {
            order.append(key)
            if order.count > maxEntries, let evicted = order.first {
                order.removeFirst()
                storage.removeValue(forKey: evicted)
            }
        }
        storage[key] = height
    }
}

/// Bounded `@MainActor` cache for wrapped HTML/SVG embed documents so `MarkdownAgentEmbedCardView.body`
/// re-evaluations never re-allocate or re-wrap large HTML payloads on the main thread.
@MainActor
internal enum WrappedEmbedHTMLCache {
    private struct Entry {
        let fingerprint: String
        let variant: Int
        let wrappedHTML: String
    }

    private static var entries: [Entry] = []
    private static let maxEntries = 48

    static func wrappedDocument(
        rawContent: String,
        isSVG: Bool,
        isDarkMode: Bool,
        scaleToFitWidth: Bool
    ) -> String {
        // Bounded O(1) fingerprint avoids full multi-MB string comparisons on SwiftUI re-renders.
        let variant = (isSVG ? 1 : 0) | (isDarkMode ? 2 : 0) | (scaleToFitWidth ? 4 : 0)
        let fingerprint = EmbedHtmlWrapper.contentFingerprint(rawContent)
        if let entry = entries.last(where: {
            $0.variant == variant && $0.fingerprint == fingerprint
        }) {
            return entry.wrappedHTML
        }
        let rendered = isSVG
            ? AntigravityEmbedHTMLWrapper.wrapSVG(rawContent, isDarkMode: isDarkMode, scaleToFitWidth: scaleToFitWidth)
            : AntigravityEmbedHTMLWrapper.wrapHTML(rawContent, isDarkMode: isDarkMode, scaleToFitWidth: scaleToFitWidth)
        let newEntry = Entry(fingerprint: fingerprint, variant: variant, wrappedHTML: rendered)
        entries = Array((entries + [newEntry]).suffix(maxEntries))
        return rendered
    }
}

/// A long file as text: split into blocks off the main thread and laid out lazily, both ways scrollable.
/// The rest of a file over 2 MB is read from the computer on request.
internal struct ProgressiveCodePreviewView: View {
    let text: String
    let hasMoreRemoteBytes: Bool
    let loadedByteCount: Int64
    let onLoadMoreRemote: (() async -> Bool)?

    private static let linesPerBlock = 60
    private static let firstPageLines = 300
    private static let localPageStepLines = 400

    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var blocks: [String] = []
    @State private var totalLines = 0
    @State private var visibleLineLimit = Self.firstPageLines
    @State private var isPreparing = true
    @State private var isLoadingRemoteMore = false
    @State private var remoteLoadFailed = false

    init(
        text: String,
        hasMoreRemoteBytes: Bool,
        loadedByteCount: Int64,
        onLoadMoreRemote: (() async -> Bool)? = nil
    ) {
        self.text = text
        self.hasMoreRemoteBytes = hasMoreRemoteBytes
        self.loadedByteCount = loadedByteCount
        self.onLoadMoreRemote = onLoadMoreRemote
    }

    private var visibleBlockCount: Int {
        guard !blocks.isEmpty else { return 0 }
        let needed = (visibleLineLimit + Self.linesPerBlock - 1) / Self.linesPerBlock
        return min(blocks.count, max(1, needed))
    }

    private var displayedLineCount: Int {
        min(totalLines, visibleBlockCount * Self.linesPerBlock)
    }

    private var hasMoreLocalLines: Bool {
        displayedLineCount < totalLines
    }

    var body: some View {
        let metrics = MarkdownTextStyle.code.metrics(at: textSize)
        VStack(alignment: .leading, spacing: 0) {
            if isPreparing && blocks.isEmpty {
                PocketIonRingSpinner(
                    size: PocketIonSpec.Ring.alone,
                    tint: AntigravityTheme.inkSecondary,
                    label: PocketIonWords.loading(lang.t("the text", "文本"), lang)
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView([.vertical, .horizontal]) {
                    LazyVStack(alignment: .leading, spacing: metrics.lineSpacing) {
                        ForEach(0..<visibleBlockCount, id: \.self) { index in
                            Text(verbatim: blocks[index])
                                .font(metrics.font)
                                .lineSpacing(metrics.lineSpacing)
                                .foregroundStyle(AntigravityTheme.inkLabel)
                                .fixedSize(horizontal: true, vertical: false)
                                .textSelection(.enabled)
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, TopBarPolicy.contentTop())
                    .padding(.bottom, PocketIonSpacing.s16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            if !isPreparing && (hasMoreLocalLines || hasMoreRemoteBytes || remoteLoadFailed) {
                footer
            }
        }
        .task(id: text.utf8.count) {
            let source = text
            let linesPerBlock = Self.linesPerBlock
            isPreparing = blocks.isEmpty
            let result = await Task.detached(priority: .userInitiated) {
                Self.buildBlocks(from: source, linesPerBlock: linesPerBlock)
            }.value
            guard !Task.isCancelled else { return }
            blocks = result.blocks
            totalLines = result.totalLines
            isPreparing = false
        }
    }

    private var footer: some View {
        VStack(alignment: .leading, spacing: 0) {
            Rectangle()
                .fill(AntigravityTheme.glassHairline)
                .frame(height: 1)
            HStack(spacing: PocketIonSpacing.s16) {
                Text(footerText)
                    .markdownText(.footnote)
                    .monospacedDigit()
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if hasMoreLocalLines, !isLoadingRemoteMore {
                    EmbedFooterButton(title: lang.t("Load more", "加载更多")) {
                        visibleLineLimit += Self.localPageStepLines
                    }
                    if totalLines - displayedLineCount > Self.localPageStepLines {
                        EmbedFooterButton(title: lang.t("Show all", "显示全部")) {
                            visibleLineLimit = totalLines
                        }
                    }
                } else if isLoadingRemoteMore || hasMoreRemoteBytes, onLoadMoreRemote != nil {
                    EmbedFooterButton(
                        title: remoteLoadFailed ? PocketIonWords.retry(lang) : lang.t("Load more", "加载更多"),
                        isLoading: isLoadingRemoteMore,
                        action: loadMoreRemote
                    )
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
        }
    }

    private var footerText: String {
        if remoteLoadFailed {
            return PocketIonWords.couldnt(lang.t("load the rest", "加载其余部分"), lang)
        }
        if hasMoreRemoteBytes {
            let size = ByteCountFormatter.string(fromByteCount: max(0, loadedByteCount), countStyle: .file)
            return lang.t(
                "Lines 1–\(displayedLineCount) of \(totalLines)+, \(size) so far",
                "第 1–\(displayedLineCount) 行，共 \(totalLines)+ 行，已加载 \(size)"
            )
        }
        return lang.t(
            "Lines 1–\(displayedLineCount) of \(totalLines)",
            "第 1–\(displayedLineCount) 行，共 \(totalLines) 行"
        )
    }

    private func loadMoreRemote() {
        guard !isLoadingRemoteMore, let onLoadMoreRemote else { return }
        isLoadingRemoteMore = true
        Task {
            let didLoad = await onLoadMoreRemote()
            isLoadingRemoteMore = false
            remoteLoadFailed = !didLoad
            if didLoad {
                visibleLineLimit += Self.localPageStepLines
            }
        }
    }

    nonisolated private static func buildBlocks(
        from text: String,
        linesPerBlock: Int
    ) -> (blocks: [String], totalLines: Int) {
        guard !text.isEmpty else { return ([], 0) }
        let lines = text.split(separator: "\n", omittingEmptySubsequences: false)
        var blocks: [String] = []
        blocks.reserveCapacity((lines.count + linesPerBlock - 1) / linesPerBlock)
        var start = 0
        while start < lines.count {
            let end = min(lines.count, start + linesPerBlock)
            blocks.append(lines[start..<end].joined(separator: "\n"))
            start = end
        }
        return (blocks, lines.count)
    }
}

/// `Load more`, `Show all` and `Retry` under a long file.
private struct EmbedFooterButton: View {
    let title: String
    var isLoading = false
    let action: () -> Void

    @State private var showsRing = false

    var body: some View {
        Button {
            guard WorkingButton.takesTaps(isEnabled: true, isWorking: isLoading) else { return }
            action()
        } label: {
            PocketIonWorkingLabel(showsRing: showsRing, tint: AntigravityTheme.accentPeriwinkle) {
                Text(verbatim: title)
                    .markdownText(.cell, weight: .medium)
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .fixedSize()
            }
            .frame(minWidth: 44, minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .pocketIonWorking(isLoading, showsRing: $showsRing)
        .accessibilityLabel(title)
    }
}

// MARK: - A page or a file on its own screen

internal struct EmbedFullScreenModalView: View {
    let title: String
    let src: String
    let store: AntigravitySessionStore?

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.dismiss) private var dismiss
    @State private var resource: ResolvedEmbedResource?
    @State private var isLoading: Bool
    /// Set if the sign-in was the reason why there is nothing.
    @State private var refusal: EmbedSignInRefusal?
    @State private var showsSource = false
    @State private var shared: SharedFile?

    private struct SharedFile: Identifiable {
        let id = UUID()
        let items: [Any]
        /// Holds a copy of the file under its own name until the share sheet closes.
        let directory: URL?
    }

    init(title: String, src: String, resolved: ResolvedEmbedResource?, store: AntigravitySessionStore? = nil) {
        self.title = title
        self.src = src
        self.store = store
        self._resource = State(initialValue: resolved)
        self._isLoading = State(initialValue: resolved == nil && store != nil)
    }

    private var isOnlyOnComputer: Bool {
        !src.isDataAddress
            && (MarkdownEmbedKind.detect(from: src) == .sidecar
                || MarkdownDesktopOnlyLinkKind.detect(destination: src, label: nil) != nil)
    }

    private var isPage: Bool {
        guard let resource else { return false }
        return (resource.isHTML || resource.isSVG) && resource.textContent != nil
    }

    /// A page has things of its own to drag, swipe and draw with one finger.
    private var isWebPageShown: Bool {
        guard let resource, !showsSource else { return false }
        if isPage { return true }
        return resource.source == .directNetwork && !resource.isVideo && !resource.isAudio
    }

    /// "HTML · MacBook Pro"
    private var subtitle: String {
        if src.isWebAddress { return URL(string: src)?.host() ?? "" }
        let type = MarkdownFileDetail.typeName(of: src, language: lang)
        guard !src.isDataAddress, let computer = MarkdownHostNotice.computerName(store) else { return type }
        return type + " · " + computer
    }

    var body: some View {
        if let designArtifact = DesignCanvasSessionController.detect(
            path: src,
            title: title,
            contentHint: resource?.textContent
        ) {
            DesignCanvasModalView(
                descriptor: designArtifact,
                store: store,
                initialResolved: resource
            )
        } else if let resource, resource.isImage, let data = resource.binaryData {
            FullScreenImagePreviewSheet(
                items: [
                    ImagePreviewItem(
                        id: "embed-img-\(src)",
                        title: title,
                        mimeType: resource.mimeType,
                        binaryData: data,
                        hostResourceURI: src
                    )
                ],
                initialIndex: 0,
                store: store
            )
        } else {
            PocketIonFullScreenFrame(
                title: title,
                subtitle: subtitle,
                standsBelowBar: isWebPageShown,
                swipeToClose: isWebPageShown ? .bar : .everywhere,
                closeIdentifier: "embed-fullscreen-done",
                shareIdentifier: "embed-fullscreen-share",
                onShare: nil,
                menu: { if resource != nil { moreMenu } },
                content: { content }
            )
            .sheet(item: $shared) { file in
                MarkdownShareSheet(items: file.items)
                    .ignoresSafeArea()
                    .onDisappear {
                        if let directory = file.directory { try? FileManager.default.removeItem(at: directory) }
                    }
            }
            .task { await load() }
            .antigravityDuoSheetBehavior(disableVerticalBar: true, placement: .centered)
        }
    }

    private var moreMenu: some View {
        Menu {
            if resource != nil {
                Button {
                    share()
                } label: {
                    Label(lang.t("Share", "分享"), systemImage: "square.and.arrow.up")
                }
                .accessibilityIdentifier("embed-fullscreen-share")
            }
            if isPage {
                Button {
                    showsSource.toggle()
                } label: {
                    Label(
                        showsSource ? lang.t("View page", "查看页面") : lang.t("View source", "查看源码"),
                        systemImage: showsSource ? "eye" : "chevron.left.forwardslash.chevron.right"
                    )
                }
            }
            if let text = resource?.textContent, !text.isEmpty {
                Button {
                    MarkdownClipboardHelper.copyText(text)
                } label: {
                    Label(isPage ? lang.t("Copy source", "复制源码") : lang.t("Copy text", "复制文本"), systemImage: "doc.on.doc")
                }
            }
            if !src.isEmpty, !src.isDataAddress {
                Button {
                    MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(src))
                } label: {
                    Label(lang.t("Copy path", "复制路径"), systemImage: "link")
                }
            }
            if let store, !src.isEmpty {
                Button {
                    dismiss()
                    Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(320))
                        store.presentedSheet = .syncToNotebookLM(preselectedArtifactPath: src, openSavedNoteDirectly: false)
                    }
                } label: {
                    Label(
                        PocketIonWords.syncTo(PocketIonWords.notebookApp(lang), lang),
                        systemImage: "book.closed"
                    )
                }
                .accessibilityIdentifier("embed-sync-notebooklm")
            }
        } label: {
            PocketIonPageBarButtonFace(systemImage: "ellipsis")
        }
        .accessibilityLabel(PocketIonWords.moreOptions(lang))
        .accessibilityIdentifier("embed-fullscreen-more")
    }

    @ViewBuilder
    private var content: some View {
        if let resource {
            opened(resource)
        } else if isOnlyOnComputer {
            notice(MarkdownUnavailableRow(
                name: title,
                reason: lang.t("Opens on your computer only", "只能在电脑上打开"),
                onRetry: nil
            ))
        } else if isLoading {
            PocketIonRingSpinner(
                size: PocketIonSpec.Ring.alone,
                tint: AntigravityTheme.inkSecondary,
                label: PocketIonWords.loading(title, lang)
            )
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            notice(MarkdownUnavailableRow(
                name: title,
                reason: MarkdownHostNotice.reason(store: store, language: lang, refusal: refusal),
                onRetry: store == nil ? nil : { Task { await load() } }
            ))
        }
    }

    private func notice(_ row: some View) -> some View {
        row
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, TopBarPolicy.contentTop())
    }

    @ViewBuilder
    private func opened(_ resource: ResolvedEmbedResource) -> some View {
        let remoteURL = resource.source == .directNetwork ? URL(string: resource.uri) : nil
        if showsSource, let text = resource.textContent, !text.isEmpty {
            source(text, of: resource)
        } else if isPage, let html = resource.textContent {
            VStack(spacing: 0) {
                Rectangle()
                    .fill(AntigravityTheme.glassHairline)
                    .frame(height: 1)
                SandboxedHTMLWidgetWebView(
                    htmlContent: WrappedEmbedHTMLCache.wrappedDocument(
                        rawContent: html,
                        isSVG: resource.isSVG,
                        isDarkMode: colorScheme == .dark,
                        scaleToFitWidth: false
                    ),
                    remoteURL: nil,
                    entrySourceURI: resource.uri,
                    store: store,
                    allowInternalScroll: true,
                    isDarkMode: colorScheme == .dark,
                    measuredHeight: .constant(0)
                )
            }
            .ignoresSafeArea(edges: .bottom)
        } else if resource.isVideo, resource.binaryData != nil || remoteURL != nil {
            let cleanFileName = ResolvedEmbedResource.fileName(for: src)
            SandboxedVideoPlayerView(
                binaryData: resource.binaryData,
                remoteURL: remoteURL,
                fileNameHint: cleanFileName.isEmpty ? title : cleanFileName
            )
            .background(Color.black)
            .padding(.top, TopBarPolicy.contentTop())
        } else if resource.isAudio, resource.binaryData != nil || remoteURL != nil {
            notice(InlineAudioPlayerCardView(title: title, binaryData: resource.binaryData, remoteURL: remoteURL))
        } else if let remoteURL {
            VStack(spacing: 0) {
                Rectangle()
                    .fill(AntigravityTheme.glassHairline)
                    .frame(height: 1)
                SandboxedHTMLWidgetWebView(
                    htmlContent: nil,
                    remoteURL: remoteURL,
                    allowInternalScroll: true,
                    isDarkMode: colorScheme == .dark,
                    measuredHeight: .constant(0)
                )
            }
            .ignoresSafeArea(edges: .bottom)
        } else if resource.isPDF, let data = resource.binaryData {
            SandboxedPDFPreviewView(data: data)
                .padding(.top, TopBarPolicy.contentTop())
                .ignoresSafeArea(edges: .bottom)
        } else if resource.isDocument, let data = resource.binaryData, !data.isEmpty {
            notice(
                QuickLookDocumentLauncher(
                    data: data,
                    fileName: ResolvedEmbedResource.shareableFileName(
                        for: src,
                        mimeType: resource.mimeType,
                        fallbackTitle: title
                    )
                ) {
                    MarkdownSurfaceRow(
                        title: title,
                        subtitle: MarkdownFileDetail.typeName(of: src, language: lang) + " · "
                            + MarkdownFileDetail.bytes(data.count).text(lang),
                        icon: {
                            Image(systemName: "doc.fill")
                                .font(.system(size: 20))
                                .foregroundStyle(PocketIonAccentSlot.ionBlue.glyphColor)
                        },
                        trailing: { MarkdownRowChevron() }
                    )
                }
                .markdownSurface()
            )
        } else if let text = resource.textContent, !text.isEmpty {
            if resource.isMermaid {
                ScrollView {
                    MarkdownMermaidCardView(source: text)
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.top, TopBarPolicy.contentTop())
                }
            } else if MarkdownEmbedKind.detect(from: src) == .markdown {
                AntigravityMarkdownDocumentView(
                    markdown: text,
                    variant: .assistant,
                    store: store,
                    horizontalPadding: 16,
                    topInset: TopBarPolicy.contentTop(),
                    bottomInset: 24
                )
            } else {
                source(text, of: resource)
            }
        } else {
            notice(MarkdownUnavailableRow(
                name: title,
                reason: lang.t("This file can’t be shown here", "这个文件无法在这里显示"),
                onRetry: nil
            ))
        }
    }

    private func source(_ text: String, of resource: ResolvedEmbedResource) -> some View {
        ProgressiveCodePreviewView(
            text: text,
            hasMoreRemoteBytes: resource.hasMoreRemoteBytes,
            loadedByteCount: Int64(resource.nextByteOffset ?? Int64(text.utf8.count)),
            onLoadMoreRemote: store == nil ? nil : {
                guard let store, let current = self.resource, current.hasMoreRemoteBytes,
                      let longer = await store.loadMoreEmbedResource(for: current)
                else { return false }
                self.resource = longer
                return true
            }
        )
    }

    private func load() async {
        guard resource == nil, let store, !isOnlyOnComputer else { return }
        isLoading = true
        let fetched: ResolvedEmbedResource?
        var refused: EmbedSignInRefusal?
        do {
            fetched = try await store.loadEmbedResource(uri: src)
        } catch {
            fetched = nil
            refused = error as? EmbedSignInRefusal
        }
        guard !Task.isCancelled else { return }
        refusal = refused
        resource = fetched
        isLoading = false
    }

    /// A file goes out as a file with its own name, an address as an address.
    private func share() {
        guard let resource else { return }
        if resource.source == .directNetwork, let url = URL(string: resource.uri) {
            shared = SharedFile(items: [url], directory: nil)
            return
        }
        let text = resource.textContent
        let bytes = resource.binaryData
        guard text?.isEmpty == false || bytes?.isEmpty == false else { return }
        let name = ResolvedEmbedResource.shareableFileName(
            for: src,
            mimeType: resource.mimeType,
            fallbackTitle: title
        )
        Task {
            let directory = await Task.detached(priority: .userInitiated) { () -> URL? in
                let directory = FileManager.default.temporaryDirectory
                    .appendingPathComponent("agy-share-\(UUID().uuidString)", isDirectory: true)
                do {
                    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
                    let data = bytes ?? Data((text ?? "").utf8)
                    try data.write(
                        to: directory.appendingPathComponent(name),
                        options: [.atomic, .completeFileProtection]
                    )
                    return directory
                } catch {
                    try? FileManager.default.removeItem(at: directory)
                    return nil
                }
            }.value
            if let directory {
                shared = SharedFile(items: [directory.appendingPathComponent(name)], directory: directory)
            } else if let text {
                shared = SharedFile(items: [text], directory: nil)
            }
        }
    }
}

extension View {
    /// Shows the file that a link in the conversation names. It opens over the whole screen, like everything you look at
    /// closely, and not in a sheet: a toast waits behind a sheet.
    func remoteArtifactCover(uri: Binding<String?>, store: AntigravitySessionStore?) -> some View {
        fullScreenCover(
            item: Binding(
                get: { uri.wrappedValue.map(RemoteArtifact.init) },
                set: { uri.wrappedValue = $0?.id }
            )
        ) { artifact in
            RemoteArtifactView(uri: artifact.id, store: store)
        }
        .pocketIonCoverFadesUnderReduceMotion(value: uri.wrappedValue)
    }
}

private struct RemoteArtifact: Identifiable {
    /// Where the file is.
    let id: String
}

/// A file named in the conversation, opened from a link.
private struct RemoteArtifactView: View {
    let uri: String
    let store: AntigravitySessionStore?

    private var title: String {
        let fileName = uri.isWebAddress || uri.isDataAddress ? "" : ResolvedEmbedResource.fileName(for: uri)
        return fileName.isEmpty ? AntigravityMarkdownParser.humanReadableEmbedTitle(src: uri) : fileName
    }

    var body: some View {
        EmbedFullScreenModalView(title: title, src: uri, resolved: store?.cachedEmbedResource(for: uri), store: store)
    }
}

/// Injects adaptive Light/Dark Antigravity theme CSS variables, responsive mobile viewport meta,
/// and inline height or full-screen mobile scroll bridges into agent-generated HTML/SVG widgets.
internal enum AntigravityEmbedHTMLWrapper {
    static func layoutBridgeScript(scaleToFitWidth: Bool) -> String {
        scaleToFitWidth
            ? EmbedHtmlWrapper.inlineLayoutBridgeScript(scaleToFitWidth: true)
            : EmbedHtmlWrapper.fullScreenMobileAdaptScript()
    }

    static let pageColorScript = EmbedHtmlWrapper.pageColorScript

    /// The `rgb()` or `rgba()` the page answers with. `nil` for a page that shows through, and for anything else.
    static func pageColor(fromCSS css: String) -> Color? {
        let parts = css.split(whereSeparator: { !$0.isNumber && $0 != "." }).compactMap { Double($0) }
        guard css.hasPrefix("rgb"), parts.count == 3 || (parts.count == 4 && parts[3] == 1) else { return nil }
        // ui-standard-allow: ios-color what the page itself is painted with, not a colour of the app
        return Color(red: parts[0] / 255, green: parts[1] / 255, blue: parts[2] / 255)
    }

    static func wrapHTML(_ rawHTML: String, isDarkMode: Bool = true, scaleToFitWidth: Bool = false) -> String {
        EmbedHtmlWrapper.wrapHTML(rawHTML, isDarkMode: isDarkMode, scaleToFitWidth: scaleToFitWidth)
    }

    static func wrapSVG(_ rawSVG: String, isDarkMode: Bool = true, scaleToFitWidth: Bool = false) -> String {
        EmbedHtmlWrapper.wrapSVG(rawSVG, isDarkMode: isDarkMode, scaleToFitWidth: scaleToFitWidth)
    }

    /// Prepends a strict `<meta http-equiv="Content-Security-Policy">` tag right inside `<head>`
    /// when a host-backed subresource proxy session is active.
    static func injectSandboxCSP(_ csp: String, into html: String) -> String {
        let escaped = csp.replacingOccurrences(of: "\"", with: "&quot;")
        let meta = "<meta http-equiv=\"Content-Security-Policy\" content=\"\(escaped)\">"
        if let headRange = html.range(of: "<head>", options: .caseInsensitive) {
            var out = html
            out.insert(contentsOf: "\n" + meta + "\n", at: headRange.upperBound)
            return out
        }
        return meta + "\n" + html
    }
}

#if canImport(PDFKit) && canImport(UIKit)
internal struct SandboxedPDFPreviewView: UIViewRepresentable {
    let data: Data

    func makeUIView(context: Context) -> PDFView {
        let view = PDFView()
        view.autoScales = true
        view.displayMode = .singlePageContinuous
        view.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        view.document = PDFDocument(data: data)
        return view
    }

    func updateUIView(_ uiView: PDFView, context: Context) {
        if uiView.document == nil {
            uiView.document = PDFDocument(data: data)
        }
    }
}
#endif

#if canImport(AVKit) && canImport(UIKit)
/// The system's player, over and over from the moment it opens. It pauses with the app and is gone when it closes.
internal struct SandboxedVideoPlayerView: View {
    let binaryData: Data?
    let remoteURL: URL?
    let fileNameHint: String

    @State private var player: AVPlayer? = nil
    @State private var tempFileURL: URL? = nil
    @Environment(\.appLanguage) private var lang

    var body: some View {
        // One view that stays, unlike a Group: what comes and goes in it must not count as closing.
        ZStack {
            if let player {
                VideoPlayer(player: player)
            } else {
                PocketIonRingSpinner(size: PocketIonSpec.Ring.alone, label: PocketIonWords.loading(fileNameHint, lang))
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .task { await open() }
        .onDisappear {
            player?.pause()
            player = nil
            if let url = tempFileURL {
                try? FileManager.default.removeItem(at: url)
                tempFileURL = nil
            }
        }
        .onReceive(
            NotificationCenter.default.publisher(for: AVPlayerItem.didPlayToEndTimeNotification)
                .receive(on: DispatchQueue.main)
        ) { ended in
            guard let player, let item = player.currentItem, ended.object as? AVPlayerItem === item else { return }
            player.seek(to: .zero)
            player.play()
        }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification)) { _ in
            player?.pause()
        }
    }

    private func open() async {
        guard player == nil else { return }
        if let remoteURL {
            play(remoteURL)
            return
        }
        guard let binaryData, !binaryData.isEmpty else { return }
        let cleanHint = ResolvedEmbedResource.sanitizeShareFileName(fileNameHint)
        let ext = ((cleanHint.isEmpty ? fileNameHint : cleanHint) as NSString).pathExtension.lowercased()
        let safeExt = ["mp4", "mov", "m4v", "webm", "mp3", "wav", "m4a", "aac", "ogg"].contains(ext) ? ext : "mp4"
        let tempURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("agy-video-\(UUID().uuidString).\(safeExt)")
        let isWritten = await Task.detached(priority: .userInitiated) {
            (try? binaryData.write(to: tempURL, options: .atomic)) != nil
        }.value
        guard isWritten else { return }
        // Closed in the meantime: nobody else would remove the file.
        guard !Task.isCancelled else {
            try? FileManager.default.removeItem(at: tempURL)
            return
        }
        tempFileURL = tempURL
        play(tempURL)
    }

    private func play(_ url: URL) {
        let player = AVPlayer(url: url)
        self.player = player
        player.play()
    }
}
#endif

#if canImport(QuickLook) && canImport(UIKit)
/// Opens Office / iWork documents in the system QuickLook viewer (sandboxed, read-only, no macros or scripts).
/// The bytes are written to a per-preview temp directory with complete file protection and removed on dismiss.
internal struct QuickLookDocumentLauncher<Label: View>: View {
    let data: Data
    let fileName: String
    @ViewBuilder let label: Label

    @Environment(\.appLanguage) private var lang
    @State private var previewURL: URL? = nil
    @State private var tempDirectory: URL? = nil
    @State private var didFail: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button {
                openPreview()
            } label: {
                label
            }
            .buttonStyle(.pocketIonRow)
            if didFail {
                Text(PocketIonWords.couldnt(lang.t("open the document", "打开文档"), lang))
                    .markdownText(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.leading, MarkdownSurfaceMetrics.separatorInset)
                    .padding(.bottom, PocketIonSpacing.s12)
            }
        }
        .quickLookPreview($previewURL)
        .onChange(of: previewURL) { _, newValue in
            if newValue == nil { removeTempDirectory() }
        }
    }

    private func openPreview() {
        removeTempDirectory()
        didFail = false
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("agy-doc-\(UUID().uuidString)", isDirectory: true)
        // QuickLook picks the renderer from the extension, so keep the original (sanitized) file name.
        let safeName = ResolvedEmbedResource.sanitizeShareFileName(fileName)
        let url = dir.appendingPathComponent(safeName.isEmpty || safeName.hasPrefix(".") ? "document\(safeName)" : safeName)
        do {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            try data.write(to: url, options: [.atomic, .completeFileProtection])
            tempDirectory = dir
            previewURL = url
        } catch {
            try? FileManager.default.removeItem(at: dir)
            didFail = true
        }
    }

    private func removeTempDirectory() {
        if let dir = tempDirectory {
            try? FileManager.default.removeItem(at: dir)
        }
        tempDirectory = nil
    }
}
#endif

#if canImport(WebKit) && canImport(UIKit)
/// In-process `WKURLSchemeHandler` router for PocketIon's same-origin HTML subresource proxy.
///
/// Serves both the entry HTML document and validated relative subresources (`styles.css`, `app.js`,
/// local images/fonts/audio) over `pocketion-embed://<random-token>/...` by routing cache-missed
/// assets through the frozen preview session's `AntigravitySessionStore.loadEmbedResource`.
@MainActor
internal final class EmbedSubresourceSchemeRouter: NSObject, WKURLSchemeHandler {
    static let shared = EmbedSubresourceSchemeRouter()

    private struct CachedResponse {
        let statusCode: Int
        let mimeType: String
        let data: Data
    }

    @MainActor
    private final class PreviewSession {
        let token: String
        let jail: EmbedSubresourceProxyPolicy.SubresourceJail
        let entryPath: String
        let entryHTMLData: Data
        let virtualOrigin: String
        let cspHeader: String
        let fetchResource: @MainActor (String) async -> ResolvedEmbedResource?

        var cache: [String: CachedResponse] = [:]
        var inFlightByPath: [String: Task<CachedResponse, Never>] = [:]
        var uniqueFetchedPaths: Set<String> = []
        var totalBytesServed: Int64 = 0
        var activeRpcCount: Int = 0
        var waitingContinuations: [CheckedContinuation<Void, Never>] = []
        var isRevoked: Bool = false

        init(
            token: String,
            jail: EmbedSubresourceProxyPolicy.SubresourceJail,
            entryPath: String,
            entryHTMLData: Data,
            virtualOrigin: String,
            cspHeader: String,
            fetchResource: @escaping @MainActor (String) async -> ResolvedEmbedResource?
        ) {
            self.token = token
            self.jail = jail
            self.entryPath = entryPath
            self.entryHTMLData = entryHTMLData
            self.virtualOrigin = virtualOrigin
            self.cspHeader = cspHeader
            self.fetchResource = fetchResource
        }

        func acquireRpcSlot() async {
            while activeRpcCount >= EmbedSubresourceProxyPolicy.maxConcurrentRequestsPerSession && !isRevoked {
                await withCheckedContinuation { continuation in
                    waitingContinuations.append(continuation)
                }
            }
            activeRpcCount += 1
        }

        func releaseRpcSlot() {
            activeRpcCount = max(0, activeRpcCount - 1)
            if !waitingContinuations.isEmpty {
                let next = waitingContinuations.removeFirst()
                next.resume()
            }
        }

        func revoke() {
            isRevoked = true
            let pending = inFlightByPath.values
            inFlightByPath.removeAll()
            for task in pending { task.cancel() }
            let waiters = waitingContinuations
            waitingContinuations.removeAll()
            for waiter in waiters { waiter.resume() }
        }
    }

    private var sessions: [String: PreviewSession] = [:]
    private var activeTasks: [ObjectIdentifier: Task<Void, Never>] = [:]

    private override init() {
        super.init()
    }

    /// Registers a new isolated preview session and returns its `(token, entryURL)`.
    func registerSession(
        wrappedHTML: String,
        jail: EmbedSubresourceProxyPolicy.SubresourceJail,
        store: AntigravitySessionStore
    ) -> (token: String, entryURL: URL)? {
        let token = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
        guard let entryURL = EmbedSubresourceProxyPolicy.buildIOSEntryURL(token: token, jail: jail) else {
            return nil
        }
        let virtualOrigin = "\(EmbedSubresourceProxyPolicy.iosScheme)://\(token)"
        let csp = EmbedSubresourceProxyPolicy.buildSandboxCSP(virtualOrigin: virtualOrigin)
        let securedHTML = AntigravityEmbedHTMLWrapper.injectSandboxCSP(csp, into: wrappedHTML)
        let entryPath = EmbedSubresourceProxyPolicy.buildEntryPath(jail: jail)
        // Freeze host & conversation scope at registration so switching hosts never leaks across boundaries.
        let boundHostID = store.activeHost.id
        let boundCascadeID = store.activeCascadeId
        let fetcher: @MainActor (String) async -> ResolvedEmbedResource? = { [weak store] hostURI in
            guard let store, store.activeHost.id == boundHostID else { return nil }
            return try? await store.loadEmbedResource(uri: hostURI, cascadeId: boundCascadeID)
        }
        let session = PreviewSession(
            token: token,
            jail: jail,
            entryPath: entryPath,
            entryHTMLData: Data(securedHTML.utf8),
            virtualOrigin: virtualOrigin,
            cspHeader: csp,
            fetchResource: fetcher
        )
        sessions[token] = session
        return (token, entryURL)
    }

    /// Immediately revokes a preview session and cancels all in-flight RPC tasks.
    func unregisterSession(token: String) {
        if let session = sessions.removeValue(forKey: token) {
            session.revoke()
        }
    }

    /// Extracts the raw, undecoded path segment from a `pocketion-embed://<host><rawPath>` URL string
    /// so `EmbedSubresourceProxyPolicy.resolveRequest` sees double-encoding (`%25`) and `..` verbatim.
    private static func extractRawPath(from url: URL) -> String {
        let abs = url.absoluteString
        let noFrag = abs.split(separator: "#", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) ?? abs
        let noQuery = noFrag.split(separator: "?", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) ?? noFrag
        guard let schemeSep = noQuery.range(of: "://") else { return url.path }
        let afterScheme = noQuery[schemeSep.upperBound...]
        guard let slashIdx = afterScheme.firstIndex(of: "/") else { return "/" }
        return String(afterScheme[slashIdx...])
    }

    func webView(_ webView: WKWebView, start urlSchemeTask: any WKURLSchemeTask) {
        guard let requestURL = urlSchemeTask.request.url,
              (requestURL.scheme ?? "").lowercased() == EmbedSubresourceProxyPolicy.iosScheme,
              let token = requestURL.host?.lowercased(),
              let session = sessions[token],
              !session.isRevoked else {
            finishImmediately(
                task: urlSchemeTask,
                url: urlSchemeTask.request.url ?? URL(string: "\(EmbedSubresourceProxyPolicy.iosScheme)://invalid/")!,
                statusCode: 403,
                mimeType: "text/plain; charset=utf-8",
                data: Data(),
                extraHeaders: [:]
            )
            return
        }

        let rawPath = Self.extractRawPath(from: requestURL)
        // Serve the main entry HTML document directly from memory with strict CSP headers.
        if rawPath == session.entryPath {
            finishImmediately(
                task: urlSchemeTask,
                url: requestURL,
                statusCode: 200,
                mimeType: "text/html; charset=utf-8",
                data: session.entryHTMLData,
                extraHeaders: [
                    "Content-Security-Policy": session.cspHeader,
                    "Cache-Control": "no-store",
                ]
            )
            return
        }

        let resolution = EmbedSubresourceProxyPolicy.resolveRequest(jail: session.jail, rawRequestPath: rawPath)
        switch resolution {
        case .blocked(_, let statusCode):
            finishImmediately(
                task: urlSchemeTask,
                url: requestURL,
                statusCode: statusCode,
                mimeType: "text/plain; charset=utf-8",
                data: Data(),
                extraHeaders: [:]
            )
            return

        case .allowed(let hostURI, _, let relativePath, let mimeType, _):
            if let cached = session.cache[relativePath] {
                finishImmediately(
                    task: urlSchemeTask,
                    url: requestURL,
                    statusCode: cached.statusCode,
                    mimeType: cached.mimeType,
                    data: cached.data,
                    extraHeaders: [
                        "Access-Control-Allow-Origin": session.virtualOrigin,
                        "Cache-Control": "private, max-age=300",
                    ]
                )
                return
            }

            let taskID = ObjectIdentifier(urlSchemeTask)
            let runner = Task { @MainActor [weak self, weak session] in
                guard let self, let session, !session.isRevoked else { return }
                let result = await self.fetchSubresource(
                    session: session,
                    hostURI: hostURI,
                    relativePath: relativePath,
                    mimeType: mimeType
                )
                guard !Task.isCancelled, self.activeTasks.removeValue(forKey: taskID) != nil else { return }
                self.finishImmediately(
                    task: urlSchemeTask,
                    url: requestURL,
                    statusCode: result.statusCode,
                    mimeType: result.mimeType,
                    data: result.data,
                    extraHeaders: [
                        "Access-Control-Allow-Origin": session.virtualOrigin,
                        "Cache-Control": result.statusCode == 200 ? "private, max-age=300" : "no-store",
                    ]
                )
            }
            activeTasks[taskID] = runner
        }
    }

    func webView(_ webView: WKWebView, stop urlSchemeTask: any WKURLSchemeTask) {
        let taskID = ObjectIdentifier(urlSchemeTask)
        if let running = activeTasks.removeValue(forKey: taskID) {
            running.cancel()
        }
    }

    private func fetchSubresource(
        session: PreviewSession,
        hostURI: String,
        relativePath: String,
        mimeType: String
    ) async -> CachedResponse {
        if let cached = session.cache[relativePath] {
            return cached
        }
        if let existing = session.inFlightByPath[relativePath] {
            return await existing.value
        }
        if session.uniqueFetchedPaths.count >= EmbedSubresourceProxyPolicy.maxSubresourcesPerSession {
            return CachedResponse(statusCode: 429, mimeType: "text/plain; charset=utf-8", data: Data())
        }
        session.uniqueFetchedPaths.insert(relativePath)

        let fetchTask = Task<CachedResponse, Never> { @MainActor in
            await session.acquireRpcSlot()
            defer { session.releaseRpcSlot() }
            guard !Task.isCancelled, !session.isRevoked else {
                return CachedResponse(statusCode: 403, mimeType: "text/plain; charset=utf-8", data: Data())
            }
            guard let resolved = await session.fetchResource(hostURI) else {
                return CachedResponse(statusCode: 404, mimeType: "text/plain; charset=utf-8", data: Data())
            }
            let payload: Data
            if let binary = resolved.binaryData {
                payload = binary
            } else if let text = resolved.textContent {
                payload = Data(text.utf8)
            } else {
                return CachedResponse(statusCode: 404, mimeType: "text/plain; charset=utf-8", data: Data())
            }
            if resolved.isTruncated || payload.count > EmbedSubresourceProxyPolicy.maxSingleSubresourceBytes {
                return CachedResponse(statusCode: 413, mimeType: "text/plain; charset=utf-8", data: Data())
            }
            if session.totalBytesServed + Int64(payload.count) > EmbedSubresourceProxyPolicy.maxTotalSessionBytes {
                return CachedResponse(statusCode: 413, mimeType: "text/plain; charset=utf-8", data: Data())
            }
            session.totalBytesServed += Int64(payload.count)
            let response = CachedResponse(statusCode: 200, mimeType: mimeType, data: payload)
            session.cache[relativePath] = response
            return response
        }

        session.inFlightByPath[relativePath] = fetchTask
        let response = await fetchTask.value
        session.inFlightByPath.removeValue(forKey: relativePath)
        return response
    }

    private func finishImmediately(
        task: any WKURLSchemeTask,
        url: URL,
        statusCode: Int,
        mimeType: String,
        data: Data,
        extraHeaders: [String: String]
    ) {
        var headers = extraHeaders
        headers["Content-Type"] = mimeType
        headers["Content-Length"] = String(data.count)
        headers["X-Content-Type-Options"] = "nosniff"
        let response = HTTPURLResponse(
            url: url,
            statusCode: statusCode,
            httpVersion: "HTTP/1.1",
            headerFields: headers
        ) ?? URLResponse(
            url: url,
            mimeType: mimeType,
            expectedContentLength: data.count,
            textEncodingName: "utf-8"
        )
        task.didReceive(response)
        if !data.isEmpty {
            task.didReceive(data)
        }
        task.didFinish()
    }
}

/// Weak forwarding proxy so pooled `WKWebView` instances keep their `WKUserContentController`
/// handler registered once without retaining any `SandboxedHTMLWidgetWebView.Coordinator`.
@MainActor
private final class WeakEmbedScriptMessageHandler: NSObject, WKScriptMessageHandler {
    weak var target: (any WKScriptMessageHandler)?

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.userContentController(userContentController, didReceive: message)
    }
}

/// `WKWebView` subclass that preserves bottom Home Indicator scroll clearance when SwiftUI's
/// `.ignoresSafeArea(edges: .bottom)` lets the page background run edge-to-edge under the indicator.
@MainActor
private final class PocketIonEmbedWKWebView: WKWebView {
    var preservesBottomSafeAreaScrollInset: Bool = false {
        didSet { updateBottomScrollInset() }
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        updateBottomScrollInset()
    }

    override func safeAreaInsetsDidChange() {
        super.safeAreaInsetsDidChange()
        updateBottomScrollInset()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        updateBottomScrollInset()
    }

    private func updateBottomScrollInset() {
        let targetBottom: CGFloat
        if preservesBottomSafeAreaScrollInset, safeAreaInsets.bottom < 1, let windowBottom = window?.safeAreaInsets.bottom, windowBottom > 0 {
            targetBottom = windowBottom
        } else {
            targetBottom = 0
        }
        if abs(scrollView.contentInset.bottom - targetBottom) > 0.5 {
            scrollView.contentInset.bottom = targetBottom
            scrollView.verticalScrollIndicatorInsets.bottom = targetBottom
        }
    }
}

/// Shared warm pool of configured `WKWebView` instances backed by a single `WKProcessPool` and
/// single ephemeral `WKWebsiteDataStore`, eliminating synchronous `WebProcessPool::create`
/// (~21 ms Mach IPC/sandbox extension) and `WKWebView`/`WKContentView` `dealloc` (~25 ms) hitches
/// when scrolling past inline HTML/Mermaid cards.
@MainActor
private final class InlineWKWebViewPool {
    static let shared = InlineWKWebViewPool()

    private struct PooledEntry {
        let webView: PocketIonEmbedWKWebView
        let messageProxy: WeakEmbedScriptMessageHandler
        let scaleToFitWidth: Bool
        var lastSignature: SandboxedHTMLWidgetWebView.ContentSignature?
    }

    private let sharedProcessPool = WKProcessPool()
    private let sharedNonPersistentDataStore: WKWebsiteDataStore = .nonPersistent()
    private var idleScaledPool: [PooledEntry] = []
    private var idleUnscaledPool: [PooledEntry] = []
    private var activeProxies: [ObjectIdentifier: WeakEmbedScriptMessageHandler] = [:]
    private let maxScaledIdle = 6
    private let maxUnscaledIdle = 2
    private var memoryWarningObserver: NSObjectProtocol?

    private init() {
        memoryWarningObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.drainIdlePool()
            }
        }
    }

    var idleScaledCount: Int {
        idleScaledPool.count
    }

    func hasWarmEntry(
        scaleToFitWidth: Bool,
        signature: SandboxedHTMLWidgetWebView.ContentSignature
    ) -> Bool {
        if scaleToFitWidth {
            return idleScaledPool.contains(where: { $0.lastSignature == signature })
        }
        return idleUnscaledPool.contains(where: { $0.lastSignature == signature })
    }

    /// Adds one idle inline web view and starts its web content process.
    func addIdleInlineWebView() {
        guard idleScaledPool.count < maxScaledIdle else { return }
        let entry = makeEntry(scaleToFitWidth: true)
        entry.webView.loadHTMLString("", baseURL: nil)
        idleScaledPool.append(entry)
    }

    private final class IdlePooledWebViewGuardDelegate: NSObject, WKNavigationDelegate, WKUIDelegate {
        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction
        ) async -> WKNavigationActionPolicy {
            // While an offscreen HTML widget sits warm in the pool, block all delayed JS redirects
            // and external app jumps so scrolled-away widgets can never escape the sandbox.
            let url = navigationAction.request.url
            if url?.absoluteString.lowercased() == "about:blank" {
                return .allow
            }
            return .cancel
        }

        func webView(
            _ webView: WKWebView,
            createWebViewWith configuration: WKWebViewConfiguration,
            for navigationAction: WKNavigationAction,
            windowFeatures: WKWindowFeatures
        ) -> WKWebView? {
            nil
        }
    }

    private let idleGuardDelegate = IdlePooledWebViewGuardDelegate()

    func acquire(
        scaleToFitWidth: Bool,
        preferredSignature: SandboxedHTMLWidgetWebView.ContentSignature?,
        coordinator: SandboxedHTMLWidgetWebView.Coordinator
    ) -> (webView: WKWebView, matchedWarmSignature: Bool) {
        let entry: PooledEntry
        var matchedWarmSignature = false
        if scaleToFitWidth {
            if let sig = preferredSignature,
               let matchIdx = idleScaledPool.lastIndex(where: { $0.lastSignature == sig }) {
                entry = idleScaledPool.remove(at: matchIdx)
                matchedWarmSignature = true
            } else if !idleScaledPool.isEmpty {
                // Evict oldest idle entry (FIFO) so recently-scrolled HTML cards stay warm.
                entry = idleScaledPool.removeFirst()
            } else {
                entry = makeEntry(scaleToFitWidth: true)
            }
        } else {
            if let sig = preferredSignature,
               let matchIdx = idleUnscaledPool.lastIndex(where: { $0.lastSignature == sig }) {
                entry = idleUnscaledPool.remove(at: matchIdx)
                matchedWarmSignature = true
            } else if !idleUnscaledPool.isEmpty {
                entry = idleUnscaledPool.removeFirst()
            } else {
                entry = makeEntry(scaleToFitWidth: false)
            }
        }
        entry.messageProxy.target = coordinator
        activeProxies[ObjectIdentifier(entry.webView)] = entry.messageProxy
        entry.webView.navigationDelegate = coordinator
        entry.webView.uiDelegate = coordinator
        return (entry.webView, matchedWarmSignature)
    }

    func release(
        _ webView: WKWebView,
        scaleToFitWidth: Bool,
        loadedSignature: SandboxedHTMLWidgetWebView.ContentSignature?
    ) {
        let id = ObjectIdentifier(webView)
        let proxy = activeProxies.removeValue(forKey: id)
        proxy?.target = nil
        webView.navigationDelegate = idleGuardDelegate
        webView.uiDelegate = idleGuardDelegate

        if let proxy, let embedWebView = webView as? PocketIonEmbedWKWebView {
            let maxCount = scaleToFitWidth ? maxScaledIdle : maxUnscaledIdle
            // Preserve the rendered DOM & IOSurface for warm re-attach across up/down flings;
            // only blank/tear down when evicting overflow or handling memory pressure.
            let entry = PooledEntry(
                webView: embedWebView,
                messageProxy: proxy,
                scaleToFitWidth: scaleToFitWidth,
                lastSignature: loadedSignature
            )
            if scaleToFitWidth {
                if idleScaledPool.count >= maxCount {
                    let evicted = idleScaledPool.removeFirst()
                    evicted.webView.stopLoading()
                    evicted.webView.loadHTMLString("", baseURL: nil)
                    evicted.webView.configuration.userContentController.removeScriptMessageHandler(forName: "embedHeight")
                }
                idleScaledPool.append(entry)
            } else {
                if idleUnscaledPool.count >= maxCount {
                    let evicted = idleUnscaledPool.removeFirst()
                    evicted.webView.stopLoading()
                    evicted.webView.loadHTMLString("", baseURL: nil)
                    evicted.webView.configuration.userContentController.removeScriptMessageHandler(forName: "embedHeight")
                }
                idleUnscaledPool.append(entry)
            }
            return
        }
        webView.stopLoading()
        webView.configuration.userContentController.removeScriptMessageHandler(forName: "embedHeight")
    }

    func drainIdlePool() {
        for entry in idleScaledPool {
            entry.messageProxy.target = nil
            entry.webView.stopLoading()
            entry.webView.loadHTMLString("", baseURL: nil)
            entry.webView.configuration.userContentController.removeScriptMessageHandler(forName: "embedHeight")
        }
        idleScaledPool.removeAll()
        for entry in idleUnscaledPool {
            entry.messageProxy.target = nil
            entry.webView.stopLoading()
            entry.webView.loadHTMLString("", baseURL: nil)
            entry.webView.configuration.userContentController.removeScriptMessageHandler(forName: "embedHeight")
        }
        idleUnscaledPool.removeAll()
        InlineWebPreviewPrewarmer.resetPrewarmState()
    }

    private func makeEntry(scaleToFitWidth: Bool) -> PooledEntry {
        let config = WKWebViewConfiguration()
        config.processPool = sharedProcessPool
        config.websiteDataStore = sharedNonPersistentDataStore
        config.allowsInlineMediaPlayback = true
        config.setURLSchemeHandler(EmbedSubresourceSchemeRouter.shared, forURLScheme: EmbedSubresourceProxyPolicy.iosScheme)
        let proxy = WeakEmbedScriptMessageHandler()
        if scaleToFitWidth {
            config.userContentController.add(proxy, name: "embedHeight")
        }
        let bridgeScript = WKUserScript(
            source: AntigravityEmbedHTMLWrapper.layoutBridgeScript(scaleToFitWidth: scaleToFitWidth),
            injectionTime: .atDocumentEnd,
            forMainFrameOnly: true
        )
        config.userContentController.addUserScript(bridgeScript)
        let webView = PocketIonEmbedWKWebView(frame: .zero, configuration: config)
        webView.navigationDelegate = idleGuardDelegate
        webView.uiDelegate = idleGuardDelegate
        return PooledEntry(webView: webView, messageProxy: proxy, scaleToFitWidth: scaleToFitWidth, lastSignature: nil)
    }
}

/// Creates the first inline web views while a chat is idle. The first `WKWebView` in a process loads
/// WebKit and launches its helper processes; doing that when a card scrolls into view freezes the scroll.
@MainActor
internal enum InlineWebPreviewPrewarmer {
    private static let webViewCount = 4
    private static var hasPrewarmed = false

    static func resetPrewarmState() {
        hasPrewarmed = false
    }

    static func prewarmIfNeeded(for steps: [CascadeStep], isBusy: @escaping @MainActor () -> Bool) async {
        guard !steps.isEmpty else { return }
        let (hasWebPreview, hasMermaid) = await Task.detached(priority: .utility) {
            var web = false
            var mermaid = false
            for step in steps {
                guard let response = step.plannerResponse?.response else { continue }
                if !web && response.contains("<agent-embed") { web = true }
                if !mermaid && response.contains("```mermaid") { mermaid = true }
                if web && mermaid { break }
            }
            return (web, mermaid)
        }.value

        if hasWebPreview, (!hasPrewarmed || InlineWKWebViewPool.shared.idleScaledCount < webViewCount) {
            let needed = max(0, webViewCount - InlineWKWebViewPool.shared.idleScaledCount)
            for _ in 0..<needed {
                repeat {
                    do {
                        try await Task.sleep(for: .milliseconds(400))
                    } catch {
                        return
                    }
                } while isBusy()
                hasPrewarmed = true
                InlineWKWebViewPool.shared.addIdleInlineWebView()
            }
        }

        if hasMermaid {
            await MermaidWebViewPrewarmer.prewarmIfNeeded(isBusy: isBusy)
        }
    }
}

internal struct SandboxedHTMLWidgetWebView: UIViewRepresentable {
    fileprivate struct ContentSignature: Equatable {
        let isDarkMode: Bool
        let scaleToFitWidth: Bool
        let htmlFingerprint: String
        let remoteURL: URL?
        let entrySourceURI: String?
        let boundHostID: String?
    }

    let htmlContent: String?
    let remoteURL: URL?
    var entrySourceURI: String? = nil
    var store: AntigravitySessionStore? = nil
    let allowInternalScroll: Bool
    var scaleToFitWidth: Bool = false
    let isDarkMode: Bool
    var isScrollingActive: (@MainActor () -> Bool)? = nil
    /// The page is there (true) or could not be loaded (false).
    var onSettled: (@MainActor (Bool) -> Void)? = nil
    var onPageColor: (@MainActor (Color) -> Void)? = nil
    @Binding var measuredHeight: CGFloat
    @Environment(\.openURL) private var openURL

    private var currentSignature: ContentSignature {
        ContentSignature(
            isDarkMode: isDarkMode,
            scaleToFitWidth: scaleToFitWidth,
            htmlFingerprint: EmbedHtmlWrapper.contentFingerprint(htmlContent),
            remoteURL: remoteURL,
            entrySourceURI: entrySourceURI,
            boundHostID: store?.activeHost.id
        )
    }

    @MainActor
    static func hasWarmEntry(
        htmlContent: String?,
        remoteURL: URL?,
        entrySourceURI: String? = nil,
        boundHostID: String? = nil,
        scaleToFitWidth: Bool,
        isDarkMode: Bool
    ) -> Bool {
        InlineWKWebViewPool.shared.hasWarmEntry(
            scaleToFitWidth: scaleToFitWidth,
            signature: ContentSignature(
                isDarkMode: isDarkMode,
                scaleToFitWidth: scaleToFitWidth,
                htmlFingerprint: EmbedHtmlWrapper.contentFingerprint(htmlContent),
                remoteURL: remoteURL,
                entrySourceURI: entrySourceURI,
                boundHostID: boundHostID
            )
        )
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(
            scaleToFitWidth: scaleToFitWidth,
            allowedRemoteURL: remoteURL,
            onHeightChange: { newHeight in
                guard !allowInternalScroll else { return }
                if abs(measuredHeight - newHeight) > 2.0 {
                    measuredHeight = newHeight
                }
            },
            onExternalLink: { url in
                openURL(url)
            }
        )
    }

    func makeUIView(context: Context) -> WKWebView {
        let sig = currentSignature
        let acquired = InlineWKWebViewPool.shared.acquire(
            scaleToFitWidth: scaleToFitWidth,
            preferredSignature: sig,
            coordinator: context.coordinator
        )
        let webView = acquired.webView
        context.coordinator.onSettled = onSettled
        context.coordinator.onPageColor = onPageColor
        configureWebView(webView)
        if acquired.matchedWarmSignature {
            // Re-attached already-rendered DOM & IOSurface with zero re-parse or white flash.
            context.coordinator.lastLoadedSignature = sig
            if onPageColor != nil {
                webView.evaluateJavaScript("window.__agyPostPageColor && window.__agyPostPageColor(); null", completionHandler: nil)
            }
            if let onSettled {
                Task { @MainActor in onSettled(true) }
            }
            if !allowInternalScroll && measuredHeight < 40 {
                webView.evaluateJavaScript("window.__agyPostHeight && window.__agyPostHeight()", completionHandler: nil)
            }
        } else {
            loadContent(into: webView, coordinator: context.coordinator)
        }
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        context.coordinator.allowedRemoteURL = remoteURL
        context.coordinator.onHeightChange = { newHeight in
            guard !allowInternalScroll else { return }
            if abs(measuredHeight - newHeight) > 2.0 {
                measuredHeight = newHeight
            }
        }
        context.coordinator.onExternalLink = { url in
            openURL(url)
        }
        context.coordinator.onSettled = onSettled
        context.coordinator.onPageColor = onPageColor
        configureWebView(uiView)
        loadContent(into: uiView, coordinator: context.coordinator)
    }

    private func configureWebView(_ webView: WKWebView) {
        // Solid opaque surface eliminates per-frame offscreen alpha compositing during scroll.
        webView.isOpaque = true
        webView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        webView.scrollView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        webView.scrollView.isScrollEnabled = allowInternalScroll
        webView.scrollView.bounces = allowInternalScroll
        webView.scrollView.alwaysBounceVertical = allowInternalScroll
        webView.scrollView.decelerationRate = .normal
        webView.scrollView.showsVerticalScrollIndicator = allowInternalScroll
        webView.scrollView.showsHorizontalScrollIndicator = allowInternalScroll
        webView.scrollView.panGestureRecognizer.isEnabled = allowInternalScroll
        webView.scrollView.pinchGestureRecognizer?.isEnabled = allowInternalScroll
        if let embedWebView = webView as? PocketIonEmbedWKWebView {
            embedWebView.preservesBottomSafeAreaScrollInset = allowInternalScroll
        }
    }

    static func dismantleUIView(_ uiView: WKWebView, coordinator: Coordinator) {
        coordinator.pendingLoadTask?.cancel()
        coordinator.pendingLoadTask = nil
        if let token = coordinator.activeProxyToken {
            coordinator.activeProxyToken = nil
            EmbedSubresourceSchemeRouter.shared.unregisterSession(token: token)
        }
        let loadedSig = coordinator.lastLoadedSignature
        coordinator.lastLoadedSignature = nil
        InlineWKWebViewPool.shared.release(
            uiView,
            scaleToFitWidth: coordinator.scaleToFitWidth,
            loadedSignature: loadedSig
        )
    }

    private func loadContent(into webView: WKWebView, coordinator: Coordinator) {
        let signature = currentSignature
        guard coordinator.lastLoadedSignature != signature else { return }
        coordinator.pendingLoadTask?.cancel()
        coordinator.pendingLoadTask = nil

        let performLoad: @MainActor () -> Void = {
            if let oldToken = coordinator.activeProxyToken {
                coordinator.activeProxyToken = nil
                EmbedSubresourceSchemeRouter.shared.unregisterSession(token: oldToken)
            }
            coordinator.lastLoadedSignature = signature
            if let htmlContent {
                if let store,
                   let jail = EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: entrySourceURI),
                   let registered = EmbedSubresourceSchemeRouter.shared.registerSession(
                       wrappedHTML: htmlContent,
                       jail: jail,
                       store: store
                   ) {
                    coordinator.activeProxyToken = registered.token
                    webView.load(URLRequest(url: registered.entryURL))
                } else {
                    webView.loadHTMLString(htmlContent, baseURL: URL(string: "https://antigravity.local/"))
                }
            } else if let remoteURL {
                webView.load(URLRequest(url: remoteURL))
            }
        }

        // On cold misses during an active fast fling, defer WebContent HTML parsing & IOSurface
        // upload briefly until scroll settles so scrolling frames stay near 60fps.
        if !allowInternalScroll, let isScrollingActive, isScrollingActive() {
            coordinator.pendingLoadTask = Task { @MainActor [weak webView] in
                for _ in 0..<8 {
                    try? await Task.sleep(nanoseconds: 90_000_000)
                    guard !Task.isCancelled, webView != nil else { return }
                    if !isScrollingActive() { break }
                }
                guard !Task.isCancelled, webView != nil else { return }
                performLoad()
            }
            return
        }
        performLoad()
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
        let scaleToFitWidth: Bool
        var allowedRemoteURL: URL?
        var onHeightChange: @MainActor (CGFloat) -> Void
        var onExternalLink: @MainActor (URL) -> Void
        var onSettled: (@MainActor (Bool) -> Void)?
        var onPageColor: (@MainActor (Color) -> Void)?
        fileprivate var lastLoadedSignature: ContentSignature? = nil
        fileprivate var pendingLoadTask: Task<Void, Never>? = nil
        fileprivate var activeProxyToken: String? = nil

        init(
            scaleToFitWidth: Bool,
            allowedRemoteURL: URL?,
            onHeightChange: @escaping @MainActor (CGFloat) -> Void,
            onExternalLink: @escaping @MainActor (URL) -> Void
        ) {
            self.scaleToFitWidth = scaleToFitWidth
            self.allowedRemoteURL = allowedRemoteURL
            self.onHeightChange = onHeightChange
            self.onExternalLink = onExternalLink
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.name == "embedHeight", message.frameInfo.isMainFrame else { return }
            if let css = message.body as? String {
                if let color = AntigravityEmbedHTMLWrapper.pageColor(fromCSS: css) { onPageColor?(color) }
                return
            }
            if let num = message.body as? NSNumber {
                let h = CGFloat(num.doubleValue)
                if h.isFinite && h >= 40 {
                    let targetHeight = min(ceil(h) + 4, 4000)
                    Task { @MainActor [weak self] in
                        self?.onHeightChange(targetHeight)
                    }
                }
            }
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            onSettled?(true)
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: any Error) {
            loadFailed(error)
        }

        func webView(
            _ webView: WKWebView,
            didFailProvisionalNavigation navigation: WKNavigation!,
            withError error: any Error
        ) {
            loadFailed(error)
        }

        private func loadFailed(_ error: any Error) {
            let failure = error as NSError
            // A newer load took its place, or a link went to the browser.
            if failure.domain == NSURLErrorDomain, failure.code == NSURLErrorCancelled { return }
            if failure.domain == "WebKitErrorDomain", failure.code == 102 { return }
            // The pool must not hand this view back as if it had the page.
            lastLoadedSignature = nil
            onSettled?(false)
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

// Mermaid diagram rendering lives in `MermaidDiagramViews.swift` (bundled offline Mermaid.js
// with Option A readable horizontal pan, auto-collapsing expand pill, and fullscreen zoom canvas).
