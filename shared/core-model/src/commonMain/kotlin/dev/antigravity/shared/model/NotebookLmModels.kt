package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * The five formats in the Sync to NotebookLM format menu (`v2-ds-notebooklm`, `v2-ds-notebooklm-notes`).
 * The first four are written by the agent (`isAiDistill = true`); [QUICK_CLEAN] runs locally on the phone.
 */
@Serializable(with = NotebookLmFormatSerializer::class)
public enum class NotebookLmFormat(
    public val isAiDistill: Boolean,
) {
    STUDY_NOTES(true),
    SUMMARY(true),
    DOCUMENT(true),
    BLOG_POST(true),
    QUICK_CLEAN(false),
    ;

    public fun label(language: AppLanguage): String = when (this) {
        STUDY_NOTES -> UeWords.studyNotes(language)
        SUMMARY -> UeWords.summaryFormat(language)
        DOCUMENT -> UeWords.documentFormat(language)
        BLOG_POST -> UeWords.blogPost(language)
        QUICK_CLEAN -> UeWords.quickClean(language)
    }

    public fun subtitle(language: AppLanguage): String = when (this) {
        STUDY_NOTES -> UeWords.studyNotesWhy(language)
        SUMMARY -> UeWords.summaryWhy(language)
        DOCUMENT -> UeWords.documentWhy(language)
        BLOG_POST -> UeWords.blogPostWhy(language)
        QUICK_CLEAN -> UeWords.quickCleanWhy(language)
    }

    /** Lowercase noun used in `Distilling {what}` (`Distilling study notes` / `正在提炼学习笔记`). */
    public fun distillingTarget(language: AppLanguage): String = when (language) {
        AppLanguage.ZH_HANS -> label(language)
        AppLanguage.ENGLISH -> label(language).lowercase()
    }

    public companion object {
        public val aiFormats: List<NotebookLmFormat> = listOf(STUDY_NOTES, SUMMARY, DOCUMENT, BLOG_POST)
    }
}

public object NotebookLmFormatSerializer : ResilientEnumSerializer<NotebookLmFormat>(
    serialName = "dev.antigravity.shared.model.NotebookLmFormat",
    entriesProvider = { NotebookLmFormat.entries },
    fallbackProvider = { NotebookLmFormat.STUDY_NOTES },
)

/** How Markdown files and pictures selected in the Artifacts list are sent. */
@Serializable(with = NotebookLmMarkdownImageModeSerializer::class)
public enum class NotebookLmMarkdownImageMode {
    MERGED_INTO_NOTE,
    SEPARATE_SOURCE,
    ;

    public fun label(language: AppLanguage): String = when (this) {
        MERGED_INTO_NOTE -> UeWords.intoTheNote(language)
        SEPARATE_SOURCE -> UeWords.ownSource(language)
    }
}

public object NotebookLmMarkdownImageModeSerializer : ResilientEnumSerializer<NotebookLmMarkdownImageMode>(
    serialName = "dev.antigravity.shared.model.NotebookLmMarkdownImageMode",
    entriesProvider = { NotebookLmMarkdownImageMode.entries },
    fallbackProvider = { NotebookLmMarkdownImageMode.MERGED_INTO_NOTE },
)

/** When a conversation was synced before, defaults to [ONLY_NEW] since NotebookLM cannot replace sources yet. */
@Serializable(with = NotebookLmIncrementalScopeSerializer::class)
public enum class NotebookLmIncrementalScope {
    ONLY_NEW,
    ALL_OF_IT,
    ;

    public fun label(language: AppLanguage): String = when (this) {
        ONLY_NEW -> UeWords.onlyNew(language)
        ALL_OF_IT -> UeWords.allOfIt(language)
    }
}

public object NotebookLmIncrementalScopeSerializer : ResilientEnumSerializer<NotebookLmIncrementalScope>(
    serialName = "dev.antigravity.shared.model.NotebookLmIncrementalScope",
    entriesProvider = { NotebookLmIncrementalScope.entries },
    fallbackProvider = { NotebookLmIncrementalScope.ONLY_NEW },
)

/** Classification of every PocketIon artifact / embed file against Google's Gemini Notebook API (`sources`). */
@Serializable(with = NotebookLmArtifactDispositionSerializer::class)
public enum class NotebookLmArtifactDisposition {
    MARKDOWN_TEXT,
    IMAGE,
    DIRECT_DOCUMENT,
    AUDIO,
    WEB_LINK,
    CONVERT_HTML_TO_PDF,
    CONVERT_SVG_TO_PNG,
    CONVERT_NOTEBOOK_TO_MARKDOWN,
    CONVERT_CODE_TO_MARKDOWN,
    UNSUPPORTED_VIDEO,
    UNSUPPORTED_FORMAT,
    UNSUPPORTED_LINK,
    UNSUPPORTED_OVER_LIMIT,
    UNSUPPORTED_KIND,
    ;

    public val isSelectable: Boolean
        get() = when (this) {
            UNSUPPORTED_VIDEO,
            UNSUPPORTED_FORMAT,
            UNSUPPORTED_LINK,
            UNSUPPORTED_OVER_LIMIT,
            UNSUPPORTED_KIND,
            -> false
            else -> true
        }

