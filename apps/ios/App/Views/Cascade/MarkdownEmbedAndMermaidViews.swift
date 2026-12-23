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
private enum WrappedEmbedHTMLCache {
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

// MARK: - Antigravity `<agent-embed>` Interactive Widget Card & Sandboxed WKWebView

internal struct MarkdownAgentEmbedCardView: View {
    let src: String
    let explicitTitle: String?
    let kind: MarkdownEmbedKind
    let isStreamingIncomplete: Bool
    let store: AntigravitySessionStore?
    var expandedSheetMode: Bool = false

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @State private var resolved: ResolvedEmbedResource?
    @State private var isLoading: Bool
    @State private var webViewHeight: CGFloat
    @State private var showFullScreenSheet: Bool = false
    @State private var showSourceCode: Bool = false
    @State private var didCopyPath: Bool = false

    init(
        src: String,
        explicitTitle: String?,
        kind: MarkdownEmbedKind,
        isStreamingIncomplete: Bool,
        store: AntigravitySessionStore?,
        expandedSheetMode: Bool = false
    ) {
        self.src = src
        self.explicitTitle = explicitTitle
        self.kind = kind
        self.isStreamingIncomplete = isStreamingIncomplete
        self.store = store
        self.expandedSheetMode = expandedSheetMode

        let trimmed = src.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = trimmed.lowercased()
        let initialResolved: ResolvedEmbedResource? = {
            guard !isStreamingIncomplete, !trimmed.isEmpty else { return nil }
            if let cached = store?.cachedEmbedResource(for: trimmed) {
                return cached
            }
            if lower.hasPrefix("data:") {
                return ResolvedEmbedResource.decodeDataURI(trimmed)
            }
            if lower.hasPrefix("https://") || lower.hasPrefix("http://") {
                return ResolvedEmbedResource(
                    uri: trimmed,
                    mimeType: ResolvedEmbedResource.inferredMimeType(for: trimmed),
                    source: .directNetwork
                )
            }
            return nil
        }()
        self._resolved = State(initialValue: initialResolved)
        self._isLoading = State(initialValue: !isStreamingIncomplete && !trimmed.isEmpty && initialResolved == nil)
        let cachedHeight = InlineEmbedHeightCache.height(for: "embed|\(trimmed)") ?? 0
        self._webViewHeight = State(initialValue: cachedHeight)
    }

    private var displayTitle: String {
        AntigravityMarkdownParser.humanReadableEmbedTitle(src: src, explicitTitle: explicitTitle)
    }

    private var shortFilename: String {
        MarkdownLinkFormatting.shortFileBadge(src)
    }

    /// Workspace-relative path (or `parent/file`) for the header, never the absolute host path.
    /// Reads `nonTrackingActiveWorkspaceURI` so scrolling/heartbeats never trigger `@Observable`
    /// invalidations on every visible inline HTML card.
    private var displayPath: String {
        ResolvedEmbedResource.displayPath(for: src, workspaceURI: store?.nonTrackingActiveWorkspaceURI)
    }

    private var isDarkMode: Bool {
        colorScheme == .dark
    }

    private var isCompactStandaloneMediaCard: Bool {
        guard !expandedSheetMode, !isStreamingIncomplete, !isLoading, let res = resolved else { return false }
        if res.isPDF && res.binaryData != nil { return true }
        if res.isVideo && (res.binaryData != nil || res.source == .directNetwork) { return true }
        if res.isAudio && (res.binaryData != nil || res.source == .directNetwork) { return true }
        return false
    }

    private var isCompactFileCodeCard: Bool {
        guard !expandedSheetMode, !isStreamingIncomplete, !isLoading, let res = resolved else { return false }
        guard !res.isHTML && !res.isSVG && !res.isImage && !res.isVideo && !res.isAudio && !res.isPDF && !res.isMermaid && kind != .markdown else {
            return false
        }
        return res.textContent?.isEmpty == false
    }

    private var cardCornerRadius: CGFloat {
        (kind == .htmlWidget || kind == .svg || resolved?.isHTML == true || resolved?.isSVG == true) ? 20 : PocketIonRadii.card
    }

    var body: some View {
        Group {
            if isCompactStandaloneMediaCard, let res = resolved {
                standaloneMediaCard(res: res)
            } else if isCompactFileCodeCard, let res = resolved, let rawText = res.textContent {
                compactFileCodeCard(res: res, rawText: rawText)
            } else {
                standardEmbedCard
            }
        }
        .onChange(of: src) { _, newSrc in
            let trimmed = newSrc.trimmingCharacters(in: .whitespacesAndNewlines)
            showSourceCode = false
            webViewHeight = InlineEmbedHeightCache.height(for: "embed|\(trimmed)") ?? 0
            if let cached = store?.cachedEmbedResource(for: trimmed) {
                resolved = cached
                isLoading = false
            } else if trimmed.lowercased().hasPrefix("data:") {
                resolved = ResolvedEmbedResource.decodeDataURI(trimmed)
                isLoading = false
            } else if trimmed.lowercased().hasPrefix("https://") || trimmed.lowercased().hasPrefix("http://") {
                resolved = ResolvedEmbedResource(
                    uri: trimmed,
                    mimeType: ResolvedEmbedResource.inferredMimeType(for: trimmed),
                    source: .directNetwork
                )
                isLoading = false
            } else {
                resolved = nil
                isLoading = !isStreamingIncomplete && !trimmed.isEmpty
            }
        }
        .onChange(of: webViewHeight) { _, newHeight in
            let trimmed = src.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                InlineEmbedHeightCache.setHeight(newHeight, for: "embed|\(trimmed)")
            }
        }
        .task(id: src) {
            guard !isStreamingIncomplete, !src.isEmpty else { return }
            await loadEmbedResource()
        }
        .sheet(isPresented: $showFullScreenSheet) {
            if let res = resolved, res.isImage, let data = res.binaryData {
                FullScreenImagePreviewSheet(
                    items: [
                        ImagePreviewItem(
                            id: "embed-img-\(src)",
                            title: displayTitle,
                            mimeType: res.mimeType,
                            binaryData: data,
                            hostResourceURI: src
                        )
                    ],
                    initialIndex: 0,
                    store: store
                )
            } else {
                EmbedFullScreenModalView(
                    title: displayTitle,
                    src: src,
                    resolved: resolved,
                    store: store,
                    displayPath: displayPath
                )
            }
        }
    }

    @ViewBuilder
    private func standaloneMediaCard(res: ResolvedEmbedResource) -> some View {
        if res.isPDF, let data = res.binaryData {
            #if canImport(PDFKit) && canImport(UIKit)
            InlinePDFThumbnailCardView(
                title: shortFilename.isEmpty ? displayTitle : shortFilename,
                data: data,
                onOpenPreview: { showFullScreenSheet = true }
            )
            #else
            standardEmbedCard
            #endif
        } else if res.isVideo {
            #if canImport(AVKit) && canImport(UIKit)
            InlineVideoPosterCardView(
                title: shortFilename.isEmpty ? displayTitle : shortFilename,
                binaryData: res.binaryData,
                remoteURL: res.source == .directNetwork ? URL(string: res.uri) : nil,
                onTapPlay: { showFullScreenSheet = true }
            )
            #else
            standardEmbedCard
            #endif
        } else if res.isAudio {
            #if canImport(AVFoundation) && canImport(UIKit)
            InlineAudioPlayerCardView(
                title: shortFilename.isEmpty ? displayTitle : shortFilename,
                binaryData: res.binaryData,
                remoteURL: res.source == .directNetwork ? URL(string: res.uri) : nil
            )
            #else
            standardEmbedCard
            #endif
        } else {
            standardEmbedCard
        }
    }

