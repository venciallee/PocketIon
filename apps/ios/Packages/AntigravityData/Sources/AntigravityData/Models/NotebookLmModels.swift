import Foundation

/// The five formats in the Sync to NotebookLM format menu (`v2-ds-notebooklm`, `v2-ds-notebooklm-notes`).
/// The first four are written by the agent (`isAiDistill == true`); `.quickClean` runs locally on the phone.
public enum NotebookLmFormat: String, ResilientStringEnum, CaseIterable, Identifiable {
    case studyNotes = "STUDY_NOTES"
    case summary = "SUMMARY"
    case document = "DOCUMENT"
    case blogPost = "BLOG_POST"
    case quickClean = "QUICK_CLEAN"

    public static var unknownFallback: NotebookLmFormat { .studyNotes }

    public var id: String { rawValue }

    public var isAiDistill: Bool {
        self != .quickClean
    }

    public static let aiFormats: [NotebookLmFormat] = [.studyNotes, .summary, .document, .blogPost]

    public func label(_ language: AppLanguage) -> String {
        switch self {
        case .studyNotes: return PocketIonWords.studyNotes(language)
        case .summary: return PocketIonWords.summaryFormat(language)
        case .document: return PocketIonWords.documentFormat(language)
        case .blogPost: return PocketIonWords.blogPost(language)
        case .quickClean: return PocketIonWords.quickClean(language)
        }
    }

    public func subtitle(_ language: AppLanguage) -> String {
        switch self {
        case .studyNotes: return PocketIonWords.studyNotesWhy(language)
        case .summary: return PocketIonWords.summaryWhy(language)
        case .document: return PocketIonWords.documentWhy(language)
        case .blogPost: return PocketIonWords.blogPostWhy(language)
        case .quickClean: return PocketIonWords.quickCleanWhy(language)
        }
    }

    public func distillingTarget(_ language: AppLanguage) -> String {
        switch language {
        case .zhHans: return label(language)
        case .english: return label(language).lowercased()
        }
    }
}

/// How Markdown files and pictures selected in the Artifacts list are sent.
public enum NotebookLmMarkdownImageMode: String, ResilientStringEnum, CaseIterable {
    case mergedIntoNote = "MERGED_INTO_NOTE"
    case separateSource = "SEPARATE_SOURCE"

    public static var unknownFallback: NotebookLmMarkdownImageMode { .mergedIntoNote }

    public func label(_ language: AppLanguage) -> String {
        switch self {
        case .mergedIntoNote: return PocketIonWords.intoTheNote(language)
        case .separateSource: return PocketIonWords.ownSource(language)
        }
    }
}

/// Scope selector shown when a conversation was synced before (`Only what's new` vs `All of it`).
public enum NotebookLmIncrementalScope: String, ResilientStringEnum, CaseIterable {
    case onlyNew = "ONLY_NEW"
    case allOfIt = "ALL_OF_IT"

    public static var unknownFallback: NotebookLmIncrementalScope { .onlyNew }

    public func label(_ language: AppLanguage) -> String {
        switch self {
        case .onlyNew: return PocketIonWords.onlyNew(language)
        case .allOfIt: return PocketIonWords.allOfIt(language)
        }
    }
}

/// Classification of a PocketIon artifact against Google's Gemini Notebook API v1 capabilities.
public enum NotebookLmArtifactDisposition: String, ResilientStringEnum {
    case markdownText = "MARKDOWN_TEXT"
    case image = "IMAGE"
    case directDocument = "DIRECT_DOCUMENT"
    case audio = "AUDIO"
    case webLink = "WEB_LINK"
    case convertHtmlToPdf = "CONVERT_HTML_TO_PDF"
    case convertSvgToPng = "CONVERT_SVG_TO_PNG"
    case convertNotebookToMarkdown = "CONVERT_NOTEBOOK_TO_MARKDOWN"
    case convertCodeToMarkdown = "CONVERT_CODE_TO_MARKDOWN"
    case unsupportedVideo = "UNSUPPORTED_VIDEO"
    case unsupportedFormat = "UNSUPPORTED_FORMAT"
    case unsupportedLink = "UNSUPPORTED_LINK"
    case unsupportedOverLimit = "UNSUPPORTED_OVER_LIMIT"
    case unsupportedKind = "UNSUPPORTED_KIND"

    public static var unknownFallback: NotebookLmArtifactDisposition { .unsupportedKind }

    public var isSelectable: Bool {
        switch self {
        case .markdownText, .image, .directDocument, .audio, .webLink,
             .convertHtmlToPdf, .convertSvgToPng, .convertNotebookToMarkdown, .convertCodeToMarkdown:
            return true
        case .unsupportedVideo, .unsupportedFormat, .unsupportedLink, .unsupportedOverLimit, .unsupportedKind:
            return false
        }
    }

    public var followsMarkdownImageMode: Bool {
        self == .markdownText || self == .image
    }
}

public struct NotebookLmArtifactItem: Codable, Sendable, Equatable, Hashable, Identifiable {
    public var id: String { artifactPath }
    public let artifactPath: String
    public let displayName: String
    public let fileExtension: String
    public let mimeType: String
    public let sizeBytes: Int64
    public let disposition: NotebookLmArtifactDisposition
    public let defaultSelected: Bool
    public let urlTarget: String?
    public let inlineContent: String

    public var isSelectable: Bool { disposition.isSelectable }

    public init(
        artifactPath: String,
        displayName: String,
        fileExtension: String,
        mimeType: String,
        sizeBytes: Int64 = 0,
        disposition: NotebookLmArtifactDisposition,
        defaultSelected: Bool,
        urlTarget: String? = nil,
        inlineContent: String = ""
    ) {
        self.artifactPath = artifactPath
        self.displayName = displayName
        self.fileExtension = fileExtension
        self.mimeType = mimeType
        self.sizeBytes = sizeBytes
        self.disposition = disposition
        self.defaultSelected = defaultSelected
        self.urlTarget = urlTarget
        self.inlineContent = inlineContent
    }

