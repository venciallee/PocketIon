import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Carousel Card (` ````carousel ... <!-- slide --> ... ```` ` — Board 073)

internal struct MarkdownCarouselCardView: View {
    let slides: [[MarkdownBlock]]
    let variant: MarkdownRenderVariant
    let store: AntigravitySessionStore?
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var activeIndex: Int = 0
    @State private var scrolledIndex: Int? = 0

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(lang.t("Carousel · \(slides.count)", "轮播 · \(slides.count)"))
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Spacer()
                Text("\(min(activeIndex + 1, max(1, slides.count))) / \(slides.count)")
                    .font(.system(size: 12.5, weight: .medium))
                    .monospacedDigit()
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }

            if !slides.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                        ForEach(0..<slides.count, id: \.self) { idx in
                            AnyView(AntigravityMarkdownBlocksView(blocks: slides[idx], variant: variant, store: store))
                                .padding(PocketIonSpacing.s10)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(AntigravityTheme.surfaceWell)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                .containerRelativeFrame(.horizontal)
                                .id(idx)
                        }
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.viewAligned)
                .scrollPosition(id: $scrolledIndex)
                .onChange(of: scrolledIndex) { _, newValue in
                    if let newValue, newValue != activeIndex {
                        activeIndex = min(max(0, newValue), max(0, slides.count - 1))
                    }
                }

                if slides.count > 1 {
                    HStack(spacing: PocketIonSpacing.s6) {
                        Spacer()
                        ForEach(0..<slides.count, id: \.self) { idx in
                            Button {
                                AntigravityHaptics.selection()
                                withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                    activeIndex = idx
                                    scrolledIndex = idx
                                }
                            } label: {
                                Circle()
                                    .fill(idx == activeIndex ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted)
                                    .frame(width: 6, height: 6)
                                    .padding(3)
                            }
                            .buttonStyle(.plain)
                        }
                        Spacer()
                    }
                }
            }
        }
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s12)
        .padding(.leading, PocketIonSpacing.s16)
        .padding(.trailing, PocketIonSpacing.s14)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
    }
}

// MARK: - Collapsible `<details>` Disclosure Card (Boards 069, 073 & 157)

internal struct MarkdownDetailsCardView: View {
    let summary: [MarkdownInline]
    let innerBlocks: [MarkdownBlock]
    let store: AntigravitySessionStore?
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isExpanded: Bool

    init(
        summary: [MarkdownInline],
        innerBlocks: [MarkdownBlock],
        isOpenByDefault: Bool,
        store: AntigravitySessionStore?
    ) {
        self.summary = summary
        self.innerBlocks = innerBlocks
        self.store = store
        self._isExpanded = State(initialValue: isOpenByDefault)
    }

    private var trailingMetadataHint: String? {
        var totalCodeLines = 0
        for block in innerBlocks {
            if case .codeBlock(_, _, let code) = block {
                totalCodeLines += code.components(separatedBy: "\n").count
            }
        }
        if totalCodeLines >= 5 {
            return lang.t("\(totalCodeLines) lines", "\(totalCodeLines) 行")
        }
        return nil
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button {
                AntigravityHaptics.selection()
                let nextExpanded = !isExpanded
                let anim = nextExpanded
                    ? AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                    : AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                withAnimation(anim) {
                    isExpanded = nextExpanded
                }
            } label: {
                HStack(spacing: PocketIonSpacing.s8) {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .rotationEffect(.degrees(isExpanded ? 90 : 0))
                        .animation(AntigravityMotion.chevronRotate(reduceMotion: reduceMotion), value: isExpanded)
                        .frame(width: 14)

                    Text(
                        MarkdownInlineBuilder.build(
                            summary,
                            baseSize: 14.0,
                            baseWeight: .semibold,
                            defaultColor: AntigravityTheme.inkReading
                        )
                    )
                    .multilineTextAlignment(.leading)

                    Spacer(minLength: PocketIonSpacing.s6)

                    if let hint = trailingMetadataHint, !isExpanded {
                        Text(hint)
                            .font(.system(size: 12))
                            .monospacedDigit()
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize()
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .frame(minHeight: 46)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if isExpanded && !innerBlocks.isEmpty {
                Rectangle()
                    .fill(AntigravityTheme.glassHairline)
                    .frame(height: 1)

                AnyView(AntigravityMarkdownBlocksView(blocks: innerBlocks, variant: .blockquote, store: store))
                    .padding(PocketIonSpacing.s14)
                    .transition(.opacity)
            }
        }
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.filterPill, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.filterPill, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
    }
}

// MARK: - `<plugin-card>` Connection Card (Board 073)

internal struct MarkdownPluginCardView: View {
    let catalogId: String
    let explicitTitle: String?
    @Environment(\.appLanguage) private var lang
    @State private var didCopyId: Bool = false

    private var displayTitle: String {
        if let explicitTitle, !explicitTitle.isEmpty { return explicitTitle }
        return catalogId
            .replacingOccurrences(of: "-", with: " ")
            .replacingOccurrences(of: "_", with: " ")
            .capitalized
    }

    var body: some View {
        HStack(spacing: PocketIonSpacing.s12) {
            AntigravityIconBadge(
                systemName: "puzzlepiece.extension.fill",
                slot: .cyan
            )

            VStack(alignment: .leading, spacing: 2) {
                Text(displayTitle)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Text(lang.t("Plugin · Connect in Antigravity Plugins", "插件 · 在 Antigravity 插件中连接"))
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
            }

            Spacer(minLength: PocketIonSpacing.s6)

            Button {
                AntigravityHaptics.selection()
                MarkdownClipboardHelper.copyText(catalogId)
                didCopyId = true
                Task { @MainActor in
                    try? await Task.sleep(for: .seconds(1.6))
                    didCopyId = false
                }
            } label: {
                Text(didCopyId ? lang.t("Copied", "已复制") : lang.t("Open", "打开"))
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(
                        didCopyId
                            ? PocketIonAccentSlot.emerald.textColor
                            : AntigravityTheme.inkReading
                    )
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .frame(height: 28)
                    .background(AntigravityTheme.attachmentChipFill, in: Capsule())
                    .overlay(
                        Capsule()
                            .strokeBorder(AntigravityTheme.attachmentChipBorder, lineWidth: 1)
                    )
            }
            .buttonStyle(.plain)
        }
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s12)
        .padding(.leading, PocketIonSpacing.s16)
        .padding(.trailing, PocketIonSpacing.s14)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
    }
}

// MARK: - Standalone Image Block (`![alt](url)` & `<img src="..." />` — Board 073)

internal struct MarkdownImageBlockView: View {
    let alt: String
    let src: String
    let title: String?
    let store: AntigravitySessionStore?

