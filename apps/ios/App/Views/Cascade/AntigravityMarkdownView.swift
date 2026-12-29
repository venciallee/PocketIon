import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Native Matte Obsidian Universal Markdown + Rich Embed Renderer (`AntigravityMarkdownView`)

public enum MarkdownRenderVariant: Sendable, Equatable, Hashable {
    /// The agent's reply.
    case assistant
    /// Your own message, in its bubble.
    case userBubble
    /// What the agent thought.
    case thought
    /// What the agent said between two steps: the size of the step lines around it.
    case note
    /// Inside a quote.
    case blockquote

    internal var textStyle: MarkdownTextStyle {
        switch self {
        case .assistant, .blockquote: return .body
        case .userBubble: return .bubble
        case .thought, .note: return .cell
        }
    }

    /// At the default text size. Views read `textStyle.metrics(at:)`, which follows the reader's own.
    var baseFontSize: CGFloat { textStyle.pointSize }

    @MainActor
    var lineSpacing: CGFloat { textStyle.metrics(at: .large).lineSpacing }

    var textColor: Color {
        switch self {
        case .assistant, .note: return AntigravityTheme.inkLabel
        case .userBubble: return AntigravityTheme.inkReading
        case .thought, .blockquote: return AntigravityTheme.inkSecondary
        }
    }

    /// Bold is in ink; in quiet text it only gets heavier.
    var strongColor: Color {
        switch self {
        case .assistant, .note, .userBubble: return AntigravityTheme.inkReading
        case .thought, .blockquote: return AntigravityTheme.inkSecondary
        }
    }

    /// Bubbles, thoughts and notes are short: the same steps, tighter.
    private var isCompact: Bool {
        switch self {
        case .assistant, .blockquote: return false
        case .userBubble, .thought, .note: return true
        }
    }

    var blockSpacing: CGFloat { isCompact ? 10 : MarkdownSpacing.block }
    var listItemSpacing: CGFloat { isCompact ? 6 : MarkdownSpacing.listItem }
    var aboveHeadingSpacing: CGFloat { isCompact ? 14 : MarkdownSpacing.aboveHeading }
    var belowHeadingSpacing: CGFloat { isCompact ? 4 : MarkdownSpacing.belowHeading }

    var expandsParagraphWidth: Bool {
        self != .userBubble
    }

    /// How a quote inside this text looks.
    var quoted: MarkdownRenderVariant {
        switch self {
        case .assistant, .blockquote: return .blockquote
        case .thought, .note: return .thought
        case .userBubble: return .userBubble
        }
    }

    internal func headingStyle(level: Int) -> MarkdownTextStyle {
        if isCompact {
            return self == .userBubble && level <= 2 ? .headline : .label
        }
        switch level {
        case 1: return .title2
        case 2: return .title3
        default: return .headline
        }
    }
}

public struct MermaidFullScreenPresentation: Identifiable, Sendable {
    public let id = UUID()
    public let source: String
    public let showsSource: Bool
    let zoomSource: PocketIonZoomSource
}

public struct MarkdownTableFullScreenPresentation: Identifiable, Sendable {
    public let id = UUID()
    let written: MarkdownTableData
    let shown: MarkdownTableShown
    let title: String
    let zoomSource: PocketIonZoomSource
}

public struct EmbedFullScreenPresentation: Identifiable, Sendable {
    public let id = UUID()
    public let title: String
    public let src: String
    public let resolved: ResolvedEmbedResource?
    let zoomSource: PocketIonZoomSource?
}

private struct AntigravityInspectArtifactKey: EnvironmentKey {
    static let defaultValue: (@MainActor (String) -> Void)? = nil
}

private struct AntigravityOpenImagePreviewKey: EnvironmentKey {
    static let defaultValue: (@MainActor (ImagePreviewPresentation) -> Void)? = nil
}

private struct AntigravityDesktopOnlyLinkNoticeKey: EnvironmentKey {
    static let defaultValue: (@MainActor (MarkdownDesktopOnlyLinkKind) -> Void)? = nil
}

private struct AntigravityOpenMermaidFullScreenKey: EnvironmentKey {
    static let defaultValue: (@MainActor (MermaidFullScreenPresentation) -> Void)? = nil
}

private struct AntigravityOpenTableFullScreenKey: EnvironmentKey {
    static let defaultValue: (@MainActor (MarkdownTableFullScreenPresentation) -> Void)? = nil
}

private struct AntigravityOpenEmbedFullScreenKey: EnvironmentKey {
    static let defaultValue: (@MainActor (EmbedFullScreenPresentation) -> Void)? = nil
}

private struct AntigravityIsScrollingActiveKey: EnvironmentKey {
    static let defaultValue: (@MainActor () -> Bool)? = nil
}

private struct AntigravityInlineTextSelectionEnabledKey: EnvironmentKey {
    static let defaultValue: Bool = true
}

public extension EnvironmentValues {
    /// Hoisted artifact preview handler provided by `CascadeChatViewController` or
    /// `AntigravityMarkdownDocumentView` so individual cells do not attach per-cell `.sheet` hosts.
    var antigravityInspectArtifact: (@MainActor (String) -> Void)? {
        get { self[AntigravityInspectArtifactKey.self] }
        set { self[AntigravityInspectArtifactKey.self] = newValue }
    }

    /// Hoisted full-screen image preview handler provided by `CascadeChatViewController` or
    /// `AntigravityMarkdownDocumentView` so individual cells do not attach per-cell `.fullScreenCover` hosts.
    var antigravityOpenImagePreview: (@MainActor (ImagePreviewPresentation) -> Void)? {
        get { self[AntigravityOpenImagePreviewKey.self] }
        set { self[AntigravityOpenImagePreviewKey.self] = newValue }
    }