    public func subtitle(_ language: AppLanguage, markdownImageMode: NotebookLmMarkdownImageMode) -> String {
        switch disposition {
        case .markdownText, .image:
            return markdownImageMode.label(language)
        case .directDocument:
            let kindLabel = Self.directDocLabel(fileExtension, language: language)
            if let sizeLabel = Self.formatByteSize(sizeBytes) {
                return "\(kindLabel) · \(sizeLabel)"
            }
            return kindLabel
        case .audio: return PocketIonWords.audioTranscribed(language)
        case .webLink: return PocketIonWords.linkAsSource(language)
        case .convertHtmlToPdf: return PocketIonWords.asPdf(language)
        case .convertSvgToPng: return PocketIonWords.asPng(language)
        case .convertNotebookToMarkdown: return PocketIonWords.notebookAsMarkdown(language)
        case .convertCodeToMarkdown: return PocketIonWords.codeAsMarkdown(language)
        case .unsupportedVideo: return PocketIonWords.videoNotTaken(language)
        case .unsupportedFormat: return PocketIonWords.formatNotTaken(language)
        case .unsupportedLink: return PocketIonWords.linkNotTaken(language)
        case .unsupportedOverLimit: return PocketIonWords.overLimit(language)
        case .unsupportedKind: return PocketIonWords.kindNotTaken(language)
        }
    }

    private static func directDocLabel(_ ext: String, language: AppLanguage) -> String {
        switch ext.lowercased() {
        case "pdf": return "PDF"
        case "docx": return PocketIonWords.whatDocument("Word", language)
        case "pptx": return "PowerPoint"
        case "odt": return "ODT"
        case "rtf": return "RTF"
        case "epub": return "EPUB"
        case "csv": return "CSV"
        default: return ext.isEmpty ? "Document" : ext.uppercased()
        }
    }

    private static func formatByteSize(_ bytes: Int64) -> String? {
        guard bytes > 0 else { return nil }
        let kb = Double(bytes) / 1024.0
        if kb < 1024.0 {
            return "\(max(1, Int(kb))) KB"
        }
        let mb = kb / 1024.0
        let rounded = Double(Int((mb * 10.0) + 0.5)) / 10.0
        return String(format: "%.1f MB", rounded)
    }
}

/// Deterministic classifier mapping PocketIon artifacts to Gemini Notebook API v1 capabilities (`200 MiB` cap).
public enum NotebookLmArtifactClassifier {
    public static let maxUploadBytes: Int64 = 209_715_200 // 200 MiB
    public static let maxInlineTextBytes: Int = 1_000_000 // 1 MB

    private static let directDocExts: Set<String> = ["pdf", "docx", "pptx", "odt", "rtf", "epub", "csv"]
    private static let unsupportedOfficeExts: Set<String> = ["xlsx", "xls", "ods", "doc", "ppt", "odp", "pages", "numbers"]
    private static let imageExts: Set<String> = ["png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "bmp", "tif", "tiff", "avif", "ico"]
    private static let audioExts: Set<String> = ["mp3", "wav", "m4a", "aac", "ogg", "flac", "opus", "amr", "aiff"]
    private static let videoExts: Set<String> = ["mp4", "m4v", "mov", "webm", "avi", "mkv"]
    private static let codeExts: Set<String> = [
        "json", "xml", "js", "mjs", "cjs", "css", "tsv", "log", "yaml", "yml", "toml", "ini",
        "cfg", "conf", "properties", "gradle", "kts", "kt", "java", "swift", "m", "mm", "h",
        "hpp", "c", "cc", "cpp", "cs", "go", "rs", "py", "rb", "php", "dart", "lua", "r",
        "scala", "ts", "tsx", "jsx", "vue", "svelte", "scss", "less", "sh", "bash", "zsh",
        "fish", "ps1", "sql", "graphql", "proto", "diff", "patch", "mmd", "mermaid",
    ]
    private static let secretExts: Set<String> = ["env", "pem", "key", "p12", "pfx", "jks", "keystore"]

    public static func classify(
        _ artifact: ArtifactSnapshot,
        sizeBytes: Int64? = nil
    ) -> NotebookLmArtifactItem {
        let resolvedSize = sizeBytes ?? Int64(artifact.content.utf8.count)
        let path = artifact.artifactPath.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalized = ResolvedEmbedResource.normalizePath(path)
        let lastComp = (normalized as NSString).lastPathComponent
        let base = lastComp.isEmpty ? (artifact.title.isEmpty ? path : artifact.title) : lastComp
        let lowerBase = base.lowercased()
        let ext: String = {
            let e = (base as NSString).pathExtension.lowercased()
            return e
        }()

        // URL bookmark artifact (`.url.json`)
        if artifact.kind == .urlBookmark || lowerBase.hasSuffix(".url.json") {
            let parsed = parseUrlBookmark(artifact.content)
            let title = (parsed?.title.isEmpty == false ? parsed?.title : nil) ?? (artifact.title.isEmpty ? base : artifact.title)
            let url = parsed?.url.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let ok = NotebookLmWebLinkExtractor.isPublicNotebookLmUrl(url)
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: title,
                fileExtension: "url",
                mimeType: "text/uri-list",
                sizeBytes: resolvedSize,
                disposition: ok ? .webLink : .unsupportedLink,
                defaultSelected: false,
                urlTarget: url.isEmpty ? nil : url,
                inlineContent: artifact.content
            )
        }

        // Secrets & credentials never sync
        if lowerBase == ".env" || lowerBase.hasPrefix(".env.") || secretExts.contains(ext) {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: ext,
                mimeType: "application/octet-stream",
                sizeBytes: resolvedSize,
                disposition: .unsupportedKind,
                defaultSelected: false
            )
        }