    @Environment(\.appLanguage) private var lang
    @Environment(\.antigravityOpenImagePreview) private var parentOpenImagePreview
    @State private var resolved: ResolvedEmbedResource?
    @State private var resolvedSrc: String?
    #if canImport(UIKit)
    @State private var decodedImage: UIImage?
    @State private var decodedImageSrc: String?
    #endif
    @State private var isLoading: Bool
    @State private var showFullScreen: Bool = false

    nonisolated private static let inlineMaxPixelSide: CGFloat = 960

    init(
        alt: String,
        src: String,
        title: String?,
        store: AntigravitySessionStore?
    ) {
        self.alt = alt
        self.src = src
        self.title = title
        self.store = store

        let trimmed = src.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = trimmed.lowercased()
        let isHttp = lower.hasPrefix("https://") || lower.hasPrefix("http://")
        let isDataUri = lower.hasPrefix("data:")
        // Pure O(1) cache peek in `init` — never synchronously decode `data:` URIs or bitmaps on `@MainActor`.
        let initialResolved: ResolvedEmbedResource? = {
            guard !isHttp, !isDataUri, !trimmed.isEmpty else { return nil }
            return store?.cachedEmbedResource(for: trimmed)
        }()
        #if canImport(UIKit)
        let initialDecoded: UIImage? = {
            if let data = initialResolved?.binaryData {
                return AntigravityImageCache.cachedThumbnail(
                    cacheKey: "md-img:\(src):\(data.count)",
                    maxPixelSide: Self.inlineMaxPixelSide
                )
            }
            if isDataUri {
                return AntigravityImageCache.cachedThumbnail(
                    cacheKey: "md-img-data:\(AntigravityImageCache.fastStringLength(src)):\(src.hashValue)",
                    maxPixelSide: Self.inlineMaxPixelSide
                )
            }
            return nil
        }()
        self._decodedImage = State(initialValue: initialDecoded)
        self._decodedImageSrc = State(initialValue: initialDecoded != nil ? src : nil)
        let needsAsyncDecode = (!isHttp && isDataUri && initialDecoded == nil)
            || (!isHttp && initialResolved?.binaryData != nil && initialDecoded == nil)
        #else
        let needsAsyncDecode = false
        #endif
        self._resolved = State(initialValue: initialResolved)
        self._resolvedSrc = State(initialValue: initialResolved != nil ? src : nil)
        self._isLoading = State(initialValue: needsAsyncDecode || (!isHttp && !trimmed.isEmpty && initialResolved == nil))
    }

    private var captionText: String {
        let primary = !alt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? alt
            : (title ?? MarkdownLinkFormatting.shortFileBadge(src))
        return primary.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var shortFileName: String {
        let badge = MarkdownLinkFormatting.shortFileBadge(src)
        return badge.isEmpty ? captionText : badge
    }

    private var loadingWell: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            PocketIonRingSpinner(
                size: 14,
                tint: AntigravityTheme.inkSecondary,
                respectsShowDelay: false
            )
            Text(
                shortFileName.isEmpty
                    ? lang.t("Loading image…", "正在加载图片…")
                    : lang.t("Loading \(shortFileName)…", "正在加载 \(shortFileName)…")
            )
            .font(.system(size: 13))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .lineLimit(1)
            .truncationMode(.middle)
        }
        .frame(maxWidth: .infinity)
        .frame(height: 70)
        .background(AntigravityTheme.surfaceWell)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func openPreview() {
        let lower = src.lowercased()
        let isHttp = lower.hasPrefix("https://") || lower.hasPrefix("http://")
        let activeResolved = (resolvedSrc == src) ? resolved : nil
        let presentation = ImagePreviewPresentation(
            items: [
                ImagePreviewItem(
                    id: "md-img-\(src)",
                    title: captionText.isEmpty ? lang.t("Image", "图片") : captionText,
                    mimeType: activeResolved?.mimeType ?? ResolvedEmbedResource.inferredMimeType(for: src),
                    binaryData: activeResolved?.binaryData,
                    remoteURL: isHttp ? URL(string: src) : nil,
                    hostResourceURI: isHttp ? nil : src
                )
            ],
            initialIndex: 0
        )
        if let parentOpenImagePreview {
            parentOpenImagePreview(presentation)
        } else {
            showFullScreen = true
        }
    }

    #if canImport(UIKit)
    private var resolvedDisplayImage: UIImage? {
        if decodedImageSrc == src, let decodedImage {
            return decodedImage
        }
        if resolvedSrc == src, let data = resolved?.binaryData {
            return AntigravityImageCache.cachedThumbnail(
                cacheKey: "md-img:\(src):\(data.count)",
                maxPixelSide: Self.inlineMaxPixelSide
            )
        }
        if src.lowercased().hasPrefix("data:") {
            return AntigravityImageCache.cachedThumbnail(
                cacheKey: "md-img-data:\(AntigravityImageCache.fastStringLength(src)):\(src.hashValue)",
                maxPixelSide: Self.inlineMaxPixelSide
            )
        }
        return nil
    }
    #endif