    /// Board 074 compact file code preview card (`r=18`, MIT file icon, mono path, `#0B0C0E` `r=10` well).
    private func compactFileCodeCard(res: ResolvedEmbedResource, rawText: String) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                AntigravityFileIconView(
                    path: src.isEmpty ? displayTitle : src,
                    size: 16,
                    style: .bare
                )
                Text(displayPath.isEmpty ? displayTitle : displayPath)
                    .font(.system(size: 12.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.middle)
                Spacer(minLength: PocketIonSpacing.s6)
                Button {
                    AntigravityHaptics.selection()
                    MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(src))
                    didCopyPath = true
                    Task { @MainActor in
                        try? await Task.sleep(for: .seconds(1.5))
                        didCopyPath = false
                    }
                } label: {
                    Text(didCopyPath ? lang.t("Copied", "已复制") : lang.t("Copy path", "复制路径"))
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(
                            didCopyPath
                                ? PocketIonAccentSlot.emerald.textColor
                                : AntigravityTheme.inkSecondary
                        )
                }
                .buttonStyle(.plain)
            }

            ProgressiveCodePreviewView(
                text: rawText,
                hasMoreRemoteBytes: res.hasMoreRemoteBytes,
                loadedByteCount: Int64(res.nextByteOffset ?? Int64(rawText.utf8.count)),
                initialLineLimit: 120,
                fontSize: 11.5,
                fillsAvailableHeight: false,
                useInsetWellStyle: true,
                onLoadMoreRemote: store != nil ? { await loadMoreRemoteChunk() } : nil
            )
        }
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s12)
        .padding(.leading, PocketIonSpacing.s16)
        .padding(.trailing, PocketIonSpacing.s14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
    }

    private var standardEmbedCard: some View {
        VStack(alignment: .leading, spacing: 0) {
            // Board 070 46pt Single-Line Header
            HStack(spacing: PocketIonSpacing.s8) {
                HStack(spacing: PocketIonSpacing.s6) {
                    AntigravityFileIconView(
                        path: src.isEmpty ? "embed.\(kind.displayBadge.lowercased())" : src,
                        size: 16,
                        style: .bare
                    )
                    Text(displayTitle)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .truncationMode(.middle)
                    Text("· \(kind.displayBadge)")
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                }
                .layoutPriority(0)
                .contentShape(
                    .contextMenuPreview,
                    RoundedRectangle(cornerRadius: PocketIonRadii.chip, style: .continuous)
                )
                .contextMenu {
                    if !displayPath.isEmpty {
                        Button {
                            MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(src))
                        } label: {
                            Label(lang.t("Copy Path", "复制路径"), systemImage: "doc.on.doc")
                        }
                    }
                } preview: {
                    CompactContextPreviewCard(
                        title: displayTitle,
                        subtitle: displayPath,
                        subtitleIsMonospaced: true,
                        systemImage: "doc.text.fill",
                        accentSlot: .neutral
                    )
                }

                Spacer(minLength: PocketIonSpacing.s6)

                if expandedSheetMode,
                   resolved?.textContent != nil && (resolved?.isHTML == true || resolved?.isSVG == true) {
                    Button {
                        withAnimation(.easeInOut(duration: 0.16)) {
                            showSourceCode.toggle()
                        }
                    } label: {
                        Text(showSourceCode ? lang.t("Preview", "预览") : lang.t("Source", "源码"))
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .padding(.horizontal, PocketIonSpacing.s10)
                            .frame(height: 30)
                            .background(AntigravityTheme.attachmentChipFill, in: Capsule())
                            .overlay(
                                Capsule()
                                    .strokeBorder(AntigravityTheme.attachmentChipBorder, lineWidth: 1)
                            )
                    }
                    .buttonStyle(.plain)
                    .fixedSize(horizontal: true, vertical: false)
                    .layoutPriority(2)
                }

                if !expandedSheetMode && canPresentInteractivePreview {
                    Button {
                        AntigravityHaptics.selection()
                        showFullScreenSheet = true
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "arrow.up.left.and.arrow.down.right")
                                .font(.system(size: 11.5, weight: .semibold))
                            Text(lang.t("Open Preview", "全屏预览"))
                                .font(.system(size: 12.5, weight: .semibold))
                                .lineLimit(1)
                        }
                        .fixedSize(horizontal: true, vertical: false)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, PocketIonSpacing.s10)
                        .frame(height: 30)
                        .background(AntigravityTheme.attachmentChipFill, in: Capsule())
                        .overlay(
                            Capsule()
                                .strokeBorder(AntigravityTheme.attachmentChipBorder, lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)
                    .fixedSize(horizontal: true, vertical: false)
                    .layoutPriority(2)
                }
            }
            .padding(.leading, PocketIonSpacing.s14)
            .padding(.trailing, PocketIonSpacing.s8)
            .frame(height: 46)

            Rectangle()
                .fill(AntigravityTheme.glassHairline)
                .frame(height: 1)

            // Body Content
            if isStreamingIncomplete {
                // Centered streaming placeholder sized near the inline cap to minimize height jump
                VStack(spacing: PocketIonSpacing.s10) {
                    PocketIonRingSpinner(
                        size: 22,
                        tint: AntigravityTheme.inkReading,
                        respectsShowDelay: false
                    )
                    Text(lang.t("Streaming interactive embed…", "正在流式接收交互式组件…"))
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity)
                .frame(height: inlineWebPlaceholderHeight)
                .background(AntigravityTheme.surfaceObsidian)
            } else if isLoading {
                VStack(spacing: PocketIonSpacing.s10) {
                    PocketIonRingSpinner(
                        size: 18,
                        tint: AntigravityTheme.inkSecondary,
                        respectsShowDelay: false
                    )
                    Text(lang.t("Loading \(shortFilename.isEmpty ? "artifact" : shortFilename)…", "正在加载 \(shortFilename.isEmpty ? "产物" : shortFilename)…"))
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity)
                .frame(height: inlineWebPlaceholderHeight)
                .background(AntigravityTheme.surfaceObsidian)
            } else if showSourceCode, let res = resolved, let rawText = res.textContent {
                ProgressiveCodePreviewView(
                    text: rawText,
                    hasMoreRemoteBytes: res.hasMoreRemoteBytes,
                    loadedByteCount: Int64(res.nextByteOffset ?? Int64(rawText.utf8.count)),
                    initialLineLimit: expandedSheetMode ? 300 : 160,
                    fontSize: expandedSheetMode ? 12 : 11.5,
                    fillsAvailableHeight: expandedSheetMode,
                    onLoadMoreRemote: store != nil ? { await loadMoreRemoteChunk() } : nil
                )
                .frame(maxHeight: expandedSheetMode ? .infinity : 260)
                .background(AntigravityTheme.surfaceCodeBlock)
            } else if let res = resolved, res.isHTML || res.isSVG, let htmlText = res.textContent {
                #if canImport(WebKit) && canImport(UIKit)
                let documentHTML = WrappedEmbedHTMLCache.wrappedDocument(
                    rawContent: htmlText,
                    isSVG: res.isSVG,
                    isDarkMode: isDarkMode,
                    scaleToFitWidth: !expandedSheetMode
                )
                if expandedSheetMode {
                    SandboxedHTMLWidgetWebView(
                        htmlContent: documentHTML,
                        remoteURL: nil,
                        allowInternalScroll: true,
                        scaleToFitWidth: false,
                        isDarkMode: isDarkMode,
                        measuredHeight: $webViewHeight
                    )
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(AntigravityTheme.surfaceObsidian)
                } else {
                    inlineCappedWebPreview(
                        htmlContent: documentHTML,
                        remoteURL: nil,
                        minHeight: CGFloat(InlineEmbedSizingPolicy.defaultMinInlineHeight),
                        maxHeight: inlineWebPreviewMaxHeight
                    )
                }
                #else
                unavailableEmbedFooter(reason: lang.t("Interactive HTML preview is available on iOS.", "交互式 HTML 预览仅在 iOS 上可用。"))
                #endif
            } else if let res = resolved, res.source == .directNetwork, let url = URL(string: res.uri) {
                #if canImport(WebKit) && canImport(UIKit)
                if expandedSheetMode {
                    SandboxedHTMLWidgetWebView(
                        htmlContent: nil,
                        remoteURL: url,
                        allowInternalScroll: true,
                        scaleToFitWidth: false,
                        isDarkMode: isDarkMode,
                        measuredHeight: $webViewHeight
                    )
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(AntigravityTheme.surfaceObsidian)
                } else {
                    inlineCappedWebPreview(
                        htmlContent: nil,
                        remoteURL: url,
                        minHeight: CGFloat(InlineEmbedSizingPolicy.defaultMinInlineHeight),
                        maxHeight: inlineWebPreviewMaxHeight
                    )
                }
                #else
                unavailableEmbedFooter(reason: res.uri)
                #endif
            } else if let res = resolved, res.isImage, let data = res.binaryData {
                #if canImport(UIKit)
                InlineEmbedImageView(
                    cacheKey: "embed-img:\(src):\(data.count)",
                    binaryData: data,
                    maxPixelSide: 960,
                    onTap: { showFullScreenSheet = true },
                    unavailableReason: lang.t("Could not decode image data.", "无法解码图片数据。")
                )
                #else
                unavailableEmbedFooter(reason: lang.t("Image preview is available on iOS.", "图片预览仅在 iOS 上可用。"))
                #endif
            } else if let res = resolved, res.isVideo, (res.binaryData != nil || res.source == .directNetwork) {
                #if canImport(AVKit) && canImport(UIKit)
                SandboxedVideoPlayerView(
                    binaryData: res.binaryData,
                    remoteURL: res.source == .directNetwork ? URL(string: res.uri) : nil,
                    fileNameHint: shortFilename.isEmpty ? "video.mp4" : shortFilename
                )
                .frame(height: 260)
                .background(Color.black)
                #else
                unavailableEmbedFooter(reason: lang.t("Video preview is available on iOS.", "视频预览仅在 iOS 上可用。"))
                #endif
            } else if let res = resolved, res.isAudio, (res.binaryData != nil || res.source == .directNetwork) {
                #if canImport(AVKit) && canImport(UIKit)
                SandboxedVideoPlayerView(
                    binaryData: res.binaryData,
                    remoteURL: res.source == .directNetwork ? URL(string: res.uri) : nil,
                    fileNameHint: shortFilename.isEmpty ? "audio.m4a" : shortFilename
                )
                .frame(height: 120)
                .background(Color.black)
                #else
                unavailableEmbedFooter(reason: lang.t("Audio preview is available on iOS.", "音频预览仅在 iOS 上可用。"))
                #endif
            } else if let res = resolved, res.isPDF, let data = res.binaryData {
                #if canImport(PDFKit) && canImport(UIKit)
                SandboxedPDFPreviewView(data: data)
                    .frame(height: 420)
                    .background(AntigravityTheme.surfaceCodeBlock)
                #else
                unavailableEmbedFooter(reason: lang.t("PDF preview is available on iOS.", "PDF 预览仅在 iOS 上可用。"))
                #endif
            } else if let res = resolved, res.isMermaid, let source = res.textContent, !source.isEmpty {
                AntigravityMarkdownView(markdown: "```mermaid\n\(source)\n```", variant: .blockquote, store: store)
                    .padding(PocketIonSpacing.s12)
            } else if let res = resolved, let mdText = res.textContent, kind == .markdown {
                AntigravityMarkdownView(markdown: mdText, variant: .blockquote, store: store)
                    .padding(PocketIonSpacing.s12)
            } else if let res = resolved, let rawText = res.textContent, !rawText.isEmpty {
                ProgressiveCodePreviewView(
                    text: rawText,
                    hasMoreRemoteBytes: res.hasMoreRemoteBytes,
                    loadedByteCount: Int64(res.nextByteOffset ?? Int64(rawText.utf8.count)),
                    initialLineLimit: expandedSheetMode ? 300 : 120,
                    fontSize: expandedSheetMode ? 12 : 11.5,
                    fillsAvailableHeight: expandedSheetMode,
                    onLoadMoreRemote: store != nil ? { await loadMoreRemoteChunk() } : nil
                )
                .frame(maxHeight: expandedSheetMode ? .infinity : 280)
                .background(AntigravityTheme.surfaceCodeBlock)
            } else if let res = resolved, res.isDocument, let data = res.binaryData, !data.isEmpty {
                #if canImport(QuickLook) && canImport(UIKit)
                QuickLookDocumentLauncher(
                    data: data,
                    fileName: (ResolvedEmbedResource.normalizePath(src) as NSString).lastPathComponent
                )
                #else
                unavailableEmbedFooter(reason: lang.t("Document preview is available on iOS.", "文档预览仅在 iOS 上可用。"), canRetry: false)
                #endif
            } else if let res = resolved, let data = res.binaryData, !data.isEmpty {
                unavailableEmbedFooter(
                    reason: lang.t(
                        "Preview isn't available for this file type. Copy the path to open it on your computer.",
                        "暂不支持预览此文件类型。可复制路径后在电脑上打开。"
                    ),
                    canRetry: false
                )
            } else {
                unavailableEmbedFooter(reason: nil)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: expandedSheetMode ? .infinity : nil, alignment: .topLeading)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: cardCornerRadius, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: cardCornerRadius, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
    }

    private var viewportHeightPt: Double {
        #if canImport(UIKit)
        let windowScenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        if let activeWindow = windowScenes
            .first(where: { $0.activationState == .foregroundActive })?
            .windows.first(where: \.isKeyWindow)
            ?? windowScenes.first?.windows.first {
            let h = Double(activeWindow.bounds.height)
            if h.isFinite && h > 0 { return h }
        }
        #endif
        return 0
    }

    /// Adaptive cap for inline web previews (~1/3 of viewport height, bounded for compact/expanded layouts).
    private var inlineWebPreviewMaxHeight: CGFloat {
        CGFloat(
            InlineEmbedSizingPolicy.maxInlineHeight(
                viewportHeight: viewportHeightPt,
                isCompactVertical: duoLayout.isPartiallyFolded || !duoLayout.isRegularVertical,
                isExpandedWorkbench: duoLayout.isExpandedWorkbench
            )
        )
    }

    private var inlineWebPlaceholderHeight: CGFloat {
        CGFloat(
            InlineEmbedSizingPolicy.placeholderHeight(
                maxInlineHeight: Int(inlineWebPreviewMaxHeight)
            )
        )
    }

    #if canImport(WebKit) && canImport(UIKit)
    @ViewBuilder
    private func inlineCappedWebPreview(
        htmlContent: String?,
        remoteURL: URL?,
        minHeight: CGFloat,
        maxHeight: CGFloat
    ) -> some View {
        let metrics = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight: webViewHeight >= 40 ? Double(webViewHeight) : nil,
            maxInlineHeight: Int(maxHeight),
            minInlineHeight: Int(minHeight)
        )
        let isTruncated = metrics.isTruncated
        let displayHeight = CGFloat(metrics.displayHeight)
        ZStack(alignment: .bottom) {
            SandboxedHTMLWidgetWebView(
                htmlContent: htmlContent,
                remoteURL: remoteURL,
                allowInternalScroll: false,
                scaleToFitWidth: true,
                isDarkMode: isDarkMode,
                isScrollingActive: { [weak store] in store?.isUiBusyForPreload == true },
                measuredHeight: $webViewHeight
            )
            .frame(height: displayHeight)
            .background(AntigravityTheme.surfaceObsidian)

            if isTruncated {
                LinearGradient(
                    colors: [
                        AntigravityTheme.surfaceObsidian.opacity(0),
                        AntigravityTheme.surfaceObsidian.opacity(0.94),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: 36)
                .allowsHitTesting(false)
            }
        }
    }
    #endif

    private var canPresentInteractivePreview: Bool {
        guard let res = resolved else { return false }
        return (res.textContent != nil && (res.isHTML || res.isSVG))
            || res.source == .directNetwork
            || (res.isImage && res.binaryData != nil)
            || (res.isVideo && (res.binaryData != nil || res.source == .directNetwork))
            || (res.isPDF && res.binaryData != nil)
            || (res.textContent?.isEmpty == false)
    }

    private func loadEmbedResource() async {
        let trimmed = src.trimmingCharacters(in: .whitespacesAndNewlines)
        if let cached = store?.cachedEmbedResource(for: trimmed) {
            resolved = cached
            isLoading = false
            return
        }
        if let current = resolved,
           current.uri == trimmed || ResolvedEmbedResource.normalizePath(current.uri) == ResolvedEmbedResource.normalizePath(trimmed) {
            isLoading = false
            return
        }
        isLoading = true
        defer {
            isLoading = false
        }
        if let store {
            resolved = await store.resolveEmbedResource(uri: src)
        } else if src.lowercased().hasPrefix("data:") {
            resolved = ResolvedEmbedResource.decodeDataURI(src)
        } else if src.lowercased().hasPrefix("https://") || src.lowercased().hasPrefix("http://") {
            resolved = ResolvedEmbedResource(
                uri: src,
                mimeType: ResolvedEmbedResource.inferredMimeType(for: src),
                source: .directNetwork
            )
        }
    }

    private func loadMoreRemoteChunk() async -> Bool {
        guard let store, let current = resolved, current.hasMoreRemoteBytes else {
            return false
        }
        guard let updated = await store.loadMoreEmbedResource(for: current) else {
            return false
        }
        resolved = updated
        return true
    }

    @ViewBuilder
    private func unavailableEmbedFooter(reason: String?, canRetry: Bool = true) -> some View {
        let isLocalHostPath = src.lowercased().hasPrefix("file://") || src.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("/")
        let desktopKind = MarkdownDesktopOnlyLinkKind.detect(destination: src, label: explicitTitle)
        let isDesktopOnlyPanel = kind == .sidecar || desktopKind != nil
        let effectiveCanRetry = canRetry && !isDesktopOnlyPanel
        VStack(alignment: .leading, spacing: 8) {
            Text(
                reason ?? (
                    isDesktopOnlyPanel
                        ? (desktopKind ?? .desktopPanel).alertMessage(language: lang)
                        : isLocalHostPath
                        ? lang.t(
                            "Host-local artifact on your paired machine. Tap Retry when Desktop or Cloud host is online, or copy the file path.",
                            "此产物位于已配对主机本地。请在桌面端或云端宿主在线时点击重试，或复制文件路径。"
                        )
                        : lang.t("Interactive embed preview unavailable.", "暂无法预览交互式嵌入内容。")
                )
            )
            .font(.system(size: 12.5))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .fixedSize(horizontal: false, vertical: true)

            HStack(spacing: 8) {
                if effectiveCanRetry, store != nil {
                    Button {
                        Task { await loadEmbedResource() }
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 11, weight: .semibold))
                            Text(lang.t("Retry", "重试"))
                                .font(.system(size: 12, weight: .semibold))
                        }
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.horizontal, 11)
                        .padding(.vertical, 6)
                        .background(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }

                Button {
                    MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(src))
                    withAnimation(.easeInOut(duration: 0.15)) {
                        didCopyPath = true
                    }
                    Task { @MainActor in
                        try? await Task.sleep(for: .seconds(1.5))
                        withAnimation(.easeInOut(duration: 0.15)) {
                            didCopyPath = false
                        }
                    }
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: didCopyPath ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 11, weight: .semibold))
                        Text(didCopyPath ? lang.t("Path Copied", "已复制路径") : lang.t("Copy Path", "复制路径"))
                            .font(.system(size: 12, weight: .semibold))
                    }
                    .foregroundStyle(didCopyPath ? AntigravityTheme.statusDone : AntigravityTheme.inkLabel)
                    .padding(.horizontal, 11)
                    .padding(.vertical, 6)
                    .background(AntigravityTheme.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Spacer()
            }
        }
        .padding(12)
    }
}