        // Over 200 MiB upload limit
        if resolvedSize > maxUploadBytes {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: ext,
                mimeType: inferUploadMimeType(ext),
                sizeBytes: resolvedSize,
                disposition: .unsupportedOverLimit,
                defaultSelected: false
            )
        }

        // Local video
        if artifact.kind == .videoAsset || videoExts.contains(ext) {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: ext,
                mimeType: "video/\(ext.isEmpty ? "mp4" : ext)",
                sizeBytes: resolvedSize,
                disposition: .unsupportedVideo,
                defaultSelected: false
            )
        }

        // Unsupported Office formats
        if unsupportedOfficeExts.contains(ext) {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: ext,
                mimeType: "application/octet-stream",
                sizeBytes: resolvedSize,
                disposition: .unsupportedFormat,
                defaultSelected: false
            )
        }

        // HTML -> PDF
        if artifact.kind == .generativeUIHTML || ext == "html" || ext == "htm" {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: "html",
                mimeType: "text/html",
                sizeBytes: resolvedSize,
                disposition: .convertHtmlToPdf,
                defaultSelected: true,
                inlineContent: artifact.content
            )
        }

        // SVG -> PNG
        if ext == "svg" {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: "svg",
                mimeType: "image/svg+xml",
                sizeBytes: resolvedSize,
                disposition: .convertSvgToPng,
                defaultSelected: false,
                inlineContent: artifact.content
            )
        }

        // Jupyter notebook -> Markdown
        if artifact.kind == .jupyterNotebook || ext == "ipynb" {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: "ipynb",
                mimeType: "application/x-ipynb+json",
                sizeBytes: resolvedSize,
                disposition: .convertNotebookToMarkdown,
                defaultSelected: false,
                inlineContent: artifact.content
            )
        }

        // Markdown / plain text
        if ext == "md" || ext == "markdown" || ext == "txt" ||
            artifact.kind == .implementationPlan || artifact.kind == .walkthrough || artifact.kind == .taskList {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: ext.isEmpty ? "md" : ext,
                mimeType: "text/markdown",
                sizeBytes: resolvedSize,
                disposition: .markdownText,
                defaultSelected: true,
                inlineContent: artifact.content
            )
        }

        // Raster images
        if artifact.kind == .imageAsset || imageExts.contains(ext) {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: ext.isEmpty ? "png" : ext,
                mimeType: inferUploadMimeType(ext.isEmpty ? "png" : ext),
                sizeBytes: resolvedSize,
                disposition: .image,
                defaultSelected: true
            )
        }

        // Direct documents
        if artifact.kind == .pdfDocument || directDocExts.contains(ext) {
            let finalExt = ext.isEmpty ? "pdf" : ext
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: finalExt,
                mimeType: inferUploadMimeType(finalExt),
                sizeBytes: resolvedSize,
                disposition: .directDocument,
                defaultSelected: false
            )
        }

        // Audio
        if audioExts.contains(ext) {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: ext,
                mimeType: inferUploadMimeType(ext),
                sizeBytes: resolvedSize,
                disposition: .audio,
                defaultSelected: false
            )
        }

        // Code / JSON / YAML / diff -> Markdown
        if codeExts.contains(ext) {
            return NotebookLmArtifactItem(
                artifactPath: path,
                displayName: base,
                fileExtension: ext,
                mimeType: "text/plain",
                sizeBytes: resolvedSize,
                disposition: .convertCodeToMarkdown,
                defaultSelected: false,
                inlineContent: artifact.content
            )
        }

        return NotebookLmArtifactItem(
            artifactPath: path,
            displayName: base,
            fileExtension: ext,
            mimeType: "application/octet-stream",
            sizeBytes: resolvedSize,
            disposition: .unsupportedKind,
            defaultSelected: false
        )
    }

    public static func inferUploadMimeType(_ ext: String) -> String {
        switch ext.lowercased() {
        case "pdf": return "application/pdf"
        case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        case "pptx": return "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        case "odt": return "application/vnd.oasis.opendocument.text"
        case "rtf": return "application/rtf"
        case "epub": return "application/epub+zip"
        case "csv": return "text/csv"
        case "md", "markdown": return "text/markdown"
        case "txt": return "text/plain"
        case "png": return "image/png"
        case "jpg", "jpeg": return "image/jpeg"
        case "webp": return "image/webp"
        case "gif": return "image/gif"
        case "heic": return "image/heic"
        case "heif": return "image/heif"
        case "bmp": return "image/bmp"
        case "tif", "tiff": return "image/tiff"
        case "mp3": return "audio/mpeg"
        case "wav": return "audio/wav"
        case "m4a": return "audio/mp4"
        case "aac": return "audio/aac"
        case "ogg": return "audio/ogg"
        case "flac": return "audio/flac"
        case "opus": return "audio/opus"
        default: return "application/octet-stream"
        }
    }

    private static func parseUrlBookmark(_ raw: String) -> (title: String, url: String)? {
        guard let data = raw.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let url = obj["url"] as? String else {
            return nil
        }
        let title = (obj["title"] as? String) ?? ""
        return (title, url)
    }
}

// MARK: - Block-based Note Document & Undo/Redo History

public enum NotebookLmNoteBlockKind: String, ResilientStringEnum, CaseIterable {
    case text = "TEXT"
    case heading = "HEADING"
    case bulletedList = "BULLETED_LIST"
    case numberedList = "NUMBERED_LIST"
    case checklist = "CHECKLIST"
    case codeBlock = "CODE_BLOCK"
    case figure = "FIGURE"

    public static var unknownFallback: NotebookLmNoteBlockKind { .text }

    public static let editableTextKinds: [NotebookLmNoteBlockKind] = [
        .text, .heading, .bulletedList, .numberedList, .checklist, .codeBlock
    ]

    public func label(_ language: AppLanguage) -> String {
        switch self {
        case .text: return PocketIonWords.text(language)
        case .heading: return PocketIonWords.heading(language)
        case .bulletedList: return PocketIonWords.bulletedList(language)
        case .numberedList: return PocketIonWords.numberedList(language)
        case .checklist: return PocketIonWords.checklist(language)
        case .codeBlock: return PocketIonWords.codeBlock(language)
        case .figure: return PocketIonWords.text(language)
        }
    }
}

public struct NotebookLmNoteBlock: Codable, Sendable, Equatable, Hashable, Identifiable {
    public let id: String
    public var kind: NotebookLmNoteBlockKind
    public var text: String
    public var checked: Bool
    public var imagePath: String?
    public var imageLabel: String?

    public init(
        id: String,
        kind: NotebookLmNoteBlockKind,
        text: String,
        checked: Bool = false,
        imagePath: String? = nil,
        imageLabel: String? = nil
    ) {
        self.id = id
        self.kind = kind
        self.text = text
        self.checked = checked
        self.imagePath = imagePath
        self.imageLabel = imageLabel
    }
}

public struct NotebookLmNoteDocument: Codable, Sendable, Equatable, Hashable {
    public static let maxTitleChars = 200

    public var title: String
    public var blocks: [NotebookLmNoteBlock]

    public var hasEmbeddedPictures: Bool {
        blocks.contains { $0.kind == .figure && !($0.imagePath ?? "").isEmpty }
    }

    public init(title: String, blocks: [NotebookLmNoteBlock]) {
        self.title = title
        self.blocks = blocks
    }

