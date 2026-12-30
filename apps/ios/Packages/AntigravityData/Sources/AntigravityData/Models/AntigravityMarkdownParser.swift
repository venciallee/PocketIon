import Foundation

/// Preserve the exact host destination until preview dispatch. Only shorten it for display or copy.
public enum MarkdownFileReference {
    public static func actionURL(for destination: String) -> URL? {
        var components = URLComponents()
        components.scheme = "antigravity-ref"
        components.host = "copy"
        components.queryItems = [URLQueryItem(name: "ref", value: destination)]
        return components.url
    }

    public static func destination(from url: URL) -> String? {
        guard url.scheme == "antigravity-ref", url.host == "copy",
              let value = URLComponents(url: url, resolvingAgainstBaseURL: false)?
                .queryItems?.first(where: { $0.name == "ref" })?.value,
              !value.isEmpty else { return nil }
        return value
    }
}

// MARK: - AST Models (`Sendable`, Pure Swift 6, Zero UIKit Dependency)

public enum MarkdownAlertKind: String, Sendable, Equatable, CaseIterable {
    case note = "NOTE"
    case tip = "TIP"
    case important = "IMPORTANT"
    case warning = "WARNING"
    case caution = "CAUTION"

    public var displayTitle: String {
        switch self {
        case .note: return "Note"
        case .tip: return "Tip"
        case .important: return "Important"
        case .warning: return "Warning"
        case .caution: return "Caution"
        }
    }

    public var semanticIcon: SemanticIcon {
        switch self {
        case .note: return .alertInfo
        case .tip: return .alertTip
        case .important: return .alertImportant
        case .warning: return .alertWarning
        case .caution: return .alertCaution
        }
    }
}

public enum MarkdownListMarker: Sendable, Equatable {
    case bullet
    case ordered(Int)
    case task(checked: Bool)
    case taskInProgress
}

public enum MarkdownTableAlignment: Sendable, Equatable {
    /// Nothing written (`---`): text starts at the left, columns of numbers go right.
    case automatic
    case leading
    case center
    case trailing
}

public enum MarkdownEmbedKind: String, Sendable, Equatable {
    case htmlWidget
    case image
    case svg
    case video
    case audio
    case pdf
    case document
    case markdown
    case webURL
    case sidecar
    case generic

    public static func detect(from rawSrc: String) -> MarkdownEmbedKind {
        let lower = rawSrc.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let isWebURL = lower.hasPrefix("https://") || lower.hasPrefix("http://")
        if lower.hasPrefix("sidecar://") { return .sidecar }
        if lower.hasPrefix("data:image/") { return .image }
        if lower.hasPrefix("data:video/") { return .video }
        if lower.hasPrefix("data:audio/") { return .audio }
        if lower.hasPrefix("data:application/pdf") { return .pdf }
        switch ResolvedEmbedResource.fileCategory(for: rawSrc) {
        case .html: return .htmlWidget
        case .svg: return .svg
        case .image: return .image
        case .video: return .video
        case .audio: return .audio
        case .pdf: return .pdf
        case .markdown: return .markdown
        // Remote Office links keep opening as web pages; host files get the document preview.
        case .document: return isWebURL ? .webURL : .document
        case .mermaid, .text, nil:
            return isWebURL ? .webURL : .generic
        }
    }

    /// True for non-textual media/document files that never have line-by-line text diffs.
    public var isBinaryRichPreview: Bool {
        switch self {
        case .image, .video, .audio, .pdf, .document:
            return true
        case .htmlWidget, .svg, .markdown, .webURL, .sidecar, .generic:
            return false
        }
    }

    /// True for files that should open the rich artifact/media preview when tapped from a view-file step.
    public var prefersRichPreviewForViewFile: Bool {
        isBinaryRichPreview || self == .htmlWidget || self == .svg
    }

    public var displayBadge: String {
        switch self {
        case .htmlWidget: return "Interactive Widget"
        case .image: return "Image"
        case .svg: return "SVG Graphic"
        case .video: return "Video"
        case .audio: return "Audio"
        case .pdf: return "PDF Document"
        case .document: return "Office Document"
        case .markdown: return "Document"
        case .webURL: return "Web Preview"
        case .sidecar: return "UI Extension"
        case .generic: return "Artifact Embed"
        }
    }

    public var semanticIcon: SemanticIcon {
        switch self {
        case .htmlWidget: return .embedHtmlWidget
        case .image: return .embedImage
        case .svg: return .embedSvg
        case .video: return .embedVideo
        case .audio: return .embedAudio
        case .pdf: return .embedPdf
        case .document: return .embedDocument
        case .markdown: return .embedMarkdown
        case .webURL: return .embedWebLink
        case .sidecar: return .embedSidecar
        case .generic: return .embedArtifact
        }
    }
}

/// Classifies markdown link destinations that target Antigravity Desktop-only UI panels
/// (such as the Swarm UI sidecar or auxiliary plugin panes) so mobile clients can prompt
/// the user to open the conversation on Desktop instead of silently failing or copying
/// opaque query fragments like `?auto_open=false`.
public enum MarkdownDesktopOnlyLinkKind: String, Sendable, Equatable, Hashable {
    case swarmUI = "swarm_ui"
    case desktopPanel = "desktop_panel"

    public func alertTitle(language: AppLanguage) -> String {
        switch self {
        case .swarmUI:
            return language.t(
                "View Swarm UI on your computer",
                "请在电脑上查看 Swarm UI"
            )
        case .desktopPanel:
            return language.t(
                "View on your computer",
                "请在电脑上查看"
            )
        }
    }

    public func alertMessage(language: AppLanguage) -> String {
        switch self {
        case .swarmUI:
            return language.t(
                "Swarm UI is only available in Antigravity on your computer. Open this conversation there to view it.",
                "Swarm UI 只能在电脑上的 Antigravity 中打开，请在那里查看此对话。"
            )
        case .desktopPanel:
            return language.t(
                "This panel is only available in Antigravity on your computer. Open this conversation there to view it.",
                "这个面板只能在电脑上的 Antigravity 中打开，请在那里查看此对话。"
            )
        }
    }

    public static func fromQueryToken(_ token: String?) -> MarkdownDesktopOnlyLinkKind {
        let clean = token?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if clean == Self.swarmUI.rawValue {
            return .swarmUI
        }
        return .desktopPanel
    }

    public static func detect(destination: String, label: String? = nil) -> MarkdownDesktopOnlyLinkKind? {
        let trimmed = destination.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let lowerDest = trimmed.lowercased()
        let lowerLabel = label?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""

        // Never hijack regular web, mail, phone, mobile-app, file, or data links.
        if lowerDest.hasPrefix("https://")
            || lowerDest.hasPrefix("http://")
            || lowerDest.hasPrefix("mailto:")
            || lowerDest.hasPrefix("tel:")
            || lowerDest.hasPrefix("sms:")
            || lowerDest.hasPrefix("pocketion://")
            || lowerDest.hasPrefix("pocketagy://")
            || lowerDest.hasPrefix("file://")
            || lowerDest.hasPrefix("data:") {
            return nil
        }

        let isSwarmHint = lowerDest.contains("swarm") || lowerLabel.contains("swarm")

        let swarmSchemes = ["swarm://", "swarm-ui://"]
        if swarmSchemes.contains(where: { lowerDest.hasPrefix($0) }) {
            return .swarmUI
        }

        let desktopPanelSchemes = [
            "sidecar://",
            "plugin://",
            "ui-plugin://",
            "mcp-app://",
            "panel://",
            "auxpane://",
            "vscode://",
            "vscode-insiders://",
            "cursor://"
        ]
        let antigravityDesktopPrefixes = [
            "antigravity://swarm",
            "antigravity://sidecar",
            "antigravity://panel",
            "antigravity://plugin",
            "antigravity://ui-plugin",
            "antigravity://mcp-app",
            "antigravity://auxpane"
        ]
        if desktopPanelSchemes.contains(where: { lowerDest.hasPrefix($0) })
            || antigravityDesktopPrefixes.contains(where: { lowerDest.hasPrefix($0) }) {
            return isSwarmHint ? .swarmUI : .desktopPanel
        }

        // Desktop auxiliary-pane query triggers (e.g. `?auto_open=false`, `/?auto_open=false`,
        // or any non-web custom URI carrying `auto_open=`).
        if lowerDest.hasPrefix("?auto_open=")
            || lowerDest.hasPrefix("/?auto_open=")
            || lowerDest.contains("?auto_open=")
            || lowerDest.contains("&auto_open=") {
            return isSwarmHint ? .swarmUI : .desktopPanel
        }

        // Catch any future custom desktop swarm scheme (`<scheme>://...`) outside standard schemes.
        if let range = lowerDest.range(of: "://") {
            let scheme = String(lowerDest[..<range.lowerBound])
            let nonDesktopSchemes: Set<String> = [
                "http", "https", "mailto", "tel", "sms", "file",
                "pocketion", "pocketagy", "antigravity", "data", "cloud", "conversation"
            ]
            if !scheme.isEmpty && !nonDesktopSchemes.contains(scheme) && isSwarmHint {
                return .swarmUI
            }
        }

        return nil
    }
}

/// Semantic classification for Markdown link destinations, powering Antigravity-aligned
/// inline URI pills (`conversation://`, `customization://`, `file://`, `sidecar://`) and
/// entity URL decoration hints (Google Drive Docs/Sheets/Slides/Folder and GitHub PRs).
public enum MarkdownLinkKind: String, Sendable, Equatable, Hashable {
    case conversation
    case customization
    case file
    case folder
    case sidecar
    case googleDriveDoc
    case googleDriveSheet
    case googleDriveSlide
    case googleDriveFolder
    case googleDrive
    case githubPR
    case standard

    public var isSpecialPill: Bool {
        self != .standard
    }

    public var sfSymbolName: String? {
        switch self {
        case .conversation: return "bubble.left"
        case .customization: return "wrench.and.screwdriver"
        case .file: return "doc.text"
        case .folder: return "folder"
        case .sidecar: return "puzzlepiece.extension"
        case .googleDriveDoc: return "doc.richtext"
        case .googleDriveSheet: return "tablecells"
        case .googleDriveSlide: return "rectangle.on.rectangle"
        case .googleDriveFolder: return "folder"
        case .googleDrive: return "externaldrive"
        case .githubPR: return "arrow.triangle.pull"
        case .standard: return nil
        }
    }

    public var shortHintLabel: String? {
        switch self {
        case .googleDriveDoc: return "Docs"
        case .googleDriveSheet: return "Sheets"
        case .googleDriveSlide: return "Slides"
        case .googleDriveFolder: return "Drive Folder"
        case .googleDrive: return "Drive"
        case .githubPR: return "PR"
        default: return nil
        }
    }

    public static func detect(from destination: String) -> MarkdownLinkKind {
        let trimmed = destination.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return .standard }
        let lower = trimmed.lowercased()
        if lower.hasPrefix("conversation://") { return .conversation }
        if lower.hasPrefix("customization://") { return .customization }
        if lower.hasPrefix("sidecar://") { return .sidecar }
        if lower.hasPrefix("file://") {
            let withoutScheme = String(trimmed.dropFirst(7))
            let pathOnly = withoutScheme.components(separatedBy: "#").first?.components(separatedBy: "?").first ?? withoutScheme
            let hasLineAnchor = withoutScheme.range(of: "#L", options: .caseInsensitive) != nil
            let lastSeg = (pathOnly.trimmingCharacters(in: CharacterSet(charactersIn: "/")) as NSString).lastPathComponent
            let ext = (lastSeg as NSString).pathExtension
            let looksLikeFile = hasLineAnchor || (!ext.isEmpty && !lastSeg.hasPrefix(".") && ext.count <= 12)
            return (pathOnly.hasSuffix("/") || !looksLikeFile) ? .folder : .file
        }
        if lower.contains("docs.google.com/document") { return .googleDriveDoc }
        if lower.contains("docs.google.com/spreadsheets") { return .googleDriveSheet }
        if lower.contains("docs.google.com/presentation") { return .googleDriveSlide }
        if lower.contains("drive.google.com/drive/folders") { return .googleDriveFolder }
        if lower.contains("drive.google.com") { return .googleDrive }
        if lower.contains("github.com/") && lower.contains("/pull/") {
            return .githubPR
        }
        return .standard
    }
}

public struct MarkdownCredentialCardData: Sendable, Equatable, Hashable {
    public let kind: String
    public let label: String?
    public let pluginId: String?
    public let envVar: String?
    public let allowedHosts: String?
    public let headerName: String?
    public let headerPrefix: String?
    public let location: String?
    public let projectId: String?
    public let reason: String?

    public init(
        kind: String,
        label: String? = nil,
        pluginId: String? = nil,
        envVar: String? = nil,
        allowedHosts: String? = nil,
        headerName: String? = nil,
        headerPrefix: String? = nil,
        location: String? = nil,
        projectId: String? = nil,
        reason: String? = nil
    ) {
        self.kind = kind
        self.label = label
        self.pluginId = pluginId
        self.envVar = envVar
        self.allowedHosts = allowedHosts
        self.headerName = headerName
        self.headerPrefix = headerPrefix
        self.location = location
        self.projectId = projectId
        self.reason = reason
    }
}

public struct MarkdownFootnoteItem: Sendable, Equatable, Identifiable {
    public let id: String
    public let label: String
    public let inlines: [MarkdownInline]

    public init(label: String, inlines: [MarkdownInline]) {
        self.id = label
        self.label = label
        self.inlines = inlines
    }
}

public struct MarkdownFrontmatterEntry: Codable, Sendable, Equatable, Identifiable {
    public var id: String { key }
    public var key: String
    public var value: String

    public init(key: String, value: String) {
        self.key = key
        self.value = value
    }
}

public indirect enum MarkdownInline: Sendable, Equatable, Hashable {
    case text(String)
    case softBreak
    case code(String)
    case strong([MarkdownInline])
    case emphasis([MarkdownInline])
    case strikethrough([MarkdownInline])
    case underline([MarkdownInline])
    case highlight([MarkdownInline])
    case superscript(String)
    case subscriptText(String)
    case keyboardKey(String)
    case link(label: [MarkdownInline], destination: String)
    case inlineMath(String)
    case inlineImage(alt: String, src: String)
    case footnoteRef(String)
    case chatMention(handle: String, raw: String?)

    /// Returns `true` only when `nodes` contains pill-styled inline elements (`code`, `keyboardKey`,
    /// `highlight`, or `inlineImage`) that require custom TextKit `InlineCodePillLayoutManager`
    /// rounded-pill rendering. Plain/rich text without pills can render via lightweight native SwiftUI
    /// `Text(AttributedString)` without allocating a `UITextView`.
    public static func requiresPillLayoutManager(_ nodes: [MarkdownInline]) -> Bool {
        for node in nodes {
            switch node {
            case .code, .keyboardKey, .highlight, .inlineImage:
                return true
            case .strong(let children),
                 .emphasis(let children),
                 .strikethrough(let children),
                 .underline(let children),
                 .link(let children, _):
                if requiresPillLayoutManager(children) {
                    return true
                }
            case .text, .softBreak, .superscript, .subscriptText, .inlineMath, .footnoteRef, .chatMention:
                continue
            }
        }
        return false
    }

    /// Returns `true` when `nodes` contains at least one inline link targeting a GitHub Pull Request.
    public static func containsGitHubPullRequestLink(_ nodes: [MarkdownInline]) -> Bool {
        for node in nodes {
            switch node {
            case .link(let children, let destination):
                if AntigravityMarkdownParser.isGitHubPullRequestURL(destination)
                    || containsGitHubPullRequestLink(children) {
                    return true
                }
            case .strong(let children),
                 .emphasis(let children),
                 .strikethrough(let children),
                 .underline(let children),
                 .highlight(let children):
                if containsGitHubPullRequestLink(children) {
                    return true
                }
            case .text, .softBreak, .code, .keyboardKey, .superscript, .subscriptText,
                 .inlineMath, .inlineImage, .footnoteRef, .chatMention:
                continue
            }
        }
        return false
    }

    /// Plain-text projection used for accessibility, clipboard fallback, and testing.
    public var plainText: String {
        switch self {
        case .text(let s):
            return s
        case .softBreak:
            return "\n"
        case .code(let c):
            return c
        case .strong(let children),
             .emphasis(let children),
             .strikethrough(let children),
             .underline(let children),
             .highlight(let children):
            return children.map(\.plainText).joined()
        case .superscript(let s), .subscriptText(let s), .keyboardKey(let s):
            return s
        case .link(let label, _):
            return label.map(\.plainText).joined()
        case .inlineMath(let latex):
            return latex
        case .inlineImage(let alt, let src):
            return alt.isEmpty ? src : alt
        case .footnoteRef(let label):
            return "[\(label)]"
        case .chatMention(let handle, let raw):
            if let raw, !raw.isEmpty { return raw }
            return handle.hasPrefix("@") ? handle : "@\(handle)"
        }
    }
}

public indirect enum MarkdownBlock: Sendable, Equatable, Identifiable {
    case frontmatter(id: Int, entries: [MarkdownFrontmatterEntry])
    case heading(id: Int, level: Int, inlines: [MarkdownInline])
    case paragraph(id: Int, inlines: [MarkdownInline])
    case codeBlock(id: Int, language: String?, code: String)
    case listItem(id: Int, indentLevel: Int, marker: MarkdownListMarker, inlines: [MarkdownInline])
    case blockquote(id: Int, alert: MarkdownAlertKind?, blocks: [MarkdownBlock])
    case table(id: Int, headers: [[MarkdownInline]], alignments: [MarkdownTableAlignment], rows: [[[MarkdownInline]]])
    case thematicBreak(id: Int)
    case mathBlock(id: Int, latex: String)
    case agentEmbed(id: Int, src: String, title: String?, kind: MarkdownEmbedKind, attributes: [String: String], isStreamingIncomplete: Bool)
    case pluginCard(id: Int, catalogId: String, title: String?)
    case credentialCard(id: Int, data: MarkdownCredentialCardData)
    case image(id: Int, alt: String, src: String, title: String?)
    case details(id: Int, summary: [MarkdownInline], blocks: [MarkdownBlock], isOpenByDefault: Bool)
    case carousel(id: Int, slides: [[MarkdownBlock]])
    case mermaid(id: Int, source: String)
    case footnoteSection(id: Int, items: [MarkdownFootnoteItem])

    public var id: Int {
        switch self {
        case .frontmatter(let id, _),
             .heading(let id, _, _),
             .paragraph(let id, _),
             .codeBlock(let id, _, _),
             .listItem(let id, _, _, _),
             .blockquote(let id, _, _),
             .table(let id, _, _, _),
             .thematicBreak(let id),
             .mathBlock(let id, _),
             .agentEmbed(let id, _, _, _, _, _),
             .pluginCard(let id, _, _),
             .credentialCard(let id, _),
             .image(let id, _, _, _),
             .details(let id, _, _, _),
             .carousel(let id, _),
             .mermaid(let id, _),
             .footnoteSection(let id, _):
            return id
        }
    }

    public var isMermaidDiagram: Bool {
        switch self {
        case .mermaid:
            return true
        case .codeBlock(_, let lang, _):
            return lang?.lowercased() == "mermaid"
        default:
            return false
        }
    }

    public var isSVGDiagram: Bool {
        if case .codeBlock(_, let lang, let code) = self {
            let l = lang?.lowercased() ?? ""
            return l == "svg" || (l == "xml" && code.contains("<svg"))
        }
        return false
    }
}