    public val followsMarkdownImageMode: Boolean
        get() = this == MARKDOWN_TEXT || this == IMAGE
}

public object NotebookLmArtifactDispositionSerializer : ResilientEnumSerializer<NotebookLmArtifactDisposition>(
    serialName = "dev.antigravity.shared.model.NotebookLmArtifactDisposition",
    entriesProvider = { NotebookLmArtifactDisposition.entries },
    fallbackProvider = { NotebookLmArtifactDisposition.UNSUPPORTED_KIND },
)

/** One classified artifact row in the NotebookLM Artifacts picker (`v2-ios-notebooklm-picker`). */
@Serializable
public data class NotebookLmArtifactItem(
    public val artifactPath: String,
    public val displayName: String,
    public val fileExtension: String,
    public val mimeType: String,
    public val sizeBytes: Long = 0L,
    public val urlTarget: String? = null,
    public val disposition: NotebookLmArtifactDisposition,
    public val defaultSelected: Boolean,
    public val inlineContent: String = "",
) {
    public val id: String get() = artifactPath
    public val isSelectable: Boolean get() = disposition.isSelectable

    public fun subtitle(
        language: AppLanguage,
        markdownImageMode: NotebookLmMarkdownImageMode,
    ): String = when (disposition) {
        NotebookLmArtifactDisposition.MARKDOWN_TEXT,
        NotebookLmArtifactDisposition.IMAGE,
        -> markdownImageMode.label(language)

        NotebookLmArtifactDisposition.DIRECT_DOCUMENT -> {
            val kindLabel = directDocLabel(fileExtension, language)
            val sizeLabel = formatByteSize(sizeBytes)
            if (sizeLabel != null) "$kindLabel · $sizeLabel" else kindLabel
        }

        NotebookLmArtifactDisposition.AUDIO -> UeWords.audioTranscribed(language)
        NotebookLmArtifactDisposition.WEB_LINK -> UeWords.linkAsSource(language)
        NotebookLmArtifactDisposition.CONVERT_HTML_TO_PDF -> UeWords.asPdf(language)
        NotebookLmArtifactDisposition.CONVERT_SVG_TO_PNG -> UeWords.asPng(language)
        NotebookLmArtifactDisposition.CONVERT_NOTEBOOK_TO_MARKDOWN -> UeWords.notebookAsMarkdown(language)
        NotebookLmArtifactDisposition.CONVERT_CODE_TO_MARKDOWN -> UeWords.codeAsMarkdown(language)
        NotebookLmArtifactDisposition.UNSUPPORTED_VIDEO -> UeWords.videoNotTaken(language)
        NotebookLmArtifactDisposition.UNSUPPORTED_FORMAT -> UeWords.formatNotTaken(language)
        NotebookLmArtifactDisposition.UNSUPPORTED_LINK -> UeWords.linkNotTaken(language)
        NotebookLmArtifactDisposition.UNSUPPORTED_OVER_LIMIT -> UeWords.overLimit(language)
        NotebookLmArtifactDisposition.UNSUPPORTED_KIND -> UeWords.kindNotTaken(language)
    }

    private companion object {
        fun directDocLabel(ext: String, language: AppLanguage): String = when (ext.lowercase()) {
            "pdf" -> "PDF"
            "docx" -> UeWords.whatDocument("Word", language)
            "pptx" -> "PowerPoint"
            "odt" -> "ODT"
            "rtf" -> "RTF"
            "epub" -> "EPUB"
            "csv" -> "CSV"
            else -> ext.uppercase().ifBlank { "Document" }
        }

        fun formatByteSize(bytes: Long): String? {
            if (bytes <= 0L) return null
            val kb = bytes / 1024.0
            if (kb < 1024.0) return "${kb.toInt().coerceAtLeast(1)} KB"
            val mb = kb / 1024.0
            val rounded = ((mb * 10.0) + 0.5).toInt() / 10.0
            return "$rounded MB"
        }
    }
}

/** Deterministic classifier mapping PocketIon artifacts to NotebookLM API capabilities (`200 MiB` upload cap). */
public object NotebookLmArtifactClassifier {
    public const val MAX_UPLOAD_BYTES: Long = 209_715_200L // 200 MiB
    public const val MAX_INLINE_TEXT_BYTES: Int = 1_000_000 // 1 MB

