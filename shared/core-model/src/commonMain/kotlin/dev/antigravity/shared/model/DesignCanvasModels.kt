package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

@Serializable(with = DesignBoardPlatformSerializer::class)
public enum class DesignBoardPlatform {
    IOS,
    ANDROID,
    MINIPROGRAM,
    WEB,
    DECK,
    DOC,
    MOTION,
    THREE_D,
    ;

    public fun wireValue(): String = when (this) {
        IOS -> "ios"
        ANDROID -> "android"
        MINIPROGRAM -> "miniprogram"
        WEB -> "web"
        DECK -> "deck"
        DOC -> "doc"
        MOTION -> "motion"
        THREE_D -> "3d"
    }

    public companion object {
        public fun fromWire(raw: String?): DesignBoardPlatform = when (raw?.trim()?.lowercase()) {
            "ios" -> IOS
            "android" -> ANDROID
            "miniprogram" -> MINIPROGRAM
            "deck" -> DECK
            "doc" -> DOC
            "motion" -> MOTION
            "3d" -> THREE_D
            else -> WEB
        }
    }
}

@Serializable(with = DesignBoardStatusSerializer::class)
public enum class DesignBoardStatus {
    DRAFT,
    IN_REVIEW,
    APPROVED,
    IMPLEMENTED,
    ARCHIVED,
    ;

    public fun wireValue(): String = when (this) {
        DRAFT -> "draft"
        IN_REVIEW -> "in-review"
        APPROVED -> "approved"
        IMPLEMENTED -> "implemented"
        ARCHIVED -> "archived"
    }

    public companion object {
        public fun fromWire(raw: String?): DesignBoardStatus = when (raw?.trim()?.lowercase()) {
            "in-review", "in_review" -> IN_REVIEW
            "approved" -> APPROVED
            "implemented" -> IMPLEMENTED
            "archived" -> ARCHIVED
            else -> DRAFT
        }
    }
}

@Serializable(with = DesignWorkspaceSourceModeSerializer::class)
public enum class DesignWorkspaceSourceMode {
    LIVE_HOST,
    STANDALONE_HTML,
    OFFLINE_CACHE,
    DEMO_FALLBACK,
}

@Serializable(with = DesignArtifactKindSerializer::class)
public enum class DesignArtifactKind {
    DESIGN_WORKSPACE,
    STANDALONE_CANVAS_HTML,
    CLAUDE_CANVAS_HTML,
}

@Serializable(with = DesignExportFormatSerializer::class)
public enum class DesignExportFormat {
    PURE_SEMANTIC_HTML,
    STANDALONE_HTML,
    PNG,
    PDF,
    PPTX,
    ;

    public fun wireValue(): String = when (this) {
        PURE_SEMANTIC_HTML -> "pure-semantic-html"
        STANDALONE_HTML -> "standalone-html"
        PNG -> "png"
        PDF -> "pdf"
        PPTX -> "pptx"
    }

    public companion object {
        public fun fromWire(raw: String?): DesignExportFormat = when (raw?.trim()?.lowercase()) {
            "standalone-html", "html" -> STANDALONE_HTML
            "png", "image" -> PNG
            "pdf" -> PDF
            "pptx", "pptx-editable", "pptx-screenshots" -> PPTX
            else -> PURE_SEMANTIC_HTML
        }
    }
}

@Serializable(with = DesignPendingOpStatusSerializer::class)
public enum class DesignPendingOpStatus {
    QUEUED,
    SYNCING,
    SYNCED,
    FAILED,
}

public object DesignBoardPlatformSerializer : ResilientEnumSerializer<DesignBoardPlatform>(
    serialName = "dev.antigravity.shared.model.DesignBoardPlatform",
    entriesProvider = { DesignBoardPlatform.entries },
    fallbackProvider = { DesignBoardPlatform.WEB },
    extraMatcher = { raw -> DesignBoardPlatform.fromWire(raw) },
)

public object DesignBoardStatusSerializer : ResilientEnumSerializer<DesignBoardStatus>(
    serialName = "dev.antigravity.shared.model.DesignBoardStatus",
    entriesProvider = { DesignBoardStatus.entries },
    fallbackProvider = { DesignBoardStatus.DRAFT },
    extraMatcher = { raw -> DesignBoardStatus.fromWire(raw) },
)

public object DesignWorkspaceSourceModeSerializer : ResilientEnumSerializer<DesignWorkspaceSourceMode>(
    serialName = "dev.antigravity.shared.model.DesignWorkspaceSourceMode",
    entriesProvider = { DesignWorkspaceSourceMode.entries },
    fallbackProvider = { DesignWorkspaceSourceMode.DEMO_FALLBACK },
)

public object DesignArtifactKindSerializer : ResilientEnumSerializer<DesignArtifactKind>(
    serialName = "dev.antigravity.shared.model.DesignArtifactKind",
    entriesProvider = { DesignArtifactKind.entries },
    fallbackProvider = { DesignArtifactKind.STANDALONE_CANVAS_HTML },
)