// MARK: - Bounded Thread-Safe LRU AST Cache

private final class MarkdownASTCache: @unchecked Sendable {
    static let shared = MarkdownASTCache(capacity: 256)

    private struct CacheEntry {
        let blocks: [MarkdownBlock]
        var lastUsedTick: UInt64
    }

    private let lock = NSLock()
    private let capacity: Int
    private var entries: [String: CacheEntry] = [:]
    private var accessTick: UInt64 = 0

    init(capacity: Int) {
        self.capacity = max(16, capacity)
    }

    func get(_ key: String) -> [MarkdownBlock]? {
        guard key.utf8.count <= 262_144 else { return nil }
        lock.lock()
        defer { lock.unlock() }
        guard var entry = entries[key] else { return nil }
        accessTick &+= 1
        entry.lastUsedTick = accessTick
        entries[key] = entry
        return entry.blocks
    }

    func set(_ value: [MarkdownBlock], for key: String) {
        guard key.utf8.count <= 262_144 else { return }
        lock.lock()
        defer { lock.unlock() }
        accessTick &+= 1
        entries[key] = CacheEntry(blocks: value, lastUsedTick: accessTick)
        if entries.count > capacity {
            var oldestKey: String?
            var oldestTick = UInt64.max
            for (candidateKey, candidateEntry) in entries {
                if candidateEntry.lastUsedTick < oldestTick {
                    oldestTick = candidateEntry.lastUsedTick
                    oldestKey = candidateKey
                }
            }
            if let oldestKey {
                entries.removeValue(forKey: oldestKey)
            }
        }
    }
}

// MARK: - Universal Antigravity GFM + HTML + Rich Embed Parser (`AntigravityMarkdownParser`)

/// Pure Swift 6 GitHub-Flavored Markdown (GFM), HTML subset, and Antigravity Agent Extension parser:
/// - Standard GFM: ATX & Setext headings, fenced/streaming code blocks, nested/ordered/task lists,
///   GFM pipe & HTML tables, `[!NOTE]`..`[!CAUTION]` alerts, reference links, footnotes, autolinks,
///   intraword-safe `snake_case`, and LaTeX math (`$...$`, `$$...$$`, `\(...\)`, `\[...\]`).
/// - Antigravity Rich Extensions: `<agent-embed src="...">`, `<plugin-card catalog-id="...">`,
///   ```` ````carousel ... <!-- slide --> ... ```` ````, ` ```mermaid `, `<details><summary>`,
///   standalone/inline images (`![alt](url)`, `<img>`, `<figure>`), inline HTML (`<br>`, `<b>`,
///   `<i>`, `<code>`, `<kbd>`, `<mark>`, `<u>`, `<s>`, `<sup>`, `<sub>`, `<a>`), HTML entities,
///   HTML comment stripping, and streaming-safe unclosed tag recovery.
public enum AntigravityMarkdownParser: Sendable {

    private static let asciiPunctuation: Set<Character> = Set("!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~")

    private static let knownInlineHTMLTags: Set<String> = [
        "br", "b", "strong", "i", "em", "code", "kbd", "s", "del", "strike",
        "u", "ins", "mark", "sup", "sub", "a", "img", "span", "small", "abbr",
        "q", "cite", "var", "samp", "wbr"
    ]

    private static let knownBlockHTMLTags: Set<String> = [
        "details", "summary", "table", "thead", "tbody", "tfoot", "tr", "th", "td",
        "h1", "h2", "h3", "h4", "h5", "h6", "p", "div", "blockquote", "pre",
        "ul", "ol", "li", "hr", "figure", "figcaption", "section", "article",
        "aside", "header", "footer", "nav", "agent-embed", "plugin-card", "credential-card"
    ]

    /// Tags that only group: the tag goes, its content stays.
    private static let htmlWrapperTags: Set<String> = [
        "div", "section", "article", "aside", "header", "footer", "nav"
    ]

    /// Tags whose block is read from the opening to the closing one, whatever is in it.
    private static let blocksReadWhole: Set<String> = [
        "p", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "details", "pre", "figure"
    ]

    /// Tags that end the paragraph above them when they start a line.
    private static let htmlBlockOpenerTags: Set<String> = [
        "agent-embed", "plugin-card", "credential-card", "details", "table", "pre", "figure", "blockquote",
        "ul", "ol", "hr", "h1", "h2", "h3", "h4", "h5", "h6", "p",
        "div", "section", "article", "aside", "header", "footer", "nav"
    ]

    private static let htmlLineBreakingCloseTags: Set<String> = [
        "p", "div", "section", "article", "aside", "header", "footer", "nav"
    ]

    /// Our own hyphenated tags. Any other hyphenated name is an unknown tag and stays text.
    private static let mentionTag = "chat-mention"

    /// Quotes, folds, figures, carousels and inline styles inside each other go this deep; below that their marks go and
    /// their content stays (a carousel is shown as code). Each level reads its inside once more and takes stack, and a
    /// phone has no width for more.
    /// Same number as `DEEPEST_NESTING` in `AntigravityMarkdownParser.kt`.
    private static let deepestNesting = 8

    /// Inline tags whose inside is literal text below the deepest level too.
    private static let literalInlineHTMLTags: Set<String> = ["code", "samp", "kbd"]

    /// A tag may be written over this many lines. Same number as `LONGEST_TAG_LINES` in `MarkdownHtml.kt`.
    private static let longestTagLines = 20

    /// Antigravity's own cards.
    private static let cardTags = ["agent-embed", "plugin-card", "credential-card"]

    /// Tags of the blocks that hold other blocks.
    private static let nestingBlockTags: Set<String> = ["blockquote", "details", "summary", "figure", "figcaption"]

    /// A picture in a figure. `<picture>` and `<source>` only say which file it is, so they are not shown.
    private static let figurePictureTags: Set<String> = ["img", "picture", "source"]

    /// Blocks that stay in one piece in a figure: a picture or a caption in them is theirs.
    private static let figureRegionTags: Set<String> = ["figure", "blockquote", "details", "table", "pre", "ul", "ol"]

    /// Everything that gets a line of its own in a figure.
    private static let figureLineTags = figurePictureTags.union(figureRegionTags).union(htmlWrapperTags)
        .union(["figcaption", "p", "hr", "h1", "h2", "h3", "h4", "h5", "h6"])

    private struct ParseContext {
        var referenceLinks: [String: String] = [:]
        var footnoteDefs: [(label: String, body: String)] = []
    }

    public static func parse(_ markdown: String) -> [MarkdownBlock] {
        var nativeMarkdown = markdown
        nativeMarkdown.makeContiguousUTF8()
        if let cached = MarkdownASTCache.shared.get(nativeMarkdown) {
            return cached
        }
        var nextId = 0
        let normalized: String
        if nativeMarkdown.utf8.contains(0x0D) {
            var replaced = nativeMarkdown
                .replacingOccurrences(of: "\r\n", with: "\n")
                .replacingOccurrences(of: "\r", with: "\n")
            replaced.makeContiguousUTF8()
            normalized = replaced
        } else {
            normalized = nativeMarkdown
        }
        if normalized.allSatisfy(\.isWhitespace) {
            return []
        }

        var blocks: [MarkdownBlock] = []
        var bodySource = normalized
        let topLines = normalized.split(separator: "\n", omittingEmptySubsequences: false).map(String.init)
        if let fm = parseLeadingFrontmatter(lines: topLines) {
            blocks.append(.frontmatter(id: allocateId(&nextId), entries: fm.entries))
            bodySource = topLines.dropFirst(fm.nextIndex).joined(separator: "\n")
        }

        let (cleanedSource, ctx) = extractDefinitions(from: bodySource)
        blocks.append(contentsOf: parseBlocks(from: cleanedSource, nextId: &nextId, context: ctx, depth: 0))

        if !ctx.footnoteDefs.isEmpty {
            let items = ctx.footnoteDefs.map { def in
                MarkdownFootnoteItem(
                    label: def.label,
                    inlines: parseInlines(def.body, referenceLinks: ctx.referenceLinks)
                )
            }
            blocks.append(.footnoteSection(id: allocateId(&nextId), items: items))
        }

        MarkdownASTCache.shared.set(blocks, for: nativeMarkdown)
        return blocks
    }

    /// Pre-warms the thread-safe Markdown AST cache off the Main Thread for recent conversational
    /// steps so scrolling upward into older history hits the cache at 0 ms Main Thread parse cost.
    public static func prewarmCache(for steps: [CascadeStep], maxSteps: Int = 128) {
        guard !steps.isEmpty, maxSteps > 0 else { return }
        var warmed = 0
        for step in steps.reversed() {
            if let prose = step.plannerResponse?.response, !prose.isEmpty {
                _ = parse(prose)
                warmed += 1
            } else if step.type == .userInput, let prompt = step.userInput, !prompt.isEmpty {
                _ = parse(prompt)
                warmed += 1
            }
            if warmed >= maxSteps {
                break
            }
        }
    }

    private static let githubPRLinkRegex: NSRegularExpression? = try? NSRegularExpression(
        pattern: #"https?://github\.com/([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)/pull/([0-9]+)"#,
        options: [.caseInsensitive]
    )

    private static let githubPRExactURLRegex: NSRegularExpression? = try? NSRegularExpression(
        pattern: #"^https?://github\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/pull/[0-9]+(?:[/?#][^\s]*)?$"#,
        options: [.caseInsensitive]
    )

    /// Returns `true` when `url` is a direct GitHub Pull Request URL
    /// (`https://github.com/<owner>/<repo>/pull/<number>`, with optional sub-path, query, or fragment).
    public static func isGitHubPullRequestURL(_ url: String) -> Bool {
        let trimmed = url.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.range(of: "github.com/", options: .caseInsensitive) != nil,
              trimmed.range(of: "/pull/", options: .caseInsensitive) != nil,
              let regex = githubPRExactURLRegex else { return false }
        let nsText = trimmed as NSString
        return regex.firstMatch(in: trimmed, options: [], range: NSRange(location: 0, length: nsText.length)) != nil
    }

    /// Extracts deduplicated GitHub Pull Request links (`https://github.com/<owner>/<repo>/pull/<number>`) from markdown text.
    /// Extracted links start with `state: .unknown` until live status is resolved from GitHub API or backend Overview.
    public static func extractGitHubPRLinks(from text: String) -> [GitHubPullRequestInfo] {
        guard text.range(of: "github.com/", options: .caseInsensitive) != nil,
              text.range(of: "/pull/", options: .caseInsensitive) != nil,
              let regex = githubPRLinkRegex else { return [] }
        let nsText = text as NSString
        let matches = regex.matches(in: text, options: [], range: NSRange(location: 0, length: nsText.length))
        var seen: Set<String> = []
        var results: [GitHubPullRequestInfo] = []
        for match in matches where match.numberOfRanges >= 3 {
            let fullUrl = nsText.substring(with: match.range(at: 0))
            let repo = nsText.substring(with: match.range(at: 1))
            let numStr = nsText.substring(with: match.range(at: 2))
            let key = "\(repo.lowercased())#\(numStr)"
            guard !seen.contains(key), let number = Int(numStr) else { continue }
            seen.insert(key)
            results.append(
                GitHubPullRequestInfo(
                    ownerRepo: repo,
                    number: number,
                    title: "Pull Request #\(number)",
                    state: .unknown,
                    checksSummary: "",
                    url: fullUrl
                )
            )
        }
        return results
    }

    private static func parseLeadingFrontmatter(lines: [String]) -> (entries: [MarkdownFrontmatterEntry], nextIndex: Int)? {
        guard lines.count >= 3 else { return nil }
        guard lines[0].trimmingCharacters(in: .whitespaces) == "---" else { return nil }
        var entries: [MarkdownFrontmatterEntry] = []
        let limit = min(lines.count, 40)
        for i in 1..<limit {
            let trimmed = lines[i].trimmingCharacters(in: .whitespaces)
            if trimmed == "---" || trimmed == "..." {
                guard !entries.isEmpty else { return nil }
                return (entries, i + 1)
            }
            if trimmed.isEmpty || trimmed.hasPrefix("#") { continue }
            guard let colonIdx = trimmed.firstIndex(of: ":") else { return nil }
            let key = String(trimmed[..<colonIdx]).trimmingCharacters(in: .whitespaces)
            let rawVal = String(trimmed[trimmed.index(after: colonIdx)...]).trimmingCharacters(in: .whitespaces)
            guard !key.isEmpty, key.allSatisfy({ $0.isLetter || $0.isNumber || $0 == "_" || $0 == "-" }) else {
                return nil
            }
            let cleanedVal = rawVal.trimmingCharacters(in: CharacterSet(charactersIn: "\"'"))
            entries.append(MarkdownFrontmatterEntry(key: key, value: cleanedVal))
        }
        return nil
    }

    /// Derives a clean human-readable display title from an embed/artifact path or filename
    /// (e.g. `file:///.../fig4-architecture-overview.html` -> `Fig 4 · Architecture Overview`).
    public static func humanReadableEmbedTitle(src: String, explicitTitle: String? = nil) -> String {
        if let explicit = explicitTitle?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
            return explicit
        }
        var cleaned = src.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.lowercased().hasPrefix("file://") {
            cleaned = String(cleaned.dropFirst("file://".count))
        }
        if let decoded = cleaned.removingPercentEncoding {
            cleaned = decoded
        }
        let noFragment = cleaned.split(separator: "#", maxSplits: 1).first.map(String.init) ?? cleaned
        let noQuery = noFragment.split(separator: "?", maxSplits: 1).first.map(String.init) ?? noFragment
        let lastComp = (noQuery as NSString).lastPathComponent
        guard !lastComp.isEmpty else { return "Interactive Widget" }

        let stem = (lastComp as NSString).deletingPathExtension
        guard !stem.isEmpty else { return lastComp }

        let rawTokens = stem
            .replacingOccurrences(of: "_", with: " ")
            .replacingOccurrences(of: "-", with: " ")
            .split(whereSeparator: \.isWhitespace)
            .map(String.init)
        guard !rawTokens.isEmpty else { return lastComp }