/// Off-main-thread chunked code/text preview with virtualized `LazyVStack` blocks,
/// bidirectional scrolling, progressive local "Load more" / "Show all", and 2 MB offset-based
/// remote continuation so multi-megabyte files never block the main thread.
internal struct ProgressiveCodePreviewView: View {
    let text: String
    let hasMoreRemoteBytes: Bool
    let loadedByteCount: Int64
    let initialLineLimit: Int
    let fontSize: CGFloat
    let fillsAvailableHeight: Bool
    var useInsetWellStyle: Bool = false
    let onLoadMoreRemote: (() async -> Bool)?

    private static let linesPerBlock = 60
    private static let localPageStepLines = 400

    @Environment(\.appLanguage) private var lang
    @State private var blocks: [String] = []
    @State private var totalLines: Int = 0
    @State private var visibleLineLimit: Int
    @State private var isPreparingChunks: Bool = true
    @State private var isLoadingRemoteMore: Bool = false
    @State private var remoteLoadFailed: Bool = false

    init(
        text: String,
        hasMoreRemoteBytes: Bool,
        loadedByteCount: Int64,
        initialLineLimit: Int = 300,
        fontSize: CGFloat = 12,
        fillsAvailableHeight: Bool = true,
        useInsetWellStyle: Bool = false,
        onLoadMoreRemote: (() async -> Bool)? = nil
    ) {
        self.text = text
        self.hasMoreRemoteBytes = hasMoreRemoteBytes
        self.loadedByteCount = loadedByteCount
        self.initialLineLimit = initialLineLimit
        self.fontSize = fontSize
        self.fillsAvailableHeight = fillsAvailableHeight
        self.useInsetWellStyle = useInsetWellStyle
        self.onLoadMoreRemote = onLoadMoreRemote
        self._visibleLineLimit = State(initialValue: initialLineLimit)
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

    private var shouldShowFooter: Bool {
        !isPreparingChunks && (hasMoreLocalLines || hasMoreRemoteBytes || isLoadingRemoteMore || remoteLoadFailed)
    }

    private var formattedLoadedSize: String {
        ByteCountFormatter.string(fromByteCount: max(0, loadedByteCount), countStyle: .file)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: useInsetWellStyle ? PocketIonSpacing.s8 : 0) {
            Group {
                if isPreparingChunks && blocks.isEmpty {
                    HStack(spacing: PocketIonSpacing.s8) {
                        PocketIonRingSpinner(size: 13, tint: AntigravityTheme.inkSecondary, respectsShowDelay: false)
                        Text(lang.t("Preparing code preview…", "正在准备代码预览…"))
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Spacer()
                    }
                    .padding(PocketIonSpacing.s12)
                    .frame(maxHeight: fillsAvailableHeight ? .infinity : nil, alignment: .topLeading)
                } else {
                    ScrollView([.vertical, .horizontal], showsIndicators: true) {
                        LazyVStack(alignment: .leading, spacing: 0) {
                            ForEach(0..<visibleBlockCount, id: \.self) { idx in
                                Text(blocks[idx])
                                    .font(.system(size: fontSize, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.inkLabel)
                                    .fixedSize(horizontal: true, vertical: false)
                                    .textSelection(.enabled)
                            }
                        }
                        .padding(useInsetWellStyle ? 10 : 12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .frame(
                        maxWidth: .infinity,
                        maxHeight: fillsAvailableHeight ? .infinity : (useInsetWellStyle ? 200 : nil)
                    )
                }
            }
            .background(useInsetWellStyle ? AntigravityTheme.surfaceCodeBlock : Color.clear)
            .clipShape(RoundedRectangle(cornerRadius: useInsetWellStyle ? 10 : 0, style: .continuous))

            if shouldShowFooter || (useInsetWellStyle && totalLines > 0) {
                if !useInsetWellStyle {
                    Rectangle()
                        .fill(AntigravityTheme.glassHairline)
                        .frame(height: 1)
                }

                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Text(footerStatusText)
                            .font(.system(size: 12))
                            .monospacedDigit()
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)

                        Spacer(minLength: PocketIonSpacing.s4)

                        if hasMoreLocalLines {
                            Button {
                                visibleLineLimit += Self.localPageStepLines
                            } label: {
                                Text(lang.t("Load more", "加载更多"))
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            }
                            .buttonStyle(.plain)

                            if totalLines - displayedLineCount > Self.localPageStepLines {
                                Button {
                                    visibleLineLimit = totalLines
                                } label: {
                                    Text(lang.t("Show all", "显示全部"))
                                        .font(.system(size: 12, weight: .medium))
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                }
                                .buttonStyle(.plain)
                            }
                        } else if hasMoreRemoteBytes, onLoadMoreRemote != nil {
                            Button {
                                triggerLoadMoreRemote()
                            } label: {
                                HStack(spacing: 5) {
                                    if isLoadingRemoteMore {
                                        PocketIonRingSpinner(size: 11, tint: AntigravityTheme.inkReading, respectsShowDelay: false)
                                    }
                                    Text(
                                        isLoadingRemoteMore
                                            ? lang.t("Loading…", "加载中…")
                                            : lang.t("Load more (+2 MB)", "加载更多 (+2 MB)")
                                    )
                                    .font(.system(size: 12, weight: .semibold))
                                }
                                .foregroundStyle(AntigravityTheme.inkReading)
                            }
                            .buttonStyle(.plain)
                            .disabled(isLoadingRemoteMore)
                        }
                    }

                    if remoteLoadFailed {
                        Text(lang.t("Failed to load next chunk. Tap Load more to retry.", "加载下一分块失败，请点击“加载更多”重试。"))
                            .font(.system(size: 11.5))
                            .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    }
                }
                .padding(.horizontal, useInsetWellStyle ? 0 : PocketIonSpacing.s12)
                .padding(.vertical, useInsetWellStyle ? 0 : PocketIonSpacing.s8)
            }
        }
        .task(id: text.count) {
            let sourceText = text
            let linesPerBlock = Self.linesPerBlock
            isPreparingChunks = blocks.isEmpty
            let result = await Task.detached(priority: .userInitiated) {
                Self.buildChunks(from: sourceText, linesPerBlock: linesPerBlock)
            }.value
            guard !Task.isCancelled else { return }
            blocks = result.blocks
            totalLines = result.totalLines
            isPreparingChunks = false
        }
    }