    /// Hoisted Desktop-only link alert handler provided by `CascadeChatViewController` or
    /// `AntigravityMarkdownDocumentView` so individual cells do not attach per-cell `.alert` hosts.
    var antigravityShowDesktopOnlyLinkNotice: (@MainActor (MarkdownDesktopOnlyLinkKind) -> Void)? {
        get { self[AntigravityDesktopOnlyLinkNoticeKey.self] }
        set { self[AntigravityDesktopOnlyLinkNoticeKey.self] = newValue }
    }

    /// Hoisted full-screen Mermaid viewer handler so individual `MarkdownMermaidCardView` cells
    /// inside virtualized documents or chats do not attach per-card `.fullScreenCover` hosts.
    var antigravityOpenMermaidFullScreen: (@MainActor (MermaidFullScreenPresentation) -> Void)? {
        get { self[AntigravityOpenMermaidFullScreenKey.self] }
        set { self[AntigravityOpenMermaidFullScreenKey.self] = newValue }
    }

    /// Hoisted full-screen Markdown table viewer handler so individual `MarkdownTableCardView` cells
    /// inside virtualized documents or chats do not attach per-card `.fullScreenCover` hosts.
    var antigravityOpenTableFullScreen: (@MainActor (MarkdownTableFullScreenPresentation) -> Void)? {
        get { self[AntigravityOpenTableFullScreenKey.self] }
        set { self[AntigravityOpenTableFullScreenKey.self] = newValue }
    }

    /// Hoisted full-screen embed viewer handler so individual `MarkdownAgentEmbedCardView` cells
    /// inside virtualized documents or chats do not attach per-card `.fullScreenCover` hosts.
    var antigravityOpenEmbedFullScreen: (@MainActor (EmbedFullScreenPresentation) -> Void)? {
        get { self[AntigravityOpenEmbedFullScreenKey.self] }
        set { self[AntigravityOpenEmbedFullScreenKey.self] = newValue }
    }

    /// Live scroll-activity closure provided by enclosing virtualized scroll containers so heavy
    /// inline WebViews (Mermaid / HTML embeds) defer cold loads until fast flings settle.
    var antigravityIsScrollingActive: (@MainActor () -> Bool)? {
        get { self[AntigravityIsScrollingActiveKey.self] }
        set { self[AntigravityIsScrollingActiveKey.self] = newValue }
    }

    /// Controls whether individual Markdown text blocks attach SwiftUI `.textSelection(.enabled)`
    /// (`UITextInteraction` + `UIEditMenuInteraction` + gesture recognizers per paragraph).
    /// Disabled inside `ChatTimelineCollectionView` cells where cell-level `.contextMenu` already
    /// provides Copy / Quote / Edit, preventing per-paragraph `UITextInteraction` allocation churn
    /// during 120Hz scrolling while keeping text selection enabled in standalone sheets.
    var antigravityInlineTextSelectionEnabled: Bool {
        get { self[AntigravityInlineTextSelectionEnabledKey.self] }
        set { self[AntigravityInlineTextSelectionEnabledKey.self] = newValue }
    }
}

/// Bounded `@MainActor` LRU cache for parsed Markdown AST blocks so `UICollectionView` cell
/// re-entries and SwiftUI re-evaluations avoid re-parsing unchanged Markdown on the main thread
/// (mirrors Android `MarkdownAstLruCache`).
@MainActor
internal enum MarkdownASTCache {
    private struct Entry {
        let source: String
        let blocks: [MarkdownBlock]
    }

    private static var storage: [String: Entry] = [:]
    private static var order: [String] = []
    private static let maxEntries = 256

    static func clearAll() {
        storage.removeAll()
        order.removeAll()
    }

    static func peek(_ markdown: String) -> [MarkdownBlock]? {
        guard !markdown.isEmpty else { return [] }
        let key = "\(markdown.utf8.count)|\(markdown.hashValue)"
        if let entry = storage[key], entry.source == markdown {
            return entry.blocks
        }
        return nil
    }

    static func store(_ blocks: [MarkdownBlock], for markdown: String) {
        guard !markdown.isEmpty else { return }
        let key = "\(markdown.utf8.count)|\(markdown.hashValue)"
        if storage[key] == nil {
            order.append(key)
            if order.count > maxEntries, let evicted = order.first {
                order.removeFirst()
                storage.removeValue(forKey: evicted)
            }
        }
        storage[key] = Entry(source: markdown, blocks: blocks)
    }

    static func parse(_ markdown: String) -> [MarkdownBlock] {
        guard !markdown.isEmpty else { return [] }
        if let hit = peek(markdown) {
            return hit
        }
        let parsed = AntigravityMarkdownParser.parse(markdown)
        store(parsed, for: markdown)
        return parsed
    }
}

public struct AntigravityMarkdownView: View {
    public let markdown: String
    public let variant: MarkdownRenderVariant
    public let store: AntigravitySessionStore?
    public let foregroundOpacity: Double
    @Environment(\.appLanguage) private var lang
    @Environment(\.pocketIonToastStore) private var toastStore
    @Environment(\.antigravityInspectArtifact) private var parentInspectArtifact
    @Environment(\.antigravityShowDesktopOnlyLinkNotice) private var parentShowDesktopOnlyLinkNotice
    @Environment(\.antigravityInlineTextSelectionEnabled) private var inlineTextSelectionEnabled

    @State private var inspectedArtifactURI: String? = nil
    @State private var desktopOnlyLinkNotice: MarkdownDesktopOnlyLinkKind? = nil

    public init(
        markdown: String,
        variant: MarkdownRenderVariant = .assistant,
        store: AntigravitySessionStore? = nil,
        foregroundOpacity: Double = 1.0
    ) {
        self.markdown = markdown
        self.variant = variant
        self.store = store
        self.foregroundOpacity = foregroundOpacity
    }