    public func toMarkdown() -> String {
        var lines: [String] = []
        var numberCounter = 1
        for (idx, block) in blocks.enumerated() {
            if idx > 0 {
                let prev = blocks[idx - 1].kind
                let sameList = prev == block.kind && (prev == .bulletedList || prev == .numberedList || prev == .checklist)
                if !sameList { lines.append("") }
            }
            if block.kind != .numberedList { numberCounter = 1 }
            switch block.kind {
            case .heading:
                lines.append("## \(block.text.trimmingCharacters(in: .whitespacesAndNewlines))")
            case .text:
                lines.append(block.text)
            case .bulletedList:
                lines.append("- \(block.text)")
            case .numberedList:
                lines.append("\(numberCounter). \(block.text)")
                numberCounter += 1
            case .checklist:
                lines.append("- [\(block.checked ? "x" : " ")] \(block.text)")
            case .codeBlock:
                lines.append("```")
                lines.append(block.text)
                lines.append("```")
            case .figure:
                let caption = block.text.trimmingCharacters(in: .whitespacesAndNewlines)
                let target = block.imageLabel ?? block.imagePath ?? "figure.png"
                lines.append("![\(caption)](\(target))")
            }
        }
        return lines.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func fromMarkdown(
        title: String,
        markdown: String,
        figureLookup: [String: String] = [:]
    ) -> NotebookLmNoteDocument {
        let normalized = markdown.replacingOccurrences(of: "\r\n", with: "\n")
        let rawLines = normalized.components(separatedBy: "\n")
        var blocks: [NotebookLmNoteBlock] = []
        var idx = 0
        var counter = 0
        func nextId() -> String {
            defer { counter += 1 }
            return "blk-\(counter)"
        }
        var paragraphBuffer: [String] = []
        func flushParagraph() {
            if !paragraphBuffer.isEmpty {
                let joined = paragraphBuffer.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
                if !joined.isEmpty {
                    blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .text, text: joined))
                }
                paragraphBuffer.removeAll()
            }
        }

        while idx < rawLines.count {
            let line = rawLines[idx]
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if trimmed.isEmpty {
                flushParagraph()
                idx += 1
                continue
            }
            if trimmed.hasPrefix("```") {
                flushParagraph()
                idx += 1
                var codeLines: [String] = []
                while idx < rawLines.count && !rawLines[idx].trimmingCharacters(in: .whitespaces).hasPrefix("```") {
                    codeLines.append(rawLines[idx])
                    idx += 1
                }
                if idx < rawLines.count { idx += 1 }
                blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .codeBlock, text: codeLines.joined(separator: "\n")))
                continue
            }
            if trimmed.hasPrefix("#") {
                flushParagraph()
                let heading = trimmed.drop(while: { $0 == "#" }).trimmingCharacters(in: .whitespaces)
                if !heading.isEmpty {
                    blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .heading, text: heading))
                }
                idx += 1
                continue
            }
            if trimmed.hasPrefix("!["),
               let mid = trimmed.range(of: "]("),
               trimmed.hasSuffix(")") {
                flushParagraph()
                let caption = String(trimmed[trimmed.index(trimmed.startIndex, offsetBy: 2)..<mid.lowerBound])
                let target = String(trimmed[mid.upperBound..<trimmed.index(before: trimmed.endIndex)])
                let resolved = figureLookup[target] ?? figureLookup[(target as NSString).lastPathComponent] ?? target
                blocks.append(NotebookLmNoteBlock(
                    id: nextId(),
                    kind: .figure,
                    text: caption,
                    imagePath: resolved,
                    imageLabel: (target as NSString).lastPathComponent
                ))
                idx += 1
                continue
            }
            if trimmed.hasPrefix("- [x] ") || trimmed.hasPrefix("- [X] ") {
                flushParagraph()
                blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .checklist, text: String(trimmed.dropFirst(6)), checked: true))
                idx += 1
                continue
            }
            if trimmed.hasPrefix("- [ ] ") {
                flushParagraph()
                blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .checklist, text: String(trimmed.dropFirst(6)), checked: false))
                idx += 1
                continue
            }
            if trimmed.hasPrefix("- ") || trimmed.hasPrefix("* ") {
                flushParagraph()
                blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .bulletedList, text: String(trimmed.dropFirst(2))))
                idx += 1
                continue
            }
            if let dotIdx = trimmed.firstIndex(of: "."),
               dotIdx > trimmed.startIndex,
               trimmed[..<dotIdx].allSatisfy({ $0.isNumber }),
               trimmed.index(after: dotIdx) < trimmed.endIndex,
               trimmed[trimmed.index(after: dotIdx)] == " " {
                flushParagraph()
                let start = trimmed.index(dotIdx, offsetBy: 2)
                blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .numberedList, text: String(trimmed[start...])))
                idx += 1
                continue
            }
            paragraphBuffer.append(line)
            idx += 1
        }
        flushParagraph()
        if blocks.isEmpty {
            blocks.append(NotebookLmNoteBlock(id: "blk-0", kind: .text, text: ""))
        }
        return NotebookLmNoteDocument(title: String(title.prefix(maxTitleChars)), blocks: blocks)
    }
}

public struct NotebookLmNoteEditorHistory: Sendable, Equatable {
    public var current: NotebookLmNoteDocument
    public var undoStack: [NotebookLmNoteDocument]
    public var redoStack: [NotebookLmNoteDocument]
    public var focusedBlockId: String?

    public var canUndo: Bool { !undoStack.isEmpty }
    public var canRedo: Bool { !redoStack.isEmpty }

    public init(
        _ initial: NotebookLmNoteDocument,
        focusedBlockId: String? = nil,
        undoStack: [NotebookLmNoteDocument] = [],
        redoStack: [NotebookLmNoteDocument] = []
    ) {
        self.current = initial
        self.focusedBlockId = focusedBlockId
        self.undoStack = undoStack
        self.redoStack = redoStack
    }

    public func commit(_ next: NotebookLmNoteDocument, focusedBlockId: String? = nil) -> NotebookLmNoteEditorHistory {
        guard next != current else {
            return NotebookLmNoteEditorHistory(current, focusedBlockId: focusedBlockId ?? self.focusedBlockId, undoStack: undoStack, redoStack: redoStack)
        }
        var nextUndo = undoStack
        nextUndo.append(current)
        if nextUndo.count > 40 { nextUndo.removeFirst() }
        return NotebookLmNoteEditorHistory(next, focusedBlockId: focusedBlockId ?? self.focusedBlockId, undoStack: nextUndo, redoStack: [])
    }

    public func updateTitle(_ newTitle: String) -> NotebookLmNoteEditorHistory {
        var next = current
        next.title = String(newTitle.prefix(NotebookLmNoteDocument.maxTitleChars))
        return commit(next)
    }

    public func updateBlockText(_ blockId: String, text: String) -> NotebookLmNoteEditorHistory {
        var next = current
        next.blocks = next.blocks.map { blk in
            guard blk.id == blockId else { return blk }
            var copy = blk
            copy.text = text
            return copy
        }
        return commit(next, focusedBlockId: blockId)
    }

    public func toggleChecklist(_ blockId: String) -> NotebookLmNoteEditorHistory {
        var next = current
        next.blocks = next.blocks.map { blk in
            guard blk.id == blockId, blk.kind == .checklist else { return blk }
            var copy = blk
            copy.checked.toggle()
            return copy
        }
        return commit(next, focusedBlockId: blockId)
    }