    var body: some View {
        let lower = src.lowercased()
        let activeResolved = (resolvedSrc == src) ? resolved : nil
        let content = Group {
            if let res = activeResolved, res.isSVG, res.textContent != nil {
                MarkdownAgentEmbedCardView(
                    src: src,
                    explicitTitle: captionText,
                    kind: .svg,
                    isStreamingIncomplete: false,
                    store: store
                )
            } else {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    if lower.hasPrefix("https://") || lower.hasPrefix("http://"), let url = URL(string: src) {
                        AsyncImage(url: url) { phase in
                            switch phase {
                            case .success(let image):
                                image
                                    .resizable()
                                    .scaledToFit()
                                    .frame(maxWidth: .infinity, maxHeight: 260)
                                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                    .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                    .onTapGesture {
                                        AntigravityHaptics.selection()
                                        openPreview()
                                    }
                                    .accessibilityAddTraits(.isButton)
                                    .accessibilityLabel(lang.t("Preview image \(captionText)", "预览图片 \(captionText)"))
                            case .failure:
                                fallbackImageRow
                            case .empty:
                                loadingWell
                            @unknown default:
                                fallbackImageRow
                            }
                        }
                    } else {
                        #if canImport(UIKit)
                        if let uiImg = resolvedDisplayImage {
                            Image(uiImage: uiImg)
                                .resizable()
                                .scaledToFit()
                                .frame(maxWidth: .infinity, maxHeight: 260)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                .onTapGesture {
                                    AntigravityHaptics.selection()
                                    openPreview()
                                }
                        } else if isLoading {
                            loadingWell
                        } else {
                            fallbackImageRow
                        }
                        #else
                        if isLoading {
                            loadingWell
                        } else {
                            fallbackImageRow
                        }
                        #endif
                    }

                    if !captionText.isEmpty && !isLoading {
                        Text("\(captionText) · \(lang.t("tap to zoom", "点击缩放"))")
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.middle)
                            .padding(.horizontal, PocketIonSpacing.s4)
                    }
                }
                .padding(PocketIonSpacing.s8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                )
            }
        }
        .task(id: src) {
            guard !lower.hasPrefix("https://") && !lower.hasPrefix("http://") else {
                isLoading = false
                return
            }
            if lower.hasPrefix("data:") {
                #if canImport(UIKit)
                let cacheKey = "md-img-data:\(AntigravityImageCache.fastStringLength(src)):\(src.hashValue)"
                if let cachedThumb = AntigravityImageCache.cachedThumbnail(cacheKey: cacheKey, maxPixelSide: Self.inlineMaxPixelSide) {
                    decodedImage = cachedThumb
                    decodedImageSrc = src
                    isLoading = false
                    return
                }
                isLoading = true
                let rawSrc = src
                let pair: (ResolvedEmbedResource?, UIImage?) = await Task.detached(priority: .userInitiated) {
                    let res = ResolvedEmbedResource.decodeDataURI(rawSrc)
                    let thumb = res?.binaryData.flatMap {
                        AntigravityImageCache.decodeDownsampledThumbnail(binaryData: $0, maxPixelSide: Self.inlineMaxPixelSide)
                    }
                    return (res, thumb)
                }.value
                guard !Task.isCancelled else { return }
                resolved = pair.0
                resolvedSrc = src
                if let thumb = pair.1 {
                    AntigravityImageCache.storeThumbnail(thumb, cacheKey: cacheKey, maxPixelSide: Self.inlineMaxPixelSide)
                    decodedImage = thumb
                    decodedImageSrc = src
                }
                isLoading = false
                #else
                isLoading = false
                #endif
                return
            }
            let targetResolved: ResolvedEmbedResource?
            if let cached = store?.cachedEmbedResource(for: src) {
                targetResolved = cached
            } else if resolvedSrc == src, let existing = resolved {
                targetResolved = existing
            } else if let store {
                isLoading = true
                targetResolved = await store.resolveEmbedResource(uri: src)
                guard !Task.isCancelled else { return }
            } else {
                targetResolved = nil
            }
            resolved = targetResolved
            resolvedSrc = src
            #if canImport(UIKit)
            if let data = targetResolved?.binaryData {
                let cacheKey = "md-img:\(src):\(data.count)"
                if let cachedThumb = AntigravityImageCache.cachedThumbnail(cacheKey: cacheKey, maxPixelSide: Self.inlineMaxPixelSide) {
                    decodedImage = cachedThumb
                    decodedImageSrc = src
                } else {
                    isLoading = true
                    let thumb = await Task.detached(priority: .userInitiated) {
                        AntigravityImageCache.decodeDownsampledThumbnail(
                            binaryData: data,
                            maxPixelSide: Self.inlineMaxPixelSide
                        )
                    }.value
                    guard !Task.isCancelled else { return }
                    if let thumb {
                        AntigravityImageCache.storeThumbnail(thumb, cacheKey: cacheKey, maxPixelSide: Self.inlineMaxPixelSide)
                        decodedImage = thumb
                        decodedImageSrc = src
                    }
                }
            }
            #endif
            isLoading = false
        }
        if parentOpenImagePreview != nil {
            content
        } else {
            #if os(iOS)
            content
                .fullScreenCover(isPresented: $showFullScreen) {
                    let isHttp = lower.hasPrefix("https://") || lower.hasPrefix("http://")
                    let activeRes = (resolvedSrc == src) ? resolved : nil
                    FullScreenImagePreviewSheet(
                        items: [
                            ImagePreviewItem(
                                id: "md-img-\(src)",
                                title: captionText.isEmpty ? lang.t("Image", "图片") : captionText,
                                mimeType: activeRes?.mimeType ?? ResolvedEmbedResource.inferredMimeType(for: src),
                                binaryData: activeRes?.binaryData,
                                remoteURL: isHttp ? URL(string: src) : nil,
                                hostResourceURI: isHttp ? nil : src
                            )
                        ],
                        initialIndex: 0,
                        store: store
                    )
                }
            #else
            content
                .sheet(isPresented: $showFullScreen) {
                    EmbedFullScreenModalView(title: captionText.isEmpty ? lang.t("Image", "图片") : captionText, src: src, resolved: resolved)
                }
            #endif
        }
    }

    private var fallbackImageRow: some View {
        HStack(spacing: PocketIonSpacing.s10) {
            Image(systemName: "photo")
                .font(.system(size: 15, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            VStack(alignment: .leading, spacing: 2) {
                Text(captionText.isEmpty ? lang.t("Host Image", "主机图片") : captionText)
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Text(MarkdownLinkFormatting.shortFileBadge(src))
                    .font(.system(size: 11.5, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
            }
            Spacer()
            Button(lang.t("Copy", "复制")) {
                MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(src))
            }
            .font(.system(size: 12.5, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkReading)
            .buttonStyle(.plain)
        }
        .padding(PocketIonSpacing.s10)
        .background(AntigravityTheme.surfaceWell)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

// MARK: - Footnote Section View (Board 072)

internal struct MarkdownFootnoteSectionView: View {
    let items: [MarkdownFootnoteItem]

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
            Rectangle()
                .fill(AntigravityTheme.glassHairline)
                .frame(height: 1)
                .padding(.bottom, PocketIonSpacing.s4)

            ForEach(items) { item in
                HStack(alignment: .top, spacing: PocketIonSpacing.s6) {
                    Text(item.label)
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                        .baselineOffset(2)
                        .fixedSize()
                        .layoutPriority(1)
                    RichMarkdownInlineBlockView(
                        inlines: item.inlines,
                        baseSize: 12.0,
                        baseWeight: .regular,
                        defaultColor: AntigravityTheme.inkSecondary,
                        lineSpacing: 2.0
                    )
                }
            }
        }
        .padding(.top, PocketIonSpacing.s6)
    }
}

// MARK: - Fenced Code Block Card (Board 069 — MIT File Icon, Calm Wrap/Copy)

internal struct MarkdownCodeBlockCardView: View {
    let language: String?
    let code: String
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var didCopy: Bool = false
    @State private var wrapLines: Bool = false

    private var normalizedLanguage: String {
        let trimmed = (language ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "code" : trimmed.lowercased()
    }

    private var isDiffBlock: Bool {
        normalizedLanguage == "diff" || normalizedLanguage == "patch"
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            // Board 069 36pt Transparent Header (MIT language icon + calm plain text Wrap / Copy)
            HStack(spacing: PocketIonSpacing.s8) {
                HStack(spacing: PocketIonSpacing.s6) {
                    AntigravityFileIconView(
                        path: "file.\(normalizedLanguage)",
                        size: 15,
                        style: .bare
                    )
                    Text(normalizedLanguage)
                        .font(.system(size: 12.5, weight: .medium, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }

                Spacer()

                HStack(spacing: PocketIonSpacing.s12) {
                    Button {
                        AntigravityHaptics.selection()
                        withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                            wrapLines.toggle()
                        }
                    } label: {
                        Text(wrapLines ? lang.t("Scroll", "滚动") : lang.t("Wrap", "换行"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(
                                wrapLines ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary
                            )
                    }
                    .buttonStyle(.plain)

                    Button {
                        AntigravityHaptics.selection()
                        MarkdownClipboardHelper.copyText(code)
                        withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                            didCopy = true
                        }
                        Task { @MainActor in
                            try? await Task.sleep(for: .seconds(1.6))
                            withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                                didCopy = false
                            }
                        }
                    } label: {
                        HStack(spacing: 4) {
                            if didCopy {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 11, weight: .semibold))
                            }
                            Text(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"))
                                .font(.system(size: 12.5, weight: .medium))
                        }
                        .foregroundStyle(
                            didCopy
                                ? PocketIonAccentSlot.emerald.textColor
                                : AntigravityTheme.inkSecondary
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.leading, PocketIonSpacing.s12)
            .padding(.trailing, PocketIonSpacing.s10)
            .frame(height: 36)

            Rectangle()
                .fill(AntigravityTheme.glassHairline)
                .frame(height: 1)

            if wrapLines {
                codeBodyView
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    codeBodyView
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCodeBlock)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.filterPill, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.filterPill, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
    }

    @ViewBuilder
    private var codeBodyView: some View {
        if isDiffBlock {
            diffColoredCodeBody
                .padding(12)
        } else {
            let source = code.isEmpty ? " " : code
            let chunks = SafeTextChunker.splitPlainText(
                source,
                maxLines: SafeTextChunker.codeBlockMaxLines,
                maxCharacters: SafeTextChunker.codeBlockMaxCharacters
            )
            if chunks.count <= 1 {
                Text(MarkdownSyntaxHighlighter.highlight(code: chunks.first ?? source, language: normalizedLanguage))
                    .lineSpacing(2.5)
                    .textSelection(.enabled)
                    .padding(12)
            } else {
                VStack(alignment: .leading, spacing: 2.5) {
                    ForEach(chunks.indices, id: \.self) { idx in
                        Text(MarkdownSyntaxHighlighter.highlight(code: chunks[idx], language: normalizedLanguage))
                            .lineSpacing(2.5)
                            .textSelection(.enabled)
                    }
                }
                .padding(12)
            }
        }
    }

    private var diffColoredCodeBody: some View {
        let lines = code.components(separatedBy: "\n")
        return VStack(alignment: .leading, spacing: 2) {
            ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                Text(line.isEmpty ? " " : line)
                    .font(.system(size: 12.5, weight: .regular, design: .monospaced))
                    .foregroundStyle(diffLineColor(line))
                    .padding(.horizontal, 4)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(diffLineBackground(line))
                    .textSelection(.enabled)
            }
        }
    }

    private func diffLineColor(_ line: String) -> Color {
        if line.hasPrefix("+++") || line.hasPrefix("---") {
            return AntigravityTheme.inkSecondary
        } else if line.hasPrefix("+") {
            return AntigravityTheme.statusDone
        } else if line.hasPrefix("-") {
            return AntigravityTheme.statusError
        } else if line.hasPrefix("@@") {
            return AntigravityTheme.accentPeriwinkle
        }
        return AntigravityTheme.inkReading
    }

    private func diffLineBackground(_ line: String) -> Color {
        if line.hasPrefix("+++") || line.hasPrefix("---") {
            return Color.clear
        } else if line.hasPrefix("+") {
            return AntigravityTheme.surfaceDiffAdd
        } else if line.hasPrefix("-") {
            return AntigravityTheme.surfaceDiffRemove
        }
        return Color.clear
    }
}

/// Zero-dependency adaptive Light/Dark single-pass syntax highlighter for common languages.
internal enum MarkdownSyntaxHighlighter {
    private static let monoFont = Font.system(size: 12.5, weight: .regular, design: .monospaced)

    private static let commonKeywords: Set<String> = [
        "func", "let", "var", "struct", "class", "enum", "actor", "protocol", "extension",
        "import", "public", "private", "internal", "fileprivate", "static", "final", "override",
        "async", "await", "throws", "throw", "try", "catch", "return", "guard", "if", "else",
        "switch", "case", "default", "for", "while", "in", "where", "do", "break", "continue",
        "defer", "init", "self", "Self", "nil", "true", "false", "some", "any", "nonisolated",
        "package", "type", "interface", "go", "chan", "select", "range", "map", "make", "new",
        "const", "function", "export", "from", "as", "typeof", "keyof", "readonly", "void",
        "def", "lambda", "with", "yield", "pass", "None", "True", "False", "and", "or", "not",
        "fn", "mut", "pub", "impl", "trait", "match", "use", "mod", "crate", "ref",
        "SELECT", "FROM", "WHERE", "INSERT", "INTO", "UPDATE", "DELETE", "CREATE", "TABLE",
        "JOIN", "LEFT", "INNER", "ON", "GROUP", "ORDER", "BY", "LIMIT", "AS", "AND", "OR", "NOT"
    ]

    private struct HighlightCacheKey: Hashable {
        let language: String
        let code: String
    }

    @MainActor
    private static var highlightCache: [HighlightCacheKey: AttributedString] = [:]
    @MainActor
    private static var highlightCacheOrder: [HighlightCacheKey] = []
    private static let highlightCacheCapacity: Int = 128

    @MainActor
    static func highlight(code: String, language: String) -> AttributedString {
        guard code.count <= 12_000 else {
            var plain = AttributedString(code)
            plain.swiftUI.font = monoFont
            plain.swiftUI.foregroundColor = AntigravityTheme.syntaxPlain
            return plain
        }

        let cacheKey = HighlightCacheKey(language: language, code: code)
        if let hit = highlightCache[cacheKey] {
            return hit
        }

        let hashComments = ["python", "py", "bash", "sh", "zsh", "shell", "yaml", "yml", "ruby", "toml"].contains(language)
        let slashComments = !hashComments && language != "sql"
        let dashComments = (language == "sql")

        let chars = Array(code)
        var out = AttributedString()
        var i = 0

        func appendToken(_ str: String, color: Color, italic: Bool = false) {
            var seg = AttributedString(str)
            seg.swiftUI.font = italic ? monoFont.italic() : monoFont
            seg.swiftUI.foregroundColor = color
            out.append(seg)
        }

        while i < chars.count {
            let ch = chars[i]

            // Line comments (`//`, `#`, `--`)
            if (slashComments && ch == "/" && i + 1 < chars.count && chars[i + 1] == "/")
                || (hashComments && ch == "#")
                || (dashComments && ch == "-" && i + 1 < chars.count && chars[i + 1] == "-") {
                let start = i
                while i < chars.count && chars[i] != "\n" { i += 1 }
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxComment, italic: true)
                continue
            }

            // Block comment (`/* ... */`)
            if slashComments && ch == "/" && i + 1 < chars.count && chars[i + 1] == "*" {
                let start = i
                i += 2
                while i + 1 < chars.count && !(chars[i] == "*" && chars[i + 1] == "/") { i += 1 }
                i = min(chars.count, i + 2)
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxComment, italic: true)
                continue
            }

            // String literal (`"..."` or `'...'`)
            if ch == "\"" || ch == "'" {
                let quote = ch
                let start = i
                i += 1
                while i < chars.count && chars[i] != "\n" {
                    if chars[i] == "\\" && i + 1 < chars.count {
                        i += 2
                        continue
                    }
                    if chars[i] == quote {
                        i += 1
                        break
                    }
                    i += 1
                }
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxString)
                continue
            }

            // Decorator / Swift attribute (`@MainActor`, `@Observable`, `@testable`)
            if ch == "@" && i + 1 < chars.count && chars[i + 1].isLetter {
                let start = i
                i += 1
                while i < chars.count && (chars[i].isLetter || chars[i].isNumber || chars[i] == "_") { i += 1 }
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxProperty)
                continue
            }

            // Number literal
            if ch.isASCII && ch.isNumber {
                let start = i
                while i < chars.count && (chars[i].isHexDigit || chars[i] == "." || chars[i] == "_" || chars[i] == "x" || chars[i] == "X") {
                    i += 1
                }
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxNumber)
                continue
            }

            // Identifier / Keyword / PascalCase Type / Function / Property
            if ch.isLetter || ch == "_" {
                let start = i
                while i < chars.count && (chars[i].isLetter || chars[i].isNumber || chars[i] == "_") { i += 1 }
                let word = String(chars[start..<i])
                let isFollowedByParen = i < chars.count && chars[i] == "("
                let isPrecededByDot = start > 0 && chars[start - 1] == "."
                if commonKeywords.contains(word) || (language == "sql" && commonKeywords.contains(word.uppercased())) {
                    appendToken(word, color: AntigravityTheme.syntaxKeyword)
                } else if let first = word.first, first.isASCII && first.isUppercase && word.count >= 2 {
                    appendToken(word, color: AntigravityTheme.syntaxType)
                } else if isFollowedByParen {
                    appendToken(word, color: AntigravityTheme.syntaxFunction)
                } else if isPrecededByDot {
                    appendToken(word, color: AntigravityTheme.syntaxProperty)
                } else {
                    appendToken(word, color: AntigravityTheme.syntaxPlain)
                }
                continue
            }

            // Batch plain punctuation / whitespace
            let start = i
            i += 1
            while i < chars.count {
                let c = chars[i]
                if c.isLetter || c == "_" || (c.isASCII && c.isNumber) || c == "\"" || c == "'" || c == "/" || c == "#" || c == "@" || (dashComments && c == "-") {
                    break
                }
                i += 1
            }
            appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxPlain)
        }

        highlightCache[cacheKey] = out
        highlightCacheOrder.append(cacheKey)
        if highlightCacheOrder.count > highlightCacheCapacity {
            let evicted = highlightCacheOrder.removeFirst()
            highlightCache.removeValue(forKey: evicted)
        }
        return out
    }
}