    public var body: some View {
        let withSheet = Group {
            if parentInspectArtifact != nil {
                markdownBody
            } else {
                markdownBody
                    .remoteArtifactCover(uri: $inspectedArtifactURI, store: store)
            }
        }
        if parentShowDesktopOnlyLinkNotice != nil {
            withSheet
        } else {
            withSheet
                .alert(
                    desktopOnlyLinkNotice?.alertTitle(language: lang) ?? "",
                    isPresented: Binding(
                        get: { desktopOnlyLinkNotice != nil },
                        set: { if !$0 { desktopOnlyLinkNotice = nil } }
                    ),
                    presenting: desktopOnlyLinkNotice
                ) { _ in
                    Button(PocketIonWords.done(lang), role: .cancel) {
                        desktopOnlyLinkNotice = nil
                    }
                } message: { kind in
                    Text(kind.alertMessage(language: lang))
                }
        }
    }

    private var markdownBody: some View {
        let plan = MarkdownBlockRenderPlanCache.plan(for: markdown, variant: variant)
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            Group {
                if plan.items.isEmpty {
                    SafeChunkedPlainTextView(
                        text: markdown,
                        style: variant.textStyle,
                        color: variant.textColor,
                        allowsTextSelection: inlineTextSelectionEnabled
                    )
                } else {
                    AntigravityMarkdownBlocksView(plan: plan, variant: variant, store: store)
                }
            }
            .opacity(foregroundOpacity < 0.999 ? foregroundOpacity : 1)
        }
        .tint(AntigravityTheme.accentPeriwinkle)
        .environment(\.openURL, OpenURLAction { url in
            if url.scheme == "antigravity-desktop" {
                let kind = MarkdownLinkFormatting.extractDesktopOnlyLinkKind(from: url)
                Task { @MainActor in
                    if let parentShowDesktopOnlyLinkNotice {
                        parentShowDesktopOnlyLinkNotice(kind)
                    } else {
                        desktopOnlyLinkNotice = kind
                    }
                }
                return .handled
            }
            if url.scheme == "antigravity-ref" {
                guard let targetRef = MarkdownFileReference.destination(from: url) else { return .handled }
                let shortBadge = MarkdownLinkFormatting.shortFileBadge(targetRef)
                let isPreviewableArtifact = ResolvedEmbedResource.isPreviewableArtifactPath(targetRef)
                Task { @MainActor in
                    if isPreviewableArtifact, store != nil {
                        if let parentInspectArtifact {
                            parentInspectArtifact(targetRef)
                        } else {
                            inspectedArtifactURI = targetRef
                        }
                        return
                    }
                    MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(targetRef))
                    toastStore?.postActionFeedback(.copied(what: shortBadge))
                }
                return .handled
            }
            if let pr = AntigravityMarkdownParser.extractGitHubPRLinks(from: url.absoluteString).first {
                Task { @MainActor in
                    store?.markPullRequestOpenedExternally(pr)
                }
            }
            return .systemAction
        })
    }
}

/// Bounded `@MainActor` cache for `MarkdownBlockRenderPlan` so scrolling through chat replies and
/// documents never re-runs `MarkdownBlockRenderPlan.build(...)` on unchanged Markdown content.
@MainActor
internal enum MarkdownBlockRenderPlanCache {
    private struct Key: Hashable {
        let byteCount: Int
        let sourceHash: Int
        let variant: MarkdownRenderVariant
    }

    private struct Entry {
        let source: String
        let plan: MarkdownBlockRenderPlan
    }

    private static var storage: [Key: Entry] = [:]
    private static var order: [Key] = []
    private static let maxEntries = 192

    static func clearAll() {
        storage.removeAll()
        order.removeAll()
    }

    static func plan(for markdown: String, variant: MarkdownRenderVariant) -> MarkdownBlockRenderPlan {
        guard !markdown.isEmpty else { return MarkdownBlockRenderPlan(items: []) }
        let key = Key(byteCount: markdown.utf8.count, sourceHash: markdown.hashValue, variant: variant)
        if let entry = storage[key], entry.source == markdown {
            return entry.plan
        }
        let blocks = MarkdownASTCache.parse(markdown)
        let built = MarkdownBlockRenderPlan.build(blocks: blocks, variant: variant)
        store(built, for: markdown, variant: variant)
        return built
    }

    static func store(_ plan: MarkdownBlockRenderPlan, for markdown: String, variant: MarkdownRenderVariant) {
        guard !markdown.isEmpty else { return }
        let key = Key(byteCount: markdown.utf8.count, sourceHash: markdown.hashValue, variant: variant)
        if storage[key] == nil {
            order.append(key)
            if order.count > maxEntries, let evicted = order.first {
                order.removeFirst()
                storage.removeValue(forKey: evicted)
            }
        }
        storage[key] = Entry(source: markdown, plan: plan)
    }
}

/// Precomputed single-pass render plan shared by both inline `AntigravityMarkdownBlocksView`
/// and virtualized `AntigravityMarkdownDocumentView` (`UICollectionView`) so spacing, grouped
/// file rows, picture strips, ordered-list digit alignment, and table headings stay 100% identical
/// without O(N²) scans during scrolling.
internal struct MarkdownBlockRenderPlan: Sendable, Equatable {
    enum ReuseCategory: Sendable, Hashable {
        case prose
        case table
        case code
        case mermaid
        case embed
    }

    enum Content: Sendable, Equatable {
        case block(MarkdownBlock, orderedDigits: Int, tableTitle: String?)
        case fileGroup([MarkdownFileGroupView.File])
        case pictureStrip([MarkdownPicture])
    }

