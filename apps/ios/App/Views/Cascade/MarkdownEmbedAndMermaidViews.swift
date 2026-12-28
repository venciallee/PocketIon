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
        let rawContent: String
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
        // Runs on every card render, so match by size first: hashing or counting the characters of a
        // large document here costs a visible part of a frame.
        let variant = (isSVG ? 1 : 0) | (isDarkMode ? 2 : 0) | (scaleToFitWidth ? 4 : 0)
        let byteCount = rawContent.utf8.count
        if let entry = entries.last(where: {
            $0.variant == variant && $0.rawContent.utf8.count == byteCount && $0.rawContent == rawContent
        }) {
            return entry.wrappedHTML
        }
        let rendered = isSVG
            ? AntigravityEmbedHTMLWrapper.wrapSVG(rawContent, isDarkMode: isDarkMode, scaleToFitWidth: scaleToFitWidth)
            : AntigravityEmbedHTMLWrapper.wrapHTML(rawContent, isDarkMode: isDarkMode, scaleToFitWidth: scaleToFitWidth)
        let newEntry = Entry(rawContent: rawContent, variant: variant, wrappedHTML: rendered)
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
    @State private var resource: ResolvedEmbedResource?
    @State private var isLoading: Bool
    /// Set if the sign-in was the reason why there is nothing.
    @State private var refusal: EmbedSignInRefusal?
    @State private var showsSource = false
    @State private var unusedHeight: CGFloat = 600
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
        if let resource, resource.isImage, let data = resource.binaryData {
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
                swipeToClose: isWebPageShown ? .bar : .everywhere,
                closeIdentifier: "embed-fullscreen-done",
                shareIdentifier: "embed-fullscreen-share",
                onShare: resource == nil ? nil : { share() },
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
        } label: {
            PocketIonPageBarButtonFace(systemImage: "ellipsis")
        }
        .accessibilityLabel(PocketIonWords.moreOptions(lang))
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
            SandboxedHTMLWidgetWebView(
                htmlContent: WrappedEmbedHTMLCache.wrappedDocument(
                    rawContent: html,
                    isSVG: resource.isSVG,
                    isDarkMode: colorScheme == .dark,
                    scaleToFitWidth: false
                ),
                remoteURL: nil,
                allowInternalScroll: true,
                isDarkMode: colorScheme == .dark,
                measuredHeight: $unusedHeight
            )
            .padding(.top, TopBarPolicy.contentTop())
            .ignoresSafeArea(edges: .bottom)
        } else if resource.isVideo, resource.binaryData != nil || remoteURL != nil {
            SandboxedVideoPlayerView(
                binaryData: resource.binaryData,
                remoteURL: remoteURL,
                fileNameHint: MarkdownLinkFormatting.shortFileBadge(src)
            )
            .background(Color.black)
            .padding(.top, TopBarPolicy.contentTop())
        } else if resource.isAudio, resource.binaryData != nil || remoteURL != nil {
            notice(InlineAudioPlayerCardView(title: title, binaryData: resource.binaryData, remoteURL: remoteURL))
        } else if let remoteURL {
            SandboxedHTMLWidgetWebView(
                htmlContent: nil,
                remoteURL: remoteURL,
                allowInternalScroll: true,
                isDarkMode: colorScheme == .dark,
                measuredHeight: $unusedHeight
            )
            .padding(.top, TopBarPolicy.contentTop())
            .ignoresSafeArea(edges: .bottom)
        } else if resource.isPDF, let data = resource.binaryData {
            SandboxedPDFPreviewView(data: data)
                .padding(.top, TopBarPolicy.contentTop())
                .ignoresSafeArea(edges: .bottom)
        } else if resource.isDocument, let data = resource.binaryData, !data.isEmpty {
            notice(
                QuickLookDocumentLauncher(data: data, fileName: MarkdownLinkFormatting.shortFileBadge(src)) {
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
        let badge = src.isDataAddress
            ? "" : MarkdownLinkFormatting.shortFileBadge(src).replacingOccurrences(of: "/", with: "_")
        let isNamed = !badge.isEmpty && !badge.hasPrefix(".")
        let name = isNamed ? badge : (resource.isHTML ? "page.html" : resource.isSVG ? "image.svg" : "file.txt")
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
        let badge = uri.isWebAddress || uri.isDataAddress ? "" : MarkdownLinkFormatting.shortFileBadge(uri)
        return badge.isEmpty ? AntigravityMarkdownParser.humanReadableEmbedTitle(src: uri) : badge
    }

    var body: some View {
        EmbedFullScreenModalView(title: title, src: uri, resolved: store?.cachedEmbedResource(for: uri), store: store)
    }
}

/// Injects adaptive Light/Dark Antigravity theme CSS variables, responsive mobile viewport meta,
/// and `ResizeObserver` height bridge into agent-generated HTML/SVG widgets.
internal enum AntigravityEmbedHTMLWrapper {
    private static let bridgeMarker = "data-agy-theme-bridge"

    /// Shared JS measurement + optional proportional fit-to-width scaling bridge.
    /// When `scaleToFitWidth` is enabled, wide content (`scrollWidth > clientWidth`) is scaled
    /// proportionally down to fit the card width (floored at 0.35x) and the scaled height is reported.
    static func layoutBridgeScript(scaleToFitWidth: Bool) -> String {
        let fitFlag = scaleToFitWidth ? "true" : "false"
        return """
        (function() {
          if (window.__agyLayoutBridgeInstalled) return;
          window.__agyLayoutBridgeInstalled = true;
          var fitToWidth = \(fitFlag);
          var lastPosted = -1;
          var lastAppliedScale = 1;
          var measuring = false;
          function measureContentSize(root, body, vw) {
            var cw = Math.max(root.scrollWidth || 0, body.scrollWidth || 0);
            if (fitToWidth && vw > 0) {
              var minLeft = 0;
              var maxRight = cw;
              var queue = [body];
              var visited = 0;
              while (queue.length > 0 && visited < 400) {
                var el = queue.shift();
                visited++;
                var cs = window.getComputedStyle(el);
                if (!cs || cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') continue;
                var ox = cs.overflowX;
                if (el !== body && (ox === 'auto' || ox === 'scroll' || cs.position === 'fixed')) continue;
                if (el !== body) {
                  var r = el.getBoundingClientRect();
                  if (r.width > 2 && r.height > 2 && r.left >= -vw && r.right <= vw * 4) {
                    if (r.left < minLeft) minLeft = r.left;
                    if (r.right > maxRight) maxRight = r.right;
                  }
                }
                var kids = el.children;
                if (kids) {
                  for (var i = 0; i < kids.length; i++) queue.push(kids[i]);
                }
              }
              cw = Math.max(cw, Math.ceil(maxRight - Math.min(0, minLeft)));
            }
            var bodyRect = body.getBoundingClientRect();
            var bodyStyle = window.getComputedStyle(body);
            var mt = parseFloat(bodyStyle.marginTop) || 0;
            var mb = parseFloat(bodyStyle.marginBottom) || 0;
            var pb = parseFloat(bodyStyle.paddingBottom) || 0;
            var sy = window.scrollY || 0;
            var ch = Math.max(bodyRect.height + mt + mb, body.offsetHeight + mt + mb);
            var bKids = body.children;
            for (var j = 0; j < bKids.length; j++) {
              var kr = bKids[j].getBoundingClientRect();
              if (kr.height > 0) {
                var kcs = window.getComputedStyle(bKids[j]);
                var kb = kr.bottom + sy + (parseFloat(kcs.marginBottom) || 0) + pb;
                if (kb > ch) ch = kb;
              }
            }
            if (ch <= 0) {
              ch = Math.max(root.scrollHeight || 0, body.scrollHeight || 0);
            }
            return { cw: cw, ch: ch };
          }
          function postHeight(force) {
            if (measuring) return;
            measuring = true;
            try {
              var root = document.documentElement;
              var body = document.body;
              if (!root || !body) return;
              if (fitToWidth && lastAppliedScale !== 1) {
                body.style.zoom = '';
                lastAppliedScale = 1;
              }
              var vw = root.clientWidth || window.innerWidth || 0;
              var size = measureContentSize(root, body, vw);
              var scale = 1;
              if (fitToWidth && vw > 0 && size.cw > vw + 2) {
                scale = Math.max(0.35, Math.min(1, vw / size.cw));
                if (scale < 0.99) {
                  body.style.zoom = String(scale);
                  lastAppliedScale = scale;
                }
              }
              var h = Math.ceil(size.ch * scale);
              if (h > 0 && (force || Math.abs(h - lastPosted) > 2) && window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.embedHeight) {
                lastPosted = h;
                window.webkit.messageHandlers.embedHeight.postMessage(h);
              }
            } catch (e) {} finally {
              measuring = false;
            }
          }
          window.__agyPostHeight = function() { postHeight(true); };
          window.addEventListener('load', function() { postHeight(false); });
          window.addEventListener('resize', function() { postHeight(false); });
          window.addEventListener('orientationchange', function() { postHeight(false); });
          if (typeof ResizeObserver !== 'undefined') {
            var ro = new ResizeObserver(function() { postHeight(false); });
            if (document.body) {
              ro.observe(document.body);
              postHeight(false);
            } else {
              document.addEventListener('DOMContentLoaded', function() {
                if (document.body) ro.observe(document.body);
                postHeight(false);
              });
            }
          } else if (document.readyState !== 'loading') {
            postHeight(false);
          }
          setTimeout(function() { postHeight(false); }, 120);
          setTimeout(function() { postHeight(false); }, 450);
        })();
        """
    }

    /// Tells the app the colour of the page, for the fade at its end. A page that has its colour on `html` keeps it: ours
    /// on the body would lie on top.
    static let pageColorScript = """
    window.__agyPostPageColor = function() {
      try {
        var root = getComputedStyle(document.documentElement);
        var isBare = function(s) { return s.backgroundImage === 'none' && /^(transparent|rgba\\(.*, 0\\))$/.test(s.backgroundColor); };
        if (!isBare(root)) {
          var probe = document.createElement('div');
          probe.style.background = 'var(--background)';
          document.body.appendChild(probe);
          if (getComputedStyle(document.body).backgroundColor === getComputedStyle(probe).backgroundColor) {
            document.body.style.background = 'transparent';
          }
          probe.remove();
        }
        var shown = isBare(root) ? getComputedStyle(document.body) : root;
        window.webkit.messageHandlers.embedHeight.postMessage(shown.backgroundColor);
      } catch (e) {}
    };
    document.addEventListener('DOMContentLoaded', window.__agyPostPageColor);
    """

    /// The `rgb()` or `rgba()` the page answers with. `nil` for a page that shows through, and for anything else.
    static func pageColor(fromCSS css: String) -> Color? {
        let parts = css.split(whereSeparator: { !$0.isNumber && $0 != "." }).compactMap { Double($0) }
        guard css.hasPrefix("rgb"), parts.count == 3 || (parts.count == 4 && parts[3] == 1) else { return nil }
        // ui-standard-allow: ios-color what the page itself is painted with, not a colour of the app
        return Color(red: parts[0] / 255, green: parts[1] / 255, blue: parts[2] / 255)
    }

    private static func themeBridgeInjection(isDarkMode: Bool, scaleToFitWidth: Bool) -> String {
        let background = isDarkMode ? "#0E0F11" : "#F9FAFB"
        let card = isDarkMode ? "#131416" : "#FFFFFF"
        let popover = isDarkMode ? "#1D1E20" : "#FFFFFF"
        let foreground = isDarkMode ? "#F4F5F6" : "#0C0D10"
        let primary = isDarkMode ? "#8EB4FF" : "#2563EB"
        let primaryForeground = isDarkMode ? "#08090A" : "#FFFFFF"
        let secondary = isDarkMode ? "#1D1E20" : "#EEF0F3"
        let secondaryForeground = isDarkMode ? "#D4D6DA" : "#2A2C31"
        let muted = isDarkMode ? "#1D1E20" : "#EEF0F3"
        let mutedForeground = isDarkMode ? "#8B8D93" : "#55585F"
        let destructive = isDarkMode ? "#F07167" : "#DC2626"
        let border = isDarkMode ? "rgba(255,255,255,0.09)" : "rgba(12,13,16,0.10)"
        let input = isDarkMode ? "rgba(255,255,255,0.12)" : "rgba(12,13,16,0.12)"
        let colorSchemeCSS = isDarkMode ? "dark" : "light"
        let mermaidTheme = isDarkMode ? "dark" : "default"
        let overflowXRule = scaleToFitWidth ? "hidden" : "auto"
        let layoutBridge = layoutBridgeScript(scaleToFitWidth: scaleToFitWidth)

        return """
        <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=3.0">
        <style \(bridgeMarker)="\(colorSchemeCSS)">
          :root {
            --background: \(background);
            --card: \(card);
            --card-foreground: \(foreground);
            --popover: \(popover);
            --popover-foreground: \(foreground);
            --foreground: \(foreground);
            --primary: \(primary);
            --primary-foreground: \(primaryForeground);
            --secondary: \(secondary);
            --secondary-foreground: \(secondaryForeground);
            --muted: \(muted);
            --muted-foreground: \(mutedForeground);
            --accent: \(secondary);
            --accent-foreground: \(foreground);
            --destructive: \(destructive);
            --border: \(border);
            --input: \(input);
            --ring: \(primary);
            color-scheme: \(colorSchemeCSS);
          }
          /* Only on the body, which gives it to the whole page: on html it would frame a page with a colour of its own. */
          body { background: var(--background); }
          html, body {
            margin: 0;
            padding: 0;
            color: var(--foreground);
            font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", sans-serif;
            max-width: 100%;
            overflow-x: \(overflowXRule);
            -webkit-text-size-adjust: 100%;
          }
          svg, img, canvas { max-width: 100%; height: auto; }
        </style>
        <script>
          window.__antigravityColorScheme = '\(colorSchemeCSS)';
          window.__antigravityMermaidTheme = '\(mermaidTheme)';
          \(pageColorScript)
          \(layoutBridge)
        </script>
        """
    }

    static func wrapHTML(_ rawHTML: String, isDarkMode: Bool = true, scaleToFitWidth: Bool = false) -> String {
        if rawHTML.contains(bridgeMarker) {
            return rawHTML
        }
        let injection = themeBridgeInjection(isDarkMode: isDarkMode, scaleToFitWidth: scaleToFitWidth)
        if let headRange = rawHTML.range(of: "<head>", options: .caseInsensitive) {
            var out = rawHTML
            out.insert(contentsOf: "\n" + injection + "\n", at: headRange.upperBound)
            return out
        }
        if rawHTML.lowercased().contains("<html") {
            return injection + "\n" + rawHTML
        }
        return """
        <!doctype html>
        <html>
        <head><meta charset="utf-8">\(injection)</head>
        <body>\(rawHTML)</body>
        </html>
        """
    }

    static func wrapSVG(_ rawSVG: String, isDarkMode: Bool = true, scaleToFitWidth: Bool = false) -> String {
        let injection = themeBridgeInjection(isDarkMode: isDarkMode, scaleToFitWidth: scaleToFitWidth)
        return """
        <!doctype html>
        <html>
        <head><meta charset="utf-8">\(injection)</head>
        <body style="display:flex;justify-content:center;align-items:center;padding:12px;box-sizing:border-box;">
          \(rawSVG)
        </body>
        </html>
        """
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
        let ext = (fileNameHint as NSString).pathExtension.lowercased()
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
        let safeName = fileName.replacingOccurrences(of: "/", with: "_")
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
/// Weak forwarding proxy so pooled `WKWebView` instances keep their `WKUserContentController`
/// handler registered once without retaining any `SandboxedHTMLWidgetWebView.Coordinator`.
@MainActor
private final class WeakEmbedScriptMessageHandler: NSObject, WKScriptMessageHandler {
    weak var target: (any WKScriptMessageHandler)?

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.userContentController(userContentController, didReceive: message)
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
        let webView: WKWebView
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

        if let proxy {
            let maxCount = scaleToFitWidth ? maxScaledIdle : maxUnscaledIdle
            // Preserve the rendered DOM & IOSurface for warm re-attach across up/down flings;
            // only blank/tear down when evicting overflow or handling memory pressure.
            let entry = PooledEntry(
                webView: webView,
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
        let proxy = WeakEmbedScriptMessageHandler()
        config.userContentController.add(proxy, name: "embedHeight")
        let bridgeScript = WKUserScript(
            source: AntigravityEmbedHTMLWrapper.layoutBridgeScript(scaleToFitWidth: scaleToFitWidth),
            injectionTime: .atDocumentEnd,
            forMainFrameOnly: true
        )
        config.userContentController.addUserScript(bridgeScript)
        let webView = WKWebView(frame: .zero, configuration: config)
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
        let htmlContent: String?
        let remoteURL: URL?
    }

    let htmlContent: String?
    let remoteURL: URL?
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
            htmlContent: htmlContent,
            remoteURL: remoteURL
        )
    }

    @MainActor
    static func hasWarmEntry(
        htmlContent: String?,
        remoteURL: URL?,
        scaleToFitWidth: Bool,
        isDarkMode: Bool
    ) -> Bool {
        InlineWKWebViewPool.shared.hasWarmEntry(
            scaleToFitWidth: scaleToFitWidth,
            signature: ContentSignature(
                isDarkMode: isDarkMode,
                scaleToFitWidth: scaleToFitWidth,
                htmlContent: htmlContent,
                remoteURL: remoteURL
            )
        )
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(
            scaleToFitWidth: scaleToFitWidth,
            allowedRemoteURL: remoteURL,
            onHeightChange: { newHeight in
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
        // Solid opaque surface eliminates per-frame offscreen alpha compositing during chat scroll.
        webView.isOpaque = true
        webView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        webView.scrollView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        webView.scrollView.isScrollEnabled = allowInternalScroll
        webView.scrollView.bounces = allowInternalScroll
        webView.scrollView.panGestureRecognizer.isEnabled = allowInternalScroll
        webView.scrollView.pinchGestureRecognizer?.isEnabled = allowInternalScroll
        if acquired.matchedWarmSignature {
            // Re-attached already-rendered DOM & IOSurface with zero re-parse or white flash.
            context.coordinator.lastLoadedSignature = sig
            if onPageColor != nil {
                webView.evaluateJavaScript("window.__agyPostPageColor && window.__agyPostPageColor(); null", completionHandler: nil)
            }
            if let onSettled {
                Task { @MainActor in onSettled(true) }
            }
            if measuredHeight < 40 {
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
            if abs(measuredHeight - newHeight) > 2.0 {
                measuredHeight = newHeight
            }
        }
        context.coordinator.onExternalLink = { url in
            openURL(url)
        }
        context.coordinator.onSettled = onSettled
        context.coordinator.onPageColor = onPageColor
        uiView.isOpaque = true
        uiView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        uiView.scrollView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        uiView.scrollView.isScrollEnabled = allowInternalScroll
        uiView.scrollView.bounces = allowInternalScroll
        uiView.scrollView.panGestureRecognizer.isEnabled = allowInternalScroll
        uiView.scrollView.pinchGestureRecognizer?.isEnabled = allowInternalScroll
        loadContent(into: uiView, coordinator: context.coordinator)
    }

    static func dismantleUIView(_ uiView: WKWebView, coordinator: Coordinator) {
        coordinator.pendingLoadTask?.cancel()
        coordinator.pendingLoadTask = nil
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
            coordinator.lastLoadedSignature = signature
            if let htmlContent {
                webView.loadHTMLString(htmlContent, baseURL: URL(string: "https://antigravity.local/"))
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