// MARK: - Blockquote & GitHub Alert Callout Card (Boards 069 & 072)

internal struct MarkdownBlockquoteCardView: View {
    let alert: MarkdownAlertKind?
    let innerBlocks: [MarkdownBlock]
    let store: AntigravitySessionStore?

    private var singleParagraphInlines: [MarkdownInline]? {
        guard innerBlocks.count == 1, case .paragraph(_, let inlines) = innerBlocks[0] else {
            return nil
        }
        return inlines
    }

    var body: some View {
        if let alert {
            let slot = alertSlot(for: alert)
            let accent = slot.textColor
            Group {
                if let inlines = singleParagraphInlines {
                    // Board 072 compact single-paragraph alert: Icon + BoldTitle · inline body
                    HStack(alignment: .top, spacing: 9) {
                        Image(systemName: alert.semanticIcon.sfSymbolName)
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(accent)
                            .padding(.top, 1.5)

                        Text(inlineAlertAttributed(title: alert.displayTitle, accent: accent, bodyInlines: inlines))
                            .lineSpacing(3.0)
                            .fixedSize(horizontal: false, vertical: true)
                            .textSelection(.enabled)
                    }
                } else {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Image(systemName: alert.semanticIcon.sfSymbolName)
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(accent)
                            Text(alert.displayTitle)
                                .font(.system(size: 13.5, weight: .bold))
                                .foregroundStyle(accent)
                        }

                        if !innerBlocks.isEmpty {
                            AnyView(AntigravityMarkdownBlocksView(blocks: innerBlocks, variant: .blockquote, store: store))
                        }
                    }
                }
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, 9)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(slot.swatchColor.opacity(0.09))
            .overlay(alignment: .leading) {
                Rectangle()
                    .fill(slot.swatchColor)
                    .frame(width: 3)
            }
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        } else {
            AnyView(AntigravityMarkdownBlocksView(blocks: innerBlocks, variant: .blockquote, store: store))
                .padding(.leading, 13)
                .padding(.vertical, 2)
                .frame(maxWidth: .infinity, alignment: .leading)
                .overlay(alignment: .leading) {
                    RoundedRectangle(cornerRadius: 1.5, style: .continuous)
                        .fill(AntigravityTheme.inkMuted)
                        .frame(width: 3)
                        .padding(.vertical, 2)
                }
        }
    }

    private func inlineAlertAttributed(
        title: String,
        accent: Color,
        bodyInlines: [MarkdownInline]
    ) -> AttributedString {
        var prefix = AttributedString("\(title) · ")
        prefix.swiftUI.font = .system(size: 13.5, weight: .bold)
        prefix.swiftUI.foregroundColor = accent
        let body = MarkdownInlineBuilder.build(
            bodyInlines,
            baseSize: 13.5,
            baseWeight: .regular,
            defaultColor: AntigravityTheme.inkLabel
        )
        prefix.append(body)
        return prefix
    }

    private func alertSlot(for kind: MarkdownAlertKind) -> PocketIonAccentSlot {
        switch kind {
        case .note: return .ionBlue
        case .tip: return .emerald
        case .important: return .violet
        case .warning: return .amber
        case .caution: return .coral
        }
    }
}