    struct Item: Identifiable, Sendable, Equatable {
        let id: String
        let topSpacing: CGFloat
        let reuseCategory: ReuseCategory
        let content: Content
    }

    let items: [Item]

    nonisolated static func build(blocks: [MarkdownBlock], variant: MarkdownRenderVariant) -> MarkdownBlockRenderPlan {
        guard !blocks.isEmpty else { return MarkdownBlockRenderPlan(items: []) }

        var items: [Item] = []
        items.reserveCapacity(blocks.count)
        var lastDrawnBlock: MarkdownBlock? = nil
        var recentHeadings: [String] = []
        var blocksSinceHeading = 0
        var index = 0

        while index < blocks.count {
            let block = blocks[index]
            if isUndrawnBreak(in: blocks, at: index) {
                index += 1
                continue
            }

            let spacing = topSpacing(above: lastDrawnBlock, current: block, variant: variant)

            if let firstFile = fileEntry(for: block) {
                var files = [firstFile]
                var next = index + 1
                while next < blocks.count, let nextFile = fileEntry(for: blocks[next]) {
                    files.append(nextFile)
                    next += 1
                }
                items.append(
                    Item(
                        id: "files-\(block.id)",
                        topSpacing: spacing,
                        reuseCategory: .embed,
                        content: .fileGroup(files)
                    )
                )
                lastDrawnBlock = blocks[next - 1]
                blocksSinceHeading += (next - index)
                index = next
                continue
            }

            if let firstPic = pictureEntry(for: block) {
                var pics = [firstPic]
                var next = index + 1
                while next < blocks.count, let nextPic = pictureEntry(for: blocks[next]) {
                    pics.append(nextPic)
                    next += 1
                }
                if pics.count > 1 {
                    items.append(
                        Item(
                            id: "pics-\(block.id)",
                            topSpacing: spacing,
                            reuseCategory: .embed,
                            content: .pictureStrip(pics)
                        )
                    )
                    lastDrawnBlock = blocks[next - 1]
                    blocksSinceHeading += (next - index)
                    index = next
                    continue
                }
            }

            if case .heading(_, _, let inlines) = block {
                recentHeadings.append(inlines.map(\.plainText).joined())
                blocksSinceHeading = 0
            } else {
                blocksSinceHeading += 1
            }

            let digits = orderedDigits(in: blocks, at: index)
            let tableTitle: String?
            if case .table = block, blocksSinceHeading <= 12 {
                tableTitle = recentHeadings.last
            } else {
                tableTitle = nil
            }

            items.append(
                Item(
                    id: "block-\(block.id)",
                    topSpacing: spacing,
                    reuseCategory: reuseCategory(for: block),
                    content: .block(block, orderedDigits: digits, tableTitle: tableTitle)
                )
            )
            lastDrawnBlock = block
            index += 1
        }

        return MarkdownBlockRenderPlan(items: items)
    }

    nonisolated private static func isUndrawnBreak(in blocks: [MarkdownBlock], at index: Int) -> Bool {
        guard case .thematicBreak = blocks[index], index + 1 < blocks.count else { return false }
        switch blocks[index + 1] {
        case .heading, .thematicBreak: return true
        default: return false
        }
    }

    nonisolated private static func topSpacing(
        above: MarkdownBlock?,
        current: MarkdownBlock,
        variant: MarkdownRenderVariant
    ) -> CGFloat {
        guard let above else { return 0 }
        switch (above, current) {
        case (.listItem, .listItem): return variant.listItemSpacing
        case (.heading, _): return variant.belowHeadingSpacing
        case (_, .heading): return variant.aboveHeadingSpacing
        default: return variant.blockSpacing
        }
    }

    nonisolated private static func fileEntry(for block: MarkdownBlock) -> MarkdownFileGroupView.File? {
        guard case .agentEmbed(_, let src, let title, let kind, _, let isStreamingIncomplete) = block,
              MarkdownAgentEmbedCardView.isFile(src: src, title: title, kind: kind)
        else { return nil }
        return MarkdownFileGroupView.File(
            src: src,
            title: title,
            kind: kind,
            isStreamingIncomplete: isStreamingIncomplete
        )
    }

    nonisolated private static func pictureEntry(for block: MarkdownBlock) -> MarkdownPicture? {
        guard case .image(_, let alt, let src, let title) = block,
              src.suffix(4).lowercased() != ".svg", !src.addressHead.hasPrefix("data:image/svg")
        else { return nil }
        return MarkdownPicture(alt: alt, src: src, title: title)
    }

    nonisolated private static func orderedDigits(in blocks: [MarkdownBlock], at index: Int) -> Int {
        guard case .listItem(_, let level, .ordered(let number), _) = blocks[index] else { return 0 }
        var longest = number
        var next = index + 1
        while next < blocks.count, next - index < 100, longest < 100,
              case .listItem(_, let otherLevel, let marker, _) = blocks[next], otherLevel >= level {
            if otherLevel == level {
                guard case .ordered(let other) = marker, other > longest else { break }
                longest = other
            }
            next += 1
        }
        return String(longest).count
    }

    nonisolated private static func reuseCategory(for block: MarkdownBlock) -> ReuseCategory {
        switch block {
        case .mermaid:
            return .mermaid
        case .table:
            return .table
        case .codeBlock:
            return .code
        case .agentEmbed, .image, .carousel, .pluginCard, .credentialCard:
            return .embed
        default:
            return .prose
        }
    }
}

internal struct MarkdownRenderedItemView: View {
    let item: MarkdownBlockRenderPlan.Item
    let variant: MarkdownRenderVariant
    let store: AntigravitySessionStore?

    var body: some View {
        contentView
            .padding(.top, item.topSpacing)
    }