    private var footerStatusText: String {
        if hasMoreRemoteBytes {
            return lang.t(
                "Showing 1–\(displayedLineCount) of \(totalLines)+ lines · \(formattedLoadedSize)",
                "显示 1–\(displayedLineCount) / \(totalLines)+ 行 · \(formattedLoadedSize)"
            )
        }
        return lang.t(
            "Showing 1–\(displayedLineCount) of \(totalLines) lines",
            "显示 1–\(displayedLineCount) / \(totalLines) 行"
        )
    }

    private func triggerLoadMoreRemote() {
        guard !isLoadingRemoteMore, let onLoadMoreRemote else { return }
        isLoadingRemoteMore = true
        remoteLoadFailed = false
        Task {
            let ok = await onLoadMoreRemote()
            isLoadingRemoteMore = false
            if ok {
                visibleLineLimit += Self.localPageStepLines
            } else {
                remoteLoadFailed = true
            }
        }
    }

    nonisolated private static func buildChunks(
        from rawText: String,
        linesPerBlock: Int
    ) -> (blocks: [String], totalLines: Int) {
        guard !rawText.isEmpty else { return ([], 0) }
        let lines = rawText.split(separator: "\n", omittingEmptySubsequences: false)
        let total = lines.count
        var result: [String] = []
        result.reserveCapacity((total + linesPerBlock - 1) / linesPerBlock)
        var start = 0
        while start < total {
            let end = min(total, start + linesPerBlock)
            result.append(lines[start..<end].joined(separator: "\n"))
            start = end
        }
        return (result, total)
    }
}