    private val DIRECT_DOC_EXTS = setOf("pdf", "docx", "pptx", "odt", "rtf", "epub", "csv")
    private val UNSUPPORTED_OFFICE_EXTS = setOf("xlsx", "xls", "ods", "doc", "ppt", "odp", "pages", "numbers")
    private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "bmp", "tif", "tiff", "avif", "ico")
    private val AUDIO_EXTS = setOf("mp3", "wav", "m4a", "aac", "ogg", "flac", "opus", "amr", "aiff")
    private val VIDEO_EXTS = setOf("mp4", "m4v", "mov", "webm", "avi", "mkv")
    private val CODE_EXTS = setOf(
        "json", "xml", "js", "mjs", "cjs", "css", "tsv", "log", "yaml", "yml", "toml", "ini",
        "cfg", "conf", "properties", "gradle", "kts", "kt", "java", "swift", "m", "mm", "h",
        "hpp", "c", "cc", "cpp", "cs", "go", "rs", "py", "rb", "php", "dart", "lua", "r",
        "scala", "ts", "tsx", "jsx", "vue", "svelte", "scss", "less", "sh", "bash", "zsh",
        "fish", "ps1", "sql", "graphql", "proto", "diff", "patch", "mmd", "mermaid",
    )
    private val SECRET_EXTS = setOf("env", "pem", "key", "p12", "pfx", "jks", "keystore")

    public fun classify(
        artifact: ArtifactSnapshot,
        sizeBytes: Long = artifact.content.encodeToByteArray().size.toLong(),
    ): NotebookLmArtifactItem {
        val path = artifact.artifactPath.trim()
        val normalized = ResolvedEmbedResource.normalizePath(path)
        val base = normalized.trimEnd('/').substringAfterLast('/').ifBlank { artifact.title.ifBlank { path } }
        val ext = base.substringAfterLast('.', "").lowercase().takeIf { base.contains('.') }.orEmpty()
        val lowerBase = base.lowercase()

        // URL bookmark artifact (`.url.json`)
        if (artifact.kind == ArtifactKind.URL_BOOKMARK || lowerBase.endsWith(".url.json")) {
            val parsed = parseUrlBookmark(artifact.content)
            val title = parsed?.first?.takeIf { it.isNotBlank() } ?: artifact.title.ifBlank { base }
            val url = parsed?.second?.trim().orEmpty()
            val isSupported = NotebookLmWebLinkExtractor.isPublicNotebookLmUrl(url)
            return NotebookLmArtifactItem(
                artifactPath = path,
                displayName = title,
                fileExtension = "url",
                mimeType = "text/uri-list",
                sizeBytes = 0L,
                urlTarget = url.takeIf { it.isNotEmpty() },
                disposition = if (isSupported) NotebookLmArtifactDisposition.WEB_LINK else NotebookLmArtifactDisposition.UNSUPPORTED_LINK,
                defaultSelected = false,
                inlineContent = artifact.content,
            )
        }

        // Reject secret-bearing files unconditionally.
        if (ext in SECRET_EXTS || lowerBase == ".env" || lowerBase.startsWith(".env.")) {
            return NotebookLmArtifactItem(
                artifactPath = path,
                displayName = base,
                fileExtension = ext,
                mimeType = "application/octet-stream",
                sizeBytes = sizeBytes,
                disposition = NotebookLmArtifactDisposition.UNSUPPORTED_KIND,
                defaultSelected = false,
            )
        }

        // Over 200 MiB upload limit.
        if (sizeBytes > MAX_UPLOAD_BYTES) {
            return NotebookLmArtifactItem(
                artifactPath = path,
                displayName = base,
                fileExtension = ext,
                mimeType = inferUploadMimeType(ext),
                sizeBytes = sizeBytes,
                disposition = NotebookLmArtifactDisposition.UNSUPPORTED_OVER_LIMIT,
                defaultSelected = false,
            )
        }

        val disposition = when {
            artifact.kind == ArtifactKind.VIDEO_ASSET || ext in VIDEO_EXTS -> NotebookLmArtifactDisposition.UNSUPPORTED_VIDEO
            ext in UNSUPPORTED_OFFICE_EXTS -> NotebookLmArtifactDisposition.UNSUPPORTED_FORMAT
            artifact.kind == ArtifactKind.GENERATIVE_UI_HTML || ext == "html" || ext == "htm" ->
                NotebookLmArtifactDisposition.CONVERT_HTML_TO_PDF
            ext == "svg" -> NotebookLmArtifactDisposition.CONVERT_SVG_TO_PNG
            artifact.kind == ArtifactKind.JUPYTER_NOTEBOOK || ext == "ipynb" ->
                NotebookLmArtifactDisposition.CONVERT_NOTEBOOK_TO_MARKDOWN
            artifact.kind == ArtifactKind.IMAGE_ASSET || ext in IMAGE_EXTS ->
                NotebookLmArtifactDisposition.IMAGE
            artifact.kind == ArtifactKind.PDF_DOCUMENT || ext in DIRECT_DOC_EXTS ->
                NotebookLmArtifactDisposition.DIRECT_DOCUMENT
            ext in AUDIO_EXTS -> NotebookLmArtifactDisposition.AUDIO
            ext == "md" || ext == "markdown" || ext == "txt" ||
                artifact.kind == ArtifactKind.IMPLEMENTATION_PLAN ||
                artifact.kind == ArtifactKind.WALKTHROUGH ||
                artifact.kind == ArtifactKind.TASK_LIST ->
                NotebookLmArtifactDisposition.MARKDOWN_TEXT
            ext in CODE_EXTS -> NotebookLmArtifactDisposition.CONVERT_CODE_TO_MARKDOWN
            else -> NotebookLmArtifactDisposition.UNSUPPORTED_KIND
        }

        // Per v2-ds-notebooklm-notes: "Picked at first: Documents, pages and pictures the agent made.
        // Not by themselves: code, recordings, links, your own files."
        val defaultSelected = when (disposition) {
            NotebookLmArtifactDisposition.MARKDOWN_TEXT,
            NotebookLmArtifactDisposition.IMAGE,
            NotebookLmArtifactDisposition.CONVERT_HTML_TO_PDF,
            -> true
            else -> false
        }

        return NotebookLmArtifactItem(
            artifactPath = path,
            displayName = base,
            fileExtension = ext,
            mimeType = inferUploadMimeType(ext),
            sizeBytes = sizeBytes,
            disposition = disposition,
            defaultSelected = defaultSelected,
            inlineContent = artifact.content,
        )
    }

    public fun inferUploadMimeType(ext: String): String = when (ext.lowercase()) {
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "rtf" -> "application/rtf"
        "epub" -> "application/epub+zip"
        "csv" -> "text/csv"
        "md", "markdown" -> "text/markdown"
        "txt" -> "text/plain"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "bmp" -> "image/bmp"
        "tif", "tiff" -> "image/tiff"
        "avif" -> "image/avif"
        "ico" -> "image/x-icon"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg" -> "audio/ogg"
        "flac" -> "audio/flac"
        else -> "application/octet-stream"
    }

    private fun parseUrlBookmark(raw: String): Pair<String, String>? {
        if (raw.isBlank()) return null
        val urlRegex = Regex("\"url\"\\s*:\\s*\"([^\"]+)\"")
        val titleRegex = Regex("\"title\"\\s*:\\s*\"([^\"]+)\"")
        val url = urlRegex.find(raw)?.groupValues?.getOrNull(1)?.trim() ?: return null
        val title = titleRegex.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return title to url
    }
}