    @ViewBuilder
    private var contentView: some View {
        switch item.content {
        case .fileGroup(let files):
            MarkdownFileGroupView(files: files, store: store)

        case .pictureStrip(let pictures):
            MarkdownPictureStripView(pictures: pictures, store: store)

        case .block(let block, let digits, let tableTitle):
            blockView(for: block, orderedDigits: digits, tableTitle: tableTitle)
        }
    }

    @ViewBuilder
    private func blockView(
        for block: MarkdownBlock,
        orderedDigits: Int,
        tableTitle: String?
    ) -> some View {
        switch block {
        case .frontmatter(_, let entries):
            MarkdownPropertiesView(entries: entries)

        case .heading(_, let level, let inlines):
            RichMarkdownInlineBlockView(
                inlines: inlines,
                style: variant.headingStyle(level: level),
                color: variant.strongColor,
                strongColor: variant.strongColor,
                expandsToProposedWidth: variant.expandsParagraphWidth
            )
            .equatable()
            .accessibilityAddTraits(.isHeader)

        case .paragraph(_, let inlines):
            RichMarkdownInlineBlockView(
                inlines: inlines,
                style: variant.textStyle,
                color: variant.textColor,
                strongColor: variant.strongColor,
                expandsToProposedWidth: variant.expandsParagraphWidth
            )
            .equatable()

        case .listItem(_, let indentLevel, let marker, let inlines):
            MarkdownListItemView(
                indentLevel: indentLevel,
                marker: marker,
                digits: orderedDigits,
                inlines: inlines,
                variant: variant
            )
            .equatable()

        case .codeBlock(_, let language, let code):
            MarkdownCodeBlockCardView(language: language, code: code)

        case .blockquote(_, let alert, let innerBlocks):
            MarkdownBlockquoteCardView(alert: alert, innerBlocks: innerBlocks, variant: variant, store: store)

        case .table(_, let headers, let alignments, let rows):
            MarkdownTableCardView(headers: headers, alignments: alignments, rows: rows, title: tableTitle)

        case .thematicBreak:
            Rectangle()
                .fill(AntigravityTheme.glassHairline)
                .frame(height: 1)
                .padding(.vertical, PocketIonSpacing.s8)
                .accessibilityHidden(true)

        case .mathBlock(_, let latex):
            MarkdownMathBlockCardView(latex: latex)

        case .agentEmbed(_, let src, let title, let kind, _, let isStreamingIncomplete):
            MarkdownAgentEmbedCardView(
                src: src,
                explicitTitle: title,
                kind: kind,
                isStreamingIncomplete: isStreamingIncomplete,
                store: store
            )

        case .pluginCard(_, let catalogId, let title):
            MarkdownPluginCardView(catalogId: catalogId, explicitTitle: title, store: store)

        case .credentialCard(_, let data):
            MarkdownCredentialCardView(data: data)

        case .image(_, let alt, let src, let title):
            MarkdownImageBlockView(alt: alt, src: src, title: title, store: store)

        case .details(_, let summary, let innerBlocks, let isOpenByDefault):
            MarkdownDetailsCardView(
                summary: summary,
                innerBlocks: innerBlocks,
                isOpenByDefault: isOpenByDefault,
                variant: variant,
                store: store
            )

        case .carousel(_, let slides):
            MarkdownCarouselCardView(slides: slides, variant: variant, store: store)

        case .mermaid(_, let source):
            MarkdownMermaidCardView(source: source)

        case .footnoteSection(_, let items):
            MarkdownFootnoteSectionView(items: items)
        }
    }
}

internal struct AntigravityMarkdownBlocksView: View {
    let plan: MarkdownBlockRenderPlan
    let variant: MarkdownRenderVariant
    let store: AntigravitySessionStore?

    init(plan: MarkdownBlockRenderPlan, variant: MarkdownRenderVariant, store: AntigravitySessionStore?) {
        self.plan = plan
        self.variant = variant
        self.store = store
    }

    init(blocks: [MarkdownBlock], variant: MarkdownRenderVariant, store: AntigravitySessionStore?) {
        self.plan = MarkdownBlockRenderPlan.build(blocks: blocks, variant: variant)
        self.variant = variant
        self.store = store
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(plan.items) { item in
                MarkdownRenderedItemView(item: item, variant: variant, store: store)
            }
        }
    }
}

/// Single virtualized Markdown block cell used by `ChatTimelineCollectionView` when splitting
/// multi-block assistant replies into independent `UICollectionView` cells. Shares the exact
/// `OpenURLAction` and hoisted modal handlers as `AntigravityMarkdownView` with zero per-cell
/// `.sheet`/`.alert` modifiers.
internal struct AntigravityMarkdownBlockCellView: View {
    let item: MarkdownBlockRenderPlan.Item
    let variant: MarkdownRenderVariant
    let store: AntigravitySessionStore?

    @Environment(\.pocketIonToastStore) private var toastStore
    @Environment(\.antigravityInspectArtifact) private var parentInspectArtifact
    @Environment(\.antigravityShowDesktopOnlyLinkNotice) private var parentShowDesktopOnlyLinkNotice