// MARK: - Board 071 Fullscreen Embed Modal (Floating Glass Top Chrome)

internal struct EmbedFullScreenModalView: View {
    let title: String
    let src: String
    let resolved: ResolvedEmbedResource?
    var store: AntigravitySessionStore? = nil
    /// Workspace-relative path shown under the title; empty hides the line.
    var displayPath: String = ""
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @State private var dummyHeight: CGFloat = 600
    @State private var currentResolved: ResolvedEmbedResource?
    @State private var showSourceCode: Bool = false
    #if canImport(UIKit)
    @State private var shareActivityItems: [Any]? = nil
    #endif

    init(
        title: String,
        src: String,
        resolved: ResolvedEmbedResource?,
        store: AntigravitySessionStore? = nil,
        displayPath: String = ""
    ) {
        self.title = title
        self.src = src
        self.resolved = resolved
        self.store = store
        self.displayPath = displayPath
        self._currentResolved = State(initialValue: resolved)
    }

    private var activeResolved: ResolvedEmbedResource? {
        currentResolved ?? resolved
    }

    private var isDarkMode: Bool {
        colorScheme == .dark
    }

    private var isSandboxedLocalHTML: Bool {
        guard let res = activeResolved else { return false }
        return (res.isHTML || res.isSVG) && res.textContent != nil
    }

    private var headerSubtitle: String? {
        if isSandboxedLocalHTML {
            return lang.t("Sandboxed preview · no network", "沙盒预览 · 无网络访问")
        }
        return displayPath.isEmpty ? nil : displayPath
    }

    private func triggerShare() {
        #if canImport(UIKit)
        var items: [Any] = []
        if let text = activeResolved?.textContent, !text.isEmpty {
            items.append(text)
        } else if let data = activeResolved?.binaryData, !data.isEmpty {
            items.append(data)
        } else if let url = URL(string: src), src.lowercased().hasPrefix("http") {
            items.append(url)
        } else if !src.isEmpty {
            items.append(src)
        }
        if !items.isEmpty {
            shareActivityItems = items
        }
        #endif
    }