/** Block types supported in PocketIon's inline Notion-style note editor (`v2-ds-notebooklm-notes`). */
@Serializable(with = NotebookLmNoteBlockKindSerializer::class)
public enum class NotebookLmNoteBlockKind {
    TEXT,
    HEADING,
    BULLETED_LIST,
    NUMBERED_LIST,
    CHECKLIST,
    CODE_BLOCK,
    FIGURE,
    ;

    public fun label(language: AppLanguage): String = when (this) {
        TEXT -> UeWords.text(language)
        HEADING -> UeWords.heading(language)
        BULLETED_LIST -> UeWords.bulletedList(language)
        NUMBERED_LIST -> UeWords.numberedList(language)
        CHECKLIST -> UeWords.checklist(language)
        CODE_BLOCK -> UeWords.codeBlock(language)
        FIGURE -> UeWords.text(language)
    }

    public companion object {
        /** Six text-editable kinds shown in the keyboard `Turn into` menu (`v2_notebook.py` BLOCKS). */
        public val editableTextKinds: List<NotebookLmNoteBlockKind> = listOf(
            TEXT,
            HEADING,
            BULLETED_LIST,
            NUMBERED_LIST,
            CHECKLIST,
            CODE_BLOCK,
        )
    }
}

public object NotebookLmNoteBlockKindSerializer : ResilientEnumSerializer<NotebookLmNoteBlockKind>(
    serialName = "dev.antigravity.shared.model.NotebookLmNoteBlockKind",
    entriesProvider = { NotebookLmNoteBlockKind.entries },
    fallbackProvider = { NotebookLmNoteBlockKind.TEXT },
)

@Serializable
public data class NotebookLmNoteBlock(
    public val id: String,
    public val kind: NotebookLmNoteBlockKind,
    public val text: String,
    public val checked: Boolean = false,
    public val imagePath: String? = null,
    public val imageLabel: String? = null,
)