    var body: some View {
        MarkdownRenderedItemView(item: item, variant: variant, store: store)
            .frame(maxWidth: .infinity, alignment: .leading)
            .tint(AntigravityTheme.accentPeriwinkle)
            .environment(\.openURL, OpenURLAction { url in
                if url.scheme == "antigravity-desktop" {
                    let kind = MarkdownLinkFormatting.extractDesktopOnlyLinkKind(from: url)
                    Task { @MainActor in
                        parentShowDesktopOnlyLinkNotice?(kind)
                    }
                    return .handled
                }
                if url.scheme == "antigravity-ref" {
                    guard let targetRef = MarkdownFileReference.destination(from: url) else { return .handled }
                    let shortBadge = MarkdownLinkFormatting.shortFileBadge(targetRef)
                    let isPreviewableArtifact = ResolvedEmbedResource.isPreviewableArtifactPath(targetRef)
                    Task { @MainActor in
                        if isPreviewableArtifact, store != nil, let parentInspectArtifact {
                            parentInspectArtifact(targetRef)
                            return
                        }
                        MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(targetRef))
                        toastStore?.postActionFeedback(.copied(what: shortBadge))
                    }
                    return .handled
                }
                if let pr = AntigravityMarkdownParser.extractGitHubPRLinks(from: url.absoluteString).first {
                    Task { @MainActor in
                        store?.markPullRequestOpenedExternally(pr)
                    }
                }
                return .systemAction
            })
    }
}

// MARK: - List item