// MARK: - GFM Pipe & HTML Table Card (Board 069 — Clean Transparent Header, No Zebra Striping)

/// Bounded `@MainActor` cache of measured natural column widths per Markdown table so
/// scrolling past dense multi-column tables skips repeated `UIKitInlineAttributedBuilder`
/// & Unicode NFC hashing on `UICollectionView` cell reuse and `onGeometryChange` passes.
@MainActor
private enum MarkdownTableWidthCache {
    private static var storage: [Int: [CGFloat]] = [:]
    private static var order: [Int] = []
    private static let maxEntries = 128

    static func cacheKey(
        headers: [[MarkdownInline]],
        rows: [[[MarkdownInline]]],
        alignments: [MarkdownTableAlignment],
        columnCount: Int,
        isDark: Bool
    ) -> Int {
        var hasher = Hasher()
        hasher.combine(isDark)
        hasher.combine(columnCount)
        hasher.combine(headers.count)
        hasher.combine(rows.count)
        for align in alignments {
            switch align {
            case .leading: hasher.combine(0)
            case .center: hasher.combine(1)
            case .trailing: hasher.combine(2)
            }
        }
        for cell in headers {
            hasher.combine(cell.count)
            for inline in cell {
                hasher.combine(inline.plainText.utf8.count)
                if let firstByte = inline.plainText.utf8.first { hasher.combine(firstByte) }
                if let lastByte = inline.plainText.utf8.last { hasher.combine(lastByte) }
            }
        }
        for row in rows.prefix(40) {
            hasher.combine(row.count)
            for cell in row {
                hasher.combine(cell.count)
                for inline in cell {
                    let utf8 = inline.plainText.utf8
                    hasher.combine(utf8.count)
                    if let b0 = utf8.first { hasher.combine(b0) }
                    if let b1 = utf8.last { hasher.combine(b1) }
                }
            }
        }
        return hasher.finalize()
    }