        var formatted: [String] = []
        for (idx, token) in rawTokens.enumerated() {
            let lower = token.lowercased()
            if idx == 0, lower.hasPrefix("fig"), lower.count > 3,
               lower.dropFirst(3).allSatisfy(\.isNumber) {
                formatted.append("Fig \(lower.dropFirst(3)) ·")
            } else if ["api", "ui", "ux", "sql", "cli", "rpc", "mcp", "cpu", "gpu", "svg", "html", "json", "http", "ts", "go", "ios", "esdd", "gfm", "dag"].contains(lower) {
                formatted.append(lower.uppercased())
            } else {
                formatted.append(token.prefix(1).uppercased() + token.dropFirst())
            }
        }
        return formatted.joined(separator: " ").replacingOccurrences(of: "· ", with: "· ")
    }

    // MARK: - Reference Link & Footnote Pre-Pass

    private static func extractDefinitions(from normalized: String) -> (String, ParseContext) {
        let lines = normalized.components(separatedBy: "\n")
        var keptLines: [String] = []
        var ctx = ParseContext()
        var activeFence: (char: Character, length: Int)? = nil
        var i = 0

        while i < lines.count {
            let line = lines[i]
            let expanded = expandLeadingTabs(line)
            let leadingSpaces = countLeadingSpaces(expanded)
            let trimmedLead = String(expanded.dropFirst(leadingSpaces))
            let trimmed = trimmedLead.trimmingCharacters(in: .whitespaces)

            if let fence = activeFence {
                keptLines.append(line)
                if isClosingCodeFence(trimmed, fenceChar: fence.char, minLength: fence.length) {
                    activeFence = nil
                }
                i += 1
                continue
            }
            if let fence = matchCodeFenceOpening(trimmedLead) {
                activeFence = (fence.char, fence.length)
                keptLines.append(line)
                i += 1
                continue
            }

            if leadingSpaces < 4 {
                if let footnote = matchFootnoteDefinition(trimmedLead) {
                    var bodyLines = [footnote.body]
                    i += 1
                    while i < lines.count {
                        let cont = expandLeadingTabs(lines[i])
                        let contSpaces = countLeadingSpaces(cont)
                        let contTrim = cont.trimmingCharacters(in: .whitespaces)
                        if contSpaces >= 2 && !contTrim.isEmpty {
                            bodyLines.append(contTrim)
                            i += 1
                        } else {
                            break
                        }
                    }
                    ctx.footnoteDefs.append((footnote.label, bodyLines.joined(separator: "\n")))
                    continue
                }
                if let refDef = matchReferenceLinkDefinition(trimmedLead) {
                    ctx.referenceLinks[refDef.key] = refDef.destination
                    i += 1
                    continue
                }
            }

            keptLines.append(line)
            i += 1
        }

        return (keptLines.joined(separator: "\n"), ctx)
    }

    private static func matchReferenceLinkDefinition(_ trimmedLead: String) -> (key: String, destination: String)? {
        guard trimmedLead.hasPrefix("["), !trimmedLead.hasPrefix("[^") else { return nil }
        let chars = Array(trimmedLead)
        guard let closeBracket = findMatchingBracket(chars, openAt: 0, end: chars.count),
              closeBracket + 1 < chars.count,
              chars[closeBracket + 1] == ":" else {
            return nil
        }
        let key = String(chars[1..<closeBracket]).trimmingCharacters(in: .whitespaces).lowercased()
        guard !key.isEmpty else { return nil }
        var rest = String(chars[(closeBracket + 2)...]).trimmingCharacters(in: .whitespaces)
        guard !rest.isEmpty else { return nil }

        if rest.hasPrefix("<"), let gtIdx = rest.firstIndex(of: ">") {
            let dest = String(rest[rest.index(after: rest.startIndex)..<gtIdx]).trimmingCharacters(in: .whitespaces)
            return dest.isEmpty ? nil : (key, dest)
        }
        let firstToken = rest.split(whereSeparator: \.isWhitespace).first.map(String.init) ?? ""
        guard !firstToken.isEmpty,
              firstToken.contains("://") || firstToken.hasPrefix("/") || firstToken.hasPrefix("#") || firstToken.hasPrefix("mailto:") else {
            return nil
        }
        rest = firstToken
        return (key, rest)
    }

    private static func matchFootnoteDefinition(_ trimmedLead: String) -> (label: String, body: String)? {
        guard trimmedLead.hasPrefix("[^") else { return nil }
        let chars = Array(trimmedLead)
        guard let closeIdx = chars.firstIndex(of: "]"),
              closeIdx > 2,
              closeIdx + 1 < chars.count,
              chars[closeIdx + 1] == ":" else {
            return nil
        }
        let label = String(chars[2..<closeIdx]).trimmingCharacters(in: .whitespaces)
        guard !label.isEmpty, !label.contains(where: \.isWhitespace) else { return nil }
        let body = String(chars[(closeIdx + 2)...]).trimmingCharacters(in: .whitespaces)
        return (label, body)
    }

    // MARK: - Block Parsing

    private static func parseBlocks(
        from rawText: String,
        nextId: inout Int,
        context: ParseContext,
        depth: Int
    ) -> [MarkdownBlock] {
        let normalized = rawText
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
        if normalized.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return []
        }

        let canNest = depth < deepestNesting
        var lines = normalized.components(separatedBy: "\n")
        if !canNest {
            lines = droppingNestingTags(lines)
        }
        var blocks: [MarkdownBlock] = []
        var index = 0
        var listIndentStack: [Int] = []

        /// Goes on after a consumed region. What stood behind its closing tag on the same line is read as a line of its own.
        func resume(at nextIndex: Int, remainder: String) {
            index = nextIndex
            guard !remainder.isEmpty, nextIndex > 0 else { return }
            index = nextIndex - 1
            let rest = linePerBlock(remainder)
            lines.replaceSubrange(index...index, with: canNest ? rest : droppingNestingTags(rest))
        }

        var interrupted: [(lines: [String], index: Int, listIndentStack: [Int])] = []

        /// Reads what stands behind a comment or a card on its last line on its own, then goes on with the lines below.
        /// A line may hold thousands of them, so those that follow each other are read here, in one pass.
        func readAlone(_ text: String) {
            let (cards, remainder) = consumeLeadingCards(text, nextId: &nextId)
            blocks.append(contentsOf: cards)
            guard !remainder.isEmpty else { return }
            if index < lines.count {
                interrupted.append((lines, index, listIndentStack))
            }
            lines = canNest ? [remainder] : droppingNestingTags([remainder])
            index = 0
            listIndentStack = []
        }

        while true {
            if index >= lines.count {
                guard let below = interrupted.popLast() else { break }
                (lines, index, listIndentStack) = below
                continue
            }
            let line = lines[index]
            let expanded = expandLeadingTabs(line)
            let leadingSpaces = countLeadingSpaces(expanded)
            let trimmedLead = String(expanded.dropFirst(leadingSpaces))
            let trimmed = trimmedLead.trimmingCharacters(in: .whitespaces)

            // 1. Blank line
            if trimmed.isEmpty {
                index += 1
                continue
            }

            // 2. HTML Comment Block (`<!-- ... -->`, stripped silently)
            if trimmed.hasPrefix("<!--") {
                if trimmed.contains("-->") {
                    let afterClose = trimmed.components(separatedBy: "-->").dropFirst().joined(separator: "-->").trimmingCharacters(in: .whitespaces)
                    index += 1
                    readAlone(afterClose)
                    continue
                } else {
                    index += 1
                    while index < lines.count {
                        if lines[index].contains("-->") {
                            index += 1
                            break
                        }
                        index += 1
                    }
                    continue
                }
            }

            // 3. Fenced Code Block (``` or ~~~, including `carousel` and `mermaid` and streaming unclosed fences)
            if let fence = matchCodeFenceOpening(trimmedLead) {
                listIndentStack.removeAll()
                var codeLines: [String] = []
                index += 1
                while index < lines.count {
                    let candidateExpanded = expandLeadingTabs(lines[index])
                    let candidateTrimmed = candidateExpanded.trimmingCharacters(in: .whitespaces)
                    if isClosingCodeFence(candidateTrimmed, fenceChar: fence.char, minLength: fence.length) {
                        index += 1
                        break
                    }
                    let dedented = stripUpToLeadingSpaces(candidateExpanded, maxSpaces: leadingSpaces)
                    codeLines.append(dedented)
                    index += 1
                }
                let rawBody = codeLines.joined(separator: "\n")
                let lowerLang = fence.language?.lowercased()

                if lowerLang == "carousel", canNest {
                    let slides = parseCarouselSlides(rawBody, nextId: &nextId, context: context, depth: depth + 1)
                    if !slides.isEmpty {
                        blocks.append(.carousel(id: allocateId(&nextId), slides: slides))
                    }
                } else if lowerLang == "mermaid" {
                    blocks.append(.mermaid(id: allocateId(&nextId), source: rawBody))
                } else {
                    blocks.append(
                        .codeBlock(
                            id: allocateId(&nextId),
                            language: fence.language,
                            code: rawBody
                        )
                    )
                }
                continue
            }

            // 4–5. Antigravity `<agent-embed ...>`, `<plugin-card ...>` or `<credential-card ...>` Block
            // (single-line, multi-line, self-closing, or streaming unclosed)
            if trimmed.hasPrefix("<"), let tagName = cardTags.first(where: { hasCaseInsensitivePrefix(trimmed, "<\($0)") }) {
                listIndentStack.removeAll()
                let card = consumeCustomElementBlock(lines: lines, startIndex: index, tagName: tagName)
                index = card.nextIndex
                blocks.append(
                    cardBlock(tagName, attributes: card.attributes, isIncomplete: card.isIncomplete, id: allocateId(&nextId))
                )
                readAlone(card.trailingRemainder)
                continue
            }

            // 6. Collapsible HTML `<details><summary>...</summary>...</details>` Block
            if canNest, hasCaseInsensitivePrefix(trimmed, "<details"),
               let parsedDetails = consumeDetailsBlock(lines: lines, startIndex: index) {
                listIndentStack.removeAll()
                resume(at: parsedDetails.nextIndex, remainder: parsedDetails.remainder)
                let summaryInlines = parseInlines(
                    parsedDetails.summaryText.isEmpty ? "Details" : parsedDetails.summaryText,
                    referenceLinks: context.referenceLinks
                )
                let innerBlocks = parseBlocks(from: parsedDetails.innerMarkdown, nextId: &nextId, context: context, depth: depth + 1)
                blocks.append(
                    .details(
                        id: allocateId(&nextId),
                        summary: summaryInlines,
                        blocks: innerBlocks,
                        isOpenByDefault: parsedDetails.isOpen
                    )
                )
                continue
            }

            // 7. HTML `<table>...</table>` Block -> Native `.table`
            if hasCaseInsensitivePrefix(trimmed, "<table") {
                let consumed = consumeHTMLTagRegion(lines: lines, startIndex: index, tagName: "table")
                if let htmlTable = parseHTMLTable(consumed.rawHTML, referenceLinks: context.referenceLinks) {
                    listIndentStack.removeAll()
                    resume(at: consumed.nextIndex, remainder: consumed.remainder)
                    blocks.append(
                        .table(
                            id: allocateId(&nextId),
                            headers: htmlTable.headers,
                            alignments: htmlTable.alignments,
                            rows: htmlTable.rows
                        )
                    )
                    continue
                }
                // The first row is still on its way: nothing to show yet, and no half-read cells as text either.
                if !consumed.isClosed, consumed.rawHTML.range(of: "<tr", options: .caseInsensitive) != nil {
                    index = consumed.nextIndex
                    continue
                }
            }

            // 8. HTML `<pre>...</pre>` Block -> Native `.codeBlock`
            if hasCaseInsensitivePrefix(trimmed, "<pre") {
                listIndentStack.removeAll()
                let consumed = consumeHTMLTagRegion(lines: lines, startIndex: index, tagName: "pre")
                resume(at: consumed.nextIndex, remainder: consumed.remainder)
                let (lang, codeText) = extractPreCodeBlock(consumed.rawHTML, isClosed: consumed.isClosed)
                blocks.append(.codeBlock(id: allocateId(&nextId), language: lang, code: codeText))
                continue
            }

            // 9. HTML `<figure>...</figure>` or Standalone `<img ... />` or Standalone Markdown Image `![alt](src)`
            // While its `>` still arrives the tag is text.
            if canNest, hasCaseInsensitivePrefix(trimmed, "<figure"), hasWholeOpeningTag(
                lines[index...].prefix(longestTagLines).prefix { !$0.allSatisfy(\.isWhitespace) }.joined(separator: "\n")
            ) {
                let consumed = consumeHTMLTagRegion(lines: lines, startIndex: index, tagName: "figure", skipsFences: true)
                listIndentStack.removeAll()
                blocks.append(contentsOf: parseHTMLFigure(consumed.rawHTML, nextId: &nextId, context: context, depth: depth))
                resume(at: consumed.nextIndex, remainder: consumed.remainder)
                continue
            }
            if hasCaseInsensitivePrefix(trimmed, "<img"), let img = extractStandaloneHTMLImg(trimmed) {
                listIndentStack.removeAll()
                blocks.append(.image(id: allocateId(&nextId), alt: img.alt, src: img.src, title: img.title))
                index += 1
                continue
            }
            if let mdImage = matchStandaloneMarkdownImage(trimmed, referenceLinks: context.referenceLinks) {
                listIndentStack.removeAll()
                blocks.append(.image(id: allocateId(&nextId), alt: mdImage.alt, src: mdImage.src, title: mdImage.title))
                index += 1
                continue
            }

            // 10. HTML `<hr>` / `<h1..h6>` / `<p>` / `<blockquote>` / `<ul>` / `<ol>` Block Equivalents, and wrappers
            if let tag = leadingHTMLTag(trimmed), knownBlockHTMLTags.contains(tag.name) {
                switch (tag.name, tag.isClosing) {
                case ("hr", false):
                    if let remainder = textAfterLeadingTag(trimmed) {
                        listIndentStack.removeAll()
                        blocks.append(.thematicBreak(id: allocateId(&nextId)))
                        resume(at: index + 1, remainder: remainder)
                        continue
                    }

                case ("h1", false), ("h2", false), ("h3", false), ("h4", false), ("h5", false), ("h6", false):
                    if let heading = consumeHTMLTextBlock(lines: lines, startIndex: index, tagName: tag.name) {
                        listIndentStack.removeAll()
                        let inlines = parseInlines(heading.text, referenceLinks: context.referenceLinks)
                        if !inlines.isEmpty {
                            let level = tag.name.last?.wholeNumberValue ?? 1
                            blocks.append(.heading(id: allocateId(&nextId), level: level, inlines: inlines))
                        }
                        resume(at: heading.nextIndex, remainder: heading.remainder)
                        continue
                    }

                case ("p", false):
                    if let paragraph = consumeHTMLTextBlock(lines: lines, startIndex: index, tagName: "p") {
                        listIndentStack.removeAll()
                        blocks.append(contentsOf: canNest
                            ? parseBlocks(from: paragraph.text, nextId: &nextId, context: context, depth: depth + 1)
                            : paragraphBlocks(from: paragraph.text, nextId: &nextId, context: context))
                        resume(at: paragraph.nextIndex, remainder: paragraph.remainder)
                        continue
                    }

                case ("blockquote", false) where canNest:
                    let consumed = consumeHTMLTagRegion(lines: lines, startIndex: index, tagName: "blockquote", skipsFences: true)
                    // While its `>` still arrives the tag is text. Without this its inside would be itself, forever.
                    if hasWholeOpeningTag(consumed.rawHTML) {
                        listIndentStack.removeAll()
                        let inner = stripOuterHTMLTag(consumed.rawHTML, tagName: "blockquote", isClosed: consumed.isClosed)
                        let quoteId = allocateId(&nextId)
                        let innerBlocks = parseBlocks(from: inner, nextId: &nextId, context: context, depth: depth + 1)
                        blocks.append(.blockquote(id: quoteId, alert: nil, blocks: innerBlocks))
                        resume(at: consumed.nextIndex, remainder: consumed.remainder)
                        continue
                    }

                case ("ul", false), ("ol", false):
                    let consumed = consumeHTMLTagRegion(lines: lines, startIndex: index, tagName: tag.name)
                    let items = parseHTMLListItems(consumed.rawHTML)
                    if !items.isEmpty {
                        listIndentStack.removeAll()
                        for item in items {
                            blocks.append(
                                .listItem(
                                    id: allocateId(&nextId),
                                    indentLevel: item.indentLevel,
                                    marker: item.marker,
                                    inlines: parseInlines(item.text, referenceLinks: context.referenceLinks)
                                )
                            )
                        }
                        resume(at: consumed.nextIndex, remainder: consumed.remainder)
                        continue
                    }

                case (let name, let isClosing) where isClosing || htmlWrapperTags.contains(name):
                    // `<div align="center">`, `</div>`, a `</p>` left over: the tag goes, what follows it on the line stays.
                    if let remainder = textAfterLeadingTag(trimmed) {
                        resume(at: index + 1, remainder: remainder)
                        continue
                    }

                default:
                    break
                }
            }

            // 11. Display Math Block (`$$ ... $$` or `\[ ... \]`)
            if trimmed.hasPrefix("$$") || trimmed.hasPrefix("\\[") {
                let closeMarker = trimmed.hasPrefix("$$") ? "$$" : "\\]"
                let afterOpen = String(trimmed.dropFirst(2)).trimmingCharacters(in: .whitespaces)
                if !afterOpen.isEmpty && afterOpen.hasSuffix(closeMarker) && afterOpen.count >= closeMarker.count {
                    listIndentStack.removeAll()
                    let inner = String(afterOpen.dropLast(closeMarker.count)).trimmingCharacters(in: .whitespaces)
                    if !inner.isEmpty {
                        blocks.append(.mathBlock(id: allocateId(&nextId), latex: inner))
                        index += 1
                        continue
                    }
                } else if afterOpen.isEmpty || !afterOpen.contains(closeMarker) {
                    listIndentStack.removeAll()
                    var mathLines: [String] = afterOpen.isEmpty ? [] : [afterOpen]
                    index += 1
                    while index < lines.count {
                        let mLine = lines[index]
                        let mTrim = mLine.trimmingCharacters(in: .whitespaces)
                        if mTrim == closeMarker {
                            index += 1
                            break
                        } else if mTrim.hasSuffix(closeMarker) {
                            let prefix = String(mTrim.dropLast(closeMarker.count)).trimmingCharacters(in: .whitespaces)
                            if !prefix.isEmpty { mathLines.append(prefix) }
                            index += 1
                            break
                        }
                        mathLines.append(mLine)
                        index += 1
                    }
                    blocks.append(.mathBlock(id: allocateId(&nextId), latex: mathLines.joined(separator: "\n")))
                    continue
                }
            }

            // 12. ATX Heading (`#` .. `######`)
            if leadingSpaces < 4, let heading = matchATXHeading(trimmedLead) {
                listIndentStack.removeAll()
                blocks.append(
                    .heading(
                        id: allocateId(&nextId),
                        level: heading.level,
                        inlines: parseInlines(heading.content, referenceLinks: context.referenceLinks)
                    )
                )
                index += 1
                continue
            }

            // 13. Thematic Break (`---`, `***`, `___`)
            if leadingSpaces < 4 && isThematicBreak(trimmed) {
                listIndentStack.removeAll()
                blocks.append(.thematicBreak(id: allocateId(&nextId)))
                index += 1
                continue
            }

            // 14. Blockquote & GitHub Alert (`> ...`, `> [!NOTE]`)
            if leadingSpaces < 4 && trimmedLead.hasPrefix(">") {
                listIndentStack.removeAll()
                var quoteLines: [String] = []
                while index < lines.count {
                    let qExpanded = expandLeadingTabs(lines[index])
                    let qSpaces = countLeadingSpaces(qExpanded)
                    let qTrimLead = String(qExpanded.dropFirst(qSpaces))
                    if qSpaces < 4 && qTrimLead.hasPrefix(">") {
                        var stripped = String(qTrimLead.dropFirst())
                        if stripped.first == " " {
                            stripped.removeFirst()
                        }
                        quoteLines.append(stripped)
                        index += 1
                    } else {
                        break
                    }
                }

                guard canNest else {
                    let text = droppingNestingTags(quoteLines.map(droppingQuoteMarks))
                        .map(droppingQuoteMarks)
                        .joined(separator: "\n")
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    if !text.isEmpty {
                        let inlines = parseInlines(text, referenceLinks: context.referenceLinks)
                        blocks.append(.paragraph(id: allocateId(&nextId), inlines: inlines))
                    }
                    continue
                }

                var detectedAlert: MarkdownAlertKind? = nil
                if let firstLine = quoteLines.first {
                    let firstTrim = firstLine.trimmingCharacters(in: .whitespaces)
                    for kind in MarkdownAlertKind.allCases {
                        let tag = "[!\(kind.rawValue)]"
                        if firstTrim.uppercased().hasPrefix(tag) {
                            detectedAlert = kind
                            let remainder = String(firstTrim.dropFirst(tag.count)).trimmingCharacters(in: .whitespaces)
                            if remainder.isEmpty {
                                quoteLines.removeFirst()
                            } else {
                                quoteLines[0] = remainder
                            }
                            break
                        }
                    }
                }

                let blockquoteId = allocateId(&nextId)
                let innerBlocks = parseBlocks(from: quoteLines.joined(separator: "\n"), nextId: &nextId, context: context, depth: depth + 1)
                blocks.append(.blockquote(id: blockquoteId, alert: detectedAlert, blocks: innerBlocks))
                continue
            }

            // 15. GFM Pipe Table (`| col1 | col2 |` followed by delimiter row `| --- | :---: |`)
            if leadingSpaces < 4,
               index + 1 < lines.count,
               trimmed.contains("|"),
               let alignments = parseTableDelimiterRow(lines[index + 1]) {
                let headerCellsRaw = splitTableCells(trimmed)
                if !headerCellsRaw.isEmpty && headerCellsRaw.count == alignments.count {
                    listIndentStack.removeAll()
                    let headers = headerCellsRaw.map { parseInlines($0, referenceLinks: context.referenceLinks) }
                    index += 2
                    var rows: [[[MarkdownInline]]] = []
                    while index < lines.count {
                        let rowTrim = lines[index].trimmingCharacters(in: .whitespaces)
                        if rowTrim.isEmpty || !rowTrim.contains("|") {
                            break
                        }
                        if isBlockOpenerLine(rowTrim, leadingSpaces: 0) {
                            break
                        }
                        var rawCells = splitTableCells(rowTrim)
                        if rawCells.count < headers.count {
                            rawCells.append(contentsOf: Array(repeating: "", count: headers.count - rawCells.count))
                        } else if rawCells.count > headers.count {
                            rawCells = Array(rawCells.prefix(headers.count))
                        }
                        rows.append(rawCells.map { parseInlines($0, referenceLinks: context.referenceLinks) })
                        index += 1
                    }
                    blocks.append(
                        .table(
                            id: allocateId(&nextId),
                            headers: headers,
                            alignments: alignments,
                            rows: rows
                        )
                    )
                    continue
                }
            }

            // 16. List Item (`- `, `* `, `+ `, `1. `, `1) `, `- [x] `, `- [ ] `)
            if let listMatch = matchListItem(trimmedLead) {
                let indentLevel = resolveListIndentLevel(spaces: leadingSpaces, stack: &listIndentStack)
                var itemLines: [String] = [listMatch.content]
                index += 1

                // Absorb indented continuation lines that aren't sub-lists or block openers
                while index < lines.count {
                    let nextRaw = lines[index]
                    let nextExpanded = expandLeadingTabs(nextRaw)
                    let nextSpaces = countLeadingSpaces(nextExpanded)
                    let nextTrimLead = String(nextExpanded.dropFirst(nextSpaces))
                    let nextTrim = nextTrimLead.trimmingCharacters(in: .whitespaces)

                    if nextTrim.isEmpty {
                        break
                    }
                    if isBlockOpenerLine(nextTrimLead, leadingSpaces: 0)
                        || matchListItem(nextTrimLead) != nil {
                        break
                    }
                    if nextSpaces > leadingSpaces {
                        itemLines.append(nextTrim)
                        index += 1
                    } else {
                        break
                    }
                }

                let joinedContent = itemLines.joined(separator: "\n")
                let splitBlocks = splitInlineEmbedBlocks(
                    from: joinedContent,
                    nextId: &nextId,
                    context: context
                ) { textChunk, id in
                    .listItem(
                        id: id,
                        indentLevel: indentLevel,
                        marker: listMatch.marker,
                        inlines: parseInlines(textChunk, referenceLinks: context.referenceLinks)
                    )
                }
                blocks.append(contentsOf: splitBlocks)
                continue
            }

            // 17. Setext Heading (`Heading\n===` or `Subheading\n---`)
            if leadingSpaces < 4,
               index + 1 < lines.count,
               let setextLevel = matchSetextUnderline(lines[index + 1]) {
                listIndentStack.removeAll()
                blocks.append(
                    .heading(
                        id: allocateId(&nextId),
                        level: setextLevel,
                        inlines: parseInlines(trimmed, referenceLinks: context.referenceLinks)
                    )
                )
                index += 2
                continue
            }

            // 18. Paragraph (preserves GFM chat line breaks until blank line or block opener)
            listIndentStack.removeAll()
            var paragraphLines: [String] = [trimmed]
            index += 1
            while index < lines.count {
                let pExpanded = expandLeadingTabs(lines[index])
                let pSpaces = countLeadingSpaces(pExpanded)
                let pTrimLead = String(pExpanded.dropFirst(pSpaces))
                let pTrim = pTrimLead.trimmingCharacters(in: .whitespaces)

                if pTrim.isEmpty {
                    break
                }
                if isBlockOpenerLine(pTrimLead, leadingSpaces: pSpaces)
                    || matchListItem(pTrimLead) != nil {
                    break
                }
                if pSpaces < 4,
                   index + 1 < lines.count,
                   pTrim.contains("|"),
                   let alignCheck = parseTableDelimiterRow(lines[index + 1]),
                   splitTableCells(pTrim).count == alignCheck.count {
                    break
                }
                if pSpaces < 4, matchSetextUnderline(pTrim) != nil {
                    break
                }
                paragraphLines.append(stripHardBreakSuffix(pTrim))
                index += 1
            }
            if !paragraphLines.isEmpty {
                paragraphLines[0] = stripHardBreakSuffix(paragraphLines[0])
            }
            blocks.append(contentsOf: paragraphBlocks(
                from: paragraphLines.joined(separator: "\n"),
                nextId: &nextId,
                context: context
            ))
        }

        return blocks
    }

    /// The paragraph a text makes, with the pages and cards in it as blocks of their own.
    private static func paragraphBlocks(from text: String, nextId: inout Int, context: ParseContext) -> [MarkdownBlock] {
        let split = splitInlineEmbedBlocks(from: text, nextId: &nextId, context: context) { textChunk, id in
            .paragraph(id: id, inlines: parseInlines(textChunk, referenceLinks: context.referenceLinks))
        }
        return text.utf8.contains(0x3C) ? split.compactMap(trimmingHTMLBreaks) : split
    }

    /// Detects if an inline paragraph or list item contains embedded `<agent-embed ...>` or `<plugin-card ...>`
    /// tags (even without surrounding blank lines) and promotes them into first-class sibling blocks.
    private static func splitInlineEmbedBlocks(
        from text: String,
        nextId: inout Int,
        context: ParseContext,
        makeTextBlock: (String, Int) -> MarkdownBlock
    ) -> [MarkdownBlock] {
        // Fast-path: 99%+ of paragraphs/list items contain no `<` at all — skip allocating a
        // full `text.lowercased()` copy on every Markdown block.
        let hasCustomEmbedTag: Bool = {
            guard text.utf8.contains(0x3C) else { return false }
            return text.range(of: "<agent-embed", options: .caseInsensitive) != nil
                || text.range(of: "<plugin-card", options: .caseInsensitive) != nil
                || text.range(of: "<credential-card", options: .caseInsensitive) != nil
        }()
        guard hasCustomEmbedTag else {
            let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { return [] }
            return [makeTextBlock(text, allocateId(&nextId))]
        }

        let chars = Array(text)
        var result: [MarkdownBlock] = []
        var cursor = 0
        var emittedPrimary = false

        func appendText(upTo end: Int) {
            let chunk = String(chars[cursor..<end]).trimmingCharacters(in: .whitespacesAndNewlines)
            guard !chunk.isEmpty else { return }
            let block: MarkdownBlock = emittedPrimary
                ? .paragraph(id: allocateId(&nextId), inlines: parseInlines(chunk, referenceLinks: context.referenceLinks))
                : makeTextBlock(chunk, allocateId(&nextId))
            result.append(block)
            emittedPrimary = true
        }

        for card in findCards(in: chars) {
            appendText(upTo: card.range.lowerBound)
            result.append(
                cardBlock(card.tagName, attributes: card.attributes, isIncomplete: card.isIncomplete, id: allocateId(&nextId))
            )
            cursor = card.range.upperBound
        }
        appendText(upTo: chars.count)

        return result
    }

    private static func isBlockOpenerLine(_ trimmedLead: String, leadingSpaces: Int) -> Bool {
        let trimmed = trimmedLead.trimmingCharacters(in: .whitespaces)
        if trimmed.isEmpty { return false }
        if matchCodeFenceOpening(trimmedLead) != nil { return true }
        if trimmed.hasPrefix("$$") || trimmed.hasPrefix("\\[") { return true }
        if leadingSpaces < 4 && matchATXHeading(trimmedLead) != nil { return true }
        if leadingSpaces < 4 && isThematicBreak(trimmed) { return true }
        if leadingSpaces < 4 && trimmedLead.hasPrefix(">") { return true }
        if trimmed.hasPrefix("<") {
            if trimmed.hasPrefix("<!--") { return true }
            guard let tag = leadingHTMLTag(trimmed) else { return false }
            if tag.isClosing { return htmlLineBreakingCloseTags.contains(tag.name) }
            return htmlBlockOpenerTags.contains(tag.name)
                || (tag.name == "img" && extractStandaloneHTMLImg(trimmed) != nil)
        }
        return matchStandaloneMarkdownImage(trimmed, referenceLinks: [:]) != nil
    }

    // MARK: - Inline Parsing

    public static func parseInlines(_ text: String) -> [MarkdownInline] {
        parseInlines(text, referenceLinks: [:])
    }

    private static func parseInlines(_ text: String, referenceLinks: [String: String]) -> [MarkdownInline] {
        guard !text.isEmpty else { return [] }
        let chars = Array(text)
        let context = InlineContext(referenceLinks: referenceLinks, lastCloses: lastCloses(in: chars))
        return coalesceTextNodes(parseInlineSlice(chars, start: 0, end: chars.count, context: context, depth: 0))
    }

    /// What every part of one text shares.
    private struct InlineContext {
        let referenceLinks: [String: String]
        /// Where each tag is closed for the last time. One that isn't closed any more needs no search to the end.
        let lastCloses: [String: Int]
    }

    private static func lastCloses(in chars: [Character]) -> [String: Int] {
        var closes: [String: Int] = [:]
        for start in chars.indices where chars[start] == "<" {
            guard let slash = chars[(start + 1)...].firstIndex(where: { !$0.isWhitespace }), chars[slash] == "/" else { continue }
            let name = chars[(slash + 1)...].drop(while: \.isWhitespace).prefix(while: isHTMLNameCharacter)
            closes[String(name).lowercased()] = start
        }
        return closes
    }

    private static func parseInlineSlice(
        _ chars: [Character],
        start: Int,
        end: Int,
        context: InlineContext,
        depth: Int
    ) -> [MarkdownInline] {
        let canNest = depth < deepestNesting
        var result: [MarkdownInline] = []
        var i = start
        /// Below the deepest level: where the closing mark of a dropped pair starts, and where the text goes on.
        var droppedCloses: [Int: Int] = [:]

        /// Goes on behind a pair of marks and returns what stands between them. `nil` below the deepest level: the marks
        /// go, and what stands between them is read here.
        func readInside(_ inside: Range<Int>, next: Int) -> [MarkdownInline]? {
            guard canNest else {
                droppedCloses[inside.upperBound] = next
                i = inside.lowerBound
                return nil
            }
            i = next
            return coalesceTextNodes(
                parseInlineSlice(chars, start: inside.lowerBound, end: inside.upperBound, context: context, depth: depth + 1)
            )
        }

        while i < end {
            if !canNest, let next = droppedCloses[i] {
                i = next
                continue
            }
            let ch = chars[i]

            // 1. Newline -> softBreak
            if ch == "\n" {
                result.append(.softBreak)
                i += 1
                continue
            }

            // 2. Backslash escape (`\*`, `\_`, `\$`, `\[`, etc.) or `\( ... \)` inline math
            if ch == "\\" && i + 1 < end {
                let nextCh = chars[i + 1]
                if nextCh == "(" {
                    if let closeIdx = findSequence(chars, target: ["\\", ")"], from: i + 2, end: end, stopAtNewline: true) {
                        let latex = String(chars[(i + 2)..<closeIdx]).trimmingCharacters(in: .whitespaces)
                        if !latex.isEmpty {
                            result.append(.inlineMath(latex))
                            i = closeIdx + 2
                            continue
                        }
                    }
                }
                if asciiPunctuation.contains(nextCh) {
                    result.append(.text(String(nextCh)))
                    i += 2
                    continue
                }
            }

            // 3. Inline code span (1+ backticks, highest precedence — no HTML/entity decoding inside!)
            if ch == "`" {
                var tickCount = 0
                while i + tickCount < end && chars[i + tickCount] == "`" {
                    tickCount += 1
                }
                let contentStart = i + tickCount
                if let closeStart = findExactBacktickRun(chars, length: tickCount, from: contentStart, end: end) {
                    var codeStr = String(chars[contentStart..<closeStart])
                        .replacingOccurrences(of: "\n", with: " ")
                    if codeStr.count >= 2 && codeStr.first == " " && codeStr.last == " " && !codeStr.allSatisfy({ $0 == " " }) {
                        codeStr.removeFirst()
                        codeStr.removeLast()
                    }
                    result.append(.code(codeStr))
                    i = closeStart + tickCount
                    continue
                } else {
                    result.append(.text(String(repeating: "`", count: tickCount)))
                    i = contentStart
                    continue
                }
            }

            // 4. Inline HTML, Comments, Autolinks `<https://...>` (safely preserves generics like `Array<String>`!)
            if ch == "<" {
                if let htmlResult = parseInlineHTMLOrAutolink(chars, at: i, end: end, context: context, depth: depth) {
                    result.append(contentsOf: htmlResult.nodes)
                    i = htmlResult.nextIndex
                    continue
                }
            }

            // 5. HTML Entity (`&amp;`, `&lt;`, `&rarr;`, `&#123;`, `&#x2713;`)
            if ch == "&", let entity = decodeHTMLEntity(chars, at: i, end: end) {
                result.append(.text(entity.decoded))
                i = entity.nextIndex
                continue
            }

            // 6. Footnote Reference (`[^1]`)
            if ch == "[", i + 2 < end, chars[i + 1] == "^",
               let closeIdx = findSimpleBracketClose(chars, from: i + 2, end: end) {
                let label = String(chars[(i + 2)..<closeIdx]).trimmingCharacters(in: .whitespaces)
                if !label.isEmpty && !label.contains(where: \.isWhitespace) {
                    result.append(.footnoteRef(label))
                    i = closeIdx + 1
                    continue
                }
            }

            // 7. Image `![alt](src)` or Link `[label](destination)` or Reference Link `[label][ref]`
            if ch == "[" || (ch == "!" && i + 1 < end && chars[i + 1] == "[") {
                let isImage = (ch == "!")
                let openBracket = isImage ? i + 1 : i
                if let closeBracket = findMatchingBracket(chars, openAt: openBracket, end: end) {
                    // 7a. Inline destination `[label](dest)` or `![alt](dest)`
                    if closeBracket + 1 < end,
                       chars[closeBracket + 1] == "(",
                       let parsedDest = parseLinkDestination(chars, openParenAt: closeBracket + 1, end: end) {
                        if isImage {
                            let altText = String(chars[(openBracket + 1)..<closeBracket])
                            result.append(.inlineImage(alt: altText, src: parsedDest.destination))
                            i = parsedDest.nextIndex
                        } else if let labelNodes = readInside(openBracket + 1..<closeBracket, next: parsedDest.nextIndex) {
                            let effectiveLabel: [MarkdownInline] = labelNodes.isEmpty ? [.text(parsedDest.destination)] : labelNodes
                            result.append(.link(label: effectiveLabel, destination: parsedDest.destination))
                        }
                        continue
                    }

                    // 7b. Reference link `[label][ref]` or collapsed `[label][]`
                    if !isImage, !context.referenceLinks.isEmpty,
                       closeBracket + 1 < end, chars[closeBracket + 1] == "[",
                       let refClose = findMatchingBracket(chars, openAt: closeBracket + 1, end: end) {
                        let rawRef = String(chars[(closeBracket + 2)..<refClose]).trimmingCharacters(in: .whitespaces)
                        let fallbackKey = String(chars[(openBracket + 1)..<closeBracket]).trimmingCharacters(in: .whitespaces)
                        let lookupKey = (rawRef.isEmpty ? fallbackKey : rawRef).lowercased()
                        if let dest = context.referenceLinks[lookupKey] {
                            if let labelNodes = readInside(openBracket + 1..<closeBracket, next: refClose + 1) {
                                result.append(.link(label: labelNodes.isEmpty ? [.text(dest)] : labelNodes, destination: dest))
                            }
                            continue
                        }
                    }

                    // 7c. Shortcut reference link `[label]`
                    if !isImage, !context.referenceLinks.isEmpty {
                        let lookupKey = String(chars[(openBracket + 1)..<closeBracket]).trimmingCharacters(in: .whitespaces).lowercased()
                        if let dest = context.referenceLinks[lookupKey] {
                            if let labelNodes = readInside(openBracket + 1..<closeBracket, next: closeBracket + 1) {
                                result.append(.link(label: labelNodes.isEmpty ? [.text(dest)] : labelNodes, destination: dest))
                            }
                            continue
                        }
                    }
                }
            }

            // 8. Bare URL autolink (`https://...` or `http://...`)
            if (ch == "h" || ch == "H"),
               let bareURL = matchBareHTTPURL(chars, at: i, end: end) {
                result.append(.link(label: [.text(bareURL.url)], destination: bareURL.url))
                i = bareURL.nextIndex
                continue
            }

            // 9. Strikethrough (`~~...~~`)
            if ch == "~" && i + 1 < end && chars[i + 1] == "~" {
                let innerStart = i + 2
                if innerStart < end && !chars[innerStart].isWhitespace,
                   let closeIdx = findDelimiterOutsideCode(chars, delimiter: ["~", "~"], from: innerStart, end: end),
                   closeIdx > innerStart,
                   !chars[closeIdx - 1].isWhitespace {
                    if let inner = readInside(innerStart..<closeIdx, next: closeIdx + 2) {
                        result.append(.strikethrough(inner))
                    }
                    continue
                }
            }

            // 10. Inline Math `$...$` (Pandoc/GFM non-whitespace boundary rules)
            if ch == "$" && !(i + 1 < end && chars[i + 1] == "$") {
                let innerStart = i + 1
                let prevIsDigit = (i > start && chars[i - 1].isNumber)
                if !prevIsDigit && innerStart < end && !chars[innerStart].isWhitespace,
                   let closeIdx = findClosingInlineMathDollar(chars, from: innerStart, end: end) {
                    let afterCloseIsDigit = (closeIdx + 1 < end && chars[closeIdx + 1].isNumber)
                    if !afterCloseIsDigit {
                        let latex = String(chars[innerStart..<closeIdx])
                        result.append(.inlineMath(latex))
                        i = closeIdx + 1
                        continue
                    }
                }
            }

            // 11. Emphasis & Strong (`***`, `**`, `*`, `___`, `__`, `_`)
            if ch == "*" || ch == "_" {
                var runLen = 0
                while i + runLen < end && chars[i + runLen] == ch {
                    runLen += 1
                }
                let prevChar: Character? = i > start ? chars[i - 1] : nil
                let afterRunIdx = i + runLen
                let nextChar: Character? = afterRunIdx < end ? chars[afterRunIdx] : nil

                // GFM intraword underscore protection: `mock_language_server` stays literal text
                let intrawordBlocked = (ch == "_")
                    && (prevChar.map(isWordChar) == true)
                    && (nextChar.map(isWordChar) == true || (i + 1 < end && isWordChar(chars[i + 1])))

                if !intrawordBlocked {
                    if runLen >= 3,
                       afterRunIdx < end,
                       !chars[afterRunIdx].isWhitespace,
                       let closeIdx = findEmphasisClose(chars, marker: ch, count: 3, from: afterRunIdx, end: end) {
                        if let inner = readInside(afterRunIdx..<closeIdx, next: closeIdx + 3) {
                            result.append(.strong([.emphasis(inner)]))
                        }
                        continue
                    }

                    if runLen == 2,
                       afterRunIdx < end,
                       !chars[afterRunIdx].isWhitespace,
                       let closeIdx = findEmphasisClose(chars, marker: ch, count: 2, from: afterRunIdx, end: end) {
                        if let inner = readInside(afterRunIdx..<closeIdx, next: closeIdx + 2) {
                            result.append(.strong(inner))
                        }
                        continue
                    }

                    if runLen == 1,
                       afterRunIdx < end,
                       !chars[afterRunIdx].isWhitespace,
                       let closeIdx = findEmphasisClose(chars, marker: ch, count: 1, from: afterRunIdx, end: end) {
                        if let inner = readInside(afterRunIdx..<closeIdx, next: closeIdx + 1) {
                            result.append(.emphasis(inner))
                        }
                        continue
                    }
                }

                result.append(.text(String(repeating: String(ch), count: runLen)))
                i = afterRunIdx
                continue
            }

            // 12. Plain character
            result.append(.text(String(ch)))
            i += 1
        }

        return result
    }

    // MARK: - Inline HTML, Autolinks & Entities

    private static func parseInlineHTMLOrAutolink(
        _ chars: [Character],
        at start: Int,
        end: Int,
        context: InlineContext,
        depth: Int
    ) -> (nodes: [MarkdownInline], nextIndex: Int)? {
        // 1. Inline HTML comment `<!-- ... -->`
        if start + 4 <= end,
           chars[start + 1] == "!",
           chars[start + 2] == "-",
           chars[start + 3] == "-" {
            if let closeIdx = findSequence(chars, target: ["-", "-", ">"], from: start + 4, end: end, stopAtNewline: false) {
                return ([], closeIdx + 3)
            }
            return nil
        }

        // Find closing `>` respecting quoted attribute values
        guard let gtIdx = findTagClosingBracket(chars, openAt: start, end: end) else {
            return nil
        }
        let rawInside = String(chars[(start + 1)..<gtIdx]).trimmingCharacters(in: .whitespaces)
        guard !rawInside.isEmpty else { return nil }

        // 2. Autolink `<https://...>`, `<http://...>`, `<mailto:...>`
        let lowerInside = rawInside.lowercased()
        if !rawInside.contains(where: \.isWhitespace) {
            if lowerInside.hasPrefix("https://") || lowerInside.hasPrefix("http://") {
                return ([.link(label: [.text(rawInside)], destination: rawInside)], gtIdx + 1)
            }
            if lowerInside.hasPrefix("mailto:") {
                let label = String(rawInside.dropFirst("mailto:".count))
                return ([.link(label: [.text(label.isEmpty ? rawInside : label)], destination: rawInside)], gtIdx + 1)
            }
        }

        // 3. Closing tag (stray `</span>`, `</p>`, etc. — strip only if known; an unknown tag stays text)
        if rawInside.hasPrefix("/") {
            let tag = String(rawInside.dropFirst()).trimmingCharacters(in: .whitespaces).lowercased()
            if knownInlineHTMLTags.contains(tag) || knownBlockHTMLTags.contains(tag) || tag == mentionTag {
                return ([], gtIdx + 1)
            }
            return nil
        }

        // 4. Parse opening / self-closing tag name & attributes
        let isSelfClosing = rawInside.hasSuffix("/")
        let tagContent = isSelfClosing ? String(rawInside.dropLast()).trimmingCharacters(in: .whitespaces) : rawInside
        let (tagName, attrs) = parseTagNameAndAttributes(tagContent)
        let lowerTag = tagName.lowercased()
        guard !lowerTag.isEmpty else { return nil }

        // An unknown tag stays text: `Array<String>`, `Result<T, Error>`, `<my-widget>`.
        let isKnownInline = knownInlineHTMLTags.contains(lowerTag)
        let isKnownBlock = knownBlockHTMLTags.contains(lowerTag)
        guard isKnownInline || isKnownBlock || lowerTag == mentionTag else {
            return nil
        }

        let isClosedLater = context.lastCloses[lowerTag].map { $0 > gtIdx } ?? false

        // Void / self-closing tags
        if lowerTag == "br" {
            return ([.softBreak], gtIdx + 1)
        }
        if lowerTag == "wbr" {
            return ([], gtIdx + 1)
        }
        if lowerTag == "img" {
            let src = attrs["src"] ?? ""
            let alt = attrs["alt"] ?? attrs["title"] ?? ""
            guard !src.isEmpty else { return ([], gtIdx + 1) }
            return ([.inlineImage(alt: alt, src: src)], gtIdx + 1)
        }
        if lowerTag == mentionTag {
            let bodyStart = gtIdx + 1
            let closeRange = isSelfClosing || !isClosedLater ? nil : findClosingHTMLTag(chars, tagName: lowerTag, from: bodyStart, end: end)
            let innerText = closeRange.map { decodeEntitiesInString(String(chars[bodyStart..<$0.openStart])).trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
            let nextIdx = closeRange?.afterClose ?? (gtIdx + 1)
            let rawHandle = attrs["data-handle"]?.trimmingCharacters(in: .whitespacesAndNewlines)
                ?? attrs["handle"]?.trimmingCharacters(in: .whitespacesAndNewlines)
                ?? (innerText.isEmpty ? nil : innerText)
            guard let rawHandle, !rawHandle.isEmpty else {
                return ([], nextIdx)
            }
            let cleanHandle = rawHandle.hasPrefix("@") ? String(rawHandle.dropFirst()) : rawHandle
            let rawAttr = attrs["data-raw"]?.trimmingCharacters(in: .whitespacesAndNewlines)
            let resolvedRaw = (rawAttr?.isEmpty == false) ? rawAttr : (innerText.isEmpty ? nil : innerText)
            return ([.chatMention(handle: cleanHandle, raw: resolvedRaw)], nextIdx)
        }
        if isSelfClosing {
            return ([], gtIdx + 1)
        }

        // Below the deepest level the tag goes and its inside is read in place. Its closing tag goes like any stray one.
        if depth >= deepestNesting, !literalInlineHTMLTags.contains(lowerTag) {
            return ([], gtIdx + 1)
        }

        // Paired inline tags: find matching `</tagName>`
        let bodyStart = gtIdx + 1
        if isClosedLater, let closeRange = findClosingHTMLTag(chars, tagName: lowerTag, from: bodyStart, end: end) {
            let innerText = String(chars[bodyStart..<closeRange.openStart])
            let nextIdx = closeRange.afterClose

            switch lowerTag {
            case "b", "strong":
                let children = coalesceTextNodes(parseInlineSlice(chars, start: bodyStart, end: closeRange.openStart, context: context, depth: depth + 1))
                return ([.strong(children)], nextIdx)
            case "i", "em", "cite", "var":
                let children = coalesceTextNodes(parseInlineSlice(chars, start: bodyStart, end: closeRange.openStart, context: context, depth: depth + 1))
                return ([.emphasis(children)], nextIdx)
            case "s", "del", "strike":
                let children = coalesceTextNodes(parseInlineSlice(chars, start: bodyStart, end: closeRange.openStart, context: context, depth: depth + 1))
                return ([.strikethrough(children)], nextIdx)
            case "u", "ins":
                let children = coalesceTextNodes(parseInlineSlice(chars, start: bodyStart, end: closeRange.openStart, context: context, depth: depth + 1))
                return ([.underline(children)], nextIdx)
            case "mark":
                let children = coalesceTextNodes(parseInlineSlice(chars, start: bodyStart, end: closeRange.openStart, context: context, depth: depth + 1))
                return ([.highlight(children)], nextIdx)
            case "code", "samp":
                return ([.code(decodeEntitiesInString(innerText))], nextIdx)
            case "kbd", "sup", "sub":
                // These nodes hold plain text; tags inside them (`<sup><a href>1</a></sup>`) give only their words.
                let plain = depth < deepestNesting && innerText.utf8.contains(0x3C)
                    ? parseInlineSlice(chars, start: bodyStart, end: closeRange.openStart, context: context, depth: depth + 1)
                        .map(\.plainText).joined()
                    : decodeEntitiesInString(innerText)
                if lowerTag == "kbd" { return ([.keyboardKey(plain)], nextIdx) }
                return ([lowerTag == "sup" ? .superscript(plain) : .subscriptText(plain)], nextIdx)
            case "a":
                let dest = attrs["href"] ?? ""
                let labelChildren = coalesceTextNodes(parseInlineSlice(chars, start: bodyStart, end: closeRange.openStart, context: context, depth: depth + 1))
                if !dest.isEmpty {
                    return ([.link(label: labelChildren.isEmpty ? [.text(dest)] : labelChildren, destination: dest)], nextIdx)
                }
                return (labelChildren, nextIdx)
            default:
                // `<span>`, `<small>`, `<abbr>`, `<q>`, or custom wrapper tags -> cleanly preserve inner content
                let children = coalesceTextNodes(parseInlineSlice(chars, start: bodyStart, end: closeRange.openStart, context: context, depth: depth + 1))
                return (children, nextIdx)
            }
        }

        // Unclosed known tag (e.g. `<span>` mid-stream) -> strip opening tag cleanly
        return ([], gtIdx + 1)
    }

    private static func findTagClosingBracket<C: Collection>(
        _ chars: C,
        openAt: C.Index,
        end: C.Index
    ) -> C.Index? where C.Element == Character {
        var i = chars.index(after: openAt)
        var activeQuote: Character? = nil
        while i < end {
            let ch = chars[i]
            if let q = activeQuote {
                if ch == q { activeQuote = nil }
            } else {
                if ch == "\"" || ch == "'" {
                    activeQuote = ch
                } else if ch == ">" {
                    return i
                } else if ch == "<" {
                    return nil
                }
            }
            chars.formIndex(after: &i)
        }
        return nil
    }

    private static func findClosingHTMLTag(
        _ chars: [Character],
        tagName: String,
        from: Int,
        end: Int
    ) -> (openStart: Int, afterClose: Int)? {
        let lowerTarget = tagName.lowercased()
        var i = from
        var depth = 1

        while i < end {
            if chars[i] == "<", let gtIdx = findTagClosingBracket(chars, openAt: i, end: end) {
                let inside = String(chars[(i + 1)..<gtIdx]).trimmingCharacters(in: .whitespaces)
                if inside.hasPrefix("/") {
                    let closeName = String(inside.dropFirst()).trimmingCharacters(in: .whitespaces).lowercased()
                    if closeName == lowerTarget {
                        depth -= 1
                        if depth == 0 {
                            return (i, gtIdx + 1)
                        }
                    }
                } else if !inside.hasSuffix("/") {
                    let (openName, _) = parseTagNameAndAttributes(inside)
                    if openName.lowercased() == lowerTarget {
                        depth += 1
                    }
                }
                i = gtIdx + 1
                continue
            }
            i += 1
        }
        return nil
    }

    private static let namedHTMLEntities: [String: String] = [
        "amp": "&",
        "lt": "<",
        "gt": ">",
        "quot": "\"",
        "apos": "'",
        "nbsp": "\u{00A0}",
        "mdash": "—",
        "ndash": "–",
        "hellip": "…",
        "rarr": "→",
        "larr": "←",
        "harr": "↔",
        "rArr": "⇒",
        "lArr": "⇐",
        "times": "×",
        "divide": "÷",
        "plusmn": "±",
        "le": "≤",
        "ge": "≥",
        "ne": "≠",
        "approx": "≈",
        "infin": "∞",
        "copy": "©",
        "reg": "®",
        "trade": "™",
        "bull": "•",
        "middot": "·",
        "check": "✓",
        "cross": "✗",
    ]

    private static func decodeHTMLEntity(_ chars: [Character], at start: Int, end: Int) -> (decoded: String, nextIndex: Int)? {
        guard chars[start] == "&" else { return nil }
        let limit = min(end, start + 14)
        var semiIdx: Int? = nil
        var i = start + 1
        while i < limit {
            let ch = chars[i]
            if ch == ";" {
                semiIdx = i
                break
            }
            if ch.isWhitespace || ch == "&" || ch == "<" {
                return nil
            }
            i += 1
        }
        guard let semi = semiIdx, semi > start + 1 else { return nil }
        let token = String(chars[(start + 1)..<semi])
        if token.hasPrefix("#") {
            let numPart = String(token.dropFirst())
            let codePoint: UInt32?
            if numPart.hasPrefix("x") || numPart.hasPrefix("X") {
                codePoint = UInt32(numPart.dropFirst(), radix: 16)
            } else {
                codePoint = UInt32(numPart, radix: 10)
            }
            if let cp = codePoint, let scalar = Unicode.Scalar(cp) {
                return (String(scalar), semi + 1)
            }
            return nil
        }
        if let mapped = namedHTMLEntities[token] ?? namedHTMLEntities[token.lowercased()] {
            return (mapped, semi + 1)
        }
        return nil
    }

    private static func decodeEntitiesInString(_ text: String) -> String {
        guard text.contains("&") else { return text }
        let chars = Array(text)
        var out = ""
        var i = 0
        while i < chars.count {
            if chars[i] == "&", let decoded = decodeHTMLEntity(chars, at: i, end: chars.count) {
                out.append(decoded.decoded)
                i = decoded.nextIndex
            } else {
                out.append(chars[i])
                i += 1
            }
        }
        return out
    }

    // MARK: - Antigravity Custom Tag & HTML Block Helpers

    private static func hasCaseInsensitivePrefix(_ text: String, _ prefix: String) -> Bool {
        guard text.count >= prefix.count else { return false }
        let startMatch = text.prefix(prefix.count).lowercased() == prefix.lowercased()
        guard startMatch else { return false }
        if text.count == prefix.count { return true }
        let nextCh = text[text.index(text.startIndex, offsetBy: prefix.count)]
        return nextCh.isWhitespace || nextCh == ">" || nextCh == "/"
    }

    private static func parseTagNameAndAttributes(_ rawTagContent: String) -> (name: String, attributes: [String: String]) {
        let chars = Array(rawTagContent)
        var i = 0
        while i < chars.count && chars[i].isWhitespace { i += 1 }
        let nameStart = i
        while i < chars.count && !chars[i].isWhitespace && chars[i] != "/" && chars[i] != ">" {
            i += 1
        }
        let tagName = String(chars[nameStart..<i])
        var attrs: [String: String] = [:]

        while i < chars.count {
            while i < chars.count && (chars[i].isWhitespace || chars[i] == "/") { i += 1 }
            guard i < chars.count else { break }
            let keyStart = i
            while i < chars.count && !chars[i].isWhitespace && chars[i] != "=" && chars[i] != "/" && chars[i] != ">" {
                i += 1
            }
            let key = String(chars[keyStart..<i]).lowercased()
            guard !key.isEmpty else {
                i += 1
                continue
            }
            while i < chars.count && chars[i].isWhitespace { i += 1 }
            if i < chars.count && chars[i] == "=" {
                i += 1
                while i < chars.count && chars[i].isWhitespace { i += 1 }
                if i < chars.count && (chars[i] == "\"" || chars[i] == "'") {
                    let quote = chars[i]
                    i += 1
                    let valStart = i
                    while i < chars.count && chars[i] != quote {
                        i += 1
                    }
                    let val = decodeEntitiesInString(String(chars[valStart..<i]))
                    attrs[key] = val
                    if i < chars.count { i += 1 }
                } else {
                    let valStart = i
                    while i < chars.count && !chars[i].isWhitespace && chars[i] != ">" && chars[i] != "/" {
                        i += 1
                    }
                    attrs[key] = decodeEntitiesInString(String(chars[valStart..<i]))
                }
            } else {
                attrs[key] = "true"
            }
        }

        return (tagName, attrs)
    }

    private static func consumeCustomElementBlock(
        lines: [String],
        startIndex: Int,
        tagName: String
    ) -> (attributes: [String: String], nextIndex: Int, isIncomplete: Bool, trailingRemainder: String) {
        let lowerClose = "</\(tagName.lowercased())>"
        var combined = ""
        var idx = startIndex
        var foundOpenEnd = false
        var isSelfClosing = false
        var foundCloseTag = false

        while idx < lines.count {
            if !combined.isEmpty { combined.append("\n") }
            combined.append(lines[idx])
            idx += 1

            let chars = Array(combined)
            if !foundOpenEnd, let openStart = chars.firstIndex(of: "<"),
               let gtIdx = findTagClosingBracket(chars, openAt: openStart, end: chars.count) {
                foundOpenEnd = true
                let openInner = String(chars[(openStart + 1)..<gtIdx]).trimmingCharacters(in: .whitespaces)
                if openInner.hasSuffix("/") {
                    isSelfClosing = true
                    break
                }
                let afterOpen = String(chars[(gtIdx + 1)...])
                if afterOpen.lowercased().contains(lowerClose) {
                    foundCloseTag = true
                    break
                }
            } else if foundOpenEnd {
                if combined.lowercased().contains(lowerClose) {
                    foundCloseTag = true
                    break
                }
            }
            // Prevent runaway scan if an unclosed custom tag appears mid-document before a blank line
            if foundOpenEnd && idx < lines.count && lines[idx].trimmingCharacters(in: .whitespaces).isEmpty {
                break
            }
        }

        let chars = Array(combined)
        guard let openStart = chars.firstIndex(of: "<") else {
            return ([:], idx, true, "")
        }

        if let gtIdx = findTagClosingBracket(chars, openAt: openStart, end: chars.count) {
            let rawTag = String(chars[(openStart + 1)..<gtIdx]).trimmingCharacters(in: .whitespaces)
            let cleanedTag = rawTag.hasSuffix("/") ? String(rawTag.dropLast()).trimmingCharacters(in: .whitespaces) : rawTag
            let (_, attrs) = parseTagNameAndAttributes(cleanedTag)

            var remainder = ""
            if isSelfClosing {
                remainder = String(chars[(gtIdx + 1)...]).trimmingCharacters(in: .whitespacesAndNewlines)
            } else if foundCloseTag, let closeRange = combined.range(of: lowerClose, options: .caseInsensitive) {
                remainder = String(combined[closeRange.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
            }
            let hasSrc = !(attrs["src"] ?? attrs["href"] ?? attrs["url"] ?? "").isEmpty
            let incomplete = !isSelfClosing && !foundCloseTag && idx == lines.count && !hasSrc
            return (attrs, idx, incomplete, remainder)
        } else {
            // Streaming mid-tag (`<agent-embed src="file:///...` without `>` yet)
            let partial = String(chars[(openStart + 1)...])
            let (_, attrs) = parseTagNameAndAttributes(partial)
            return (attrs, idx, true, "")
        }
    }

    /// Reads the comments and cards at the start of a line that follow each other, in one pass however many there are.
    /// `rest` is what stands behind the last one.
    private static func consumeLeadingCards(_ line: String, nextId: inout Int) -> (blocks: [MarkdownBlock], rest: String) {
        let chars = Array(line)
        var rest = chars[...]
        var blocks: [MarkdownBlock] = []

        while true {
            if rest.starts(with: "<!--") {
                let close = findSequence(chars, target: ["-", "-", ">"], from: rest.startIndex, end: rest.endIndex, stopAtNewline: false)
                rest = trimming(rest[(close.map { $0 + 3 } ?? rest.endIndex)...], .whitespaces)
            } else if let tagName = cardTag(in: rest) {
                let end = endOfCard(chars, tagName: tagName, start: rest.startIndex, end: rest.endIndex) ?? rest.endIndex
                let card = consumeCustomElementBlock(lines: [String(rest[..<end])], startIndex: 0, tagName: tagName)
                blocks.append(
                    cardBlock(tagName, attributes: card.attributes, isIncomplete: card.isIncomplete, id: allocateId(&nextId))
                )
                // The card leaves something behind only if its closing tag also stands in one of its attributes.
                rest = trimming(rest[(end - card.trailingRemainder.count)...], .whitespacesAndNewlines)
            } else {
                return (blocks, String(rest))
            }
        }
    }

    private static func trimming(_ slice: ArraySlice<Character>, _ set: CharacterSet) -> ArraySlice<Character> {
        func isTrimmed(_ ch: Character) -> Bool { ch.unicodeScalars.allSatisfy(set.contains) }
        let head = slice.drop(while: isTrimmed)
        return head.dropLast(head.reversed().prefix(while: isTrimmed).count)
    }

    /// Finds the cards inside a text in one pass. In a code span `` `<agent-embed>` `` stays code.
    private static func findCards(
        in chars: [Character]
    ) -> [(tagName: String, range: Range<Int>, attributes: [String: String], isIncomplete: Bool)] {
        var cards: [(tagName: String, range: Range<Int>, attributes: [String: String], isIncomplete: Bool)] = []
        // Cards that aren't closed any more: they need no search to the end each time.
        var neverClosed: Set<String> = []
        var i = 0

        while i < chars.count {
            if chars[i] == "`" {
                var ticks = 0
                while i + ticks < chars.count && chars[i + ticks] == "`" { ticks += 1 }
                i = findExactBacktickRun(chars, length: ticks, from: i + ticks, end: chars.count) ?? i
                i += ticks
                continue
            }
            guard let tagName = cardTag(in: chars[i...]) else {
                i += 1
                continue
            }
            guard let gtIdx = findTagClosingBracket(chars, openAt: i, end: chars.count) else {
                // Unclosed streaming tag at end of paragraph
                let (_, attrs) = parseTagNameAndAttributes(String(chars[(i + 1)...]))
                cards.append((tagName, i..<chars.count, attrs, true))
                break
            }
            let inside = String(chars[(i + 1)..<gtIdx]).trimmingCharacters(in: .whitespaces)
            let isSelfClosing = inside.hasSuffix("/")
            let cleaned = isSelfClosing ? String(inside.dropLast()).trimmingCharacters(in: .whitespaces) : inside
            var end = gtIdx + 1
            if !isSelfClosing, !neverClosed.contains(tagName) {
                if let afterClose = endOfClosingTag(chars, tagName: tagName, from: end, end: chars.count) {
                    end = afterClose
                } else {
                    neverClosed.insert(tagName)
                }
            }
            cards.append((tagName, i..<end, parseTagNameAndAttributes(cleaned).attributes, false))
            i = end
        }
        return cards
    }

    /// The name of the card that a text starts with. Looks no further than the name.
    private static func cardTag(in text: ArraySlice<Character>) -> String? {
        guard text.first == "<" else { return nil }
        return cardTags.first { hasCaseInsensitivePrefix(String(text.prefix($0.count + 2)), "<\($0)") }
    }

    /// Where the card that opens at `start` ends: behind its `/>` or its closing tag. `nil` if it has neither.
    private static func endOfCard(_ chars: [Character], tagName: String, start: Int, end: Int) -> Int? {
        guard let gtIdx = findTagClosingBracket(chars, openAt: start, end: end) else { return nil }
        let inside = String(chars[(start + 1)..<gtIdx]).trimmingCharacters(in: .whitespaces)
        return inside.hasSuffix("/") ? gtIdx + 1 : endOfClosingTag(chars, tagName: tagName, from: gtIdx + 1, end: end)
    }

    private static func endOfClosingTag(_ chars: [Character], tagName: String, from: Int, end: Int) -> Int? {
        let close = "</\(tagName)>"
        let length = close.count
        var i = from
        while i + length <= end {
            if chars[i] == "<", String(chars[i..<(i + length)]).lowercased() == close { return i + length }
            i += 1
        }
        return nil
    }

    private static func cardBlock(
        _ tagName: String,
        attributes: [String: String],
        isIncomplete: Bool,
        id: Int
    ) -> MarkdownBlock {
        switch tagName {
        case "plugin-card":
            let catalogId = attributes["catalog-id"] ?? attributes["catalogid"] ?? attributes["id"] ?? "plugin"
            return .pluginCard(id: id, catalogId: catalogId, title: attributes["title"] ?? attributes["name"])
        case "credential-card":
            return .credentialCard(id: id, data: makeCredentialCardData(from: attributes))
        default:
            let src = attributes["src"] ?? attributes["href"] ?? attributes["url"] ?? ""
            return .agentEmbed(
                id: id,
                src: src,
                title: attributes["title"] ?? attributes["alt"] ?? attributes["label"],
                kind: MarkdownEmbedKind.detect(from: src),
                attributes: attributes,
                isStreamingIncomplete: isIncomplete
            )
        }
    }

    private static func consumeDetailsBlock(
        lines: [String],
        startIndex: Int
    ) -> (summaryText: String, innerMarkdown: String, isOpen: Bool, nextIndex: Int, remainder: String)? {
        let region = consumeHTMLTagRegion(lines: lines, startIndex: startIndex, tagName: "details", skipsFences: true)
        // While its `>` still arrives the tag is text. Without this its inside would be itself, forever.
        let chars = Array(region.rawHTML)
        guard let openStart = chars.firstIndex(of: "<"),
              let gtIdx = findTagClosingBracket(chars, openAt: openStart, end: chars.count) else {
            return nil
        }
        let tagInside = String(chars[(openStart + 1)..<gtIdx])
        let (_, attrs) = parseTagNameAndAttributes(tagInside)
        let isOpen = (attrs["open"] != nil)
        var inner = String(chars[(gtIdx + 1)...])
        if region.isClosed { inner = droppingClosingTag(inner, tagName: "details") }

        var summaryText = ""
        // Only the fold's own summary: one that belongs to a fold inside it comes after that fold's `<details`.
        let firstNested = inner.range(of: "<details", options: .caseInsensitive)?.lowerBound ?? inner.endIndex
        if let sumOpen = inner.range(of: "<summary", options: .caseInsensitive), sumOpen.lowerBound < firstNested {
            let afterSum = inner[sumOpen.lowerBound...]
            if let gt = afterSum.firstIndex(of: ">") {
                let contentStart = afterSum.index(after: gt)
                if let sumClose = afterSum.range(of: "</summary>", options: .caseInsensitive) {
                    summaryText = collapseHTMLWhitespace(afterSum[contentStart..<sumClose.lowerBound])
                    inner.removeSubrange(sumOpen.lowerBound..<sumClose.upperBound)
                } else {
                    // Still arriving: its first line is the name.
                    let lineEnd = afterSum[contentStart...].firstIndex(of: "\n") ?? afterSum.endIndex
                    summaryText = collapseHTMLWhitespace(afterSum[contentStart..<lineEnd])
                    inner.removeSubrange(sumOpen.lowerBound..<lineEnd)
                }
            }
        }

        return (
            summaryText,
            inner.trimmingCharacters(in: .whitespacesAndNewlines),
            isOpen,
            region.nextIndex,
            region.remainder
        )
    }

    private static func hasWholeOpeningTag(_ rawHTML: String) -> Bool {
        guard let openStart = rawHTML.firstIndex(of: "<") else { return false }
        return findTagClosingBracket(rawHTML, openAt: openStart, end: rawHTML.endIndex) != nil
    }

    /// Takes the quote and fold tags out of lines that start with one. What stood between two tags is a block of its own.
    private static func droppingNestingTags(_ lines: [String]) -> [String] {
        var kept: [String] = []
        var activeFence: (char: Character, length: Int)?
        for line in lines {
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if let fence = activeFence {
                if isClosingCodeFence(trimmed, fenceChar: fence.char, minLength: fence.length) { activeFence = nil }
                kept.append(line)
                continue
            }
            if let fence = matchCodeFenceOpening(trimmed) {
                activeFence = (fence.char, fence.length)
                kept.append(line)
                continue
            }
            let chars = Array(trimmed)
            guard nestingTagEnd(chars, at: 0) != nil else {
                kept.append(line)
                continue
            }
            var pieceStart = 0
            var i = 0
            while i < chars.count {
                if let tagEnd = nestingTagEnd(chars, at: i) {
                    kept.append(String(chars[pieceStart..<i]))
                    kept.append("")
                    pieceStart = tagEnd
                    i = tagEnd
                } else if chars[i] == "`" {
                    let ticks = chars[i...].prefix { $0 == "`" }.count
                    let close = findExactBacktickRun(chars, length: ticks, from: i + ticks, end: chars.count)
                    i = (close ?? i) + ticks
                } else {
                    i += 1
                }
            }
            kept.append(String(chars[pieceStart...]))
        }
        return kept
    }

    /// Index after the quote or fold tag that starts at `start`, `nil` when something else does.
    private static func nestingTagEnd(_ chars: [Character], at start: Int) -> Int? {
        guard start < chars.count, chars[start] == "<",
              let gtIdx = findTagClosingBracket(chars, openAt: start, end: chars.count) else {
            return nil
        }
        let name = chars[(start + 1)..<gtIdx].drop { $0 == "/" }.prefix { $0.isLetter }
        return nestingBlockTags.contains(String(name).lowercased()) ? gtIdx + 1 : nil
    }

    private static func droppingQuoteMarks(_ line: String) -> String {
        String(line.drop { $0 == ">" || $0 == " " })
    }

    /// Lines from an opening tag to its matching closing tag (nested ones counted), or to the end while it still arrives.
    /// - Parameter skipsFences: the region holds Markdown, so a tag inside a code fence doesn't count.
    private static func consumeHTMLTagRegion(
        lines: [String],
        startIndex: Int,
        tagName: String,
        skipsFences: Bool = false
    ) -> (rawHTML: String, nextIndex: Int, remainder: String, isClosed: Bool) {
        var collected: [String] = []
        var idx = startIndex
        var depth = 0
        var fence: (char: Character, length: Int)?

        while idx < lines.count {
            let line = lines[idx]
            idx += 1
            if skipsFences {
                let trimmed = line.trimmingCharacters(in: .whitespaces)
                if let open = fence {
                    if isClosingCodeFence(trimmed, fenceChar: open.char, minLength: open.length) { fence = nil }
                    collected.append(line)
                    continue
                }
                if let opening = matchCodeFenceOpening(trimmed) {
                    fence = (opening.char, opening.length)
                    collected.append(line)
                    continue
                }
            }
            if let end = endOfHTMLTagRegion(in: line[...], tagName: tagName, depth: &depth) {
                collected.append(String(line[..<end]))
                let remainder = line[end...].trimmingCharacters(in: .whitespaces)
                return (collected.joined(separator: "\n"), idx, remainder, true)
            }
            collected.append(line)
        }
        return (collected.joined(separator: "\n"), idx, "", false)
    }

    /// Walks the tags of one line and returns the index after the closing tag that brings `depth` back to zero.
    private static func endOfHTMLTagRegion(in line: Substring, tagName: String, depth: inout Int) -> String.Index? {
        guard line.utf8.contains(0x3C) else { return nil }
        var cursor = line.startIndex
        while let lt = line[cursor...].firstIndex(of: "<") {
            var nameStart = line.index(after: lt)
            cursor = nameStart
            let isClosing = nameStart < line.endIndex && line[nameStart] == "/"
            if isClosing { nameStart = line.index(after: nameStart) }
            let nameEnd = line[nameStart...].firstIndex { !isHTMLNameCharacter($0) } ?? line.endIndex
            guard line[nameStart..<nameEnd].lowercased() == tagName else { continue }
            cursor = nameEnd
            if !isClosing {
                depth += 1
                continue
            }
            depth -= 1
            if depth <= 0 {
                guard let gt = line[nameEnd...].firstIndex(of: ">") else { return line.endIndex }
                return line.index(after: gt)
            }
        }
        return nil
    }

    private static func isHTMLNameCharacter(_ ch: Character) -> Bool {
        ch.isASCII && (ch.isLetter || ch.isNumber || ch == "-")
    }

    /// Name of the tag a line starts with, lowercased. `nil` when the line starts with something else.
    private static func leadingHTMLTag<S: StringProtocol>(_ trimmed: S) -> (name: String, isClosing: Bool)? {
        guard trimmed.utf8.first == 0x3C else { return nil }
        var rest = trimmed.dropFirst()
        let isClosing = rest.first == "/"
        if isClosing { rest = rest.dropFirst() }
        let name = rest.prefix(while: isHTMLNameCharacter)
        guard let first = name.first, first.isLetter else { return nil }
        if let next = rest.dropFirst(name.count).first, !(next.isWhitespace || next == ">" || next == "/") { return nil }
        return (name.lowercased(), isClosing)
    }

    /// Cuts what stands behind a closing tag into one line for each block that is whole. A page written on a single line
    /// would otherwise be copied again for every block in it.
    private static func linePerBlock(_ text: String) -> [String] {
        var pieces: [String] = []
        var rest = text[...]
        while let tag = leadingHTMLTag(rest), knownBlockHTMLTags.contains(tag.name) {
            let end: String.Index
            if tag.isClosing || tag.name == "hr" || htmlWrapperTags.contains(tag.name) {
                guard let gt = findTagClosingBracket(rest, openAt: rest.startIndex, end: rest.endIndex) else { break }
                end = rest.index(after: gt)
            } else {
                guard blocksReadWhole.contains(tag.name) else { break }
                var depth = 0
                guard let close = endOfHTMLTagRegion(in: rest, tagName: tag.name, depth: &depth) else { break }
                end = close
            }
            pieces.append(String(rest[..<end]))
            rest = rest[end...].drop(while: { $0 == " " || $0 == "\t" })
        }
        if !rest.isEmpty { pieces.append(String(rest)) }
        return pieces
    }

    /// What follows the tag a line starts with. `nil` while that tag has no `>` yet.
    private static func textAfterLeadingTag(_ trimmed: String) -> String? {
        guard let gt = findTagClosingBracket(trimmed, openAt: trimmed.startIndex, end: trimmed.endIndex) else { return nil }
        return trimmed[trimmed.index(after: gt)...].trimmingCharacters(in: .whitespaces)
    }

    /// `<p>` and `<h1>`..`<h6>`: text up to the closing tag. An unclosed one ends at a blank line or the next block.
    private static func consumeHTMLTextBlock(
        lines: [String],
        startIndex: Int,
        tagName: String
    ) -> (text: String, nextIndex: Int, remainder: String)? {
        guard let opened = textAfterLeadingTag(lines[startIndex].trimmingCharacters(in: .whitespaces)) else { return nil }
        let closeToken = "</\(tagName)>"
        var collected: [String] = []
        var line = opened
        var idx = startIndex + 1
        while true {
            if let close = line.range(of: closeToken, options: .caseInsensitive) {
                collected.append(String(line[..<close.lowerBound]))
                let remainder = line[close.upperBound...].trimmingCharacters(in: .whitespaces)
                return (collapseHTMLWhitespace(collected.joined(separator: " ")), idx, remainder)
            }
            collected.append(line)
            guard idx < lines.count else { break }
            line = lines[idx].trimmingCharacters(in: .whitespaces)
            // Its own closing tag alone on a line ends it above; any other block opener ends it here.
            if line.isEmpty { break }
            if line.range(of: closeToken, options: [.caseInsensitive, .anchored]) == nil,
               isBlockOpenerLine(line, leadingSpaces: 0) {
                break
            }
            idx += 1
        }
        return (collapseHTMLWhitespace(collected.joined(separator: " ")), idx, "")
    }

    /// A line break in HTML source is a space; `<br>` is the line break.
    private static func collapseHTMLWhitespace<S: StringProtocol>(_ text: S) -> String {
        text.split(whereSeparator: { $0 == " " || $0 == "\n" || $0 == "\t" }).joined(separator: " ")
    }

    /// Drops the line breaks that a removed tag leaves at the ends of a paragraph, and the paragraph if nothing else is in it.
    private static func trimmingHTMLBreaks(_ block: MarkdownBlock) -> MarkdownBlock? {
        guard case .paragraph(let id, let inlines) = block else { return block }
        func isBreak(_ node: MarkdownInline) -> Bool {
            switch node {
            case .softBreak: return true
            case .text(let text): return text.allSatisfy(\.isWhitespace)
            default: return false
            }
        }
        var trimmed = inlines[...]
        while let first = trimmed.first, isBreak(first) { trimmed.removeFirst() }
        while let last = trimmed.last, isBreak(last) { trimmed.removeLast() }
        guard !trimmed.isEmpty else { return nil }
        return .paragraph(id: id, inlines: Array(trimmed))
    }

    private static func parseCarouselSlides(
        _ rawBody: String,
        nextId: inout Int,
        context: ParseContext,
        depth: Int
    ) -> [[MarkdownBlock]] {
        let lines = rawBody.components(separatedBy: "\n")
        var slideBuffers: [[String]] = [[]]
        var activeNestedFence: (char: Character, length: Int)? = nil

        for line in lines {
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if let fence = activeNestedFence {
                slideBuffers[slideBuffers.count - 1].append(line)
                if isClosingCodeFence(trimmed, fenceChar: fence.char, minLength: fence.length) {
                    activeNestedFence = nil
                }
                continue
            }
            if let fence = matchCodeFenceOpening(trimmed) {
                activeNestedFence = (fence.char, fence.length)
                slideBuffers[slideBuffers.count - 1].append(line)
                continue
            }
            let lowerCompact = trimmed.lowercased().replacingOccurrences(of: " ", with: "")
            if lowerCompact == "<!--slide-->" {
                slideBuffers.append([])
            } else {
                slideBuffers[slideBuffers.count - 1].append(line)
            }
        }

        var slides: [[MarkdownBlock]] = []
        for buf in slideBuffers {
            let slideRaw = buf.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
            guard !slideRaw.isEmpty else { continue }
            let slideBlocks = parseBlocks(from: slideRaw, nextId: &nextId, context: context, depth: depth)
            if !slideBlocks.isEmpty {
                slides.append(slideBlocks)
            }
        }
        return slides
    }

    private static func parseHTMLTable(
        _ rawHTML: String,
        referenceLinks: [String: String]
    ) -> (headers: [[MarkdownInline]], alignments: [MarkdownTableAlignment], rows: [[[MarkdownInline]]])? {
        let trMatches = extractAllTagBodies(in: rawHTML, tagName: "tr")
        guard !trMatches.isEmpty else { return nil }

        var headers: [[MarkdownInline]] = []
        var alignments: [MarkdownTableAlignment] = []
        var rows: [[[MarkdownInline]]] = []

        for trBody in trMatches {
            // Row heads (`<th>` in the body) stay in their place.
            let cells = extractTagBodies(in: trBody, tagNames: ["th", "td"])
            guard !cells.isEmpty else { continue }
            let parsedRow = cells.map { parseInlines(collapseHTMLWhitespace($0.body), referenceLinks: referenceLinks) }
            if headers.isEmpty {
                headers = parsedRow
                alignments = cells.map { htmlCellAlignment($0.attributes) }
            } else {
                rows.append(parsedRow)
            }
        }

        guard !headers.isEmpty else { return nil }
        let colCount = headers.count
        let normalizedRows: [[[MarkdownInline]]] = rows.map { row in
            if row.count < colCount {
                return row + Array(repeating: [], count: colCount - row.count)
            }
            return Array(row.prefix(colCount))
        }
        return (headers, alignments, normalizedRows)
    }

    private static func htmlCellAlignment(_ attributes: [String: String]) -> MarkdownTableAlignment {
        var value = attributes["align"]?.lowercased() ?? ""
        if value.isEmpty, let style = attributes["style"]?.lowercased(),
           let property = style.range(of: "text-align:") {
            value = style[property.upperBound...].prefix { $0 != ";" }.trimmingCharacters(in: .whitespaces)
        }
        switch value {
        case "right", "end": return .trailing
        case "center": return .center
        case "left", "start": return .leading
        default: return .automatic
        }
    }

    private static func extractAllTagBodies(in html: String, tagName: String) -> [String] {
        extractTagBodies(in: html, tagNames: [tagName.lowercased()]).map(\.body)
    }

    private static func extractTagBodies(
        in html: String,
        tagNames: Set<String>
    ) -> [(attributes: [String: String], body: String)] {
        var results: [(attributes: [String: String], body: String)] = []
        let chars = Array(html)
        var i = 0

        while i < chars.count {
            if chars[i] == "<", let gt = findTagClosingBracket(chars, openAt: i, end: chars.count) {
                let inside = String(chars[(i + 1)..<gt]).trimmingCharacters(in: .whitespaces)
                if !inside.hasPrefix("/") && !inside.hasSuffix("/") {
                    let (name, attributes) = parseTagNameAndAttributes(inside)
                    let target = name.lowercased()
                    if tagNames.contains(target),
                       let close = findClosingHTMLTag(chars, tagName: target, from: gt + 1, end: chars.count) {
                        results.append((attributes, String(chars[(gt + 1)..<close.openStart])))
                        i = close.afterClose
                        continue
                    }
                }
                i = gt + 1
                continue
            }
            i += 1
        }
        return results
    }

    private static func extractPreCodeBlock(_ rawHTML: String, isClosed: Bool) -> (language: String?, code: String) {
        var inner = stripOuterHTMLTag(rawHTML, tagName: "pre", isClosed: isClosed)
        var lang: String? = nil
        let trimmed = inner.trimmingCharacters(in: .whitespacesAndNewlines)
        if hasCaseInsensitivePrefix(trimmed, "<code") {
            let chars = Array(trimmed)
            if let gt = findTagClosingBracket(chars, openAt: 0, end: chars.count) {
                let (_, attrs) = parseTagNameAndAttributes(String(chars[1..<gt]))
                if let cls = attrs["class"] {
                    for part in cls.split(whereSeparator: \.isWhitespace) {
                        if part.hasPrefix("language-") {
                            lang = String(part.dropFirst("language-".count))
                        } else if part.hasPrefix("lang-") {
                            lang = String(part.dropFirst("lang-".count))
                        }
                    }
                }
                inner = droppingClosingTag(String(chars[(gt + 1)...]), tagName: "code", before: "</pre")
            }
        }
        return (lang, decodeEntitiesInString(inner))
    }

    // MARK: - Figures

    /// A piece of a figure: a picture with its caption, or lines that are read like any others.
    private struct FigurePart {
        var picture: (alt: String, src: String, title: String?)?
        var caption: String?
        var lines: [String] = []
    }

    /// The pictures of a `<figure>`, each with its caption. Whatever else it holds is kept as ordinary blocks in its
    /// place, whether the figure is closed or not: no text goes when `</figure>` arrives, and none waits for it.
    /// Same rules as `parseHtmlFigure` in `AntigravityMarkdownParser.kt`.
    private static func parseHTMLFigure(
        _ rawHTML: String,
        nextId: inout Int,
        context: ParseContext,
        depth: Int
    ) -> [MarkdownBlock] {
        guard let open = rawHTML.firstIndex(of: "<"),
              let gt = findTagClosingBracket(rawHTML, openAt: open, end: rawHTML.endIndex) else { return [] }
        let inner = rawHTML[rawHTML.index(after: gt)...].components(separatedBy: "\n")
        let lines = linePerFigureTag(droppingArrivingTag(inner).joined(separator: "\n"))

        var parts: [FigurePart] = []
        /// The last picture, while it has no caption.
        var bare: Int?
        /// The caption that came before its picture.
        var waiting: Int?
        var text: [String] = []
        func flushText() {
            if !text.isEmpty { parts.append(FigurePart(lines: text)) }
            text = []
        }

        var index = 0
        while index < lines.count {
            let trimmed = lines[index].trimmingCharacters(in: .whitespaces)
            if let fence = matchCodeFenceOpening(trimmed) {
                let end = endOfFence(lines, from: index, fence: (fence.char, fence.length))
                text.append(contentsOf: lines[index..<end])
                index = end
                continue
            }
            guard let tag = leadingHTMLTag(trimmed) else {
                text.append(lines[index])
                index += 1
                continue
            }
            /// A line that starts with a picture may be the head of a pipe table.
            let isAlone = textAfterLeadingTag(trimmed)?.isEmpty == true
            if !tag.isClosing, figureRegionTags.contains(tag.name) {
                let end = consumeHTMLTagRegion(lines: lines, startIndex: index, tagName: tag.name, skipsFences: true).nextIndex
                text.append(contentsOf: lines[index..<end])
                index = end
            } else if tag.name == "img", let picture = extractStandaloneHTMLImg(trimmed) {
                flushText()
                parts.append(FigurePart(picture: picture))
                if let above = waiting {
                    parts[parts.count - 1].caption = parts[above].caption
                    parts[above].lines = []
                    waiting = nil
                } else {
                    bare = parts.count - 1
                }
                index += 1
            } else if tag.name == "figcaption", !tag.isClosing, isAlone {
                flushText()
                let caption = captionLines(lines, from: index + 1)
                let words = captionWords(caption.lines, context: context)
                if words.isEmpty || bare == nil {
                    parts.append(FigurePart(caption: words, lines: caption.lines))
                    if !words.isEmpty, waiting == nil { waiting = parts.count - 1 }
                } else if let picture = bare {
                    parts[picture].caption = words
                    bare = nil
                }
                index = caption.nextIndex
            } else {
                let isMark = ["picture", "source"].contains(tag.name) || (tag.isClosing && ["figure", "figcaption"].contains(tag.name))
                if !isMark || !isAlone { text.append(lines[index]) }
                index += 1
            }
        }
        flushText()

        var blocks: [MarkdownBlock] = []
        for part in parts {
            if let picture = part.picture {
                let title = part.caption ?? picture.title
                blocks.append(.image(id: allocateId(&nextId), alt: picture.alt, src: picture.src, title: title))
            } else {
                let source = part.lines.joined(separator: "\n")
                blocks.append(contentsOf: parseBlocks(from: source, nextId: &nextId, context: context, depth: depth + 1))
            }
        }
        return blocks
    }

    /// The lines of the caption that starts at `start`, up to its close. One that is still open ends like a paragraph: at
    /// a blank line, a picture or the next block.
    private static func captionLines(_ lines: [String], from start: Int) -> (lines: [String], nextIndex: Int) {
        for index in start..<lines.count {
            guard let tag = leadingHTMLTag(lines[index].trimmingCharacters(in: .whitespaces)),
                  tag.name == "figcaption" || tag.name == "figure" else { continue }
            guard tag.name == "figcaption", tag.isClosing else { break }
            return (Array(lines[start..<index]), index + 1)
        }
        var end = start
        var hasWords = false
        while end < lines.count {
            let trimmed = lines[end].trimmingCharacters(in: .whitespaces)
            if trimmed.isEmpty {
                if hasWords { break }
            } else if let tag = leadingHTMLTag(trimmed), figurePictureTags.contains(tag.name) || knownBlockHTMLTags.contains(tag.name) {
                guard isPlainWrapper(tag.name) else { break }
            } else if matchCodeFenceOpening(trimmed) != nil {
                break
            } else {
                hasWords = true
            }
            end += 1
        }
        return (Array(lines[start..<end]), end)
    }

    private static func captionWords(_ lines: [String], context: ParseContext) -> String {
        let words = lines.map { $0.trimmingCharacters(in: .whitespaces) }.filter { line in
            leadingHTMLTag(line).map { !isPlainWrapper($0.name) } ?? !line.isEmpty
        }
        return parseInlines(words.joined(separator: " "), referenceLinks: context.referenceLinks)
            .map(\.plainText).joined()
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func isPlainWrapper(_ name: String) -> Bool {
        name == "p" || htmlWrapperTags.contains(name)
    }

    private static func endOfFence(_ lines: [String], from start: Int, fence: (char: Character, length: Int)) -> Int {
        let close = lines[(start + 1)...].firstIndex {
            isClosingCodeFence($0.trimmingCharacters(in: .whitespaces), fenceChar: fence.char, minLength: fence.length)
        }
        return close.map { $0 + 1 } ?? lines.count
    }

    /// Puts the pictures, captions, wrappers and blocks of a figure on lines of their own, as `isolateBlockTags` in
    /// `MarkdownHtml.kt` does. A fence, a `<pre>`, a pipe table, a quote mark and a list item keep their lines.
    private static func linePerFigureTag(_ text: String) -> [String] {
        let chars = Array(text)
        let closes = lastCloses(in: chars)
        var lines: [String] = []
        var fence: (char: Character, length: Int)?
        var isInPre = false
        var isInTable = false
        var next = 0

        while next < chars.count {
            var piece = next
            var i = next
            var end = chars[next...].firstIndex(of: "\n") ?? chars.count
            next = end + 1
            let line = String(chars[piece..<end])
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if let open = fence {
                if isClosingCodeFence(trimmed, fenceChar: open.char, minLength: open.length) { fence = nil }
                lines.append(line)
                continue
            }
            let startsWithTag = leadingHTMLTag(trimmed).map { knownBlockHTMLTags.contains($0.name) } ?? false
            if !isInPre {
                if let opening = matchCodeFenceOpening(trimmed) {
                    fence = (opening.char, opening.length)
                    lines.append(line)
                    continue
                }
                if startsWithTag || !trimmed.contains("|") {
                    isInTable = false
                } else if !isInTable, next < chars.count {
                    isInTable = parseTableDelimiterRow(String(chars[next...].prefix { $0 != "\n" })) != nil
                }
                if isInTable || trimmed.hasPrefix(">") || matchListItem(trimmed) != nil {
                    lines.append(line)
                    continue
                }
            }
            guard trimmed.contains("<") else {
                lines.append(line)
                continue
            }

            while i < end {
                if chars[i] == "`", !isInPre {
                    let ticks = chars[i..<end].prefix { $0 == "`" }.count
                    let close = findExactBacktickRun(chars, length: ticks, from: i + ticks, end: end)
                    i = (close ?? i) + ticks
                    continue
                }
                guard chars[i] == "<" else {
                    i += 1
                    continue
                }
                if !isInPre, chars[i...].starts(with: "<!--") {
                    // It may go on over the next lines.
                    let close = findSequence(chars, target: ["-", "-", ">"], from: i + 4, end: chars.count, stopAtNewline: false)
                    i = close.map { $0 + 3 } ?? chars.count
                } else {
                    let isClosing = i + 1 < chars.count && chars[i + 1] == "/"
                    let name = String(chars[(i + (isClosing ? 2 : 1))...].prefix(while: isHTMLNameCharacter)).lowercased()
                    guard isInPre ? isClosing && name == "pre" : figureLineTags.contains(name),
                          let gt = findTagClosingBracket(chars, openAt: i, end: chars.count),
                          gt < end || !hasBlankLine(chars[end..<gt]) else {
                        i += 1
                        continue
                    }
                    // In a sentence only a tag that is closed later means a block: "use <table> for that" is a sentence.
                    let isAlone = isInPre || startsWithTag || figurePictureTags.contains(name) || name == "hr"
                        || chars[piece..<i].allSatisfy(\.isWhitespace)
                    guard isAlone || (!htmlWrapperTags.contains(name) && (isClosing || (closes[name] ?? 0) > i)) else {
                        i = gt + 1
                        continue
                    }
                    if !isInPre {
                        let before = String(chars[piece..<i])
                        if !before.allSatisfy(\.isWhitespace) { lines.append(before) }
                        piece = i
                    }
                    isInPre = name == "pre" && !isClosing
                    if !isInPre {
                        lines.append(String(chars[piece...gt]))
                        piece = gt + 1
                    }
                    i = gt + 1
                }
                if i > end {
                    end = chars[i...].firstIndex(of: "\n") ?? chars.count
                    next = end + 1
                }
            }
            if piece < end { lines.append(String(chars[piece..<end])) }
        }
        return lines
    }

    private static func hasBlankLine(_ chars: ArraySlice<Character>) -> Bool {
        var isBlank = false
        for ch in chars {
            if ch == "\n" {
                if isBlank { return true }
                isBlank = true
            } else if !ch.isWhitespace {
                isBlank = false
            }
        }
        return false
    }

    /// Takes the tag away that is still being written at the end of a figure, so `<figcap` doesn't show under a picture for
    /// a moment. Only a tag: `a <` and `Array<S` are text.
    private static func droppingArrivingTag(_ lines: [String]) -> [String] {
        var row = lines.count - 1
        while row >= 0, !lines[row].contains("<") {
            if lines[row].allSatisfy(\.isWhitespace) { return lines }
            row -= 1
        }
        guard row >= 0, let lt = lines[row].lastIndex(of: "<") else { return lines }
        let before = lines[row][..<lt]
        let tag = ([String(lines[row][lt...])] + lines[(row + 1)...]).joined(separator: "\n").dropFirst()
        guard !tag.contains(">") else { return lines }
        let isClosing = tag.first == "/"
        let content = tag.dropFirst(isClosing ? 1 : 0)
        let name = content.prefix(while: isHTMLNameCharacter).lowercased()
        let known = knownInlineHTMLTags.union(knownBlockHTMLTags).union(figurePictureTags).filter { !$0.contains("-") }
        if let after = content.dropFirst(name.count).first {
            guard !isClosing, known.contains(name), after.isWhitespace || after == "/" else { return lines }
        } else {
            guard known.contains(where: { $0.hasPrefix(name) }) else { return lines }
        }
        // Behind a word it is a tag once it closes one or has a value.
        let lead = before.trimmingCharacters(in: .whitespaces)
        guard isClosing || lead.isEmpty || lead.hasSuffix(">") || content.contains("=") else { return lines }

        // In code it is code.
        func last(_ tag: String) -> Int {
            lines[..<row].lastIndex { $0.range(of: tag, options: .caseInsensitive) != nil } ?? -1
        }
        if last("<pre") > last("</pre") { return lines }
        var index = 0
        while index < row {
            if let fence = matchCodeFenceOpening(lines[index].trimmingCharacters(in: .whitespaces)) {
                index = endOfFence(lines, from: index, fence: (fence.char, fence.length))
                if index > row { return lines }
            } else {
                index += 1
            }
        }
        return Array(lines[..<row]) + [String(before)]
    }

    private static func extractStandaloneHTMLImg(_ trimmed: String) -> (alt: String, src: String, title: String?)? {
        let chars = Array(trimmed)
        guard chars.first == "<",
              let gt = findTagClosingBracket(chars, openAt: 0, end: chars.count),
              gt == chars.count - 1 else {
            return nil
        }
        let inside = String(chars[1..<gt]).trimmingCharacters(in: .whitespaces)
        let cleaned = inside.hasSuffix("/") ? String(inside.dropLast()).trimmingCharacters(in: .whitespaces) : inside
        let (name, attrs) = parseTagNameAndAttributes(cleaned)
        guard name.lowercased() == "img", let src = attrs["src"], !src.isEmpty else { return nil }
        return (attrs["alt"] ?? "", src, attrs["title"])
    }

    private static func matchStandaloneMarkdownImage(
        _ trimmed: String,
        referenceLinks: [String: String]
    ) -> (alt: String, src: String, title: String?)? {
        guard trimmed.hasPrefix("![") else { return nil }
        let chars = Array(trimmed)
        guard let closeBracket = findMatchingBracket(chars, openAt: 1, end: chars.count) else { return nil }
        let alt = String(chars[2..<closeBracket])
        if closeBracket + 1 < chars.count,
           chars[closeBracket + 1] == "(",
           let dest = parseLinkDestination(chars, openParenAt: closeBracket + 1, end: chars.count),
           dest.nextIndex == chars.count {
            return (alt, dest.destination, nil)
        }
        if !referenceLinks.isEmpty,
           closeBracket + 1 < chars.count,
           chars[closeBracket + 1] == "[",
           let refClose = findMatchingBracket(chars, openAt: closeBracket + 1, end: chars.count),
           refClose == chars.count - 1 {
            let key = String(chars[(closeBracket + 2)..<refClose]).trimmingCharacters(in: .whitespaces).lowercased()
            if let src = referenceLinks[key.isEmpty ? alt.lowercased() : key] {
                return (alt, src, nil)
            }
        }
        return nil
    }

    /// Items of a `<ul>` / `<ol>` in one pass, nested lists as deeper levels. A missing `</li>` is fine, so a list shows
    /// while it still arrives.
    private static func parseHTMLListItems(
        _ rawHTML: String
    ) -> [(indentLevel: Int, marker: MarkdownListMarker, text: String)] {
        struct Level {
            let isOrdered: Bool
            var nextNumber: Int
            var item: Int?
        }
        var items: [(indentLevel: Int, marker: MarkdownListMarker, text: String)] = []
        var levels: [Level] = []
        let chars = Array(rawHTML)
        var i = 0

        func append(_ text: String) {
            guard let level = levels.last, let item = level.item else { return }
            items[item].text += text
        }

        while i < chars.count {
            guard chars[i] == "<", let gt = findTagClosingBracket(chars, openAt: i, end: chars.count) else {
                append(String(chars[i]))
                i += 1
                continue
            }
            let inside = String(chars[(i + 1)..<gt]).trimmingCharacters(in: .whitespaces)
            let isClosing = inside.hasPrefix("/")
            let (rawName, attributes) = parseTagNameAndAttributes(isClosing ? String(inside.dropFirst()) : inside)
            let raw = String(chars[i...gt])
            i = gt + 1
            switch rawName.lowercased() {
            case "ul", "ol":
                if isClosing {
                    if levels.count > 1 { levels.removeLast() }
                } else {
                    let start = attributes["start"].flatMap { Int($0) } ?? 1
                    levels.append(Level(isOrdered: rawName.lowercased() == "ol", nextNumber: start, item: nil))
                }
            case "li":
                guard var level = levels.popLast() else { continue }
                if isClosing {
                    level.item = nil
                } else {
                    items.append((
                        min(4, levels.count),
                        level.isOrdered ? .ordered(level.nextNumber) : .bullet,
                        ""
                    ))
                    level.nextNumber += 1
                    level.item = items.count - 1
                }
                levels.append(level)
            case "input" where attributes["type"]?.lowercased() == "checkbox":
                if let item = levels.last?.item {
                    items[item].marker = .task(checked: attributes["checked"] != nil)
                }
            case "p", "div":
                // Paragraphs of one item are lines of one item.
                if let item = levels.last?.item, !items[item].text.allSatisfy(\.isWhitespace) { append("<br>") }
            default:
                append(raw)
            }
        }

        return items.compactMap { item in
            var text = collapseHTMLWhitespace(item.text)
            while text.hasSuffix("<br>") { text = String(text.dropLast(4)).trimmingCharacters(in: .whitespaces) }
            text = text.replacingOccurrences(of: "<br><br>", with: "<br>")
            return text.isEmpty ? nil : (item.indentLevel, item.marker, text)
        }
    }

    /// - Parameter isClosed: `false` while the tag's own close is missing. The last close then belongs to a tag inside.
    private static func stripOuterHTMLTag(_ rawHTML: String, tagName: String, isClosed: Bool) -> String {
        let trimmed = rawHTML.trimmingCharacters(in: .whitespacesAndNewlines)
        let chars = Array(trimmed)
        var inner = trimmed
        if chars.first == "<", let gt = findTagClosingBracket(chars, openAt: 0, end: chars.count) {
            inner = String(chars[(gt + 1)...])
        }
        return isClosed ? droppingClosingTag(inner, tagName: tagName) : inner
    }

    /// Takes the closing tag off the end of `text`, also while its `>` still arrives. One with text behind it closes
    /// something else and stays.
    /// - Parameter next: the tag that follows it and may be half there.
    private static func droppingClosingTag(_ text: String, tagName: String, before next: String = "") -> String {
        guard let close = text.range(of: "</\(tagName)", options: [.caseInsensitive, .backwards]) else { return text }
        let rest = text[close.upperBound...].drop { $0.isWhitespace || $0 == ">" }
        return next.hasPrefix(rest.lowercased()) ? String(text[..<close.lowerBound]) : text
    }

    private static func matchSetextUnderline(_ rawLine: String) -> Int? {
        let trimmed = rawLine.trimmingCharacters(in: .whitespaces)
        guard trimmed.count >= 3 else { return nil }
        if trimmed.allSatisfy({ $0 == "=" }) { return 1 }
        if trimmed.allSatisfy({ $0 == "-" }) { return 2 }
        return nil
    }

    // MARK: - Block Helpers

    private static func allocateId(_ counter: inout Int) -> Int {
        defer { counter += 1 }
        return counter
    }

    private static func expandLeadingTabs(_ line: String) -> String {
        var prefix = ""
        var idx = line.startIndex
        while idx < line.endIndex {
            let c = line[idx]
            if c == "\t" {
                prefix.append("    ")
                idx = line.index(after: idx)
            } else if c == " " {
                prefix.append(" ")
                idx = line.index(after: idx)
            } else {
                break
            }
        }
        return prefix + line[idx...]
    }

    private static func countLeadingSpaces(_ line: String) -> Int {
        var count = 0
        for ch in line {
            if ch == " " { count += 1 } else { break }
        }
        return count
    }

    private static func stripUpToLeadingSpaces(_ line: String, maxSpaces: Int) -> String {
        guard maxSpaces > 0 else { return line }
        var removed = 0
        var idx = line.startIndex
        while idx < line.endIndex && removed < maxSpaces && line[idx] == " " {
            removed += 1
            idx = line.index(after: idx)
        }
        return String(line[idx...])
    }

    private static func stripHardBreakSuffix(_ line: String) -> String {
        if line.hasSuffix("\\") && !line.hasSuffix("\\\\") {
            return String(line.dropLast())
        }
        return line
    }

    private static func matchCodeFenceOpening(_ trimmedLead: String) -> (char: Character, length: Int, language: String?)? {
        guard let first = trimmedLead.first, first == "`" || first == "~" else { return nil }
        var len = 0
        for ch in trimmedLead {
            if ch == first { len += 1 } else { break }
        }
        guard len >= 3 else { return nil }
        let info = String(trimmedLead.dropFirst(len)).trimmingCharacters(in: .whitespaces)
        if first == "`" && info.contains("`") {
            return nil
        }
        let langToken = info.split(whereSeparator: \.isWhitespace).first.map(String.init)
        return (first, len, (langToken?.isEmpty == false) ? langToken : nil)
    }

    private static func isClosingCodeFence(_ trimmed: String, fenceChar: Character, minLength: Int) -> Bool {
        guard trimmed.count >= minLength else { return false }
        var len = 0
        for ch in trimmed {
            if ch == fenceChar { len += 1 } else { return false }
        }
        return len >= minLength
    }

    private static func matchATXHeading(_ trimmedLead: String) -> (level: Int, content: String)? {
        guard trimmedLead.first == "#" else { return nil }
        var level = 0
        for ch in trimmedLead {
            if ch == "#" { level += 1 } else { break }
        }
        guard (1...6).contains(level) else { return nil }
        let rest = String(trimmedLead.dropFirst(level))
        guard rest.isEmpty || rest.first?.isWhitespace == true else { return nil }
        var cleaned = rest.trimmingCharacters(in: .whitespaces)
        while cleaned.last == "#" {
            let candidate = String(cleaned.dropLast())
            if candidate.isEmpty || candidate.last?.isWhitespace == true {
                cleaned = candidate.trimmingCharacters(in: .whitespaces)
            } else {
                break
            }
        }
        return (level, cleaned)
    }

    private static func isThematicBreak(_ trimmed: String) -> Bool {
        guard let first = trimmed.first, first == "-" || first == "*" || first == "_" else {
            return false
        }
        var markerCount = 0
        for ch in trimmed {
            if ch == first {
                markerCount += 1
            } else if ch == " " || ch == "\t" {
                continue
            } else {
                return false
            }
        }
        return markerCount >= 3
    }

    private static func matchListItem(_ trimmedLead: String) -> (marker: MarkdownListMarker, content: String)? {
        guard !trimmedLead.isEmpty else { return nil }
        let chars = Array(trimmedLead)

        if (chars[0] == "-" || chars[0] == "*" || chars[0] == "+"),
           chars.count >= 2,
           chars[1].isWhitespace {
            if isThematicBreak(trimmedLead.trimmingCharacters(in: .whitespaces)) {
                return nil
            }
            let afterBullet = String(chars.dropFirst(2)).trimmingCharacters(in: .whitespaces)
            if afterBullet.count >= 3 && afterBullet.hasPrefix("[") {
                let abChars = Array(afterBullet)
                if abChars.count >= 3 && abChars[2] == "]" && (abChars.count == 3 || abChars[3].isWhitespace) {
                    let box = abChars[1]
                    if box == " " || box == "x" || box == "X" || box == "/" {
                        let taskBody = abChars.count > 4
                            ? String(abChars.dropFirst(4)).trimmingCharacters(in: .whitespaces)
                            : ""
                        if box == "/" {
                            return (.taskInProgress, taskBody)
                        }
                        return (.task(checked: box != " "), taskBody)
                    }
                }
            }
            return (.bullet, afterBullet)
        }

        var digitCount = 0
        while digitCount < chars.count && digitCount < 9 && chars[digitCount].isASCII && chars[digitCount].isNumber {
            digitCount += 1
        }
        if digitCount > 0,
           digitCount + 1 < chars.count,
           (chars[digitCount] == "." || chars[digitCount] == ")"),
           chars[digitCount + 1].isWhitespace {
            let numberStr = String(chars[0..<digitCount])
            if let num = Int(numberStr) {
                let body = String(chars.dropFirst(digitCount + 2)).trimmingCharacters(in: .whitespaces)
                return (.ordered(num), body)
            }
        }

        return nil
    }

    private static func resolveListIndentLevel(spaces: Int, stack: inout [Int]) -> Int {
        if spaces <= 1 {
            stack = [0]
            return 0
        }
        if stack.isEmpty {
            stack = [0, spaces]
            return 1
        }
        while stack.count > 1 && stack[stack.count - 1] > spaces {
            stack.removeLast()
        }
        if let last = stack.last, spaces > last {
            stack.append(spaces)
        }
        return min(4, max(0, stack.count - 1))
    }

    private static func parseTableDelimiterRow(_ rawLine: String) -> [MarkdownTableAlignment]? {
        let trimmed = rawLine.trimmingCharacters(in: .whitespaces)
        guard trimmed.contains("|") && trimmed.contains("-") else { return nil }
        let cells = splitTableCells(trimmed)
        guard !cells.isEmpty else { return nil }

        var alignments: [MarkdownTableAlignment] = []
        for cell in cells {
            let c = cell.trimmingCharacters(in: .whitespaces)
            guard !c.isEmpty else { return nil }
            let startsColon = c.hasPrefix(":")
            let endsColon = c.hasSuffix(":")
            var core = c
            if startsColon { core.removeFirst() }
            if endsColon && !core.isEmpty { core.removeLast() }
            guard core.count >= 1 && core.allSatisfy({ $0 == "-" }) else {
                return nil
            }
            if startsColon && endsColon {
                alignments.append(.center)
            } else if endsColon {
                alignments.append(.trailing)
            } else {
                alignments.append(startsColon ? .leading : .automatic)
            }
        }
        return alignments
    }

    private static func splitTableCells(_ rawLine: String) -> [String] {
        var line = rawLine.trimmingCharacters(in: .whitespaces)
        if line.hasPrefix("|") {
            line.removeFirst()
        }
        if line.hasSuffix("|") && !line.hasSuffix("\\|") {
            line.removeLast()
        }

        let chars = Array(line)
        var cells: [String] = []
        var current = ""
        var i = 0
        var inCodeTicks = 0

        while i < chars.count {
            let ch = chars[i]
            if ch == "\\" && i + 1 < chars.count && inCodeTicks == 0 {
                if chars[i + 1] == "|" {
                    current.append("|")
                    i += 2
                    continue
                }
                current.append(ch)
                current.append(chars[i + 1])
                i += 2
                continue
            }
            if ch == "`" {
                var ticks = 0
                while i + ticks < chars.count && chars[i + ticks] == "`" {
                    ticks += 1
                }
                if inCodeTicks == 0 {
                    inCodeTicks = ticks
                } else if ticks == inCodeTicks {
                    inCodeTicks = 0
                }
                current.append(String(repeating: "`", count: ticks))
                i += ticks
                continue
            }
            if ch == "|" && inCodeTicks == 0 {
                cells.append(current.trimmingCharacters(in: .whitespaces))
                current = ""
                i += 1
                continue
            }
            current.append(ch)
            i += 1
        }
        cells.append(current.trimmingCharacters(in: .whitespaces))
        return cells
    }

    // MARK: - Inline Helpers

    private static func isWordChar(_ ch: Character) -> Bool {
        ch.isLetter || ch.isNumber
    }

    private static func coalesceTextNodes(_ nodes: [MarkdownInline]) -> [MarkdownInline] {
        var out: [MarkdownInline] = []
        for node in nodes {
            if case .text(let s) = node, let last = out.last, case .text(let prev) = last {
                out[out.count - 1] = .text(prev + s)
            } else {
                out.append(node)
            }
        }
        return out
    }

    private static func findExactBacktickRun(_ chars: [Character], length: Int, from: Int, end: Int) -> Int? {
        var i = from
        while i < end {
            if chars[i] == "`" {
                var count = 0
                while i + count < end && chars[i + count] == "`" {
                    count += 1
                }
                if count == length {
                    return i
                }
                i += count
            } else {
                i += 1
            }
        }
        return nil
    }

    private static func findSimpleBracketClose(_ chars: [Character], from: Int, end: Int) -> Int? {
        var i = from
        while i < end {
            if chars[i] == "]" { return i }
            if chars[i] == "[" || chars[i] == "\n" { return nil }
            i += 1
        }
        return nil
    }

    private static func findMatchingBracket(_ chars: [Character], openAt: Int, end: Int) -> Int? {
        var depth = 0
        var i = openAt
        while i < end {
            let ch = chars[i]
            if ch == "\n" { return nil }
            if ch == "\\" && i + 1 < end {
                i += 2
                continue
            }
            if ch == "`" {
                var ticks = 0
                while i + ticks < end && chars[i + ticks] == "`" { ticks += 1 }
                if let close = findExactBacktickRun(chars, length: ticks, from: i + ticks, end: end) {
                    i = close + ticks
                    continue
                }
                i += ticks
                continue
            }
            if ch == "[" {
                depth += 1
            } else if ch == "]" {
                depth -= 1
                if depth == 0 {
                    return i
                }
            }
            i += 1
        }
        return nil
    }

    private static func parseLinkDestination(
        _ chars: [Character],
        openParenAt: Int,
        end: Int
    ) -> (destination: String, nextIndex: Int)? {
        var i = openParenAt + 1
        while i < end && (chars[i] == " " || chars[i] == "\t") {
            i += 1
        }
        guard i < end else { return nil }

        if chars[i] == "<" {
            i += 1
            let destStart = i
            while i < end && chars[i] != ">" && chars[i] != "\n" {
                i += 1
            }
            guard i < end && chars[i] == ">" else { return nil }
            let dest = String(chars[destStart..<i])
            i += 1
            while i < end && chars[i] != ")" && chars[i] != "\n" {
                i += 1
            }
            guard i < end && chars[i] == ")" else { return nil }
            return (dest, i + 1)
        }

        let destStart = i
        var parenDepth = 0
        while i < end {
            let ch = chars[i]
            if ch == "\n" { return nil }
            if ch == "\\" && i + 1 < end {
                i += 2
                continue
            }
            if ch == "(" {
                parenDepth += 1
            } else if ch == ")" {
                if parenDepth == 0 {
                    var rawDest = String(chars[destStart..<i]).trimmingCharacters(in: .whitespaces)
                    if rawDest.hasSuffix("\""),
                       let quoteStart = rawDest.dropLast().lastIndex(of: "\""),
                       quoteStart > rawDest.startIndex {
                        let beforeQuote = rawDest[..<quoteStart]
                        if beforeQuote.last?.isWhitespace == true {
                            rawDest = beforeQuote.trimmingCharacters(in: .whitespaces)
                        }
                    }
                    return (rawDest, i + 1)
                }
                parenDepth -= 1
            }
            i += 1
        }
        return nil
    }

    private static func isASCIIAlphanumeric(_ ch: Character) -> Bool {
        guard let ascii = ch.asciiValue else { return false }
        return (ascii >= 0x30 && ascii <= 0x39)
            || (ascii >= 0x41 && ascii <= 0x5A)
            || (ascii >= 0x61 && ascii <= 0x7A)
    }

    private static func isBareHTTPURLChar(_ ch: Character) -> Bool {
        guard let ascii = ch.asciiValue else { return false }
        guard ascii > 0x20 && ascii < 0x7F else { return false }
        switch ascii {
        case 0x22, // "
             0x3C, // <
             0x3E, // >
             0x5C, // \
             0x5E, // ^
             0x60, // `
             0x7B, // {
             0x7C, // |
             0x7D: // }
            return false
        default:
            return true
        }
    }

    private static func matchBareHTTPURL(_ chars: [Character], at start: Int, end: Int) -> (url: String, nextIndex: Int)? {
        let remaining = end - start
        guard remaining >= 9 else { return nil }
        let prefix8 = String(chars[start..<min(end, start + 8)]).lowercased()
        let schemeLen: Int
        if prefix8.hasPrefix("https://") {
            schemeLen = 8
        } else if prefix8.hasPrefix("http://") {
            schemeLen = 7
        } else {
            return nil
        }

        if start > 0 {
            let prev = chars[start - 1]
            if isASCIIAlphanumeric(prev) || prev == "/" || prev == "(" || prev == "[" || prev == "<" {
                return nil
            }
        }

        let hostStart = start + schemeLen
        var i = hostStart
        while i < end && isBareHTTPURLChar(chars[i]) {
            i += 1
        }

        var openParens = 0
        var closeParens = 0
        var openBrackets = 0
        var closeBrackets = 0
        for idx in hostStart..<i {
            switch chars[idx] {
            case "(": openParens += 1
            case ")": closeParens += 1
            case "[": openBrackets += 1
            case "]": closeBrackets += 1
            default: break
            }
        }

        let trailingPunct: Set<Character> = Set(".,;:!?*_~'")
        while i > hostStart {
            let last = chars[i - 1]
            if trailingPunct.contains(last) {
                i -= 1
                continue
            }
            if last == ")" && closeParens > openParens {
                closeParens -= 1
                i -= 1
                continue
            }
            if last == "]" && closeBrackets > openBrackets {
                closeBrackets -= 1
                i -= 1
                continue
            }
            if openParens > 0 || openBrackets > 0 {
                var unmatchedParens: [Int] = []
                var unmatchedBrackets: [Int] = []
                for idx in hostStart..<i {
                    switch chars[idx] {
                    case "(": unmatchedParens.append(idx)
                    case ")": if !unmatchedParens.isEmpty { unmatchedParens.removeLast() }
                    case "[": unmatchedBrackets.append(idx)
                    case "]": if !unmatchedBrackets.isEmpty { unmatchedBrackets.removeLast() }
                    default: break
                    }
                }
                if let earliestUnmatched = [unmatchedParens.first, unmatchedBrackets.first].compactMap({ $0 }).min() {
                    for idx in earliestUnmatched..<i {
                        switch chars[idx] {
                        case "(": openParens -= 1
                        case ")": closeParens -= 1
                        case "[": openBrackets -= 1
                        case "]": closeBrackets -= 1
                        default: break
                        }
                    }
                    i = earliestUnmatched
                    continue
                }
            }
            break
        }

        guard i > hostStart else { return nil }
        var hostEnd = hostStart
        var inIPv6Bracket = false
        while hostEnd < i {
            let ch = chars[hostEnd]
            if ch == "[" && hostEnd == hostStart {
                inIPv6Bracket = true
                hostEnd += 1
                continue
            }
            if ch == "]" && inIPv6Bracket {
                hostEnd += 1
                break
            }
            if !inIPv6Bracket && (ch == "/" || ch == "?" || ch == "#" || ch == ":") {
                break
            }
            hostEnd += 1
        }
        let hostLen = hostEnd - hostStart
        guard hostLen >= 2 else { return nil }
        let firstHostChar = chars[hostStart]
        guard isASCIIAlphanumeric(firstHostChar) || (firstHostChar == "[" && chars[hostEnd - 1] == "]") else {
            return nil
        }
        var hasAlnum = false
        for idx in hostStart..<hostEnd {
            if isASCIIAlphanumeric(chars[idx]) {
                hasAlnum = true
                break
            }
        }
        guard hasAlnum else { return nil }
        return (String(chars[start..<i]), i)
    }

    private static func findSequence(
        _ chars: [Character],
        target: [Character],
        from: Int,
        end: Int,
        stopAtNewline: Bool
    ) -> Int? {
        guard !target.isEmpty && from + target.count <= end else { return nil }
        var i = from
        while i + target.count <= end {
            if stopAtNewline && chars[i] == "\n" { return nil }
            var matched = true
            for offset in 0..<target.count {
                if chars[i + offset] != target[offset] {
                    matched = false
                    break
                }
            }
            if matched { return i }
            i += 1
        }
        return nil
    }

    private static func findDelimiterOutsideCode(
        _ chars: [Character],
        delimiter: [Character],
        from: Int,
        end: Int
    ) -> Int? {
        var i = from
        while i + delimiter.count <= end {
            let ch = chars[i]
            if ch == "\\" && i + 1 < end {
                i += 2
                continue
            }
            if ch == "`" {
                var ticks = 0
                while i + ticks < end && chars[i + ticks] == "`" { ticks += 1 }
                if let close = findExactBacktickRun(chars, length: ticks, from: i + ticks, end: end) {
                    i = close + ticks
                    continue
                }
                i += ticks
                continue
            }
            if ch == "[",
               let closeBracket = findMatchingBracket(chars, openAt: i, end: end),
               closeBracket + 1 < end,
               chars[closeBracket + 1] == "(",
               let dest = parseLinkDestination(chars, openParenAt: closeBracket + 1, end: end) {
                i = dest.nextIndex
                continue
            }
            var matched = true
            for offset in 0..<delimiter.count {
                if chars[i + offset] != delimiter[offset] {
                    matched = false
                    break
                }
            }
            if matched {
                return i
            }
            i += 1
        }
        return nil
    }

    private static func findClosingInlineMathDollar(_ chars: [Character], from: Int, end: Int) -> Int? {
        var i = from
        while i < end {
            let ch = chars[i]
            if ch == "\n" || ch == "`" { return nil }
            if ch == "\\" && i + 1 < end {
                i += 2
                continue
            }
            if ch == "$" {
                if i > from && !chars[i - 1].isWhitespace {
                    return i
                }
                return nil
            }
            i += 1
        }
        return nil
    }

    private static func findEmphasisClose(
        _ chars: [Character],
        marker: Character,
        count: Int,
        from: Int,
        end: Int
    ) -> Int? {
        var i = from
        while i + count <= end {
            let ch = chars[i]
            if ch == "\\" && i + 1 < end {
                i += 2
                continue
            }
            if ch == "`" {
                var ticks = 0
                while i + ticks < end && chars[i + ticks] == "`" { ticks += 1 }
                if let close = findExactBacktickRun(chars, length: ticks, from: i + ticks, end: end) {
                    i = close + ticks
                    continue
                }
                i += ticks
                continue
            }
            if ch == "[",
               let closeBracket = findMatchingBracket(chars, openAt: i, end: end),
               closeBracket + 1 < end,
               chars[closeBracket + 1] == "(",
               let dest = parseLinkDestination(chars, openParenAt: closeBracket + 1, end: end) {
                i = dest.nextIndex
                continue
            }
            if ch == marker {
                var run = 0
                while i + run < end && chars[i + run] == marker {
                    run += 1
                }
                if run == count && i > from && !chars[i - 1].isWhitespace {
                    if marker == "_" {
                        let afterIdx = i + count
                        if afterIdx < end && isWordChar(chars[afterIdx]) {
                            i += run
                            continue
                        }
                    }
                    return i
                }
                if count == 2 && run == 3 && i > from && !chars[i - 1].isWhitespace {
                    return i + 1
                }
                i += run
                continue
            }
            i += 1
        }
        return nil
    }

    private static func makeCredentialCardData(from attrs: [String: String]) -> MarkdownCredentialCardData {
        func nonBlank(_ key: String) -> String? {
            guard let v = attrs[key]?.trimmingCharacters(in: .whitespacesAndNewlines), !v.isEmpty else {
                return nil
            }
            return v
        }
        return MarkdownCredentialCardData(
            kind: nonBlank("kind") ?? "credential",
            label: nonBlank("label"),
            pluginId: nonBlank("plugin-id"),
            envVar: nonBlank("env-var"),
            allowedHosts: nonBlank("allowed-hosts"),
            headerName: nonBlank("header-name"),
            headerPrefix: nonBlank("header-prefix"),
            location: nonBlank("location"),
            projectId: nonBlank("project-id"),
            reason: nonBlank("reason")
        )
    }
}