    var body: some View {
        VStack(spacing: 0) {
            // Board 071 Floating Glass Top Bar (`Done` | stacked title+subtitle | `Share` + `More`)
            ZStack {
                VStack(spacing: 1.5) {
                    Text(title)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .truncationMode(.middle)
                    if let headerSubtitle {
                        Text(headerSubtitle)
                            .font(.system(size: 11.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.middle)
                    }
                }
                .padding(.horizontal, 104)
                .accessibilityElement(children: .combine)

                HStack(spacing: PocketIonSpacing.s8) {
                    AntigravityGlassCapsuleButton(
                        title: lang.t("Done", "完成"),
                        foregroundColor: AntigravityTheme.inkReading,
                        height: 40,
                        accessibilityIdentifier: "embed-fullscreen-done"
                    ) {
                        dismiss()
                    }

                    Spacer(minLength: PocketIonSpacing.s8)

                    AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
                        HStack(spacing: PocketIonSpacing.s8) {
                            AntigravityGlassIconButton(
                                systemImage: "square.and.arrow.up",
                                diameter: 40,
                                iconSize: 15,
                                iconTint: AntigravityTheme.inkReading,
                                accessibilityLabel: lang.t("Share preview", "分享预览"),
                                accessibilityIdentifier: "embed-fullscreen-share"
                            ) {
                                triggerShare()
                            }

                            Menu {
                                if isSandboxedLocalHTML {
                                    Button {
                                        showSourceCode.toggle()
                                    } label: {
                                        Label(
                                            showSourceCode
                                                ? lang.t("View Rendered Preview", "查看渲染预览")
                                                : lang.t("View Source", "查看源码"),
                                            systemImage: showSourceCode ? "eye" : "chevron.left.forwardslash.chevron.right"
                                        )
                                    }
                                }
                                if let text = activeResolved?.textContent, !text.isEmpty {
                                    Button {
                                        MarkdownClipboardHelper.copyText(text)
                                        AntigravityHaptics.selection()
                                    } label: {
                                        Label(lang.t("Copy Source", "复制源码"), systemImage: "doc.on.doc")
                                    }
                                }
                                if !src.isEmpty {
                                    Button {
                                        MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(src))
                                        AntigravityHaptics.selection()
                                    } label: {
                                        Label(lang.t("Copy Path", "复制路径"), systemImage: "link")
                                    }
                                }
                            } label: {
                                Image(systemName: "ellipsis")
                                    .font(.system(size: 15, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .frame(width: 40, height: 40)
                                    .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                                    .contentShape(Circle())
                            }
                            .accessibilityLabel(lang.t("More options", "更多操作"))
                        }
                    }
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s8)
            .frame(minHeight: 56)
            .background(AntigravityTheme.surfaceCodeBlock)

            Rectangle()
                .fill(AntigravityTheme.glassHairline)
                .frame(height: 1)

            Group {
                if showSourceCode, let text = activeResolved?.textContent, !text.isEmpty {
                    ProgressiveCodePreviewView(
                        text: text,
                        hasMoreRemoteBytes: activeResolved?.hasMoreRemoteBytes ?? false,
                        loadedByteCount: Int64(activeResolved?.nextByteOffset ?? Int64(text.utf8.count)),
                        initialLineLimit: 300,
                        fontSize: 12,
                        fillsAvailableHeight: true,
                        onLoadMoreRemote: nil
                    )
                } else if let res = activeResolved, (res.isHTML || res.isSVG), let htmlText = res.textContent {
                    #if canImport(WebKit) && canImport(UIKit)
                    let doc = res.isSVG
                        ? AntigravityEmbedHTMLWrapper.wrapSVG(htmlText, isDarkMode: isDarkMode)
                        : AntigravityEmbedHTMLWrapper.wrapHTML(htmlText, isDarkMode: isDarkMode)
                    SandboxedHTMLWidgetWebView(
                        htmlContent: doc,
                        remoteURL: nil,
                        allowInternalScroll: true,
                        isDarkMode: isDarkMode,
                        measuredHeight: $dummyHeight
                    )
                    #else
                    Text(htmlText)
                    #endif
                } else if let res = activeResolved, res.source == .directNetwork, let url = URL(string: res.uri) {
                    #if canImport(WebKit) && canImport(UIKit)
                    SandboxedHTMLWidgetWebView(
                        htmlContent: nil,
                        remoteURL: url,
                        allowInternalScroll: true,
                        isDarkMode: isDarkMode,
                        measuredHeight: $dummyHeight
                    )
                    #else
                    Text(res.uri)
                    #endif
                } else if let res = activeResolved, res.isImage, let data = res.binaryData {
                    #if canImport(UIKit)
                    if let img = UIImage(data: data) {
                        ScrollView([.horizontal, .vertical]) {
                            Image(uiImage: img)
                                .resizable()
                                .scaledToFit()
                                .padding(12)
                        }
                    }
                    #endif
                } else if let res = activeResolved, res.isVideo, (res.binaryData != nil || res.source == .directNetwork) {
                    #if canImport(AVKit) && canImport(UIKit)
                    SandboxedVideoPlayerView(
                        binaryData: res.binaryData,
                        remoteURL: res.source == .directNetwork ? URL(string: res.uri) : nil,
                        fileNameHint: MarkdownLinkFormatting.shortFileBadge(src)
                    )
                    .background(Color.black)
                    #endif
                } else if let res = activeResolved, res.isPDF, let data = res.binaryData {
                    #if canImport(PDFKit) && canImport(UIKit)
                    SandboxedPDFPreviewView(data: data)
                    #endif
                } else if let res = activeResolved, res.isMermaid, let source = res.textContent, !source.isEmpty {
                    ScrollView {
                        AntigravityMarkdownView(markdown: "```mermaid\n\(source)\n```", store: store)
                            .padding(16)
                    }
                } else if let res = activeResolved, let text = res.textContent, !text.isEmpty,
                          MarkdownEmbedKind.detect(from: src) == .markdown {
                    ScrollView {
                        AntigravityMarkdownView(markdown: text, store: store)
                            .padding(16)
                    }
                } else if let res = activeResolved, let text = res.textContent, !text.isEmpty {
                    ProgressiveCodePreviewView(
                        text: text,
                        hasMoreRemoteBytes: res.hasMoreRemoteBytes,
                        loadedByteCount: Int64(res.nextByteOffset ?? Int64(text.utf8.count)),
                        initialLineLimit: 300,
                        fontSize: 12,
                        fillsAvailableHeight: true,
                        onLoadMoreRemote: store != nil ? {
                            guard let store, let cur = activeResolved, cur.hasMoreRemoteBytes else { return false }
                            guard let updated = await store.loadMoreEmbedResource(for: cur) else { return false }
                            currentResolved = updated
                            return true
                        } : nil
                    )
                } else {
                    Text(src)
                        .font(.system(size: 13, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(16)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea(edges: .bottom))
        }
        .background(AntigravityTheme.surfaceCodeBlock.ignoresSafeArea())
        #if canImport(UIKit)
        .sheet(isPresented: Binding(
            get: { shareActivityItems != nil },
            set: { if !$0 { shareActivityItems = nil } }
        )) {
            if let shareActivityItems {
                EmbedActivityShareSheet(activityItems: shareActivityItems)
                    .ignoresSafeArea()
            }
        }
        #endif
        .antigravityDuoSheetBehavior(disableVerticalBar: true, placement: .centered)
    }
}

#if canImport(UIKit)
private struct EmbedActivityShareSheet: UIViewControllerRepresentable {
    let activityItems: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: activityItems, applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
#endif

internal struct RemoteArtifactPreviewSheet: View {
    let uri: String
    let store: AntigravitySessionStore?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.appLanguage) private var lang

    private var isFullHeightPreview: Bool {
        let category = ResolvedEmbedResource.fileCategory(for: uri)
        if category == .text || category == .html || category == .svg {
            return true
        }
        let lower = uri.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return lower.hasPrefix("http://") || lower.hasPrefix("https://")
    }

    var body: some View {
        NavigationStack {
            Group {
                if isFullHeightPreview {
                    MarkdownAgentEmbedCardView(
                        src: uri,
                        explicitTitle: nil,
                        kind: MarkdownEmbedKind.detect(from: uri),
                        isStreamingIncomplete: false,
                        store: store,
                        expandedSheetMode: true
                    )
                    .padding(14)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ScrollView {
                        MarkdownAgentEmbedCardView(
                            src: uri,
                            explicitTitle: nil,
                            kind: MarkdownEmbedKind.detect(from: uri),
                            isStreamingIncomplete: false,
                            store: store
                        )
                        .padding(14)
                    }
                }
            }
            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            .navigationTitle(AntigravityMarkdownParser.humanReadableEmbedTitle(src: uri))
            #if os(iOS)
            .navigationBarTitleDisplayMode(.inline)
            #endif
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(lang.t("Done", "完成")) { dismiss() }
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                .antigravityDuoToolbarVisibilityPriority(.high)
            }
        }
        .antigravityDuoSheetBehavior(disableVerticalBar: true, placement: .centered)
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
          html, body {
            margin: 0;
            padding: 0;
            background: var(--background);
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
/// Board 074 lightweight inline PDF card: async miniature page thumbnails (`52×60`, `r=6`) +
/// `"N pages · X MB"` metadata + `"Open Preview"`, avoiding a heavy inline `PDFView` inside chat.
private struct InlinePDFThumbnailCardView: View {
    let title: String
    let data: Data
    let onOpenPreview: () -> Void

    @Environment(\.appLanguage) private var lang
    @State private var pageCount: Int = 0
    @State private var thumbnails: [UIImage] = []

    private var formattedSize: String {
        ByteCountFormatter.string(fromByteCount: Int64(data.count), countStyle: .file)
    }

    private var metadataLine: String {
        if pageCount > 0 {
            return lang.t(
                "\(pageCount) \(pageCount == 1 ? "page" : "pages") · \(formattedSize)",
                "\(pageCount) 页 · \(formattedSize)"
            )
        }
        return formattedSize
    }

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            onOpenPreview()
        } label: {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                HStack(spacing: PocketIonSpacing.s10) {
                    Image(systemName: "doc.fill")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.coral.glyphColor)

                    VStack(alignment: .leading, spacing: 2) {
                        Text(title)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .truncationMode(.middle)
                        Text(metadataLine)
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }

                    Spacer(minLength: PocketIonSpacing.s6)

                    Text(lang.t("Open Preview", "打开预览"))
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }

                if !thumbnails.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: PocketIonSpacing.s6) {
                            ForEach(Array(thumbnails.enumerated()), id: \.offset) { _, image in
                                Image(uiImage: image)
                                    .resizable()
                                    .scaledToFill()
                                    .frame(width: 52, height: 60)
                                    .background(Color.white)
                                    .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 6, style: .continuous)
                                            .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 0.75)
                                    )
                            }
                        }
                    }
                }
            }
            .padding(PocketIonSpacing.s12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCard)
            .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .contentShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.95))
        .task(id: data.count) {
            let pdfData = data
            let result = await Task.detached(priority: .utility) { () -> (Int, [UIImage]) in
                guard let doc = PDFDocument(data: pdfData) else { return (0, []) }
                let count = doc.pageCount
                let limit = min(count, 5)
                var imgs: [UIImage] = []
                imgs.reserveCapacity(limit)
                for idx in 0..<limit {
                    if let page = doc.page(at: idx) {
                        imgs.append(page.thumbnail(of: CGSize(width: 104, height: 120), for: .mediaBox))
                    }
                }
                return (count, imgs)
            }.value
            guard !Task.isCancelled else { return }
            pageCount = result.0
            thumbnails = result.1
        }
    }
}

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