    public func turnBlockInto(_ blockId: String, kind: NotebookLmNoteBlockKind) -> NotebookLmNoteEditorHistory {
        guard kind != .figure else { return self }
        var next = current
        next.blocks = next.blocks.map { blk in
            guard blk.id == blockId, blk.kind != .figure else { return blk }
            var copy = blk
            copy.kind = kind
            return copy
        }
        return commit(next, focusedBlockId: blockId)
    }

    public func toggleBoldOnFocusedBlock() -> NotebookLmNoteEditorHistory {
        guard let targetId = focusedBlockId else { return self }
        var next = current
        next.blocks = next.blocks.map { blk in
            guard blk.id == targetId, blk.kind != .figure, blk.kind != .codeBlock else { return blk }
            var copy = blk
            let trimmed = copy.text.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.hasPrefix("**") && trimmed.hasSuffix("**") && trimmed.count >= 4 {
                copy.text = String(trimmed.dropFirst(2).dropLast(2))
            } else if !trimmed.isEmpty {
                copy.text = "**\(trimmed)**"
            }
            return copy
        }
        return commit(next, focusedBlockId: targetId)
    }

    public func deleteBlock(_ blockId: String) -> NotebookLmNoteEditorHistory {
        let remaining = current.blocks.filter { $0.id != blockId }
        guard !remaining.isEmpty else { return self }
        var next = current
        next.blocks = remaining
        let nextFocus = remaining.first?.id
        return commit(next, focusedBlockId: nextFocus)
    }

    public func undo() -> NotebookLmNoteEditorHistory {
        guard let prev = undoStack.last else { return self }
        return NotebookLmNoteEditorHistory(
            prev,
            focusedBlockId: focusedBlockId,
            undoStack: Array(undoStack.dropLast()),
            redoStack: redoStack + [current]
        )
    }

    public func redo() -> NotebookLmNoteEditorHistory {
        guard let next = redoStack.last else { return self }
        return NotebookLmNoteEditorHistory(
            next,
            focusedBlockId: focusedBlockId,
            undoStack: undoStack + [current],
            redoStack: Array(redoStack.dropLast())
        )
    }
}

// MARK: - Remote Entities, Progress & Error Taxonomy

public struct NotebookLmNotebook: Codable, Sendable, Equatable, Hashable, Identifiable {
    public var id: String { name }
    public let name: String
    public let displayName: String
    public let createTimeIso: String?
    public let sourceCount: Int?
    public let lastSyncedEpochMs: Int64?

    public init(
        name: String,
        displayName: String,
        createTimeIso: String? = nil,
        sourceCount: Int? = nil,
        lastSyncedEpochMs: Int64? = nil
    ) {
        self.name = name
        self.displayName = displayName
        self.createTimeIso = createTimeIso
        self.sourceCount = sourceCount
        self.lastSyncedEpochMs = lastSyncedEpochMs
    }
}

public enum NotebookLmSourceKind: String, ResilientStringEnum {
    case note = "NOTE"
    case artifactHtml = "ARTIFACT_HTML"
    case artifactFile = "ARTIFACT_FILE"
    case webLinks = "WEB_LINKS"
    case webPage = "WEB_PAGE"

    public static var unknownFallback: NotebookLmSourceKind { .artifactFile }
}

public enum NotebookLmSourceState: String, ResilientStringEnum {
    case writing = "WRITING"
    case queued = "QUEUED"
    case sending = "SENDING"
    case reading = "READING"
    case ready = "READY"
    case failedPage = "FAILED_PAGE"
    case failedFile = "FAILED_FILE"

    public static var unknownFallback: NotebookLmSourceState { .queued }

    public var isTerminal: Bool { self == .ready || self == .failedPage || self == .failedFile }
    public var isFailed: Bool { self == .failedPage || self == .failedFile }

    public func subtitle(_ language: AppLanguage) -> String {
        switch self {
        case .writing: return PocketIonWords.sourceWriting(language)
        case .queued: return PocketIonWords.queued(language)
        case .sending: return PocketIonWords.sourceSending(language)
        case .reading: return PocketIonWords.sourceReading(language)
        case .ready: return PocketIonWords.sourceReady(language)
        case .failedPage: return PocketIonWords.sourcePageFailed(language)
        case .failedFile: return PocketIonWords.sourceFailed(language)
        }
    }
}

public struct NotebookLmSourceProgress: Codable, Sendable, Equatable, Hashable, Identifiable {
    public let id: String
    public var title: String
    public var kind: NotebookLmSourceKind
    public var state: NotebookLmSourceState
    public var fileExtension: String
    public var remoteSourceName: String?
    public var retryUrl: String?
    public var retryArtifactPath: String?

    public init(
        id: String,
        title: String,
        kind: NotebookLmSourceKind,
        state: NotebookLmSourceState,
        fileExtension: String = "",
        remoteSourceName: String? = nil,
        retryUrl: String? = nil,
        retryArtifactPath: String? = nil
    ) {
        self.id = id
        self.title = title
        self.kind = kind
        self.state = state
        self.fileExtension = fileExtension
        self.remoteSourceName = remoteSourceName
        self.retryUrl = retryUrl
        self.retryArtifactPath = retryArtifactPath
    }
}

public enum NotebookLmError: Error, Sendable, Equatable, Hashable {
    case workspaceAccountNotSupported(email: String?)
    case signedOut
    case accountNotInitialized
    case notebookFull
    case rateLimited(retryAfterSeconds: Int)
    case nothingSynced(detail: String)
    case clientNotConfigured
}

public struct NotebookLmUsedNotebookRecord: Codable, Sendable, Equatable, Hashable {
    public let name: String
    public let displayName: String
    public let sourceCount: Int
    public let lastSyncedEpochMs: Int64

    public init(name: String, displayName: String, sourceCount: Int, lastSyncedEpochMs: Int64) {
        self.name = name
        self.displayName = displayName
        self.sourceCount = sourceCount
        self.lastSyncedEpochMs = lastSyncedEpochMs
    }
}

public struct NotebookLmPreferences: Codable, Sendable, Equatable {
    public var selectedFormat: NotebookLmFormat
    public var defaultNotebookName: String?
    public var defaultNotebookTitle: String?
    public var previewEveryTime: Bool
    public var markdownImageMode: NotebookLmMarkdownImageMode
    public var usedNotebooks: [NotebookLmUsedNotebookRecord]

