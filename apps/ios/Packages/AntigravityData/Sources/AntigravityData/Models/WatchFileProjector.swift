import Foundation

/// Names what a conversation made. The Watch shows the name and the kind, the iPhone shows the thing.
enum WatchFileProjector {
    /// Newest first. The changes of the last turn keep a place among the first three.
    static func files(
        from artifacts: [ArtifactSnapshot],
        changes: WatchFileCard?,
        failure: WatchDetailFailure? = nil
    ) -> WatchFileList? {
        let cards = artifacts.enumerated()
            .sorted { ($0.element.updatedAt, $0.offset) > ($1.element.updatedAt, $1.offset) }
            .map { card(for: $0.element) }
        let all = changes.map { changes -> [WatchFileCard] in
            let place = min(cards.count, WatchFileList.maxCards - 1)
            return Array(cards[..<place]) + [changes] + Array(cards[place...])
        } ?? cards
        guard !all.isEmpty || failure != nil else { return nil }
        return .newest(of: all, failure: failure)
    }

    static func card(for artifact: ArtifactSnapshot) -> WatchFileCard {
        let path = artifact.artifactPath
        switch artifact.kind {
        case .implementationPlan: return WatchFileCard(path: path, name: "", kind: .markdown, role: .plan)
        case .walkthrough: return WatchFileCard(path: path, name: "", kind: .markdown, role: .walkthrough)
        case .taskList: return WatchFileCard(path: path, name: "", kind: .markdown, role: .tasks)
        case .urlBookmark:
            let address = artifact.content.contains("://") ? artifact.content : path
            let host = StepDisplayPathFormatter.shortHostName(address)
            return WatchFileCard(path: path, name: "", kind: .link, detail: host.isEmpty ? nil : host)
        case .generativeUIHTML, .pdfDocument, .jupyterNotebook, .imageAsset, .videoAsset, .unsupportedAsset:
            return card(path: path, title: nil)
        }
    }

    static func card(path: String, title: String?) -> WatchFileCard {
        let title = title?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let isAddress = path.lowercased().hasPrefix("http://") || path.lowercased().hasPrefix("https://")
        let kind = kind(of: path)
        if isAddress, kind.kind == .other || kind.kind == .html {
            return WatchFileCard(path: path, name: title, kind: .link, detail: StepDisplayPathFormatter.shortHostName(path))
        }
        // The thing itself, not where it is.
        if path.lowercased().hasPrefix("data:") { return WatchFileCard(path: "", name: title, kind: kind.kind) }
        let name = StepDisplayPathFormatter.shortDisplayName(path)
        return WatchFileCard(path: path, name: name.isEmpty ? title : name, kind: kind.kind, detail: kind.detail)
    }

    static func picture(src: String, title: String) -> WatchFileCard {
        var card = card(path: src, title: title)
        guard card.kind != .image, card.kind != .video else { return card }
        card.kind = .image
        card.detail = nil
        return card
    }

    /// `nil` when nothing was changed.
    static func changes(from diffs: [FilePatchDiff]) -> WatchFileCard? {
        guard !diffs.isEmpty else { return nil }
        return WatchFileCard(
            path: "", name: "", kind: .changes,
            fileCount: Set(diffs.map(\.filePath)).count,
            additions: diffs.reduce(0) { $0 + $1.additions },
            deletions: diffs.reduce(0) { $0 + $1.deletions }
        )
    }

    /// Go for `go`, Python for `python`. `nil` when the block doesn't say.
    static func languageName(_ language: String?) -> String? {
        guard let name = language?.split(whereSeparator: { $0.isWhitespace || $0 == "," || $0 == "{" }).first.map(String.init),
              !name.isEmpty else { return nil }
        let ending = endings[name.lowercased()] ?? name.lowercased()
        let kind = FileTypeIconResolver.resolve("file.\(ending)")
        return kind == .generic ? name : self.name(of: kind)
    }

    private static let endings = [
        "python": "py", "javascript": "js", "typescript": "ts", "golang": "go", "kotlin": "kt", "rust": "rs", "ruby": "rb",
        "bash": "sh", "shell": "sh", "zsh": "sh", "console": "sh", "objc": "m", "objective-c": "m", "c++": "cpp",
        "csharp": "cs", "c#": "cs", "markdown": "md", "protobuf": "proto", "haskell": "hs", "elixir": "ex", "perl": "pl",
        "dockerfile": "dockerfile", "yml": "yaml", "terraform": "tf", "text": "txt", "plaintext": "txt",
    ]

    private static func kind(of path: String) -> (kind: WatchFileKind, detail: String?) {
        let clean = ResolvedEmbedResource.normalizePath(path)
        let ending = (clean as NSString).pathExtension
        if ending.lowercased() == "ipynb" { return (.notebook, nil) }
        switch MarkdownEmbedKind.detect(from: path) {
        case .htmlWidget: return (.html, nil)
        case .image, .svg: return (.image, nil)
        case .video: return (.video, nil)
        case .audio: return (.audio, nil)
        case .pdf: return (.pdf, nil)
        case .markdown: return (.markdown, nil)
        case .document: return (.document, documentName(ending.lowercased()))
        case .webURL, .sidecar, .generic: break
        }
        let icon = FileTypeIconResolver.resolve(clean)
        if icon == .generic || icon == .archive || icon == .font {
            return (.other, ending.isEmpty ? nil : ending.uppercased())
        }
        return (.code, name(of: icon))
    }

    private static func documentName(_ ending: String) -> String {
        switch ending {
        case "doc", "docx", "rtf": return "Word"
        case "xls", "xlsx": return "Excel"
        case "ppt", "pptx": return "PowerPoint"
        case "pages": return "Pages"
        case "numbers": return "Numbers"
        default: return ending.uppercased()
        }
    }

    private static func name(of icon: FileTypeIconKind) -> String {
        switch icon {
        case .shell: return "Shell"
        case .sql: return "SQL"
        case .csv: return "CSV"
        case .tsx: return "TSX"
        case .jsx: return "JSX"
        default: return icon.accessibleLabel
        }
    }
}