    static func widths(for key: Int) -> [CGFloat]? {
        storage[key]
    }

    static func store(_ widths: [CGFloat], for key: Int) {
        if storage[key] == nil {
            order.append(key)
            if order.count > maxEntries, let evicted = order.first {
                order.removeFirst()
                storage.removeValue(forKey: evicted)
            }
        }
        storage[key] = widths
    }
}

internal struct MarkdownTableCardView: View {
    let headers: [[MarkdownInline]]
    let alignments: [MarkdownTableAlignment]
    let rows: [[[MarkdownInline]]]

    @Environment(\.colorScheme) private var colorScheme
    @State private var cardWidth: CGFloat = 0

    private static let cellHorizontalPadding: CGFloat = 12
    private static let minColumnContentWidth: CGFloat = 36
    private static let maxColumnContentWidth: CGFloat = 260

    private var columnCount: Int {
        max(headers.count, rows.map(\.count).max() ?? 0)
    }

    var body: some View {
        let cols = columnCount
        if cols > 0 {
            let contentWidths = resolvedColumnContentWidths(columnCount: cols, availableCardWidth: cardWidth)
            let horizontalPadPerCol = Self.cellHorizontalPadding * 2
            let totalTableWidth = contentWidths.reduce(0) { $0 + $1 + horizontalPadPerCol }
            let isScrollable = cardWidth > 1 && totalTableWidth > cardWidth + 1

            ScrollView(.horizontal, showsIndicators: isScrollable) {
                VStack(alignment: .leading, spacing: 0) {
                    if !headers.isEmpty {
                        HStack(alignment: .top, spacing: 0) {
                            ForEach(0..<cols, id: \.self) { colIdx in
                                let headerInlines: [MarkdownInline] = colIdx < headers.count ? headers[colIdx] : []
                                let colContentWidth = contentWidths[colIdx]
                                RichMarkdownInlineBlockView(
                                    inlines: headerInlines,
                                    baseSize: 13.0,
                                    baseWeight: .semibold,
                                    defaultColor: AntigravityTheme.inkSecondary,
                                    lineSpacing: 2.5,
                                    textAlignment: textAlignment(for: colIdx),
                                    expandsToProposedWidth: true,
                                    maxLayoutWidth: colContentWidth
                                )
                                .frame(width: colContentWidth, alignment: frameAlignment(for: colIdx))
                                .frame(minHeight: 18, alignment: .top)
                                .padding(.horizontal, Self.cellHorizontalPadding)
                                .padding(.vertical, 7)
                            }
                        }
                        .frame(width: totalTableWidth, alignment: .leading)
                        // Pin the header/row accessibility frame to the laid-out row. Without a
                        // background (removed in the v2 redesign) the container frame was the
                        // union of its Text children, whose accessibility frames sit 16pt outside
                        // the glyphs, so adjacent rows reported overlapping frames to VoiceOver
                        // and XCUITest even though they never overlap on screen.
                        .contentShape(.accessibility, Rectangle())
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("markdown-table-header")

                        if !rows.isEmpty {
                            Rectangle()
                                .fill(AntigravityTheme.glassHairline)
                                .frame(width: totalTableWidth, height: 1)
                        }
                    }

                    ForEach(0..<rows.count, id: \.self) { rowIdx in
                        HStack(alignment: .top, spacing: 0) {
                            ForEach(0..<cols, id: \.self) { colIdx in
                                let cellInlines: [MarkdownInline] = colIdx < rows[rowIdx].count ? rows[rowIdx][colIdx] : []
                                let colContentWidth = contentWidths[colIdx]
                                RichMarkdownInlineBlockView(
                                    inlines: cellInlines,
                                    baseSize: 13.0,
                                    baseWeight: .regular,
                                    defaultColor: AntigravityTheme.inkReading,
                                    lineSpacing: 3.0,
                                    textAlignment: textAlignment(for: colIdx),
                                    expandsToProposedWidth: true,
                                    maxLayoutWidth: colContentWidth
                                )
                                .monospacedDigit()
                                .frame(width: colContentWidth, alignment: frameAlignment(for: colIdx))
                                .frame(minHeight: 18, alignment: .top)
                                .padding(.horizontal, Self.cellHorizontalPadding)
                                .padding(.vertical, 7)
                            }
                        }
                        .frame(width: totalTableWidth, alignment: .leading)
                        .contentShape(.accessibility, Rectangle())
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("markdown-table-row-\(rowIdx)")

                        if rowIdx + 1 < rows.count {
                            Rectangle()
                                .fill(AntigravityTheme.glassHairline)
                                .frame(width: totalTableWidth, height: 1)
                        }
                    }
                }
                .frame(width: totalTableWidth, alignment: .leading)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .onGeometryChange(for: CGFloat.self) { proxy in
                floor(proxy.size.width)
            } action: { newWidth in
                if newWidth > 0 && abs(cardWidth - newWidth) > 0.5 {
                    cardWidth = newWidth
                }
            }
            .background(AntigravityTheme.surfaceCard)
            .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.filterPill, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: PocketIonRadii.filterPill, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("markdown-table-card")
        }
    }

    private func resolvedColumnContentWidths(columnCount cols: Int, availableCardWidth: CGFloat) -> [CGFloat] {
        guard cols > 0 else { return [] }
        let cacheKey = MarkdownTableWidthCache.cacheKey(
            headers: headers,
            rows: rows,
            alignments: alignments,
            columnCount: cols,
            isDark: colorScheme == .dark
        )
        var widths: [CGFloat]
        if let cached = MarkdownTableWidthCache.widths(for: cacheKey), cached.count == cols {
            widths = cached
        } else {
            let sampleRows = rows.prefix(40)
            widths = []
            widths.reserveCapacity(cols)

            for colIdx in 0..<cols {
                var naturalWidth = Self.minColumnContentWidth
                if colIdx < headers.count {
                    naturalWidth = max(
                        naturalWidth,
                        measureCellNaturalWidth(
                            inlines: headers[colIdx],
                            isHeader: true,
                            alignment: textAlignment(for: colIdx)
                        )
                    )
                }
                for row in sampleRows where colIdx < row.count {
                    naturalWidth = max(
                        naturalWidth,
                        measureCellNaturalWidth(
                            inlines: row[colIdx],
                            isHeader: false,
                            alignment: textAlignment(for: colIdx)
                        )
                    )
                }
                widths.append(min(Self.maxColumnContentWidth, max(Self.minColumnContentWidth, ceil(naturalWidth))))
            }
            MarkdownTableWidthCache.store(widths, for: cacheKey)
        }

        // Expand narrow tables proportionally to fill the card cleanly without trailing dead space.
        let totalHorizontalPadding = CGFloat(cols) * (Self.cellHorizontalPadding * 2)
        let contentSum = widths.reduce(0, +)
        let naturalTotal = contentSum + totalHorizontalPadding
        if availableCardWidth > 40, naturalTotal < availableCardWidth, contentSum > 0 {
            let extra = availableCardWidth - naturalTotal
            var distributed: CGFloat = 0
            for idx in 0..<cols {
                let share: CGFloat
                if idx + 1 == cols {
                    share = max(0, extra - distributed)
                } else {
                    share = floor(extra * (widths[idx] / contentSum))
                    distributed += share
                }
                widths[idx] += share
            }
        }
        return widths
    }

    private func measureCellNaturalWidth(
        inlines: [MarkdownInline],
        isHeader: Bool,
        alignment: TextAlignment
    ) -> CGFloat {
        guard !inlines.isEmpty else { return 0 }
        #if canImport(UIKit)
        let traits = UITraitCollection(userInterfaceStyle: colorScheme == .dark ? .dark : .light)
        return UIKitInlineAttributedBuilder.measureSingleLineWidth(
            inlines,
            baseSize: 13.0,
            baseWeight: isHeader ? .semibold : .regular,
            defaultColor: isHeader ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel,
            lineSpacing: isHeader ? 3.0 : 3.5,
            textAlignment: alignment,
            traitCollection: traits
        )
        #else
        let text = inlines.map(\.plainText).joined()
        let longestLine = text.split(separator: "\n").map(\.count).max() ?? text.count
        return CGFloat(longestLine) * 8.5 + 8.0
        #endif
    }

    private func textAlignment(for colIdx: Int) -> TextAlignment {
        guard colIdx < alignments.count else { return .leading }
        switch alignments[colIdx] {
        case .leading: return .leading
        case .center: return .center
        case .trailing: return .trailing
        }
    }

    private func frameAlignment(for colIdx: Int) -> Alignment {
        guard colIdx < alignments.count else { return .topLeading }
        switch alignments[colIdx] {
        case .leading: return .topLeading
        case .center: return .top
        case .trailing: return .topTrailing
        }
    }
}

// MARK: - Display Math Block Card (`$$ ... $$` / `\[ ... \]` — Board 072)

internal struct MarkdownMathBlockCardView: View {
    let latex: String
    @Environment(\.appLanguage) private var lang