    public init(
        selectedFormat: NotebookLmFormat = .studyNotes,
        defaultNotebookName: String? = nil,
        defaultNotebookTitle: String? = nil,
        previewEveryTime: Bool = true,
        markdownImageMode: NotebookLmMarkdownImageMode = .mergedIntoNote,
        usedNotebooks: [NotebookLmUsedNotebookRecord] = []
    ) {
        self.selectedFormat = selectedFormat
        self.defaultNotebookName = defaultNotebookName
        self.defaultNotebookTitle = defaultNotebookTitle
        self.previewEveryTime = previewEveryTime
        self.markdownImageMode = markdownImageMode
        self.usedNotebooks = usedNotebooks
    }
}

public struct NotebookLmSavedNote: Codable, Sendable, Equatable {
    public let cascadeId: String
    public let format: NotebookLmFormat
    public let notebookName: String
    public let notebookTitle: String
    public var document: NotebookLmNoteDocument
    public let syncedAtEpochMs: Int64
    public let syncedUpToStepIndex: Int
    public var editedAfterSync: Bool
    public let extraSourcesSummary: String

    public init(
        cascadeId: String,
        format: NotebookLmFormat,
        notebookName: String,
        notebookTitle: String,
        document: NotebookLmNoteDocument,
        syncedAtEpochMs: Int64,
        syncedUpToStepIndex: Int,
        editedAfterSync: Bool = false,
        extraSourcesSummary: String = ""
    ) {
        self.cascadeId = cascadeId
        self.format = format
        self.notebookName = notebookName
        self.notebookTitle = notebookTitle
        self.document = document
        self.syncedAtEpochMs = syncedAtEpochMs
        self.syncedUpToStepIndex = syncedUpToStepIndex
        self.editedAfterSync = editedAfterSync
        self.extraSourcesSummary = extraSourcesSummary
    }
}

// MARK: - Redactor, Link Extractor, Converters, Quick Clean & Distill Prompt

public enum NotebookLmRedactor {
    private static let patterns: [String] = [
        "AIza[0-9A-Za-z_\\-]{20,}",
        "ya29\\.[0-9A-Za-z_\\-\\.]{16,}",
        "sk-[A-Za-z0-9\\-_]{20,}",
        "gh[pousr]_[A-Za-z0-9]{20,}",
        "AKIA[0-9A-Z]{16}",
        "Bearer\\s+[A-Za-z0-9\\-._~+/]+=*",
    ]

    public static func redact(_ raw: String, computerNames: [String] = []) -> String {
        var result = raw
        for pattern in patterns {
            if let regex = try? NSRegularExpression(pattern: pattern, options: []) {
                let range = NSRange(result.startIndex..., in: result)
                result = regex.stringByReplacingMatches(in: result, options: [], range: range, withTemplate: "[redacted]")
            }
        }
        // Strip machine home path prefixes while keeping the trailing filename
        let pathPatterns = ["/Users/[^/\\s]+/[^\\s\"'\\)]+/", "/home/[^/\\s]+/[^\\s\"'\\)]+/"]
        for pattern in pathPatterns {
            if let regex = try? NSRegularExpression(pattern: pattern, options: []) {
                let range = NSRange(result.startIndex..., in: result)
                result = regex.stringByReplacingMatches(in: result, options: [], range: range, withTemplate: "")
            }
        }
        for name in computerNames where name.count >= 3 {
            result = result.replacingOccurrences(of: name, with: "computer", options: .caseInsensitive)
        }
        return result
    }

    public static func redactDocument(_ doc: NotebookLmNoteDocument, computerNames: [String] = []) -> NotebookLmNoteDocument {
        NotebookLmNoteDocument(
            title: redact(doc.title, computerNames: computerNames),
            blocks: doc.blocks.map { blk in
                var copy = blk
                copy.text = redact(blk.text, computerNames: computerNames)
                return copy
            }
        )
    }
}

public enum NotebookLmWebLinkExtractor {
    public static func isPublicNotebookLmUrl(_ rawUrl: String) -> Bool {
        let trimmed = rawUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let comps = URLComponents(string: trimmed),
              comps.scheme?.lowercased() == "https",
              let host = comps.host?.lowercased(), !host.isEmpty else {
            return false
        }
        let blockedHosts = ["localhost", "127.0.0.1", "0.0.0.0", "drive.google.com", "docs.google.com"]
        if blockedHosts.contains(host) || host.hasSuffix(".local") || host.hasSuffix(".internal") {
            return false
        }
        if host.hasPrefix("10.") || host.hasPrefix("192.168.") || host.hasPrefix("172.16.") {
            return false
        }
        return true
    }

    public static func extractFromSteps(_ steps: [CascadeStep], afterStepIndex: Int? = nil) -> [(label: String, url: String)] {
        let scoped = afterStepIndex.map { cut in steps.filter { $0.stepIndex > cut } } ?? steps
        var seen: Set<String> = []
        var results: [(String, String)] = []
        guard let regex = try? NSRegularExpression(pattern: "https://[^\\s\\)\\]>\"']+", options: []) else {
            return []
        }
        let trimSet = CharacterSet(charactersIn: ".,;:)]!")
        for step in scoped {
            var chunks: [String] = []
            if let u = step.userInput { chunks.append(u) }
            if let r = step.plannerResponse?.response { chunks.append(r) }
            for chunk in chunks {
                let ns = chunk as NSString
                let matches = regex.matches(in: chunk, options: [], range: NSRange(location: 0, length: ns.length))
                for m in matches {
                    let cleaned = ns.substring(with: m.range).trimmingCharacters(in: trimSet)
                    if isPublicNotebookLmUrl(cleaned), seen.insert(cleaned).inserted {
                        let host = URL(string: cleaned)?.host?.replacingOccurrences(of: "www.", with: "") ?? cleaned
                        results.append((host, cleaned))
                    }
                }
            }
        }
        return results
    }
}

