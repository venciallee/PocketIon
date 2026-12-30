package dev.antigravity.shared.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Redacts secrets, credentials, local machine paths, and computer names BEFORE preview & sync
 * (`v2-ds-notebooklm`: "Never: What looks like a key or a password, paths of your computer, names of computers.").
 */
public object NotebookLmRedactor {
    private val SECRET_PATTERNS: List<Regex> = listOf(
        Regex("-----BEGIN [A-Z0-9 ]+ PRIVATE KEY-----[\\s\\S]*?-----END [A-Z0-9 ]+ PRIVATE KEY-----"),
        Regex("\\bAIza[0-9A-Za-z_-]{20,}\\b"),
        Regex("\\bya29\\.[0-9A-Za-z_.-]{20,}\\b"),
        Regex("\\bsk-[A-Za-z0-9_-]{20,}\\b"),
        Regex("\\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\\b"),
        Regex("\\bgithub_pat_[A-Za-z0-9_]{20,}\\b"),
        Regex("\\bxox[baprs]-[0-9A-Za-z-]{10,}\\b"),
        Regex("\\bAKIA[0-9A-Z]{16}\\b"),
        Regex("(?i)\\b(Bearer)\\s+[A-Za-z0-9._~+/=-]{16,}"),
        Regex("(?i)\\b(api[_-]?key|secret|password|passwd|access[_-]?token|refresh[_-]?token)\\s*[:=]\\s*[\"']?[A-Za-z0-9._~+/=-]{8,}[\"']?"),
    )

    private val LOCAL_PATH_PATTERNS: List<Regex> = listOf(
        Regex("/(?:Users|home)/[A-Za-z0-9._-]+(?:/[^\\s`\"')\\]>]+)*"),
        Regex("[A-Za-z]:\\\\Users\\\\[A-Za-z0-9._-]+(?:\\\\[^\\s`\"')\\]>]+)*"),
    )

    public fun redact(
        text: String,
        computerNames: Collection<String> = emptyList(),
    ): String {
        if (text.isEmpty()) return text
        var out = text
        for (pattern in SECRET_PATTERNS) {
            out = pattern.replace(out, "[redacted]")
        }
        for (pattern in LOCAL_PATH_PATTERNS) {
            out = pattern.replace(out) { match ->
                val raw = match.value
                val leaf = raw.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                if (leaf.contains('.')) leaf else "[path]"
            }
        }
        for (name in computerNames) {
            val clean = name.trim()
            if (clean.length >= 3) {
                out = out.replace(clean, "[computer]", ignoreCase = true)
            }
        }
        return out
    }

    public fun redactDocument(
        doc: NotebookLmNoteDocument,
        computerNames: Collection<String> = emptyList(),
    ): NotebookLmNoteDocument = doc.copy(
        title = redact(doc.title, computerNames).take(NotebookLmNoteDocument.MAX_TITLE_CHARS),
        blocks = doc.blocks.map { block ->
            block.copy(text = redact(block.text, computerNames))
        },
    )
}

/** Extracts public https web pages and YouTube URLs eligible for NotebookLM `web_content.url`. */
public object NotebookLmWebLinkExtractor {
    private val URL_REGEX = Regex("https://[^\\s<>\"'\\])}\\u3000-\\u303F\\uFF00-\\uFFEF]+")
    private val BLOCKED_HOSTS = setOf(
        "localhost",
        "127.0.0.1",
        "0.0.0.0",
        "drive.google.com",
        "docs.google.com",
        "sheets.google.com",
        "slides.google.com",
        "accounts.google.com",
        "antigravity.google.com",
    )

    public fun isPublicNotebookLmUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        val afterScheme = trimmed.substring(8)
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = authority.substringAfter('@')
        val host = hostPort.substringBefore(':').lowercase()
        if (host.isEmpty() || !host.contains('.')) return false
        if (host in BLOCKED_HOSTS) return false
        if (host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".ts.net")) return false
        if (host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("127.")) return false
        if (host.startsWith("172.")) {
            val secondOctet = host.removePrefix("172.").substringBefore('.').toIntOrNull()
            if (secondOctet != null && secondOctet in 16..31) return false
        }
        return true
    }

    public fun extractFromSteps(
        steps: List<CascadeStep>,
        afterStepIndex: Int? = null,
    ): List<Pair<String, String>> {
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<Pair<String, String>>()
        val scoped = if (afterStepIndex != null) steps.filter { it.stepIndex > afterStepIndex } else steps
        for (step in scoped) {
            val candidates = buildList<String> {
                step.userInput?.let { add(it) }
                step.plannerResponse?.response?.let { add(it) }
            }
            for (chunk in candidates) {
                for (match in URL_REGEX.findAll(chunk)) {
                    val cleaned = match.value.trimEnd('.', ',', ';', ':', ')', ']', '!')
                    if (isPublicNotebookLmUrl(cleaned) && seen.add(cleaned)) {
                        val host = cleaned.removePrefix("https://").substringBefore('/').removePrefix("www.")
                        results += host to cleaned
                    }
                }
            }
        }
        return results
    }
}