#if canImport(UIKit)
/// Off-main-thread downsampled inline embed image card: checks `AntigravityImageCache` synchronously
/// on init for zero-flash reuse, and decodes misses on a detached task so fast chat flings never
/// block `@MainActor` inside `CGImageSourceCreateThumbnailAtIndex`.
private struct InlineEmbedImageView: View {
    let cacheKey: String
    let binaryData: Data
    let maxPixelSide: CGFloat
    let onTap: () -> Void
    let unavailableReason: String

    @State private var image: UIImage?
    @State private var didFailDecode: Bool = false

    init(
        cacheKey: String,
        binaryData: Data,
        maxPixelSide: CGFloat,
        onTap: @escaping () -> Void,
        unavailableReason: String
    ) {
        self.cacheKey = cacheKey
        self.binaryData = binaryData
        self.maxPixelSide = maxPixelSide
        self.onTap = onTap
        self.unavailableReason = unavailableReason
        self._image = State(initialValue: AntigravityImageCache.cachedThumbnail(cacheKey: cacheKey, maxPixelSide: maxPixelSide))
    }

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFit()
                    .frame(maxWidth: .infinity, maxHeight: 320)
                    .background(AntigravityTheme.surfaceCodeBlock)
                    .onTapGesture { onTap() }
            } else if didFailDecode {
                Text(unavailableReason)
                    .font(.system(size: 12.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(12)
            } else {
                AntigravityTheme.surfaceCodeBlock
                    .frame(maxWidth: .infinity)
                    .frame(height: 200)
            }
        }
        .task(id: cacheKey) {
            if let hit = AntigravityImageCache.cachedThumbnail(cacheKey: cacheKey, maxPixelSide: maxPixelSide) {
                image = hit
                didFailDecode = false
                return
            }
            let data = binaryData
            let maxSide = maxPixelSide
            let decoded = await Task.detached(priority: .userInitiated) {
                AntigravityImageCache.decodeDownsampledThumbnail(binaryData: data, maxPixelSide: maxSide)
            }.value
            guard !Task.isCancelled else { return }
            if let decoded {
                AntigravityImageCache.storeThumbnail(decoded, cacheKey: cacheKey, maxPixelSide: maxSide)
                image = decoded
                didFailDecode = false
            } else {
                didFailDecode = true
            }
        }
    }
}
#endif

#if canImport(AVKit) && canImport(UIKit)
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

/// Board 074 lightweight inline video poster card (`120pt`, `r=12` inside `r=18` card, `46×46` frosted Play button).
private struct InlineVideoPosterCardView: View {
    let title: String
    let binaryData: Data?
    let remoteURL: URL?
    let onTapPlay: () -> Void

    @State private var posterImage: UIImage?
    @State private var durationText: String?

    private var posterCacheKey: String {
        "\(title)|\(binaryData?.count ?? 0)|\(remoteURL?.absoluteString ?? "")"
    }