public enum NotebookLmJupyterConverter {
    public static func toMarkdown(fileName: String, rawJson: String, computerNames: [String] = []) -> String {
        guard let data = rawJson.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let cells = root["cells"] as? [[String: Any]] else {
            return NotebookLmCodeToMarkdownConverter.toMarkdown(fileName: fileName, rawText: rawJson, computerNames: computerNames)
        }
        var parts: [String] = ["# \(fileName)"]
        for cell in cells {
            let cellType = (cell["cell_type"] as? String) ?? ""
            let source = joinLines(cell["source"]).trimmingCharacters(in: .whitespacesAndNewlines)
            guard !source.isEmpty else { continue }
            if cellType == "markdown" {
                parts.append(NotebookLmRedactor.redact(source, computerNames: computerNames))
            } else if cellType == "code" {
                parts.append("```python\n\(NotebookLmRedactor.redact(source, computerNames: computerNames))\n```")
                if let outputs = cell["outputs"] as? [[String: Any]] {
                    let textOut = outputs.compactMap { out -> String? in
                        let stream = joinLines(out["text"]).trimmingCharacters(in: .whitespacesAndNewlines)
                        if !stream.isEmpty { return stream }
                        if let d = out["data"] as? [String: Any] {
                            let plain = joinLines(d["text/plain"]).trimmingCharacters(in: .whitespacesAndNewlines)
                            return plain.isEmpty ? nil : plain
                        }
                        return nil
                    }.joined(separator: "\n")
                    if !textOut.isEmpty {
                        let clipped = String(NotebookLmRedactor.redact(textOut, computerNames: computerNames).prefix(4000))
                        parts.append("Output:\n```\n\(clipped)\n```")
                    }
                }
            }
        }
        return parts.joined(separator: "\n\n")
    }

    private static func joinLines(_ any: Any?) -> String {
        if let arr = any as? [String] { return arr.joined() }
        if let str = any as? String { return str }
        return ""
    }
}

public enum NotebookLmCodeToMarkdownConverter {
    public static func toMarkdown(fileName: String, rawText: String, computerNames: [String] = []) -> String {
        let ext = (fileName as NSString).pathExtension.lowercased()
        let lang = (ext.count >= 1 && ext.count <= 12 && ext.allSatisfy(\.isLetterOrNumber)) ? ext : ""
        let clean = NotebookLmRedactor.redact(rawText.trimmingCharacters(in: .whitespacesAndNewlines), computerNames: computerNames)
        return "# \(fileName)\n\n```\(lang)\n\(clean)\n```"
    }
}

private extension Character {
    var isLetterOrNumber: Bool { isLetter || isNumber }
}