/** Structured, editable note document rendered in Preview / Reading and serialized to Markdown or PDF. */
@Serializable
public data class NotebookLmNoteDocument(
    public val title: String,
    public val blocks: List<NotebookLmNoteBlock>,
) {
    /** Per `v2-ds-notebooklm-notes`: when a picture stands in the note, the note goes as a PDF. */
    public val hasEmbeddedPictures: Boolean
        get() = blocks.any { it.kind == NotebookLmNoteBlockKind.FIGURE }

    public fun toMarkdown(): String {
        val sb = StringBuilder()
        var numberedIndex = 1
        blocks.forEachIndexed { idx, block ->
            if (block.kind != NotebookLmNoteBlockKind.NUMBERED_LIST) {
                numberedIndex = 1
            }
            when (block.kind) {
                NotebookLmNoteBlockKind.HEADING -> {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append("## ").append(block.text.trim()).append("\n\n")
                }

                NotebookLmNoteBlockKind.TEXT -> {
                    sb.append(block.text.trim()).append("\n\n")
                }

                NotebookLmNoteBlockKind.BULLETED_LIST -> {
                    sb.append("- ").append(block.text.trim()).append("\n")
                    val nextKind = blocks.getOrNull(idx + 1)?.kind
                    if (nextKind != NotebookLmNoteBlockKind.BULLETED_LIST) sb.append("\n")
                }

                NotebookLmNoteBlockKind.NUMBERED_LIST -> {
                    sb.append(numberedIndex++).append(". ").append(block.text.trim()).append("\n")
                    val nextKind = blocks.getOrNull(idx + 1)?.kind
                    if (nextKind != NotebookLmNoteBlockKind.NUMBERED_LIST) sb.append("\n")
                }

                NotebookLmNoteBlockKind.CHECKLIST -> {
                    val box = if (block.checked) "[x]" else "[ ]"
                    sb.append("- ").append(box).append(" ").append(block.text.trim()).append("\n")
                    val nextKind = blocks.getOrNull(idx + 1)?.kind
                    if (nextKind != NotebookLmNoteBlockKind.CHECKLIST) sb.append("\n")
                }

                NotebookLmNoteBlockKind.CODE_BLOCK -> {
                    sb.append("```\n").append(block.text.trimEnd()).append("\n```\n\n")
                }

                NotebookLmNoteBlockKind.FIGURE -> {
                    val label = block.imageLabel?.takeIf { it.isNotBlank() } ?: "Figure"
                    val caption = block.text.trim()
                    if (caption.isNotEmpty()) {
                        sb.append("[").append(label).append("] ").append(caption).append("\n\n")
                    } else {
                        sb.append("[").append(label).append("]\n\n")
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    public companion object {
        public const val MAX_TITLE_CHARS: Int = 500

        /** Parses plain Markdown into editable [NotebookLmNoteBlock] items, resolving figure markers when present. */
        public fun fromMarkdown(
            title: String,
            markdown: String,
            figureLookup: Map<String, String> = emptyMap(),
        ): NotebookLmNoteDocument {
            val lines = markdown.replace("\r\n", "\n").split("\n")
            val blocks = mutableListOf<NotebookLmNoteBlock>()
            var blockIndex = 0
            fun nextId(): String = "blk-${blockIndex++}"

            var i = 0
            val paragraphBuffer = mutableListOf<String>()
            fun flushParagraph() {
                if (paragraphBuffer.isEmpty()) return
                val joined = paragraphBuffer.joinToString("\n").trim()
                paragraphBuffer.clear()
                if (joined.isNotEmpty()) {
                    blocks += NotebookLmNoteBlock(nextId(), NotebookLmNoteBlockKind.TEXT, joined)
                }
            }

            val imgRegex = Regex("^!\\[([^\\]]*)\\]\\(([^)]+)\\)$")
            val numberedRegex = Regex("^\\d+\\.\\s+(.*)$")
            val checklistRegex = Regex("^[-*]\\s+\\[([ xX])\\]\\s+(.*)$")
            val bulletRegex = Regex("^[-*•]\\s+(.*)$")

            while (i < lines.size) {
                val raw = lines[i]
                val trimmed = raw.trim()

                if (trimmed.isEmpty()) {
                    flushParagraph()
                    i++
                    continue
                }

                if (trimmed.startsWith("```")) {
                    flushParagraph()
                    i++
                    val codeLines = mutableListOf<String>()
                    while (i < lines.size && !lines[i].trim().startsWith("```")) {
                        codeLines += lines[i]
                        i++
                    }
                    if (i < lines.size) i++ // consume closing fence
                    blocks += NotebookLmNoteBlock(
                        id = nextId(),
                        kind = NotebookLmNoteBlockKind.CODE_BLOCK,
                        text = codeLines.joinToString("\n"),
                    )
                    continue
                }

                if (trimmed.startsWith("#")) {
                    flushParagraph()
                    val headingText = trimmed.trimStart('#').trim()
                    if (headingText.isNotEmpty()) {
                        blocks += NotebookLmNoteBlock(nextId(), NotebookLmNoteBlockKind.HEADING, headingText)
                    }
                    i++
                    continue
                }

                val imgMatch = imgRegex.matchEntire(trimmed)
                if (imgMatch != null) {
                    flushParagraph()
                    val alt = imgMatch.groupValues[1].trim()
                    val target = imgMatch.groupValues[2].trim()
                    val resolvedPath = figureLookup[target] ?: figureLookup[target.substringAfterLast('/')] ?: target
                    blocks += NotebookLmNoteBlock(
                        id = nextId(),
                        kind = NotebookLmNoteBlockKind.FIGURE,
                        text = alt,
                        imagePath = resolvedPath,
                        imageLabel = target.substringAfterLast('/'),
                    )
                    i++
                    continue
                }

                val checkMatch = checklistRegex.matchEntire(trimmed)
                if (checkMatch != null) {
                    flushParagraph()
                    blocks += NotebookLmNoteBlock(
                        id = nextId(),
                        kind = NotebookLmNoteBlockKind.CHECKLIST,
                        text = checkMatch.groupValues[2].trim(),
                        checked = checkMatch.groupValues[1].equals("x", ignoreCase = true),
                    )
                    i++
                    continue
                }

                val numMatch = numberedRegex.matchEntire(trimmed)
                if (numMatch != null) {
                    flushParagraph()
                    blocks += NotebookLmNoteBlock(
                        id = nextId(),
                        kind = NotebookLmNoteBlockKind.NUMBERED_LIST,
                        text = numMatch.groupValues[1].trim(),
                    )
                    i++
                    continue
                }

                val bulletMatch = bulletRegex.matchEntire(trimmed)
                if (bulletMatch != null) {
                    flushParagraph()
                    blocks += NotebookLmNoteBlock(
                        id = nextId(),
                        kind = NotebookLmNoteBlockKind.BULLETED_LIST,
                        text = bulletMatch.groupValues[1].trim(),
                    )
                    i++
                    continue
                }

                paragraphBuffer += raw
                i++
            }
            flushParagraph()

            val finalBlocks = if (blocks.isEmpty()) {
                listOf(NotebookLmNoteBlock("blk-0", NotebookLmNoteBlockKind.TEXT, ""))
            } else {
                blocks
            }
            return NotebookLmNoteDocument(
                title = title.trim().take(MAX_TITLE_CHARS),
                blocks = finalBlocks,
            )
        }
    }
}

/** Immutable undo/redo history for PocketIon's inline note editor (`Undo` / `Redo` in the keyboard toolbar). */
public data class NotebookLmNoteEditorHistory(
    public val current: NotebookLmNoteDocument,
    public val undoStack: List<NotebookLmNoteDocument> = emptyList(),
    public val redoStack: List<NotebookLmNoteDocument> = emptyList(),
    public val focusedBlockId: String? = null,
) {
    public val canUndo: Boolean get() = undoStack.isNotEmpty()
    public val canRedo: Boolean get() = redoStack.isNotEmpty()

    public val focusedBlock: NotebookLmNoteBlock?
        get() = focusedBlockId?.let { id -> current.blocks.firstOrNull { it.id == id } }

    public fun commit(next: NotebookLmNoteDocument, nextFocusedId: String? = focusedBlockId): NotebookLmNoteEditorHistory {
        if (next == current) return copy(focusedBlockId = nextFocusedId)
        val boundedUndo = (undoStack + current).takeLast(MAX_UNDO_DEPTH)
        return NotebookLmNoteEditorHistory(
            current = next,
            undoStack = boundedUndo,
            redoStack = emptyList(),
            focusedBlockId = nextFocusedId,
        )
    }

    public fun updateTitle(newTitle: String): NotebookLmNoteEditorHistory =
        commit(current.copy(title = newTitle.take(NotebookLmNoteDocument.MAX_TITLE_CHARS)))

    public fun updateBlockText(blockId: String, newText: String): NotebookLmNoteEditorHistory {
        val nextBlocks = current.blocks.map { blk ->
            if (blk.id == blockId) blk.copy(text = newText) else blk
        }
        return commit(current.copy(blocks = nextBlocks), nextFocusedId = blockId)
    }

    public fun toggleChecklist(blockId: String): NotebookLmNoteEditorHistory {
        val nextBlocks = current.blocks.map { blk ->
            if (blk.id == blockId && blk.kind == NotebookLmNoteBlockKind.CHECKLIST) {
                blk.copy(checked = !blk.checked)
            } else {
                blk
            }
        }
        return commit(current.copy(blocks = nextBlocks), nextFocusedId = blockId)
    }

    public fun turnBlockInto(blockId: String, targetKind: NotebookLmNoteBlockKind): NotebookLmNoteEditorHistory {
        if (targetKind == NotebookLmNoteBlockKind.FIGURE) return this
        val nextBlocks = current.blocks.map { blk ->
            if (blk.id == blockId && blk.kind != NotebookLmNoteBlockKind.FIGURE) {
                blk.copy(kind = targetKind)
            } else {
                blk
            }
        }
        return commit(current.copy(blocks = nextBlocks), nextFocusedId = blockId)
    }

    public fun toggleBoldOnFocusedBlock(): NotebookLmNoteEditorHistory {
        val blk = focusedBlock ?: return this
        if (blk.kind == NotebookLmNoteBlockKind.CODE_BLOCK || blk.kind == NotebookLmNoteBlockKind.FIGURE) return this
        val trimmed = blk.text.trim()
        if (trimmed.isEmpty()) return this
        val nextText = if (trimmed.startsWith("**") && trimmed.endsWith("**") && trimmed.length >= 4) {
            trimmed.removePrefix("**").removeSuffix("**")
        } else {
            "**$trimmed**"
        }
        return updateBlockText(blk.id, nextText)
    }

    public fun deleteBlock(blockId: String): NotebookLmNoteEditorHistory {
        val idx = current.blocks.indexOfFirst { it.id == blockId }
        if (idx < 0) return this
        val remaining = current.blocks.filterNot { it.id == blockId }
        val safeRemaining = remaining.ifEmpty {
            listOf(NotebookLmNoteBlock("blk-empty", NotebookLmNoteBlockKind.TEXT, ""))
        }
        val nextFocus = safeRemaining.getOrNull((idx - 1).coerceAtLeast(0))?.id
        return commit(current.copy(blocks = safeRemaining), nextFocusedId = nextFocus)
    }

    public fun undo(): NotebookLmNoteEditorHistory {
        val prev = undoStack.lastOrNull() ?: return this
        return NotebookLmNoteEditorHistory(
            current = prev,
            undoStack = undoStack.dropLast(1),
            redoStack = (redoStack + current).takeLast(MAX_UNDO_DEPTH),
            focusedBlockId = focusedBlockId?.takeIf { id -> prev.blocks.any { it.id == id } },
        )
    }

    public fun redo(): NotebookLmNoteEditorHistory {
        val next = redoStack.lastOrNull() ?: return this
        return NotebookLmNoteEditorHistory(
            current = next,
            undoStack = (undoStack + current).takeLast(MAX_UNDO_DEPTH),
            redoStack = redoStack.dropLast(1),
            focusedBlockId = focusedBlockId?.takeIf { id -> next.blocks.any { it.id == id } },
        )
    }

    public companion object {
        private const val MAX_UNDO_DEPTH = 40
    }
}

/** Remote NotebookLM notebook (`GET /v1/notebooks`). */
@Serializable
public data class NotebookLmNotebook(
    public val name: String, // "notebooks/{uuid}"
    public val displayName: String,
    public val createTimeIso: String = "",
    public val sourceCount: Int? = null,
    public val lastSyncedEpochMs: Long? = null,
) {
    public val notebookId: String
        get() = name.substringAfterLast('/')

    public val webUrl: String
        get() = NotebookLmOAuthProtocol.notebookWebUrl(name)
}

@Serializable(with = NotebookLmSourceKindSerializer::class)
public enum class NotebookLmSourceKind {
    NOTE,
    ARTIFACT_HTML,
    ARTIFACT_FILE,
    WEB_LINKS,
    WEB_PAGE,
}

public object NotebookLmSourceKindSerializer : ResilientEnumSerializer<NotebookLmSourceKind>(
    serialName = "dev.antigravity.shared.model.NotebookLmSourceKind",
    entriesProvider = { NotebookLmSourceKind.entries },
    fallbackProvider = { NotebookLmSourceKind.ARTIFACT_FILE },
)

@Serializable(with = NotebookLmSourceStateSerializer::class)
public enum class NotebookLmSourceState {
    WRITING,
    QUEUED,
    SENDING,
    READING,
    READY,
    FAILED_PAGE,
    FAILED_FILE,
    ;

    public val isTerminal: Boolean
        get() = this == READY || this == FAILED_PAGE || this == FAILED_FILE

    public val isFailed: Boolean
        get() = this == FAILED_PAGE || this == FAILED_FILE

    public fun subtitle(language: AppLanguage): String = when (this) {
        WRITING -> UeWords.sourceWriting(language)
        QUEUED -> UeWords.queued(language)
        SENDING -> UeWords.sourceSending(language)
        READING -> UeWords.sourceReading(language)
        READY -> UeWords.sourceReady(language)
        FAILED_PAGE -> UeWords.sourcePageFailed(language)
        FAILED_FILE -> UeWords.sourceFailed(language)
    }
}

public object NotebookLmSourceStateSerializer : ResilientEnumSerializer<NotebookLmSourceState>(
    serialName = "dev.antigravity.shared.model.NotebookLmSourceState",
    entriesProvider = { NotebookLmSourceState.entries },
    fallbackProvider = { NotebookLmSourceState.QUEUED },
)

@Serializable
public data class NotebookLmSourceProgress(
    public val id: String,
    public val title: String,
    public val kind: NotebookLmSourceKind,
    public val state: NotebookLmSourceState,
    public val fileExtension: String = "",
    public val remoteSourceName: String? = null,
    public val retryUrl: String? = null,
    public val retryArtifactPath: String? = null,
)

/** Honest error taxonomy matching every error board in `v2-ios-notebooklm-errors` & `v2-ds-notebooklm`. */
@Serializable
public sealed interface NotebookLmError {
    @Serializable
    public data class WorkspaceAccountNotSupported(public val email: String? = null) : NotebookLmError

    @Serializable
    public data object SignedOut : NotebookLmError

    @Serializable
    public data object AccountNotInitialized : NotebookLmError

    @Serializable
    public data object NotebookFull : NotebookLmError

    @Serializable
    public data class RateLimited(public val retryAfterSeconds: Int = 15) : NotebookLmError

    @Serializable
    public data class NothingSynced(public val detail: String = "") : NotebookLmError

    @Serializable
    public data object ClientNotConfigured : NotebookLmError
}

/** Locally remembered NotebookLM notebook usage record (`Used here` section in Picker). */
@Serializable
public data class NotebookLmUsedNotebookRecord(
    public val name: String,
    public val displayName: String,
    public val sourceCount: Int,
    public val lastSyncedEpochMs: Long,
)

/** Device-scoped NotebookLM preferences (`v2-ds-notebooklm`: Format, notebook, preview remembered by phone). */
@Serializable
public data class NotebookLmPreferences(
    public val selectedFormat: NotebookLmFormat = NotebookLmFormat.STUDY_NOTES,
    public val defaultNotebookName: String? = null,
    public val defaultNotebookTitle: String? = null,
    public val previewEveryTime: Boolean = true,
    public val markdownImageMode: NotebookLmMarkdownImageMode = NotebookLmMarkdownImageMode.MERGED_INTO_NOTE,
    public val usedNotebooks: List<NotebookLmUsedNotebookRecord> = emptyList(),
)

/** Saved note kept with a conversation on this phone (`Last note`, `Only what's new`, `Edited, not synced`). */
@Serializable
public data class NotebookLmSavedNote(
    public val cascadeId: String,
    public val format: NotebookLmFormat,
    public val notebookName: String,
    public val notebookTitle: String,
    public val document: NotebookLmNoteDocument,
    public val syncedAtEpochMs: Long,
    public val syncedUpToStepIndex: Int,
    public val editedAfterSync: Boolean = false,
    public val extraSourcesSummary: String = "",
)

/** Google OAuth 2.0 PKCE helpers for `https://notebook.googleapis.com/v1` (zero client secret). */
public object NotebookLmOAuthProtocol {
    public const val API_BASE_URL: String = "https://notebook.googleapis.com"
    public const val AUTHORIZE_ENDPOINT: String = "https://accounts.google.com/o/oauth2/v2/auth"
    public const val TOKEN_ENDPOINT: String = "https://oauth2.googleapis.com/token"
    public const val USERINFO_ENDPOINT: String = "https://www.googleapis.com/oauth2/v2/userinfo"
    public const val SCOPE_NOTEBOOK: String = "https://www.googleapis.com/auth/notebook"
    public const val SCOPE_EMAIL: String = "https://www.googleapis.com/auth/userinfo.email"
    public const val FULL_SCOPES: String = "$SCOPE_NOTEBOOK $SCOPE_EMAIL"
    public const val NOTEBOOK_HOME_URL: String = "https://notebook.google.com"
    public const val FALLBACK_REDIRECT_SCHEME: String = "pocketion"
    public const val FALLBACK_REDIRECT_URI: String = "pocketion://oauth/notebooklm"
    private const val GOOGLE_CLIENT_ID_SUFFIX: String = ".apps.googleusercontent.com"

    /**
     * Derives Google's required reversed client ID custom scheme for native iOS/Android OAuth clients
     * (e.g. `123456-abc.apps.googleusercontent.com` -> `com.googleusercontent.apps.123456-abc`),
     * falling back to `pocketion` for synthetic test client IDs.
     */
    public fun redirectScheme(clientId: String): String {
        val clean = clientId.trim()
        return if (clean.endsWith(GOOGLE_CLIENT_ID_SUFFIX, ignoreCase = true) &&
            clean.length > GOOGLE_CLIENT_ID_SUFFIX.length
        ) {
            val prefix = clean.substring(0, clean.length - GOOGLE_CLIENT_ID_SUFFIX.length)
            "com.googleusercontent.apps.$prefix"
        } else {
            FALLBACK_REDIRECT_SCHEME
        }
    }

    /**
     * Derives Google's required redirect URI for native OAuth clients (`com.googleusercontent.apps.<id>:/oauth2redirect`),
     * falling back to `pocketion://oauth/notebooklm` for synthetic test client IDs.
     */
    public fun redirectUri(clientId: String): String {
        val scheme = redirectScheme(clientId)
        return if (scheme == FALLBACK_REDIRECT_SCHEME) {
            FALLBACK_REDIRECT_URI
        } else {
            "$scheme:/oauth2redirect"
        }
    }

    public fun notebookWebUrl(notebookName: String): String {
        val cleanId = notebookName.trim().substringAfterLast('/')
        return if (cleanId.isEmpty()) NOTEBOOK_HOME_URL else "$NOTEBOOK_HOME_URL/notebook/$cleanId"
    }

    public fun buildAuthorizeUrl(
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        state: String,
        forceSelectAccount: Boolean = false,
    ): String {
        val prompt = if (forceSelectAccount) "select_account consent" else "consent"
        return buildString {
            append(AUTHORIZE_ENDPOINT)
            append("?client_id=").append(percentEncode(clientId))
            append("&redirect_uri=").append(percentEncode(redirectUri))
            append("&response_type=code")
            append("&scope=").append(percentEncode(FULL_SCOPES))
            append("&code_challenge=").append(percentEncode(codeChallenge))
            append("&code_challenge_method=S256")
            append("&access_type=offline")
            append("&include_granted_scopes=true")
            append("&prompt=").append(percentEncode(prompt))
            append("&state=").append(percentEncode(state))
        }
    }

    /** Extracts `(code, error)` from an OAuth redirect URI while verifying `state`. */
    public fun parseRedirectCallback(
        callbackUri: String,
        expectedState: String,
    ): Pair<String?, String?> {
        val query = callbackUri.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null to "missing_query"
        val params = query.split('&')
            .mapNotNull { pair ->
                val eq = pair.indexOf('=')
                if (eq <= 0) null else percentDecode(pair.substring(0, eq)) to percentDecode(pair.substring(eq + 1))
            }
            .toMap()
        val returnedState = params["state"]
        if (returnedState != expectedState) return null to "state_mismatch"
        val err = params["error"]?.takeIf { it.isNotBlank() }
        if (err != null) return null to err
        val code = params["code"]?.takeIf { it.isNotBlank() }
        return code to if (code == null) "missing_code" else null
    }

    private fun percentEncode(value: String): String {
        val bytes = value.encodeToByteArray()
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val unreserved = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            if (unreserved) {
                sb.append(c.toChar())
            } else {
                sb.append('%')
                sb.append("0123456789ABCDEF"[c ushr 4])
                sb.append("0123456789ABCDEF"[c and 0x0F])
            }
        }
        return sb.toString()
    }

    private fun percentDecode(value: String): String {
        val plusFixed = value.replace('+', ' ')
        val out = ByteArray(plusFixed.length)
        var o = 0
        var i = 0
        while (i < plusFixed.length) {
            if (plusFixed[i] == '%' && i + 2 < plusFixed.length) {
                val hi = plusFixed[i + 1].digitToIntOrNull(16)
                val lo = plusFixed[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    out[o++] = ((hi shl 4) or lo).toByte()
                    i += 3
                    continue
                }
            }
            val ch = plusFixed[i++].toString().encodeToByteArray()
            for (b in ch) {
                if (o < out.size) out[o++] = b
            }
        }
        return out.copyOf(o).decodeToString()
    }
}