/** Converts Jupyter `.ipynb` JSON into clean plain Markdown (`v2-ds-notebooklm-notes`). */
public object NotebookLmJupyterConverter {
    private val json = Json { ignoreUnknownKeys = true }

    public fun toMarkdown(
        fileName: String,
        rawJson: String,
        computerNames: Collection<String> = emptyList(),
    ): String {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return NotebookLmCodeToMarkdownConverter.toMarkdown(fileName, rawJson, computerNames)
        val cells = root["cells"] as? JsonArray
            ?: return NotebookLmCodeToMarkdownConverter.toMarkdown(fileName, rawJson, computerNames)

        val sb = StringBuilder()
        sb.append("# ").append(fileName).append("\n\n")
        for (cellEl in cells) {
            val cell = cellEl as? JsonObject ?: continue
            val cellType = cell["cell_type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val source = joinJsonLines(cell["source"])
            if (source.isBlank()) continue
            when (cellType) {
                "markdown" -> {
                    sb.append(NotebookLmRedactor.redact(source.trim(), computerNames)).append("\n\n")
                }

                "code" -> {
                    sb.append("```python\n")
                        .append(NotebookLmRedactor.redact(source.trimEnd(), computerNames))
                        .append("\n```\n\n")
                    val outputs = cell["outputs"] as? JsonArray
                    val textOut = extractTextOutputs(outputs, computerNames)
                    if (textOut.isNotEmpty()) {
                        sb.append("Output:\n```\n").append(textOut).append("\n```\n\n")
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    private fun joinJsonLines(el: kotlinx.serialization.json.JsonElement?): String = when (el) {
        is JsonArray -> el.joinToString("") { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
        is JsonPrimitive -> el.contentOrNull.orEmpty()
        else -> ""
    }

    private fun extractTextOutputs(outputs: JsonArray?, computerNames: Collection<String>): String {
        if (outputs == null) return ""
        val parts = mutableListOf<String>()
        for (outEl in outputs) {
            val obj = outEl as? JsonObject ?: continue
            val streamText = joinJsonLines(obj["text"]).trim()
            if (streamText.isNotEmpty()) {
                parts += NotebookLmRedactor.redact(streamText, computerNames)
                continue
            }
            val data = obj["data"] as? JsonObject
            val plain = joinJsonLines(data?.get("text/plain")).trim()
            if (plain.isNotEmpty()) {
                parts += NotebookLmRedactor.redact(plain, computerNames)
            }
        }
        return parts.joinToString("\n").take(4_000)
    }
}

/** Converts code, JSON, YAML, or diff artifacts into redacted Markdown blocks (`v2-ds-notebooklm-notes`). */
public object NotebookLmCodeToMarkdownConverter {
    public fun toMarkdown(
        fileName: String,
        rawText: String,
        computerNames: Collection<String> = emptyList(),
    ): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val lang = ext.takeIf { it.length in 1..12 && it.all { ch -> ch.isLetterOrDigit() } }.orEmpty()
        val clean = NotebookLmRedactor.redact(rawText.trimEnd(), computerNames)
        return "# $fileName\n\n```$lang\n$clean\n```"
    }
}

/**
 * Quick clean builder (`v2-ds-notebooklm-notes`):
 * Builds a clean note directly on the phone from messages & answers — no tool output, no thoughts, no approvals.
 */
public object NotebookLmQuickCleanBuilder {
    public fun build(
        conversationTitle: String,
        dateIso: String,
        steps: List<CascadeStep>,
        afterStepIndex: Int? = null,
        mergedMarkdownArtifacts: List<Pair<String, String>> = emptyList(),
        embeddedFigures: List<Pair<String, String>> = emptyList(), // (fileName, localOrUriPath)
        computerNames: Collection<String> = emptyList(),
    ): NotebookLmNoteDocument {
        val scoped = if (afterStepIndex != null) steps.filter { it.stepIndex > afterStepIndex } else steps
        val blocks = mutableListOf<NotebookLmNoteBlock>()
        var idCounter = 0
        fun nextId(): String = "qc-${idCounter++}"

        for (step in scoped) {
            when (step.type) {
                CortexStepType.USER_INPUT -> {
                    val msg = step.userInput?.trim().orEmpty()
                    if (msg.isNotEmpty()) {
                        blocks += NotebookLmNoteBlock(
                            id = nextId(),
                            kind = NotebookLmNoteBlockKind.HEADING,
                            text = NotebookLmRedactor.redact(msg.lines().first().take(180), computerNames),
                        )
                        val extraLines = msg.lines().drop(1).joinToString("\n").trim()
                        if (extraLines.isNotEmpty()) {
                            blocks += NotebookLmNoteBlock(
                                id = nextId(),
                                kind = NotebookLmNoteBlockKind.TEXT,
                                text = NotebookLmRedactor.redact(extraLines, computerNames),
                            )
                        }
                    }
                }

                CortexStepType.PLANNER_RESPONSE,
                CortexStepType.NOTIFY_USER,
                -> {
                    val reply = step.plannerResponse?.response?.trim().orEmpty()
                    if (reply.isNotEmpty()) {
                        val parsed = NotebookLmNoteDocument.fromMarkdown(
                            title = "",
                            markdown = NotebookLmRedactor.redact(reply, computerNames),
                        )
                        for (b in parsed.blocks) {
                            blocks += b.copy(id = nextId())
                        }
                    }
                }

                else -> Unit // Tool calls, thoughts, checkpoints, approvals are deliberately omitted.
            }
        }

        for ((name, content) in mergedMarkdownArtifacts) {
            if (content.isBlank()) continue
            blocks += NotebookLmNoteBlock(nextId(), NotebookLmNoteBlockKind.HEADING, name)
            val parsed = NotebookLmNoteDocument.fromMarkdown(
                title = "",
                markdown = NotebookLmRedactor.redact(content, computerNames),
            )
            for (b in parsed.blocks) {
                blocks += b.copy(id = nextId())
            }
        }

        for ((name, path) in embeddedFigures) {
            blocks += NotebookLmNoteBlock(
                id = nextId(),
                kind = NotebookLmNoteBlockKind.FIGURE,
                text = name,
                imagePath = path,
                imageLabel = name,
            )
        }

        val cleanTitle = NotebookLmRedactor.redact(conversationTitle.ifBlank { "Conversation" }, computerNames)
        val fullTitle = if (dateIso.isNotBlank()) "[$dateIso] $cleanTitle" else cleanTitle
        return NotebookLmNoteDocument(
            title = fullTitle.take(NotebookLmNoteDocument.MAX_TITLE_CHARS),
            blocks = blocks.ifEmpty {
                listOf(NotebookLmNoteBlock("qc-0", NotebookLmNoteBlockKind.TEXT, ""))
            },
        )
    }

    /** Counts user turns in [steps] optionally after [afterStepIndex] (`24 turns · Tool output left out`). */
    public fun countConversationTurns(
        steps: List<CascadeStep>,
        afterStepIndex: Int? = null,
    ): Int {
        val scoped = if (afterStepIndex != null) steps.filter { it.stepIndex > afterStepIndex } else steps
        val userTurns = scoped.count { it.type == CortexStepType.USER_INPUT && !it.userInput.isNullOrBlank() }
        if (userTurns > 0) return userTurns
        return scoped.count {
            (it.type == CortexStepType.PLANNER_RESPONSE || it.type == CortexStepType.NOTIFY_USER) &&
                !it.plannerResponse?.response.isNullOrBlank()
        }
    }
}

/**
 * Builds the AI distillation prompt run in a separate agent conversation (`v2-ds-notebooklm`, `v2-ds-notebooklm-notes`)
 * and parses the agent's Markdown reply back into a redacted [NotebookLmNoteDocument].
 */
public object NotebookLmDistillPromptBuilder {
    public fun buildPrompt(
        format: NotebookLmFormat,
        conversationTitle: String,
        dateIso: String,
        cleanedTranscriptMarkdown: String,
        mergedArtifacts: List<Pair<String, String>> = emptyList(),
        figureFileNames: List<String> = emptyList(),
        webLinks: List<Pair<String, String>> = emptyList(),
    ): String {
        val structureRules = when (format) {
            NotebookLmFormat.STUDY_NOTES -> """
                Format: Study notes (optimized for Google NotebookLM RAG, Mind Map, Flashcards, Quiz, and Audio Overview).
                Sections (use `##` headings):
                1. Abstract — concise self-contained overview of the core idea and tradeoffs.
                2. Glossary — bulleted `**Term**: clear definition and brief intuition` entries.
                3. Deep dive — logical explanation of how it works; write formulas as plain sentences.
                4. Questions and answers — key questions asked and common mistakes clarified.
                5. Links — referenced articles and included artifacts (if any).
            """.trimIndent()

            NotebookLmFormat.SUMMARY -> """
                Format: Summary (one crisp page).
                Sections (use `##` headings):
                1. The gist — one tight paragraph of the core takeaway.
                2. What to remember — 3 to 5 high-signal bullet points.
                3. Checklist — concrete follow-up actions as `- [ ]` checklist items.
            """.trimIndent()

            NotebookLmFormat.DOCUMENT -> """
                Format: Reference document (neutral, timeless, zero conversational references).
                Sections (use `##` headings):
                1. Purpose
                2. How it works (use numbered steps where sequential)
                3. Details
                4. Limits
                5. See also (if any)
            """.trimIndent()

            NotebookLmFormat.BLOG_POST -> """
                Format: Blog post (for outside readers who were not in the conversation).
                Write an engaging opening paragraph (no heading above the opening), followed by 3–4 narrative `##` sections with concrete analogies/examples, ending with a clear takeaway section.
            """.trimIndent()

            NotebookLmFormat.QUICK_CLEAN -> ""
        }

        val figureInstruction = if (figureFileNames.isNotEmpty()) {
            "Pictures to place inline where the text speaks of them: ${figureFileNames.joinToString(", ")}. " +
                "Insert each on its own line as `![One sentence saying what it shows](<filename>)`."
        } else {
            ""
        }

        val sb = StringBuilder()
        sb.append("You are distilling a conversation into a clean source for Google NotebookLM.\n")
        sb.append("Reply ONLY with the finished document (first line: `TITLE: [$dateIso] <concise title>`, then a blank line, then plain Markdown).\n\n")
        sb.append("Rules:\n")
        sb.append("- Every paragraph must make sense on its own without saying \"as mentioned above\".\n")
        sb.append("- Use ONLY plain Markdown: `##` headings, paragraphs, bulleted/numbered lists, `- [ ]` checklists, `**bold**`, and short fenced code blocks. No Markdown tables and no LaTeX.\n")
        sb.append("- Do not invent facts not present in the source material. Leave out tool output, retries, approvals, greetings, secrets, machine paths, and computer names.\n")
        sb.append("- Match the main language of the conversation; keep technical identifiers as-is.\n")
        if (figureInstruction.isNotEmpty()) {
            sb.append("- ").append(figureInstruction).append("\n")
        }
        sb.append("\n").append(structureRules).append("\n\n")
        sb.append("Conversation title: ").append(conversationTitle).append("\n\n")
        sb.append("=== CONVERSATION ===\n")
        sb.append(cleanedTranscriptMarkdown.take(120_000)).append("\n")
        if (mergedArtifacts.isNotEmpty()) {
            sb.append("\n=== ARTIFACTS ===\n")
            for ((name, body) in mergedArtifacts) {
                sb.append("\n--- ").append(name).append(" ---\n")
                sb.append(body.take(40_000)).append("\n")
            }
        }
        if (webLinks.isNotEmpty()) {
            sb.append("\n=== REFERENCED LINKS ===\n")
            for ((label, url) in webLinks) {
                sb.append("- ").append(label).append(": ").append(url).append("\n")
            }
        }
        return sb.toString()
    }

    public fun parseDistilledReply(
        rawReply: String,
        fallbackTitle: String,
        figureLookup: Map<String, String> = emptyMap(),
        computerNames: Collection<String> = emptyList(),
    ): NotebookLmNoteDocument {
        val normalized = rawReply.replace("\r\n", "\n").trim()
        val lines = normalized.split("\n")
        var extractedTitle = fallbackTitle
        var bodyStart = 0

        if (lines.firstOrNull()?.trim() == "---") {
            val endFrontmatter = lines.drop(1).indexOfFirst { it.trim() == "---" }
            if (endFrontmatter >= 0) {
                val fmLines = lines.subList(1, endFrontmatter + 1)
                fmLines.firstOrNull { it.trim().startsWith("display_name:") }?.let { line ->
                    val v = line.substringAfter("display_name:").trim().trim('"', '\'')
                    if (v.isNotEmpty()) extractedTitle = v
                }
                bodyStart = endFrontmatter + 2
            }
        } else if (lines.firstOrNull()?.trim()?.startsWith("TITLE:", ignoreCase = true) == true) {
            val v = lines.first().substringAfter(':').trim()
            if (v.isNotEmpty()) extractedTitle = v
            bodyStart = 1
        } else if (lines.firstOrNull()?.trim()?.startsWith("# ") == true) {
            val v = lines.first().trim().removePrefix("# ").trim()
            if (v.isNotEmpty()) extractedTitle = v
            bodyStart = 1
        }

        val body = lines.drop(bodyStart).joinToString("\n").trim()
        val doc = NotebookLmNoteDocument.fromMarkdown(
            title = extractedTitle,
            markdown = body,
            figureLookup = figureLookup,
        )
        return NotebookLmRedactor.redactDocument(doc, computerNames)
    }
}