public enum NotebookLmQuickCleanBuilder {
    public static func build(
        conversationTitle: String,
        dateIso: String,
        steps: [CascadeStep],
        afterStepIndex: Int? = nil,
        mergedMarkdownArtifacts: [(name: String, content: String)] = [],
        embeddedFigures: [(name: String, path: String)] = [],
        computerNames: [String] = []
    ) -> NotebookLmNoteDocument {
        let scoped = afterStepIndex.map { cut in steps.filter { $0.stepIndex > cut } } ?? steps
        var blocks: [NotebookLmNoteBlock] = []
        var idCounter = 0
        func nextId() -> String {
            defer { idCounter += 1 }
            return "qc-\(idCounter)"
        }

        for step in scoped {
            switch step.type {
            case .userInput:
                let msg = (step.userInput ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                guard !msg.isEmpty else { continue }
                let lines = msg.components(separatedBy: "\n")
                let first = String((lines.first ?? "").prefix(180))
                blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .heading, text: NotebookLmRedactor.redact(first, computerNames: computerNames)))
                let extra = lines.dropFirst().joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
                if !extra.isEmpty {
                    blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .text, text: NotebookLmRedactor.redact(extra, computerNames: computerNames)))
                }
            case .plannerResponse, .notifyUser:
                let reply = (step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                guard !reply.isEmpty else { continue }
                let parsed = NotebookLmNoteDocument.fromMarkdown(title: "", markdown: NotebookLmRedactor.redact(reply, computerNames: computerNames))
                for b in parsed.blocks {
                    blocks.append(NotebookLmNoteBlock(id: nextId(), kind: b.kind, text: b.text, checked: b.checked, imagePath: b.imagePath, imageLabel: b.imageLabel))
                }
            default:
                break
            }
        }

        for (name, content) in mergedMarkdownArtifacts where !content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .heading, text: name))
            let parsed = NotebookLmNoteDocument.fromMarkdown(title: "", markdown: NotebookLmRedactor.redact(content, computerNames: computerNames))
            for b in parsed.blocks {
                blocks.append(NotebookLmNoteBlock(id: nextId(), kind: b.kind, text: b.text, checked: b.checked, imagePath: b.imagePath, imageLabel: b.imageLabel))
            }
        }

        for (name, path) in embeddedFigures {
            blocks.append(NotebookLmNoteBlock(id: nextId(), kind: .figure, text: name, imagePath: path, imageLabel: name))
        }

        let cleanTitle = NotebookLmRedactor.redact(conversationTitle.isEmpty ? "Conversation" : conversationTitle, computerNames: computerNames)
        let fullTitle = dateIso.isEmpty ? cleanTitle : "[\(dateIso)] \(cleanTitle)"
        return NotebookLmNoteDocument(
            title: String(fullTitle.prefix(NotebookLmNoteDocument.maxTitleChars)),
            blocks: blocks.isEmpty ? [NotebookLmNoteBlock(id: "qc-0", kind: .text, text: "")] : blocks
        )
    }

    public static func countConversationTurns(_ steps: [CascadeStep], afterStepIndex: Int? = nil) -> Int {
        let scoped = afterStepIndex.map { cut in steps.filter { $0.stepIndex > cut } } ?? steps
        let userTurns = scoped.filter { $0.type == .userInput && !($0.userInput ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }.count
        if userTurns > 0 { return userTurns }
        return scoped.filter {
            ($0.type == .plannerResponse || $0.type == .notifyUser) &&
                !($0.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }.count
    }
}

public enum NotebookLmDistillPromptBuilder {
    public static func buildPrompt(
        format: NotebookLmFormat,
        conversationTitle: String,
        dateIso: String,
        cleanedTranscriptMarkdown: String,
        mergedArtifacts: [(name: String, content: String)] = [],
        figureFileNames: [String] = [],
        webLinks: [(label: String, url: String)] = []
    ) -> String {
        let structureRules: String
        switch format {
        case .studyNotes:
            structureRules = """
            Format: Study notes (optimized for Google NotebookLM RAG, Mind Map, Flashcards, Quiz, and Audio Overview).
            Sections (use `##` headings): Abstract, Glossary (`**Term**: definition`), Deep dive, Questions and answers, Links (if any).
            """
        case .summary:
            structureRules = """
            Format: Summary (one crisp page).
            Sections (`##`): The gist, What to remember (3–5 bullets), Checklist (`- [ ]` items).
            """
        case .document:
            structureRules = """
            Format: Reference document (neutral, timeless, zero conversational references).
            Sections (`##`): Purpose, How it works, Details, Limits, See also (if any).
            """
        case .blogPost:
            structureRules = """
            Format: Blog post (for outside readers who were not in the conversation).
            Opening paragraph with no heading, 3–4 narrative `##` sections, ending takeaway section.
            """
        case .quickClean:
            structureRules = ""
        }

        var parts: [String] = [
            "You are distilling a conversation into a clean source for Google NotebookLM.",
            "Reply ONLY with the finished document (first line: `TITLE: [\(dateIso)] <concise title>`, blank line, then plain Markdown).",
            "Rules: Every paragraph must stand alone. Use only plain Markdown (`##`, paragraphs, lists, `- [ ]` checklists, `**bold**`, short fenced code blocks). No tables, no LaTeX. Leave out tool output, retries, approvals, secrets, machine paths, and computer names. Match the conversation's main language.",
            structureRules,
            "Conversation title: \(conversationTitle)",
            "=== CONVERSATION ===\n\(String(cleanedTranscriptMarkdown.prefix(120_000)))"
        ]
        if !figureFileNames.isEmpty {
            parts.insert("Pictures to place inline: \(figureFileNames.joined(separator: ", ")). Insert each as `![One sentence caption](<filename>)`.", at: 3)
        }
        if !mergedArtifacts.isEmpty {
            let body = mergedArtifacts.map { "--- \($0.name) ---\n\(String($0.content.prefix(40_000)))" }.joined(separator: "\n\n")
            parts.append("=== ARTIFACTS ===\n\(body)")
        }
        if !webLinks.isEmpty {
            let links = webLinks.map { "- \($0.label): \($0.url)" }.joined(separator: "\n")
            parts.append("=== REFERENCED LINKS ===\n\(links)")
        }
        return parts.joined(separator: "\n\n")
    }

    public static func parseDistilledReply(
        rawReply: String,
        fallbackTitle: String,
        figureLookup: [String: String] = [:],
        computerNames: [String] = []
    ) -> NotebookLmNoteDocument {
        let lines = rawReply.replacingOccurrences(of: "\r\n", with: "\n")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .components(separatedBy: "\n")
        var extractedTitle = fallbackTitle
        var bodyStart = 0
        if let first = lines.first?.trimmingCharacters(in: .whitespaces) {
            if first.uppercased().hasPrefix("TITLE:") {
                let candidate = String(first.dropFirst(6)).trimmingCharacters(in: .whitespaces)
                if !candidate.isEmpty { extractedTitle = candidate }
                bodyStart = 1
            } else if first.hasPrefix("# ") {
                let candidate = String(first.dropFirst(2)).trimmingCharacters(in: .whitespaces)
                if !candidate.isEmpty { extractedTitle = candidate }
                bodyStart = 1
            }
        }
        let body = lines.dropFirst(bodyStart).joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
        let parsed = NotebookLmNoteDocument.fromMarkdown(title: extractedTitle, markdown: body, figureLookup: figureLookup)
        return NotebookLmRedactor.redactDocument(parsed, computerNames: computerNames)
    }
}

public enum NotebookLmOAuthProtocol {
    public static let apiBaseUrl = "https://notebook.googleapis.com"
    public static let authorizeEndpoint = "https://accounts.google.com/o/oauth2/v2/auth"
    public static let tokenEndpoint = "https://oauth2.googleapis.com/token"
    public static let userInfoEndpoint = "https://www.googleapis.com/oauth2/v2/userinfo"
    public static let scopeNotebook = "https://www.googleapis.com/auth/notebook"
    public static let scopeEmail = "https://www.googleapis.com/auth/userinfo.email"
    public static let fullScopes = "\(scopeNotebook) \(scopeEmail)"
    public static let notebookHomeUrl = "https://notebook.google.com"
    public static let fallbackRedirectScheme = "pocketion"
    public static let redirectUri = "pocketion://oauth/notebooklm"
    private static let googleClientIdSuffix = ".apps.googleusercontent.com"

    /// Derives Google's required reversed client ID custom scheme for native iOS OAuth clients
    /// (e.g. `123456-abc.apps.googleusercontent.com` -> `com.googleusercontent.apps.123456-abc`).
    public static func redirectScheme(forClientId clientId: String) -> String {
        let clean = clientId.trimmingCharacters(in: .whitespacesAndNewlines)
        if clean.lowercased().hasSuffix(googleClientIdSuffix),
           clean.count > googleClientIdSuffix.count {
            let prefix = clean.dropLast(googleClientIdSuffix.count)
            return "com.googleusercontent.apps.\(prefix)"
        }
        return fallbackRedirectScheme
    }

    /// Derives Google's required redirect URI (`com.googleusercontent.apps.<id>:/oauth2redirect`),
    /// falling back to `pocketion://oauth/notebooklm` for synthetic test client IDs.
    public static func redirectUri(forClientId clientId: String) -> String {
        let scheme = redirectScheme(forClientId: clientId)
        return scheme == fallbackRedirectScheme ? redirectUri : "\(scheme):/oauth2redirect"
    }

    public static func notebookWebUrl(_ notebookName: String) -> String {
        let clean = notebookName.trimmingCharacters(in: .whitespacesAndNewlines).components(separatedBy: "/").last ?? ""
        return clean.isEmpty ? notebookHomeUrl : "\(notebookHomeUrl)/notebook/\(clean)"
    }

    public static func buildAuthorizeUrl(
        clientId: String,
        redirectUri: String? = nil,
        codeChallenge: String,
        state: String,
        forceSelectAccount: Bool = false
    ) -> URL? {
        let resolvedRedirect = redirectUri ?? self.redirectUri(forClientId: clientId)
        var comps = URLComponents(string: authorizeEndpoint)
        var items = [
            URLQueryItem(name: "client_id", value: clientId),
            URLQueryItem(name: "redirect_uri", value: resolvedRedirect),
            URLQueryItem(name: "response_type", value: "code"),
            URLQueryItem(name: "scope", value: fullScopes),
            URLQueryItem(name: "code_challenge", value: codeChallenge),
            URLQueryItem(name: "code_challenge_method", value: "S256"),
            URLQueryItem(name: "access_type", value: "offline"),
            URLQueryItem(name: "state", value: state),
        ]
        if forceSelectAccount {
            items.append(URLQueryItem(name: "prompt", value: "select_account consent"))
        } else {
            items.append(URLQueryItem(name: "prompt", value: "consent"))
        }
        comps?.queryItems = items
        return comps?.url
    }

    public static func parseRedirectCallback(_ url: URL, expectedState: String) -> (code: String?, error: String?) {
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        if let err = items.first(where: { $0.name == "error" })?.value {
            return (nil, err)
        }
        let state = items.first(where: { $0.name == "state" })?.value ?? ""
        guard state == expectedState else {
            return (nil, "state_mismatch")
        }
        let code = items.first(where: { $0.name == "code" })?.value
        return (code, code == nil ? "missing_code" : nil)
    }
}
