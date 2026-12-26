import Foundation

/// Artifact classification for AGY Design workspaces and standalone canvas exports.
public enum DesignCanvasArtifactKind: String, ResilientStringEnum {
    case designWorkspace = "design_workspace"
    case standaloneCanvasHtml = "standalone_canvas_html"
    case claudeCanvasHtml = "claude_canvas_html"

    public static var unknownFallback: DesignCanvasArtifactKind { .standaloneCanvasHtml }
}

/// Export formats surfaced in the iOS Share Sheet and bridge `design_export` RPC.
public enum DesignCanvasExportFormatChoice: String, CaseIterable, Identifiable, Sendable {
    case pureSemanticHtml = "pure-semantic-html"
    case standaloneHtml = "standalone-html"
    case png = "png"
    case pdf = "pdf"
    case pptx = "pptx"

    public var id: String { rawValue }

    public func displayTitle(language: AppLanguage) -> String {
        switch self {
        case .pureSemanticHtml:
            return language.t("Pure Semantic HTML", "纯语义 HTML")
        case .standaloneHtml:
            return language.t("Standalone Canvas HTML", "独立画布 HTML")
        case .png:
            return language.t("Preview Image (PNG / SVG)", "预览图（PNG / SVG）")
        case .pdf:
            return language.t("Document (PDF)", "文档（PDF）")
        case .pptx:
            return language.t("Presentation (PPTX)", "演示文稿（PPTX）")
        }
    }

    public var systemImage: String {
        switch self {
        case .pureSemanticHtml: return "chevron.left.forwardslash.chevron.right"
        case .standaloneHtml: return "safari"
        case .png: return "photo"
        case .pdf: return "doc.richtext"
        case .pptx: return "rectangle.on.rectangle"
        }
    }
}

/// Lightweight camera state preserved across WebKit process terminations and manual retries.
public struct DesignCanvasCameraSnapshot: Sendable, Equatable, Codable {
    public var tx: Double
    public var ty: Double
    public var z: Double

    public init(tx: Double = 0, ty: Double = 0, z: Double = 1) {
        self.tx = tx
        self.ty = ty
        self.z = z
    }
}

/// Lightweight board metadata displayed in native iOS chrome and preview cards.
public struct DesignCanvasBoardPreviewItem: Sendable, Equatable, Identifiable, Codable {
    public let id: String
    public let label: String
    public let platform: String
    public let status: String
    public let width: Double
    public let height: Double
    public let dominantBg: String?

    public init(
        id: String,
        label: String,
        platform: String = "ios",
        status: String = "draft",
        width: Double = 393,
        height: Double = 852,
        dominantBg: String? = nil
    ) {
        self.id = id
        self.label = label
        self.platform = platform
        self.status = status
        self.width = width
        self.height = height
        self.dominantBg = dominantBg
    }
}

/// Detected AGY Design workspace or canvas HTML descriptor used by chat cards and full-screen modals.
public struct DesignCanvasArtifactDescriptor: Sendable, Equatable, Codable, Identifiable {
    public let kind: DesignCanvasArtifactKind
    public let title: String
    public let workspaceRoot: String
    public let entryPath: String
    public let thumbnailPath: String?
    public let boardCountHint: Int?
    public let subtitle: String

    public var id: String { entryPath }

    public init(
        kind: DesignCanvasArtifactKind,
        title: String,
        workspaceRoot: String,
        entryPath: String,
        thumbnailPath: String? = nil,
        boardCountHint: Int? = nil,
        subtitle: String = "AGY Design"
    ) {
        self.kind = kind
        self.title = title
        self.workspaceRoot = workspaceRoot
        self.entryPath = entryPath
        self.thumbnailPath = thumbnailPath
        self.boardCountHint = boardCountHint
        self.subtitle = subtitle
    }
}

/// Deterministic detector matching `dev.antigravity.shared.model.DesignArtifactDetector` 1:1.
public enum DesignCanvasArtifactDetectorSwift {
    public static func normalizePath(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let withoutScheme: String
        if trimmed.lowercased().hasPrefix("file://") {
            withoutScheme = String(trimmed.dropFirst(7))
        } else {
            withoutScheme = trimmed
        }
        let noFragment = withoutScheme.split(separator: "#", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) ?? withoutScheme
        let noQuery = noFragment.split(separator: "?", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) ?? noFragment
        return noQuery.replacingOccurrences(of: "\\", with: "/")
    }

    public static func deriveWorkspaceRoot(_ rawPath: String) -> String? {
        let norm = normalizePath(rawPath)
        if let range = norm.range(of: "/.design/"), range.lowerBound > norm.startIndex {
            return String(norm[..<range.lowerBound])
        }
        if norm.hasSuffix("/.design"), norm.count > "/.design".count {
            return String(norm.dropLast("/.design".count))
        }
        return nil
    }