    var body: some View {
        VStack(alignment: .trailing, spacing: PocketIonSpacing.s8) {
            ScrollView(.horizontal, showsIndicators: false) {
                Text(MarkdownMathNormalizer.prettify(latex))
                    .font(.system(size: 19, weight: .regular, design: .serif).italic())
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .center)
                    .padding(.vertical, PocketIonSpacing.s4)
            }
            .defaultScrollAnchor(.center)

            Text(lang.t("LaTeX · scroll if wider", "LaTeX · 过宽可横向滚动"))
                .font(.system(size: 11.5))
                .foregroundStyle(AntigravityTheme.inkSecondary)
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
}

// MARK: - `<credential-card>` Read-Only Native Card

internal struct MarkdownCredentialCardView: View {
    let data: MarkdownCredentialCardData
    @Environment(\.appLanguage) private var lang

    private var displayTitle: String {
        if let label = data.label, !label.isEmpty { return label }
        if let envVar = data.envVar, !envVar.isEmpty { return envVar }
        if let pluginId = data.pluginId, !pluginId.isEmpty { return pluginId }
        return data.kind
    }

    private var metadataChips: [(key: String, value: String)] {
        var rows: [(String, String)] = []
        if let envVar = data.envVar { rows.append(("ENV", envVar)) }
        if let pluginId = data.pluginId { rows.append(("Plugin", pluginId)) }
        if let hosts = data.allowedHosts { rows.append(("Hosts", hosts)) }
        if let header = data.headerName {
            let formatted = data.headerPrefix.map { "\($0) \(header)" } ?? header
            rows.append(("Header", formatted))
        }
        if let location = data.location { rows.append(("Location", location)) }
        if let projectId = data.projectId { rows.append(("Project", projectId)) }
        return rows
    }

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s10) {
                AntigravityIconBadge(systemName: "key.fill", tone: .amber)
                    .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: 2) {
                    Text(displayTitle)
                        .pocketIonFont(.calloutSemibold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)

                    Text(data.kind.uppercased())
                        .pocketIonFont(.monoSmall)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }

                Spacer(minLength: 4)

                Text(lang.t("Read-only", "只读"))
                    .pocketIonFont(.caption2Bold)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 3)
                    .background(AntigravityTheme.surfaceWell, in: Capsule())
            }

            if let reason = data.reason, !reason.isEmpty {
                Text(reason)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if !metadataChips.isEmpty {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(Array(metadataChips.enumerated()), id: \.offset) { _, row in
                        HStack(alignment: .firstTextBaseline, spacing: 6) {
                            Text(row.key)
                                .pocketIonFont(.caption2Bold)
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .frame(minWidth: 52, alignment: .leading)
                            Text(row.value)
                                .pocketIonFont(.monoSmall)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(2)
                        }
                    }
                }
                .padding(.top, 2)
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
    }
}