public object DesignExportFormatSerializer : ResilientEnumSerializer<DesignExportFormat>(
    serialName = "dev.antigravity.shared.model.DesignExportFormat",
    entriesProvider = { DesignExportFormat.entries },
    fallbackProvider = { DesignExportFormat.PURE_SEMANTIC_HTML },
    extraMatcher = { raw -> DesignExportFormat.fromWire(raw) },
)

public object DesignPendingOpStatusSerializer : ResilientEnumSerializer<DesignPendingOpStatus>(
    serialName = "dev.antigravity.shared.model.DesignPendingOpStatus",
    entriesProvider = { DesignPendingOpStatus.entries },
    fallbackProvider = { DesignPendingOpStatus.QUEUED },
)

@Serializable
public data class DesignCameraState(
    public val tx: Double = 0.0,
    public val ty: Double = 0.0,
    public val z: Double = 1.0,
)

@Serializable
public data class DesignBoardSummary(
    public val id: String,
    public val uid: String? = null,
    public val label: String,
    public val file: String,
    public val platform: DesignBoardPlatform = DesignBoardPlatform.WEB,
    public val status: DesignBoardStatus = DesignBoardStatus.DRAFT,
    public val x: Double = 0.0,
    public val y: Double = 0.0,
    public val w: Double = 393.0,
    public val h: Double = 852.0,
    public val contentHash: String = "",
    public val snapshotPath: String? = null,
    public val dominantBg: String? = null,
    public val locked: Boolean = false,
)

@Serializable
public data class DesignFlowBranch(
    public val condition: String? = null,
    public val toBoard: String,
    public val transition: String? = null,
)

@Serializable
public data class DesignFlowEdge(
    public val id: String,
    public val fromBoard: String,
    public val triggerUeId: String? = null,
    public val toBoard: String? = null,
    public val branches: List<DesignFlowBranch> = emptyList(),
)

@Serializable
public data class DesignWorkspaceManifest(
    public val projectName: String,
    public val workspaceRoot: String,
    public val rev: Int = 1,
    public val activePacks: List<String> = emptyList(),
    public val boards: List<DesignBoardSummary> = emptyList(),
    public val flows: List<DesignFlowEdge> = emptyList(),
    public val defaultCamera: DesignCameraState = DesignCameraState(),
    public val tokensCss: String = "",
    public val tweaksJson: String = "{}",
    public val commentsJson: String = "{\"threads\":{}}",
    public val sourceMode: DesignWorkspaceSourceMode = DesignWorkspaceSourceMode.LIVE_HOST,
)

@Serializable
public data class DesignBoardPayload(
    public val boardId: String,
    public val html: String,
    public val css: String = "",
    public val contentHash: String = "",
    public val snapshotDataUri: String? = null,
)

@Serializable
public data class DesignSnapshotPayload(
    public val boardId: String,
    public val hash: String,
    public val mimeType: String,
    public val base64Data: String,
    public val dataUri: String = "data:$mimeType;base64,$base64Data",
    public val source: String = "snapshot",
    public val width: Int = 393,
    public val height: Int = 852,
)

@Serializable
public data class DesignPendingOp(
    public val clientOpId: String,
    public val method: String,
    public val boardId: String? = null,
    public val paramsJson: String,
    public val baseRev: Int,
    public val createdAtEpochMs: Long = 0L,
    public val status: DesignPendingOpStatus = DesignPendingOpStatus.QUEUED,
)

@Serializable
public data class DesignArtifactDetection(
    public val kind: DesignArtifactKind,
    public val title: String,
    public val workspaceRoot: String,
    public val entryPath: String,
    public val thumbnailPath: String? = null,
    public val boardCountHint: Int? = null,
    public val subtitle: String = "AGY Design",
)

@Serializable
public data class DesignCanvasRpcRequest(
    public val id: String,
    public val method: String,
    public val paramsJson: String = "{}",
)

@Serializable
public data class DesignCanvasRpcResponse(
    public val id: String,
    public val ok: Boolean,
    public val resultJson: String? = null,
    public val errorCode: String? = null,
    public val errorMessage: String? = null,
)

@Serializable
public data class DesignExportArtifact(
    public val format: DesignExportFormat,
    public val filename: String,
    public val mimeType: String,
    public val textContent: String? = null,
    public val base64Data: String? = null,
)

/**
 * Pure deterministic detector identifying AGY Design workspaces (`.design/`),
 * standalone `canvas.html` bundles, and Claude-exported design canvases inside
 * conversation messages, artifact snapshots, and `<agent-embed>` links.
 */
public object DesignArtifactDetector {
    private val embedSrcRegex = Regex(
        """<agent-embed\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val fileLinkRegex = Regex(
        """file://([^\s)'"<>]+)""",
        RegexOption.IGNORE_CASE,
    )