    init(
        title: String,
        binaryData: Data?,
        remoteURL: URL?,
        onTapPlay: @escaping () -> Void
    ) {
        self.title = title
        self.binaryData = binaryData
        self.remoteURL = remoteURL
        self.onTapPlay = onTapPlay
        let key = "\(title)|\(binaryData?.count ?? 0)|\(remoteURL?.absoluteString ?? "")"
        let cached = InlineVideoPosterCache.entry(for: key)
        self._posterImage = State(initialValue: cached?.image)
        self._durationText = State(initialValue: cached?.durationText)
    }

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            onTapPlay()
        } label: {
            ZStack {
                if let posterImage {
                    Image(uiImage: posterImage)
                        .resizable()
                        .scaledToFill()
                        .frame(maxWidth: .infinity)
                        .frame(height: 120)
                        .clipped()
                } else {
                    AntigravityTheme.surfaceObsidian
                        .frame(maxWidth: .infinity)
                        .frame(height: 120)
                }

                LinearGradient(
                    colors: [
                        Color.black.opacity(0.08),
                        Color.black.opacity(0.55),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: 120)

                Image(systemName: "play.fill")
                    .font(.system(size: 19, weight: .semibold))
                    .foregroundStyle(Color.white)
                    .offset(x: 1.5)
                    .frame(width: 46, height: 46)
                    .antigravityLiquidGlass(in: Circle(), isInteractive: false)

                VStack {
                    Spacer()
                    HStack(spacing: PocketIonSpacing.s8) {
                        if let durationText {
                            Text("0:00 / \(durationText)")
                                .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                                .foregroundStyle(Color.white.opacity(0.88))
                        }
                        Spacer(minLength: PocketIonSpacing.s6)
                        Text(title)
                            .font(.system(size: 11.5, weight: .medium))
                            .foregroundStyle(Color.white.opacity(0.75))
                            .lineLimit(1)
                            .truncationMode(.middle)
                    }
                    .padding(.horizontal, PocketIonSpacing.s10)
                    .padding(.bottom, PocketIonSpacing.s8)
                }
            }
            .frame(height: 120)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .padding(PocketIonSpacing.s8)
            .frame(maxWidth: .infinity)
            .background(AntigravityTheme.surfaceCard)
            .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .contentShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.94))
        .task(id: posterCacheKey) {
            let key = posterCacheKey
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
                    let total = Int(s.rounded())
                    return String(format: "%d:%02d", total / 60, total % 60)
                }()
                let generator = AVAssetImageGenerator(asset: asset)
                generator.appliesPreferredTrackTransform = true
                generator.maximumSize = CGSize(width: 720, height: 360)
                let cgImage = try? await generator.image(at: CMTime(seconds: 0.2, preferredTimescale: 600)).image
                return (cgImage.map(UIImage.init(cgImage:)), formattedDur)
            }.value
            guard !Task.isCancelled else { return }
            InlineVideoPosterCache.store(image: extracted.0, durationText: extracted.1, for: key)
            posterImage = extracted.0
            durationText = extracted.1
        }
    }
}

/// Board 074 compact inline audio player card (`36×36` monochrome Play/Pause, 24-bar waveform, duration, filename).
private struct InlineAudioPlayerCardView: View {
    let title: String
    let binaryData: Data?
    let remoteURL: URL?

    @State private var player: AVPlayer? = nil
    @State private var tempFileURL: URL? = nil
    @State private var timeObserver: Any? = nil
    @State private var isPlaying: Bool = false
    @State private var currentTime: Double = 0
    @State private var duration: Double = 0

    private static let barHeights: [CGFloat] = [
        6, 10, 16, 12, 20, 14, 24, 18, 10, 22, 16, 12,
        24, 19, 11, 15, 21, 13, 17, 9, 14, 18, 10, 7
    ]

    private var progressFraction: Double {
        guard duration > 0 else { return 0 }
        return min(1, max(0, currentTime / duration))
    }

    private var displayedTimeText: String {
        let secs = isPlaying || currentTime > 0 ? currentTime : duration
        let total = max(0, Int(secs.rounded()))
        return String(format: "%d:%02d", total / 60, total % 60)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s12) {
                Button {
                    AntigravityHaptics.selection()
                    togglePlayback()
                } label: {
                    Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                        .offset(x: isPlaying ? 0 : 1)
                        .frame(width: 36, height: 36)
                        .background(AntigravityTheme.monochromeCTABackground, in: Circle())
                }
                .buttonStyle(.plain)

                HStack(alignment: .center, spacing: 3) {
                    ForEach(0..<Self.barHeights.count, id: \.self) { idx in
                        let threshold = Double(idx + 1) / Double(Self.barHeights.count)
                        let isPlayed = progressFraction >= threshold && progressFraction > 0
                        Capsule()
                            .fill(isPlayed ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted)
                            .frame(maxWidth: .infinity)
                            .frame(height: Self.barHeights[idx])
                    }
                }
                .frame(height: 26)
                .contentShape(Rectangle())
                .onTapGesture {
                    togglePlayback()
                }

                Text(displayedTimeText)
                    .font(.system(size: 12.5, weight: .medium, design: .monospaced))
                    .monospacedDigit()
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize()
            }

            Text(title)
                .font(.system(size: 12))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.middle)
        }
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s12)
        .padding(.leading, PocketIonSpacing.s16)
        .padding(.trailing, PocketIonSpacing.s14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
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

internal struct SandboxedVideoPlayerView: View {
    let binaryData: Data?
    let remoteURL: URL?
    let fileNameHint: String

    @State private var player: AVPlayer? = nil
    @State private var tempFileURL: URL? = nil
    @Environment(\.appLanguage) private var lang

    var body: some View {
        Group {
            if let player {
                VideoPlayer(player: player)
            } else {
                VStack(spacing: 8) {
                    ProgressView().tint(AntigravityTheme.accentPeriwinkle)
                    Text(lang.t("Preparing media…", "正在准备媒体…"))
                        .font(.system(size: 12.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .onAppear {
            preparePlayerIfNeeded()
        }
        .onDisappear {
            player?.pause()
            player = nil
            if let url = tempFileURL {
                try? FileManager.default.removeItem(at: url)
                tempFileURL = nil
            }
        }
    }

    private func preparePlayerIfNeeded() {
        guard player == nil else { return }
        if let remoteURL {
            player = AVPlayer(url: remoteURL)
            return
        }
        guard let binaryData, !binaryData.isEmpty else { return }
        let ext = (fileNameHint as NSString).pathExtension.lowercased()
        let safeExt = ["mp4", "mov", "m4v", "webm", "mp3", "wav", "m4a", "aac", "ogg"].contains(ext) ? ext : "mp4"
        let tempURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("agy-video-\(UUID().uuidString).\(safeExt)")
        if (try? binaryData.write(to: tempURL, options: .atomic)) != nil {
            tempFileURL = tempURL
            player = AVPlayer(url: tempURL)
        }
    }
}
#endif

#if canImport(QuickLook) && canImport(UIKit)
/// Opens Office / iWork documents in the system QuickLook viewer (sandboxed, read-only, no macros or scripts).
/// The bytes are written to a per-preview temp directory with complete file protection and removed on dismiss.
internal struct QuickLookDocumentLauncher: View {
    let data: Data
    let fileName: String

    @Environment(\.appLanguage) private var lang
    @State private var previewURL: URL? = nil
    @State private var tempDirectory: URL? = nil
    @State private var didFail: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                Image(systemName: SemanticIcon.embedDocument.sfSymbolName)
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                VStack(alignment: .leading, spacing: 2) {
                    Text(fileName)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Text(ByteCountFormatter.string(fromByteCount: Int64(data.count), countStyle: .file))
                        .font(.system(size: 11.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                Spacer(minLength: 4)
                Button {
                    openPreview()
                } label: {
                    Text(lang.t("Open Preview", "打开预览"))
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
            if didFail {
                Text(lang.t("Couldn't prepare the document preview.", "无法准备文档预览。"))
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        }
        .padding(12)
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
    private static let webViewCount = 2
    private static var hasPrewarmed = false

    static func prewarmIfNeeded(for steps: [CascadeStep], isBusy: @MainActor () -> Bool) async {
        guard !hasPrewarmed, !steps.isEmpty else { return }
        let hasWebPreview = await Task.detached(priority: .utility) {
            steps.contains { $0.plannerResponse?.response.contains("<agent-embed") == true }
        }.value
        guard hasWebPreview, !hasPrewarmed else { return }

        for _ in 0..<webViewCount {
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
