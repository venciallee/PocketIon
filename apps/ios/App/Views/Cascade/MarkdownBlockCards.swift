import SwiftUI
import UIKit
import AntigravityData

// MARK: - Several pictures, or several slides

/// Side by side; the next one shows at the edge, and one line says which it is. No dots, no card.
internal struct MarkdownStripView<Item: View>: View {
    let count: Int
    /// Width of an item, or nil for the width of the reply less the peek of the next one.
    let itemWidth: CGFloat?
    @ViewBuilder let item: (Int) -> Item

    @Environment(\.appLanguage) private var lang
    @State private var current = 0

    private static var gap: CGFloat { 8 }
    nonisolated private static var peek: CGFloat { 40 }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ScrollView(.horizontal) {
                Group {
                    if let itemWidth {
                        LazyHStack(alignment: .top, spacing: Self.gap) {
                            ForEach(0..<count, id: \.self) { index in
                                item(index).frame(width: itemWidth, alignment: .topLeading)
                            }
                        }
                    } else {
                        // All at once: the strip is as tall as its tallest slide and doesn't change while it moves.
                        HStack(alignment: .top, spacing: Self.gap) {
                            ForEach(0..<count, id: \.self) { index in
                                item(index)
                                    .containerRelativeFrame(.horizontal, alignment: .topLeading) { length, _ in
                                        count > 1 ? length - Self.peek : length
                                    }
                            }
                        }
                    }
                }
                .scrollTargetLayout()
            }
            .scrollIndicators(.hidden)
            .scrollTargetBehavior(.viewAligned)
            // By how far it is: the last ones never reach the left edge.
            .onScrollGeometryChange(for: Int.self) { [count] geometry in
                let farthest = geometry.contentSize.width - geometry.containerSize.width
                guard farthest > 1 else { return 0 }
                let share = min(max(0, geometry.contentOffset.x), farthest) / farthest
                return Int((share * CGFloat(count - 1)).rounded())
            } action: { _, index in
                current = index
            }
            // Up to the edge of the screen, not only of the text.
            .scrollClipDisabled()
            if count > 1 {
                let place = min(max(0, current), count - 1) + 1
                MarkdownCaption(text: lang.t("\(place) of \(count)", "第 \(place) 张，共 \(count) 张"))
                    .monospacedDigit()
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// As wide as there is room, never wider than the picture really is and never higher than `maxHeight`.
internal struct MarkdownPictureLayout: Layout {
    let maxWidth: CGFloat?
    let maxHeight: CGFloat?

    private func room(_ proposal: ProposedViewSize) -> ProposedViewSize {
        let width: CGFloat?
        switch (proposal.width, maxWidth) {
        case let (offered?, most?): width = min(offered, most)
        case let (offered, most): width = offered ?? most
        }
        return ProposedViewSize(width: width, height: maxHeight ?? proposal.height)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        subviews.first?.sizeThatFits(room(proposal)) ?? .zero
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
    }
}

internal struct MarkdownPicture: Equatable, Sendable {
    let alt: String
    let src: String
    let title: String?

    /// The pictures in these blocks, if there is nothing else in them.
    static func only(in blocks: [MarkdownBlock]) -> [MarkdownPicture]? {
        var pictures: [MarkdownPicture] = []
        for block in blocks {
            guard case .image(_, let alt, let src, let title) = block else { return nil }
            pictures.append(MarkdownPicture(alt: alt, src: src, title: title))
        }
        return pictures.isEmpty ? nil : pictures
    }
}

internal struct MarkdownPictureStripView: View {
    let pictures: [MarkdownPicture]
    let store: AntigravitySessionStore?

    private static let size = CGSize(width: 236, height: 132)

    var body: some View {
        MarkdownStripView(count: pictures.count, itemWidth: Self.size.width) { index in
            MarkdownImageBlockView(
                alt: pictures[index].alt,
                src: pictures[index].src,
                title: pictures[index].title,
                store: store,
                stripSize: Self.size
            )
        }
    }
}

internal struct MarkdownCarouselCardView: View {
    let slides: [[MarkdownBlock]]
    let variant: MarkdownRenderVariant
    let store: AntigravitySessionStore?

    private var pictures: [MarkdownPicture]? {
        var all: [MarkdownPicture] = []
        for slide in slides {
            guard let found = MarkdownPicture.only(in: slide), found.count == 1 else { return nil }
            all += found
        }
        return all.isEmpty ? nil : all
    }

    var body: some View {
        if let pictures {
            MarkdownPictureStripView(pictures: pictures, store: store)
        } else {
            MarkdownStripView(count: slides.count, itemWidth: nil) { index in
                AnyView(AntigravityMarkdownBlocksView(blocks: slides[index], variant: variant, store: store))
            }
        }
    }
}

// MARK: - Folded section (`<details>`)

/// Reads like a line of the reply: its words, what is inside, a chevron. Opens in place, without a box.
internal struct MarkdownDetailsCardView: View {
    let summary: [MarkdownInline]
    let innerBlocks: [MarkdownBlock]
    let variant: MarkdownRenderVariant
    let store: AntigravitySessionStore?

    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var isExpanded: Bool

    init(
        summary: [MarkdownInline],
        innerBlocks: [MarkdownBlock],
        isOpenByDefault: Bool,
        variant: MarkdownRenderVariant,
        store: AntigravitySessionStore?
    ) {
        self.summary = summary
        self.innerBlocks = innerBlocks
        self.variant = variant
        self.store = store
        self._isExpanded = State(initialValue: isOpenByDefault)
    }

    /// "142 lines", if it hides code or output worth the count.
    private var hiddenLines: Int? {
        var total = 0
        for case .codeBlock(_, _, let code) in innerBlocks {
            total += code.utf8.reduce(1) { $1 == 0x0A ? $0 + 1 : $0 }
        }
        return total >= 5 ? total : nil
    }

    private var summaryStyle: MarkdownTextStyle {
        variant.textStyle == .body ? .fold : variant.textStyle
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button {
                let opens = !isExpanded
                withAnimation(
                    opens
                        ? AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                        : AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                ) {
                    isExpanded = opens
                }
            } label: {
                HStack(alignment: .firstTextBaseline, spacing: 0) {
                    RichMarkdownInlineBlockView(
                        inlines: summary,
                        style: summaryStyle,
                        weight: .medium,
                        color: AntigravityTheme.inkReading,
                        expandsToProposedWidth: false
                    )
                    .equatable()
                    if let hiddenLines {
                        Text(verbatim: " · " + lang.t("\(hiddenLines) lines", "\(hiddenLines) 行"))
                            .markdownText(summaryStyle, weight: .regular)
                            .monospacedDigit()
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .fixedSize()
                    }
                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(width: 12)
                        .rotationEffect(.degrees(isExpanded ? 90 : 0))
                        .animation(AntigravityMotion.chevronRotate(reduceMotion: reduceMotion), value: isExpanded)
                        .padding(.leading, PocketIonSpacing.s6)
                        .accessibilityHidden(true)
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            // 44 to touch, one line of text in the layout.
            .padding(.vertical, min(0, (summaryStyle.metrics(at: textSize).lineHeight - 44) / 2))
            .accessibilityValue(isExpanded ? lang.t("Expanded", "已展开") : lang.t("Collapsed", "已收起"))

            if isExpanded && !innerBlocks.isEmpty {
                AnyView(AntigravityMarkdownBlocksView(blocks: innerBlocks, variant: variant, store: store))
                    .padding(.top, PocketIonSpacing.s8)
                    .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// MARK: - `<plugin-card>` and `<credential-card>`

/// The small tonal button of a row.
private struct MarkdownTonalPill: View {
    let title: String

    var body: some View {
        Text(verbatim: title)
            .pocketIonFont(.subheadSemibold)
            .foregroundStyle(AntigravityTheme.inkReading)
            .lineLimit(1)
            .fixedSize()
            .padding(.horizontal, PocketIonSpacing.s16)
            .frame(minHeight: PocketIonSpec.Button.chip)
            .background(AntigravityTheme.surfaceTonalButton, in: Capsule())
            .frame(minHeight: 44)
            .contentShape(Rectangle())
    }
}

internal struct MarkdownPluginCardView: View {
    let catalogId: String
    let explicitTitle: String?
    /// Knows the computer the plugin is connected on.
    let store: AntigravitySessionStore?
    @Environment(\.appLanguage) private var lang
    @Environment(\.openURL) private var openURL

    private var displayTitle: String {
        if let explicitTitle, !explicitTitle.isEmpty { return explicitTitle }
        return catalogId
            .replacingOccurrences(of: "-", with: " ")
            .replacingOccurrences(of: "_", with: " ")
            .capitalized
    }

    private var place: String {
        guard let computer = MarkdownHostNotice.computerName(store) else {
            return lang.t("Plugin · Connect on your computer", "插件 · 在电脑上连接")
        }
        return lang.t("Plugin · Connect on \(computer)", "插件 · 在 \(computer) 上连接")
    }

    var body: some View {
        MarkdownSurfaceRow(
            title: displayTitle,
            subtitle: place,
            icon: {
                Image(systemName: "puzzlepiece.extension.fill")
                    .font(.system(size: 18))
                    .foregroundStyle(PocketIonAccentSlot.cyan.glyphColor)
            },
            trailing: {
                Button {
                    // Plugins only open on the computer; the link handler says so.
                    if let url = MarkdownLinkFormatting.resolvedActionURL(for: "antigravity://plugin/\(catalogId)") {
                        openURL(url)
                    }
                } label: {
                    MarkdownTonalPill(title: PocketIonWords.open(lang))
                }
                .buttonStyle(.plain)
            }
        )
        .markdownSurface()
        .contextMenu {
            Button {
                MarkdownClipboardHelper.copyText(catalogId)
            } label: {
                Label(lang.t("Copy ID", "复制 ID"), systemImage: "doc.on.doc")
            }
        }
    }
}

/// Which key the agent asks about. Read-only on the phone.
internal struct MarkdownCredentialCardView: View {
    let data: MarkdownCredentialCardData
    @Environment(\.appLanguage) private var lang

    private var displayTitle: String {
        for name in [data.envVar, data.label, data.pluginId] {
            if let name, !name.isEmpty { return name }
        }
        return data.kind
    }

    private var place: String {
        if let envVar = data.envVar, !envVar.isEmpty { return lang.t("Environment", "环境变量") }
        if let header = data.headerName, !header.isEmpty { return header }
        if let pluginId = data.pluginId, !pluginId.isEmpty { return PocketIonWords.pluginCard(lang) }
        return data.kind.capitalized
    }

    /// What doesn't fit the row: why, for which sites, where it lives.
    private var notes: [String] {
        var lines: [String] = []
        if let reason = data.reason, !reason.isEmpty { lines.append(reason) }
        if let hosts = data.allowedHosts, !hosts.isEmpty { lines.append(lang.t("Sites: \(hosts)", "网站：\(hosts)")) }
        if let location = data.location, !location.isEmpty {
            lines.append(lang.t("Location: \(location)", "位置：\(location)"))
        }
        if let projectId = data.projectId, !projectId.isEmpty {
            lines.append(lang.t("Project: \(projectId)", "项目：\(projectId)"))
        }
        return lines
    }

    var body: some View {
        let notes = notes
        VStack(alignment: .leading, spacing: 0) {
            MarkdownSurfaceRow(
                title: displayTitle,
                subtitle: place + " · " + lang.t("Read-only", "只读"),
                icon: {
                    Image(systemName: "shield.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.row))
                        .foregroundStyle(PocketIonAccentSlot.amber.glyphColor)
                },
                trailing: {}
            )
            if !notes.isEmpty {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(notes.indices, id: \.self) { index in
                        Text(verbatim: notes[index])
                            .markdownText(.footnote)
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .padding(.leading, MarkdownSurfaceMetrics.separatorInset)
                .padding(.trailing, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s16)
            }
        }
        .markdownSurface()
        .accessibilityElement(children: .combine)
    }
}

// MARK: - Picture (`![alt](url)`, `<img>`)

/// The picture itself with round corners and its name under it. Tap to zoom.
internal struct MarkdownImageBlockView: View {
    let alt: String
    let src: String
    let title: String?
    let store: AntigravitySessionStore?
    /// One of several: this size, filled, without a name.
    let stripSize: CGSize?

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
    @State private var retryCount = 0
    /// Set if the sign-in was the reason why there is no picture.
    @State private var refusal: EmbedSignInRefusal?

    private struct PictureTask: Equatable {
        let src: String
        let attempt: Int
    }

    nonisolated private static let inlineMaxPixelSide: CGFloat = 960
    private static let maxHeight: CGFloat = 360
    private static let unknownHeight: CGFloat = 96

    init(
        alt: String,
        src: String,
        title: String?,
        store: AntigravitySessionStore?,
        stripSize: CGSize? = nil
    ) {
        self.stripSize = stripSize
        self.alt = alt
        self.src = src
        self.title = title
        self.store = store

        let trimmed = src.trimmedAddress
        let isHttp = trimmed.isWebAddress
        let isDataUri = trimmed.isDataAddress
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

    /// The caption, else the alternative text, else the file's name. As on Android.
    private var captionText: String {
        for name in [title ?? "", alt] {
            let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty { return trimmed }
        }
        return src.isDataAddress ? "" : ResolvedEmbedResource.fileName(for: src)
    }

    private var shortFileName: String {
        let fileName = src.isDataAddress ? "" : ResolvedEmbedResource.fileName(for: src)
        return fileName.isEmpty ? captionText : fileName
    }

    /// Height this picture had when it was last on screen.
    private var heightKey: String {
        "pic|\(src.count)|\(src.hashValue)"
    }

    private var loadingSurface: some View {
        MarkdownLoadingSurface(
            name: shortFileName,
            height: stripSize?.height ?? InlineEmbedHeightCache.height(for: heightKey) ?? Self.unknownHeight
        )
    }

    /// Whole and at most as wide as it really is, or filling its place among several.
    @ViewBuilder
    private func picture(_ image: Image, pixelWidth: CGFloat?) -> some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonSpec.Corner.reply, style: .continuous)
        Button {
            openPreview()
        } label: {
            if let stripSize {
                image
                    .resizable()
                    .scaledToFill()
                    .frame(width: stripSize.width, height: stripSize.height)
                    .clipShape(shape)
                    .contentShape(shape)
            } else {
                MarkdownPictureLayout(maxWidth: pixelWidth, maxHeight: Self.maxHeight) {
                    image
                        .resizable()
                        .scaledToFit()
                        .clipShape(shape)
                        .contentShape(shape)
                }
                .onGeometryChange(for: CGFloat.self) { proxy in
                    proxy.size.height
                } action: { [heightKey = heightKey] height in
                    InlineEmbedHeightCache.setHeight(height, for: heightKey)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityLabel(lang.t("Preview image \(captionText)", "预览图片 \(captionText)"))
    }

    private func openPreview() {
        let isHttp = src.isWebAddress
        let activeResolved = (resolvedSrc == src) ? resolved : nil
        let presentation = ImagePreviewPresentation(
            items: [
                ImagePreviewItem(
                    id: "md-img-\(src)",
                    title: captionText.isEmpty ? PocketIonWords.image(lang) : captionText,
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

    /// The row for a missing picture says the name itself.
    private var hasPicture: Bool {
        src.isWebAddress || resolvedDisplayImage != nil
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
        if src.isDataAddress {
            return AntigravityImageCache.cachedThumbnail(
                cacheKey: "md-img-data:\(AntigravityImageCache.fastStringLength(src)):\(src.hashValue)",
                maxPixelSide: Self.inlineMaxPixelSide
            )
        }
        return nil
    }
    #endif

    var body: some View {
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
                VStack(alignment: .leading, spacing: 0) {
                    if src.isWebAddress, let url = URL(string: src) {
                        AsyncImage(url: url) { phase in
                            switch phase {
                            case .success(let image):
                                picture(image, pixelWidth: nil)
                            case .failure:
                                missingPicture
                            case .empty:
                                loadingSurface
                            @unknown default:
                                missingPicture
                            }
                        }
                    } else if let image = resolvedDisplayImage {
                        picture(Image(uiImage: image), pixelWidth: image.size.width)
                    } else if isLoading {
                        loadingSurface
                    } else {
                        missingPicture
                    }
                    if stripSize == nil, !isLoading, !captionText.isEmpty, hasPicture {
                        MarkdownCaption(text: captionText)
                    }
                }
            }
        }
        .task(id: PictureTask(src: src, attempt: retryCount)) {
            guard !src.isWebAddress else {
                isLoading = false
                return
            }
            if src.isDataAddress {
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
                refusal = nil
                do {
                    targetResolved = try await store.loadEmbedResource(uri: src)
                } catch {
                    targetResolved = nil
                    if !Task.isCancelled { refusal = error as? EmbedSignInRefusal }
                }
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
                    let isHttp = src.isWebAddress
                    let activeRes = (resolvedSrc == src) ? resolved : nil
                    FullScreenImagePreviewSheet(
                        items: [
                            ImagePreviewItem(
                                id: "md-img-\(src)",
                                title: captionText.isEmpty ? PocketIonWords.image(lang) : captionText,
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
                    EmbedFullScreenModalView(title: captionText.isEmpty ? PocketIonWords.image(lang) : captionText, src: src, resolved: resolved)
                }
            #endif
        }
    }

    /// The picture can't be shown: its name, why, and Retry when it is on the computer.
    private var missingPicture: some View {
        let isOnHost = !src.isWebAddress && !src.isDataAddress
        return MarkdownUnavailableRow(
            name: shortFileName.isEmpty ? lang.t("Picture", "图片") : shortFileName,
            reason: isOnHost
                ? MarkdownHostNotice.reason(store: store, language: lang, refusal: refusal)
                : PocketIonWords.couldnt(lang.t("load this picture", "加载这张图片"), lang),
            onRetry: isOnHost && store != nil ? { retryCount += 1 } : nil
        )
        .frame(width: stripSize?.width)
    }
}

// MARK: - Code and changes

/// One surface: its name and Copy, then the code. Long lines scroll; wrapping them is in the menu of the name line.
internal struct MarkdownCodeBlockCardView: View {
    let language: String?
    let code: String

    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.antigravityInlineTextSelectionEnabled) private var inlineTextSelectionEnabled
    @State private var wrapsLines = false
    @State private var width: CGFloat = 0

    private var normalizedLanguage: String {
        let trimmed = (language ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return trimmed.isEmpty ? "code" : trimmed
    }

    private var isDiff: Bool {
        normalizedLanguage == "diff" || normalizedLanguage == "patch"
    }

    var body: some View {
        let metrics = MarkdownTextStyle.code.metrics(at: textSize)
        let diff = isDiff ? MarkdownDiffCache.diff(for: code, pointSize: metrics.pointSize) : nil
        VStack(alignment: .leading, spacing: 0) {
            MarkdownSurfaceHeader(
                name: diff?.fileName ?? normalizedLanguage,
                copyLabel: lang.t("Copy code", "复制代码"),
                onCopy: { MarkdownClipboardHelper.copyText(code) }
            )
            .contentShape(Rectangle())
            .contextMenu {
                Button {
                    MarkdownClipboardHelper.copyText(code)
                } label: {
                    Label(lang.t("Copy code", "复制代码"), systemImage: "doc.on.doc")
                }
                Button {
                    wrapsLines.toggle()
                } label: {
                    Label(
                        wrapsLines ? lang.t("Don’t wrap lines", "不换行") : lang.t("Wrap lines", "自动换行"),
                        systemImage: wrapsLines ? "arrow.left.and.right" : "arrow.turn.down.left"
                    )
                }
            }

            Group {
                if wrapsLines {
                    lines(diff, metrics: metrics)
                        .fixedSize(horizontal: false, vertical: true)
                } else {
                    ScrollView(.horizontal) {
                        lines(diff, metrics: metrics)
                    }
                    .scrollIndicators(.hidden)
                    .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
                }
            }
            .padding(.bottom, max(0, 14 - metrics.halfLeading))
        }
        .markdownSurface()
        .modifier(ConditionalDiffWidthReader(isEnabled: isDiff, width: $width))
    }

    @ViewBuilder
    private func lines(_ diff: MarkdownDiff?, metrics: MarkdownTextMetrics) -> some View {
        if let diff {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(diff.parts.indices, id: \.self) { index in
                    let part = diff.parts[index]
                    selectableText(Text(part.text).lineSpacing(metrics.lineSpacing))
                        .padding(.vertical, metrics.halfLeading)
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(part.kind.tint)
                }
            }
            // The tint runs from edge to edge, also when a line is longer than the surface.
            .frame(minWidth: width, alignment: .leading)
            .fixedSize(horizontal: !wrapsLines, vertical: true)
        } else {
            let source = code.isEmpty ? " " : code
            let chunks = SafeTextChunker.splitPlainText(
                source,
                maxLines: SafeTextChunker.codeBlockMaxLines,
                maxCharacters: SafeTextChunker.codeBlockMaxCharacters
            )
            VStack(alignment: .leading, spacing: metrics.lineSpacing) {
                ForEach(chunks.indices, id: \.self) { index in
                    selectableText(
                        Text(
                            MarkdownSyntaxHighlighter.highlight(
                                code: chunks[index],
                                language: normalizedLanguage,
                                pointSize: metrics.pointSize
                            )
                        )
                        .lineSpacing(metrics.lineSpacing)
                    )
                }
            }
            .padding(.vertical, metrics.halfLeading)
            .padding(.horizontal, PocketIonSpacing.s16)
        }
    }

    @ViewBuilder
    private func selectableText<V: View>(_ view: V) -> some View {
        if inlineTextSelectionEnabled {
            view.textSelection(.enabled)
        } else {
            view
        }
    }
}

private struct ConditionalDiffWidthReader: ViewModifier {
    let isEnabled: Bool
    @Binding var width: CGFloat

    func body(content: Content) -> some View {
        if isEnabled {
            content.onGeometryChange(for: CGFloat.self) { proxy in
                floor(proxy.size.width)
            } action: { newWidth in
                width = newWidth
            }
        } else {
            content
        }
    }
}

internal struct MarkdownDiff {
    enum Kind {
        case added
        case removed
        case same

        var tint: Color {
            switch self {
            case .added: return AntigravityTheme.surfaceDiffAdd
            case .removed: return AntigravityTheme.surfaceDiffRemove
            case .same: return .clear
            }
        }
    }

    /// Neighbouring lines of one kind: one text, one tint.
    struct Part {
        let kind: Kind
        let text: AttributedString
    }

    let fileName: String?
    let parts: [Part]

    private static let headerPrefixes = [
        "diff --git ", "index ", "--- ", "+++ ", "new file mode", "deleted file mode", "similarity index",
        "rename from ", "rename to ", "old mode", "new mode"
    ]

    init(_ code: String, pointSize: CGFloat) {
        let font = Font.system(size: pointSize, weight: .regular, design: .monospaced)
        var lines = code.split(separator: "\n", omittingEmptySubsequences: false)[...]
        while lines.last?.isEmpty == true { lines = lines.dropLast() }

        // The first file's own lines at the top say its name; the head of the surface says it instead.
        var name: String?
        var body = lines
        while let line = body.first, Self.headerPrefixes.contains(where: { line.hasPrefix($0) }) {
            if line.hasPrefix("+++ ") || (name == nil && line.hasPrefix("--- ")) {
                let path = line.dropFirst(4).split(separator: "\t").first ?? ""
                let file = path.split(separator: "/").last.map(String.init)
                if path != "/dev/null", let file { name = file }
            }
            body = body.dropFirst()
        }
        fileName = name

        func run(_ text: String, _ color: Color) -> AttributedString {
            var run = AttributedString(text)
            run.swiftUI.font = font
            run.swiftUI.foregroundColor = color
            return run
        }

        var parts: [Part] = []
        var kind = Kind.same
        var text = AttributedString()
        var isEmpty = true
        for line in body {
            let isHunk = line.hasPrefix("@@")
            let lineKind: Kind = line.hasPrefix("+") ? .added : line.hasPrefix("-") ? .removed : .same
            if !isEmpty, lineKind != kind {
                parts.append(Part(kind: kind, text: text))
                text = AttributedString()
                isEmpty = true
            }
            if !isEmpty { text.append(run("\n", AntigravityTheme.inkMuted)) }
            kind = lineKind
            isEmpty = false
            switch lineKind {
            case .added:
                text.append(run("+", PocketIonAccentSlot.emerald.textColor))
                text.append(run(String(line.dropFirst()), AntigravityTheme.inkLabel))
            case .removed:
                text.append(run("−", PocketIonAccentSlot.coral.textColor))
                text.append(run(String(line.dropFirst()), AntigravityTheme.inkLabel))
            case .same:
                text.append(run(line.isEmpty ? " " : String(line), isHunk ? AntigravityTheme.inkMuted : AntigravityTheme.inkLabel))
            }
        }
        if !isEmpty { parts.append(Part(kind: kind, text: text)) }
        self.parts = parts
    }
}

@MainActor
internal enum MarkdownDiffCache {
    private struct Key: Hashable {
        let code: String
        let pointSize: CGFloat
    }

    private static var diffs: [Key: MarkdownDiff] = [:]
    private static var order: [Key] = []
    private static let capacity = 48

    static func diff(for code: String, pointSize: CGFloat) -> MarkdownDiff {
        let key = Key(code: code, pointSize: pointSize)
        if let known = diffs[key] { return known }
        let made = MarkdownDiff(code, pointSize: pointSize)
        diffs[key] = made
        order.append(key)
        if order.count > capacity { diffs.removeValue(forKey: order.removeFirst()) }
        return made
    }

    static func clear() {
        diffs.removeAll()
        order.removeAll()
    }
}

/// One pass over the code, three colours: what the language says, strings and comments. The rest is plain text.
internal enum MarkdownSyntaxHighlighter {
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

    /// Output and logs: nothing in them is a keyword, and `//` in an address isn't a comment.
    private static let plainLanguages: Set<String> = [
        "code", "text", "txt", "plain", "plaintext", "output", "log", "logs", "console", "csv"
    ]
    private static let markupLanguages: Set<String> = ["html", "xml", "svg", "vue", "xhtml"]

    private struct HighlightCacheKey: Hashable {
        let language: String
        let code: String
        let pointSize: CGFloat
    }

    @MainActor
    private static var highlightCache: [HighlightCacheKey: AttributedString] = [:]
    @MainActor
    private static var highlightCacheOrder: [HighlightCacheKey] = []
    private static let highlightCacheCapacity: Int = 128

    @MainActor
    static func clearCache() {
        highlightCache.removeAll()
        highlightCacheOrder.removeAll()
    }

    @MainActor
    static func highlight(code: String, language: String, pointSize: CGFloat) -> AttributedString {
        let monoFont = Font.system(size: pointSize, weight: .regular, design: .monospaced)
        guard code.utf8.count <= 12_000, !plainLanguages.contains(language) else {
            var whole = AttributedString(code)
            whole.swiftUI.font = monoFont
            whole.swiftUI.foregroundColor = AntigravityTheme.syntaxPlain
            return whole
        }

        let cacheKey = HighlightCacheKey(language: language, code: code, pointSize: pointSize)
        if let hit = highlightCache[cacheKey] {
            return hit
        }

        let hashComments = ["python", "py", "bash", "sh", "zsh", "shell", "yaml", "yml", "ruby", "toml"].contains(language)
        let isMarkup = markupLanguages.contains(language)
        let slashComments = !hashComments && !isMarkup && language != "sql"
        let dashComments = (language == "sql")

        let chars = Array(code)
        var out = AttributedString()
        var i = 0

        // Plain text goes in one piece up to the next coloured word: a tenth of the runs, and less to lay out.
        var plain = ""

        func append(_ text: String, color: Color) {
            var segment = AttributedString(text)
            segment.swiftUI.font = monoFont
            segment.swiftUI.foregroundColor = color
            out.append(segment)
        }

        func flushPlain() {
            guard !plain.isEmpty else { return }
            append(plain, color: AntigravityTheme.syntaxPlain)
            plain = ""
        }

        func appendToken(_ text: String, color: Color) {
            flushPlain()
            append(text, color: color)
        }

        var isInTag = false
        while i < chars.count {
            let ch = chars[i]

            if isMarkup {
                if ch == "<", i + 1 < chars.count, chars[i + 1].isLetter || chars[i + 1] == "/" || chars[i + 1] == "!" {
                    let start = i
                    if i + 3 < chars.count, chars[i + 1] == "!", chars[i + 2] == "-", chars[i + 3] == "-" {
                        i += 4
                        while i < chars.count, !(chars[i] == ">" && chars[i - 1] == "-" && chars[i - 2] == "-") { i += 1 }
                        i = min(chars.count, i + 1)
                        appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxComment)
                        continue
                    }
                    i += 2
                    while i < chars.count, chars[i].isLetter || chars[i].isNumber || chars[i] == "-" { i += 1 }
                    appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxKeyword)
                    isInTag = true
                    continue
                }
                if isInTag, ch == ">" {
                    i += 1
                    appendToken(">", color: AntigravityTheme.syntaxKeyword)
                    isInTag = false
                    continue
                }
                if !isInTag || (ch != "\"" && ch != "'") {
                    plain.append(ch)
                    i += 1
                    continue
                }
            }

            // Line comments (`//`, `#`, `--`)
            if (slashComments && ch == "/" && i + 1 < chars.count && chars[i + 1] == "/")
                || (hashComments && ch == "#")
                || (dashComments && ch == "-" && i + 1 < chars.count && chars[i + 1] == "-") {
                let start = i
                while i < chars.count && chars[i] != "\n" { i += 1 }
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxComment)
                continue
            }

            // Block comment (`/* ... */`)
            if slashComments && ch == "/" && i + 1 < chars.count && chars[i + 1] == "*" {
                let start = i
                i += 2
                while i + 1 < chars.count && !(chars[i] == "*" && chars[i + 1] == "/") { i += 1 }
                i = min(chars.count, i + 2)
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxComment)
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
                plain.append(contentsOf: chars[start..<i])
                continue
            }

            // Number literal
            if ch.isASCII && ch.isNumber {
                let start = i
                while i < chars.count && (chars[i].isHexDigit || chars[i] == "." || chars[i] == "_" || chars[i] == "x" || chars[i] == "X") {
                    i += 1
                }
                plain.append(contentsOf: chars[start..<i])
                continue
            }

            // Word
            if ch.isLetter || ch == "_" {
                let start = i
                while i < chars.count && (chars[i].isLetter || chars[i].isNumber || chars[i] == "_") { i += 1 }
                let word = String(chars[start..<i])
                if commonKeywords.contains(word) || (language == "sql" && commonKeywords.contains(word.uppercased())) {
                    appendToken(word, color: AntigravityTheme.syntaxKeyword)
                } else {
                    plain.append(word)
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
            plain.append(contentsOf: chars[start..<i])
        }
        flushPlain()

        highlightCache[cacheKey] = out
        highlightCacheOrder.append(cacheKey)
        if highlightCacheOrder.count > highlightCacheCapacity {
            let evicted = highlightCacheOrder.removeFirst()
            highlightCache.removeValue(forKey: evicted)
        }
        return out
    }
}

// MARK: - Quotes and callouts

/// A bar and the words, no box. A callout is the same shape in its colour, with a mark and a name on top.
internal struct MarkdownBlockquoteCardView: View {
    let alert: MarkdownAlertKind?
    let innerBlocks: [MarkdownBlock]
    let variant: MarkdownRenderVariant
    let store: AntigravitySessionStore?

    private static let bar: CGFloat = 3
    private static let gap: CGFloat = 13

    /// A callout's words are the reply's own, also inside a quote.
    private var calloutVariant: MarkdownRenderVariant {
        variant == .blockquote ? .assistant : variant
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let alert {
                let color = Self.slot(for: alert).textColor
                HStack(spacing: PocketIonSpacing.s6) {
                    Image(systemName: Self.symbol(for: alert))
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                        .frame(width: 15, height: 15)
                        .accessibilityHidden(true)
                    Text(verbatim: alert.displayTitle)
                        .markdownText(.label)
                }
                .foregroundStyle(color)
            }
            if !innerBlocks.isEmpty {
                AnyView(
                    AntigravityMarkdownBlocksView(
                        blocks: innerBlocks,
                        variant: alert == nil ? variant.quoted : calloutVariant,
                        store: store
                    )
                )
            }
        }
        .padding(.leading, Self.bar + Self.gap)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(alignment: .leading) {
            Capsule()
                .fill(alert.map { Self.slot(for: $0).swatchColor } ?? AntigravityTheme.hairlineStrong)
                .frame(width: Self.bar)
                .accessibilityHidden(true)
        }
    }

    private static func slot(for kind: MarkdownAlertKind) -> PocketIonAccentSlot {
        switch kind {
        case .note: return .ionBlue
        case .tip: return .emerald
        case .important: return .violet
        case .warning: return .amber
        case .caution: return .coral
        }
    }

    private static func symbol(for kind: MarkdownAlertKind) -> String {
        switch kind {
        case .note: return "info.circle"
        case .tip: return "sparkles"
        case .important: return "doc.text"
        case .warning: return "exclamationmark.triangle"
        case .caution: return "xmark.circle"
        }
    }
}

// MARK: - Formula (`$$ ... $$`)

/// In the middle of the reply, on nothing. One that is too wide scrolls.
internal struct MarkdownMathBlockCardView: View {
    let latex: String
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        let metrics = MarkdownTextStyle.formula.metrics(at: textSize)
        ViewThatFits(in: .horizontal) {
            formula(metrics)
            ScrollView(.horizontal) { formula(metrics) }
                .scrollIndicators(.hidden)
        }
        .frame(maxWidth: .infinity)
    }

    private func formula(_ metrics: MarkdownTextMetrics) -> some View {
        Text(verbatim: MarkdownMathNormalizer.prettify(latex))
            .font(metrics.font.italic())
            .lineSpacing(metrics.lineSpacing)
            .foregroundStyle(AntigravityTheme.inkReading)
            .multilineTextAlignment(.center)
            .fixedSize()
            .padding(.vertical, metrics.halfLeading)
            .textSelection(.enabled)
    }
}

// MARK: - Footnotes

internal struct MarkdownFootnoteSectionView: View {
    let items: [MarkdownFootnoteItem]

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
            Rectangle()
                .fill(AntigravityTheme.hairlineStrong)
                .frame(width: 48, height: 1)
                .padding(.bottom, PocketIonSpacing.s8)
                .accessibilityHidden(true)
            ForEach(items) { item in
                HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                    Text(verbatim: item.label)
                        .markdownText(.footnote)
                        .monospacedDigit()
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .fixedSize()
                    RichMarkdownInlineBlockView(
                        inlines: item.inlines,
                        style: .footnote,
                        color: AntigravityTheme.inkMuted,
                        strongColor: AntigravityTheme.inkMuted
                    )
                    .equatable()
                }
            }
        }
    }
}