    public fun normalizePath(raw: String): String {
        val trimmed = raw.trim()
        val withoutScheme = when {
            trimmed.startsWith("file://", ignoreCase = true) -> trimmed.removePrefix("file://")
            else -> trimmed
        }
        return withoutScheme.substringBefore('#').substringBefore('?').replace('\\', '/')
    }

    public fun deriveWorkspaceRoot(rawPath: String): String? {
        val norm = normalizePath(rawPath)
        val marker = "/.design/"
        val idx = norm.indexOf(marker)
        if (idx > 0) {
            return norm.substring(0, idx)
        }
        if (norm.endsWith("/.design")) {
            return norm.removeSuffix("/.design")
        }
        return null
    }

    public fun detectFromPath(
        rawPath: String,
        title: String? = null,
        contentHint: String? = null,
    ): DesignArtifactDetection? {
        val norm = normalizePath(rawPath)
        if (norm.isEmpty()) return null
        val lower = norm.lowercase()
        val fileName = norm.substringAfterLast('/')

        // 1. AGY Design `.design/` workspace artifacts
        val workspaceRoot = deriveWorkspaceRoot(norm)
        if (workspaceRoot != null) {
            val isDesignEntry = lower.endsWith("/.design") ||
                lower.endsWith("/.design/project.json") ||
                lower.endsWith("/.design/canvas.json") ||
                lower.contains("/.design/boards/") && lower.endsWith(".html") ||
                lower.contains("/.design/exports/") && lower.endsWith(".html")
            if (isDesignEntry) {
                val repoName = workspaceRoot.substringAfterLast('/').ifBlank { "Design Canvas" }
                val resolvedTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: repoName
                val kind = if (lower.contains("/.design/exports/") && lower.endsWith(".html")) {
                    if (fileName.lowercase().startsWith("claude-canvas")) {
                        DesignArtifactKind.CLAUDE_CANVAS_HTML
                    } else {
                        DesignArtifactKind.STANDALONE_CANVAS_HTML
                    }
                } else {
                    DesignArtifactKind.DESIGN_WORKSPACE
                }
                return DesignArtifactDetection(
                    kind = kind,
                    title = resolvedTitle,
                    workspaceRoot = workspaceRoot,
                    entryPath = norm,
                    thumbnailPath = "$workspaceRoot/.design/snapshots/contact-sheet.jpg",
                    subtitle = if (kind == DesignArtifactKind.DESIGN_WORKSPACE) "AGY Design Workspace" else "AGY Design Export",
                )
            }
        }

        // 2. Standalone AGY canvas.html or Claude canvas HTML exports
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            val looksLikeAgyCanvas = fileName.equals("canvas.html", ignoreCase = true) ||
                fileName.lowercase().startsWith("claude-canvas") ||
                fileName.lowercase().startsWith("review-bundle") ||
                (contentHint != null && (
                    contentHint.contains("data-agy-board", ignoreCase = true) ||
                        contentHint.contains("agy-design:sync", ignoreCase = true) ||
                        contentHint.contains("cd-canvas-artboard", ignoreCase = true) ||
                        contentHint.contains("design_app_get_boards", ignoreCase = true)
                    ))
            if (looksLikeAgyCanvas) {
                val parentDir = norm.substringBeforeLast('/', missingDelimiterValue = "")
                val display = title?.trim()?.takeIf { it.isNotEmpty() }
                    ?: fileName.removeSuffix(".html").removeSuffix(".htm")
                val kind = if (fileName.lowercase().startsWith("claude-canvas")) {
                    DesignArtifactKind.CLAUDE_CANVAS_HTML
                } else {
                    DesignArtifactKind.STANDALONE_CANVAS_HTML
                }
                return DesignArtifactDetection(
                    kind = kind,
                    title = display,
                    workspaceRoot = parentDir,
                    entryPath = norm,
                    subtitle = if (kind == DesignArtifactKind.CLAUDE_CANVAS_HTML) "Claude Design Canvas" else "Design Canvas",
                )
            }
        }

        return null
    }

    public fun detectFromMessage(markdown: String): List<DesignArtifactDetection> {
        if (markdown.isBlank()) return emptyList()
        val seen = linkedMapOf<String, DesignArtifactDetection>()
        for (match in embedSrcRegex.findAll(markdown)) {
            val src = match.groupValues.getOrNull(1) ?: continue
            val detected = detectFromPath(src) ?: continue
            if (!seen.containsKey(detected.entryPath)) {
                seen[detected.entryPath] = detected
            }
        }
        for (match in fileLinkRegex.findAll(markdown)) {
            val raw = match.groupValues.getOrNull(1) ?: continue
            val detected = detectFromPath(raw) ?: continue
            if (!seen.containsKey(detected.entryPath)) {
                seen[detected.entryPath] = detected
            }
        }
        return seen.values.toList()
    }
}