private struct MarkdownListItemView: View, Equatable {
    let indentLevel: Int
    let marker: MarkdownListMarker
    let digits: Int
    let inlines: [MarkdownInline]
    let variant: MarkdownRenderVariant

    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.appLanguage) private var lang

    nonisolated static func == (lhs: MarkdownListItemView, rhs: MarkdownListItemView) -> Bool {
        lhs.indentLevel == rhs.indentLevel
            && lhs.digits == rhs.digits
            && lhs.variant == rhs.variant
            && lhs.marker == rhs.marker
            && lhs.inlines == rhs.inlines
    }

    private var isDone: Bool {
        if case .task(let checked) = marker { return checked }
        return false
    }

    /// Where the text starts: 24 after a bullet or a number, 30 after a task's circle, more only for long numbers.
    private func markerColumn(_ metrics: MarkdownTextMetrics) -> CGFloat {
        switch marker {
        case .bullet:
            return MarkdownSpacing.listTextEdge
        case .task, .taskInProgress:
            return MarkdownSpacing.taskTextEdge * max(1, min(metrics.scale, 1.6))
        case .ordered:
            // Digits are 0.62 em wide, the point 0.28 em.
            let number = (CGFloat(digits) * 0.62 + 0.28) * metrics.pointSize
            return max(MarkdownSpacing.listTextEdge, ceil(number) + 5)
        }
    }

    var body: some View {
        let metrics = variant.textStyle.metrics(at: textSize)
        HStack(alignment: .top, spacing: 0) {
            markerView(metrics)
                .frame(width: markerColumn(metrics), height: metrics.lineHeight, alignment: .leading)
            RichMarkdownInlineBlockView(
                inlines: inlines,
                style: variant.textStyle,
                color: isDone ? AntigravityTheme.inkMuted : variant.textColor,
                strongColor: isDone ? AntigravityTheme.inkMuted : variant.strongColor,
                expandsToProposedWidth: variant.expandsParagraphWidth
            )
            .equatable()
        }
        .padding(.leading, CGFloat(min(max(0, indentLevel), 4)) * MarkdownSpacing.listTextEdge)
    }

    @ViewBuilder
    private func markerView(_ metrics: MarkdownTextMetrics) -> some View {
        switch marker {
        case .bullet:
            Group {
                if indentLevel <= 0 {
                    Circle().fill(AntigravityTheme.inkListBullet)
                } else {
                    Circle().strokeBorder(AntigravityTheme.inkListBullet, lineWidth: 1.3)
                }
            }
            .frame(width: 5, height: 5)
            .padding(.leading, PocketIonSpacing.s4)
            .accessibilityHidden(true)

        case .ordered(let number):
            Text(verbatim: "\(number).")
                .font(.system(size: metrics.pointSize).monospacedDigit())
                .foregroundStyle(AntigravityTheme.inkMuted)
                .lineLimit(1)
                .fixedSize()

        case .task(let checked):
            taskCircle(metrics) { side in
                if checked {
                    ZStack {
                        Circle().fill(AntigravityTheme.surfaceTaskDone)
                        Image(systemName: "checkmark")
                            .font(.system(size: side * 0.5, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                } else {
                    Circle().strokeBorder(AntigravityTheme.inkMuted, lineWidth: 1.6)
                }
            }
            .accessibilityElement()
            .accessibilityLabel(checked ? PocketIonWords.finished(lang) : lang.t("To do", "待办"))

        case .taskInProgress:
            // Still: a reply keeps saying "in progress" long after the work ended, and nothing would ever stop the spin.
            taskCircle(metrics) { side in
                PocketIonRingSpinner(
                    isAnimated: false,
                    size: side * 17 / 19,
                    tint: AntigravityTheme.inkSecondary
                )
            }
            .accessibilityElement()
            .accessibilityLabel(lang.t("In progress", "进行中"))
        }
    }

    private func taskCircle<Mark: View>(
        _ metrics: MarkdownTextMetrics,
        @ViewBuilder mark: (CGFloat) -> Mark
    ) -> some View {
        let side = 19 * max(1, min(metrics.scale, 1.6))
        return mark(side).frame(width: side, height: side)
    }
}

// MARK: - Properties at the top of a file

private struct MarkdownPropertiesView: View {
    let entries: [MarkdownFrontmatterEntry]
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        let scale = MarkdownTextStyle.cell.metrics(at: textSize).scale
        VStack(alignment: .leading, spacing: 0) {
            ForEach(entries) { entry in
                HStack(alignment: .top, spacing: PocketIonSpacing.s16) {
                    Text(verbatim: entry.key)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(width: 72 * max(1, min(scale, 1.6)), alignment: .leading)
                    Text(verbatim: entry.value)
                        .foregroundStyle(AntigravityTheme.inkLabel)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .markdownText(.cell)
                .padding(.vertical, PocketIonSpacing.s2)
                .accessibilityElement(children: .combine)
            }
        }
    }
}

// MARK: - Sentences without a chip

internal enum MarkdownInlineBuilder {
    private struct CacheKey: Hashable {
        let nodes: [MarkdownInline]
        let look: MarkdownInlineLook
    }

    @MainActor
    private static var cache: [CacheKey: AttributedString] = [:]
    @MainActor
    private static var cacheOrder: [CacheKey] = []
    private static let cacheCapacity: Int = 384

    @MainActor
    static func clearCache() {
        cache.removeAll()
        cacheOrder.removeAll()
    }

    @MainActor
    static func buildCached(_ nodes: [MarkdownInline], look: MarkdownInlineLook) -> AttributedString {
        let key = CacheKey(nodes: nodes, look: look)
        if let hit = cache[key] {
            return hit
        }
        let built = build(nodes, look: look)
        cache[key] = built
        cacheOrder.append(key)
        if cacheOrder.count > cacheCapacity {
            let evicted = cacheOrder.removeFirst()
            cache.removeValue(forKey: evicted)
        }
        return built
    }

    static func build(_ nodes: [MarkdownInline], look: MarkdownInlineLook) -> AttributedString {
        var output = AttributedString()
        for run in MarkdownInlineRuns.make(nodes) {
            output.append(segment(run, look: look))
        }
        return output
    }

    static func segment(_ run: MarkdownInlineRun, look: MarkdownInlineLook) -> AttributedString {
        let style = run.style
        var segment = AttributedString(run.text)
        segment.swiftUI.font = style.font(look)
        segment.swiftUI.foregroundColor = style.color(look)
        let baselineOffset = style.baselineOffset(look)
        if baselineOffset != 0 {
            segment.swiftUI.baselineOffset = baselineOffset
        }
        if style.isStrikethrough {
            segment.swiftUI.strikethroughStyle = Text.LineStyle.single
        }
        if style.isUnderline {
            segment.swiftUI.underlineStyle = Text.LineStyle.single
        }
        if let url = style.linkURL {
            segment.link = url
        }
        if run.trailingKern > 0, let last = segment.characters.indices.last {
            segment[last..<segment.endIndex].swiftUI.kern = run.trailingKern
        }
        return segment
    }
}

// MARK: - Link & Clipboard Helpers

internal enum MarkdownLinkFormatting {
    static func resolvedActionURL(for rawDestination: String, label: String? = nil) -> URL? {
        let trimmed = rawDestination.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        if let desktopKind = MarkdownDesktopOnlyLinkKind.detect(destination: trimmed, label: label) {
            var comps = URLComponents()
            comps.scheme = "antigravity-desktop"
            comps.host = "notice"
            comps.queryItems = [URLQueryItem(name: "kind", value: desktopKind.rawValue)]
            return comps.url
        }
        let lower = trimmed.lowercased()
        if lower.hasPrefix("https://") || lower.hasPrefix("http://") || lower.hasPrefix("mailto:") || lower.hasPrefix("pocketion://") || lower.hasPrefix("pocketagy://") || lower.hasPrefix("antigravity://") {
            if let direct = URL(string: trimmed) {
                return direct
            }
        }
        return MarkdownFileReference.actionURL(for: trimmed)
    }

    static func extractDesktopOnlyLinkKind(from url: URL) -> MarkdownDesktopOnlyLinkKind {
        let token = URLComponents(url: url, resolvingAgainstBaseURL: false)?
            .queryItems?
            .first(where: { $0.name == "kind" })?
            .value
        return MarkdownDesktopOnlyLinkKind.fromQueryToken(token)
    }

    static func cleanDisplayPath(_ raw: String, workspacePath: String? = nil) -> String {
        StepDisplayPathFormatter.cleanDisplayPath(raw, workspacePath: workspacePath)
    }

    static func shortFileBadge(_ raw: String) -> String {
        let cleaned = cleanDisplayPath(raw)
        let parts = cleaned.split(separator: "#", maxSplits: 1, omittingEmptySubsequences: false)
        let pathPart = String(parts[0])
        let fragmentSuffix: String
        if parts.count > 1 && !parts[1].isEmpty {
            fragmentSuffix = "#\(parts[1])"
        } else {
            fragmentSuffix = ""
        }
        let base = (pathPart as NSString).lastPathComponent
        let chosen = base.isEmpty ? pathPart : base
        return chosen + fragmentSuffix
    }
}

internal enum MarkdownClipboardHelper {
    @MainActor
    static func copyText(_ text: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
    }
}

internal enum MarkdownMathNormalizer {
    private static let replacements: [(String, String)] = [
        ("\\leftrightarrow", "↔"),
        ("\\Leftrightarrow", "⇔"),
        ("\\rightarrow", "→"),
        ("\\Rightarrow", "⇒"),
        ("\\leftarrow", "←"),
        ("\\Leftarrow", "⇐"),
        ("\\implies", "⇒"),
        ("\\mapsto", "↦"),
        ("\\approx", "≈"),
        ("\\equiv", "≡"),
        ("\\propto", "∝"),
        ("\\times", "×"),
        ("\\cdot", "·"),
        ("\\div", "÷"),
        ("\\pm", "±"),
        ("\\mp", "∓"),
        ("\\leq", "≤"),
        ("\\le", "≤"),
        ("\\geq", "≥"),
        ("\\ge", "≥"),
        ("\\neq", "≠"),
        ("\\ne", "≠"),
        ("\\to", "→"),
        ("\\infty", "∞"),
        ("\\partial", "∂"),
        ("\\nabla", "∇"),
        ("\\forall", "∀"),
        ("\\exists", "∃"),
        ("\\notin", "∉"),
        ("\\in", "∈"),
        ("\\subseteq", "⊆"),
        ("\\subset", "⊂"),
        ("\\cup", "∪"),
        ("\\cap", "∩"),
        ("\\emptyset", "∅"),
        ("\\sum", "∑"),
        ("\\prod", "∏"),
        ("\\int", "∫"),
        ("\\sqrt", "√"),
        ("\\alpha", "α"),
        ("\\beta", "β"),
        ("\\gamma", "γ"),
        ("\\Gamma", "Γ"),
        ("\\delta", "δ"),
        ("\\Delta", "Δ"),
        ("\\epsilon", "ε"),
        ("\\theta", "θ"),
        ("\\Theta", "Θ"),
        ("\\lambda", "λ"),
        ("\\Lambda", "Λ"),
        ("\\mu", "μ"),
        ("\\pi", "π"),
        ("\\Pi", "Π"),
        ("\\rho", "ρ"),
        ("\\sigma", "σ"),
        ("\\Sigma", "Σ"),
        ("\\tau", "τ"),
        ("\\phi", "φ"),
        ("\\Phi", "Φ"),
        ("\\omega", "ω"),
        ("\\Omega", "Ω"),
        ("\\mathbb{R}", "ℝ"),
        ("\\mathbb{N}", "ℕ"),
        ("\\mathbb{Z}", "ℤ"),
        ("\\mathbb{Q}", "ℚ"),
        ("\\mathbb{C}", "ℂ"),
        ("\\ldots", "…"),
        ("\\cdots", "⋯"),
    ]

    private static let superscriptMap: [Character: Character] = [
        "0": "⁰", "1": "¹", "2": "²", "3": "³", "4": "⁴",
        "5": "⁵", "6": "⁶", "7": "⁷", "8": "⁸", "9": "⁹",
        "+": "⁺", "-": "⁻", "=": "⁼", "(": "⁽", ")": "⁾",
        "n": "ⁿ", "i": "ⁱ"
    ]

    private static let subscriptMap: [Character: Character] = [
        "0": "₀", "1": "₁", "2": "₂", "3": "₃", "4": "₄",
        "5": "₅", "6": "₆", "7": "₇", "8": "₈", "9": "₉",
        "+": "₊", "-": "₋", "=": "₌", "(": "₍", ")": "₎",
        "i": "ᵢ", "j": "ⱼ", "n": "ₙ", "k": "ₖ", "x": "ₓ"
    ]

    static func toSuperscript(_ s: String) -> String {
        String(s.map { superscriptMap[$0] ?? $0 })
    }

    static func toSubscript(_ s: String) -> String {
        String(s.map { subscriptMap[$0] ?? $0 })
    }

    static func prettify(_ raw: String) -> String {
        var out = raw
        // Simplify `\frac{a}{b}` -> `(a)/(b)` and `\text{foo}` -> `foo`
        out = replaceFrac(in: out)
        out = stripUnaryMacro("\\text", in: out)
        out = stripUnaryMacro("\\mathrm", in: out)
        out = stripUnaryMacro("\\mathbf", in: out)
        for (token, symbol) in replacements {
            out = out.replacingOccurrences(of: token, with: symbol)
        }
        out = replaceScripts(in: out)
        return out
    }

    private static func replaceFrac(in text: String) -> String {
        var s = text
        while let range = s.range(of: "\\frac{") {
            let after = range.upperBound
            guard let firstClose = findMatchingBrace(in: s, from: after),
                  s.index(after: firstClose) < s.endIndex,
                  s[s.index(after: firstClose)] == "{",
                  let secondClose = findMatchingBrace(in: s, from: s.index(firstClose, offsetBy: 2)) else {
                break
            }
            let num = String(s[after..<firstClose])
            let den = String(s[s.index(firstClose, offsetBy: 2)..<secondClose])
            let replacement = "\(num)/\(den)"
            s.replaceSubrange(range.lowerBound...secondClose, with: replacement)
        }
        return s
    }

    private static func stripUnaryMacro(_ macro: String, in text: String) -> String {
        var s = text
        let token = "\(macro){"
        while let range = s.range(of: token) {
            guard let closeIdx = findMatchingBrace(in: s, from: range.upperBound) else { break }
            let inner = String(s[range.upperBound..<closeIdx])
            s.replaceSubrange(range.lowerBound...closeIdx, with: inner)
        }
        return s
    }

    private static func findMatchingBrace(in text: String, from start: String.Index) -> String.Index? {
        var depth = 1
        var idx = start
        while idx < text.endIndex {
            let ch = text[idx]
            if ch == "{" { depth += 1 }
            else if ch == "}" {
                depth -= 1
                if depth == 0 { return idx }
            }
            idx = text.index(after: idx)
        }
        return nil
    }

    private static func replaceScripts(in text: String) -> String {
        let chars = Array(text)
        var out = ""
        var i = 0
        while i < chars.count {
            let ch = chars[i]
            if (ch == "^" || ch == "_"), i + 1 < chars.count {
                let isSup = (ch == "^")
                if chars[i + 1] == "{" {
                    var j = i + 2
                    while j < chars.count && chars[j] != "}" { j += 1 }
                    if j < chars.count {
                        let inner = String(chars[(i + 2)..<j])
                        let map = isSup ? superscriptMap : subscriptMap
                        if inner.allSatisfy({ map[$0] != nil }) {
                            out.append(isSup ? toSuperscript(inner) : toSubscript(inner))
                            i = j + 1
                            continue
                        }
                    }
                } else {
                    let next = chars[i + 1]
                    let map = isSup ? superscriptMap : subscriptMap
                    if let mapped = map[next] {
                        out.append(mapped)
                        i += 2
                        continue
                    }
                }
            }
            out.append(ch)
            i += 1
        }
        return out
    }
}