    public static func detect(
        path rawPath: String,
        title: String? = nil,
        contentHint: String? = nil
    ) -> DesignCanvasArtifactDescriptor? {
        let norm = normalizePath(rawPath)
        guard !norm.isEmpty else { return nil }
        let lower = norm.lowercased()
        let fileName = (norm as NSString).lastPathComponent

        // 1. `.design/` workspace artifacts
        if let workspaceRoot = deriveWorkspaceRoot(norm) {
            let isDesignEntry = lower.hasSuffix("/.design")
                || lower.hasSuffix("/.design/project.json")
                || lower.hasSuffix("/.design/canvas.json")
                || (lower.contains("/.design/boards/") && lower.hasSuffix(".html"))
                || (lower.contains("/.design/exports/") && lower.hasSuffix(".html"))
            if isDesignEntry {
                let repoName = (workspaceRoot as NSString).lastPathComponent
                let cleanedTitle = title?.trimmingCharacters(in: .whitespacesAndNewlines)
                let resolvedTitle = (cleanedTitle?.isEmpty == false ? cleanedTitle! : (repoName.isEmpty ? "Design Canvas" : repoName))
                let kind: DesignCanvasArtifactKind
                if lower.contains("/.design/exports/") && lower.hasSuffix(".html") {
                    kind = fileName.lowercased().hasPrefix("claude-canvas") ? .claudeCanvasHtml : .standaloneCanvasHtml
                } else {
                    kind = .designWorkspace
                }
                return DesignCanvasArtifactDescriptor(
                    kind: kind,
                    title: resolvedTitle,
                    workspaceRoot: workspaceRoot,
                    entryPath: norm,
                    thumbnailPath: "\(workspaceRoot)/.design/snapshots/contact-sheet.jpg",
                    boardCountHint: nil,
                    subtitle: kind == .designWorkspace ? "AGY Design Workspace" : "AGY Design Export"
                )
            }
        }

        // 2. Standalone AGY `canvas.html`, `claude-canvas-*.html`, or `review-bundle*.html`
        if lower.hasSuffix(".html") || lower.hasSuffix(".htm") {
            let lowerFile = fileName.lowercased()
            let hasContentMarker: Bool
            if let hint = contentHint, !hint.isEmpty {
                hasContentMarker = hint.localizedCaseInsensitiveContains("data-agy-board")
                    || hint.localizedCaseInsensitiveContains("agy-design:sync")
                    || hint.localizedCaseInsensitiveContains("cd-canvas-artboard")
                    || hint.localizedCaseInsensitiveContains("design_app_get_boards")
            } else {
                hasContentMarker = false
            }
            let looksLikeCanvas = lowerFile == "canvas.html"
                || lowerFile.hasPrefix("claude-canvas")
                || lowerFile.hasPrefix("review-bundle")
                || hasContentMarker
            if looksLikeCanvas {
                let parentDir = (norm as NSString).deletingLastPathComponent
                let cleanedTitle = title?.trimmingCharacters(in: .whitespacesAndNewlines)
                let stem = fileName
                    .replacingOccurrences(of: ".html", with: "", options: [.caseInsensitive, .anchored, .backwards])
                    .replacingOccurrences(of: ".htm", with: "", options: [.caseInsensitive, .anchored, .backwards])
                let resolvedTitle = (cleanedTitle?.isEmpty == false ? cleanedTitle! : (stem.isEmpty ? "Design Canvas" : stem))
                let kind: DesignCanvasArtifactKind = lowerFile.hasPrefix("claude-canvas") ? .claudeCanvasHtml : .standaloneCanvasHtml
                return DesignCanvasArtifactDescriptor(
                    kind: kind,
                    title: resolvedTitle,
                    workspaceRoot: parentDir,
                    entryPath: norm,
                    thumbnailPath: nil,
                    boardCountHint: nil,
                    subtitle: kind == .claudeCanvasHtml ? "Claude Design Canvas" : "Design Canvas"
                )
            }
        }

        return nil
    }
}

/// Safe JavaScript invocation builder for `window.__AGY_NATIVE_BRIDGE_RESOLVE__`.
public enum DesignCanvasBridgeJavaScript {
    public static func resolveInvocation(responseJson: String) -> String {
        let escaped = escapeForJSStringLiteral(responseJson)
        return "window.__AGY_NATIVE_BRIDGE_RESOLVE__ && window.__AGY_NATIVE_BRIDGE_RESOLVE__(\"\(escaped)\");"
    }

    public static func escapeForJSStringLiteral(_ raw: String) -> String {
        var out = ""
        out.reserveCapacity(raw.count + 16)
        for scalar in raw.unicodeScalars {
            switch scalar {
            case "\\": out.append("\\\\")
            case "\"": out.append("\\\"")
            case "\n": out.append("\\n")
            case "\r": out.append("\\r")
            case "\t": out.append("\\t")
            case "\u{2028}": out.append("\\u2028")
            case "\u{2029}": out.append("\\u2029")
            default: out.unicodeScalars.append(scalar)
            }
        }
        return out
    }
}
