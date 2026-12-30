package dev.antigravity.shared.markdown

import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.ResolvedEmbedResource

/**
 * Pure Kotlin Multiplatform GitHub-Flavored Markdown (GFM), HTML subset, and Antigravity
 * Agent Extension AST parser.
 *
 * Produces an identical [MarkdownBlock] / [MarkdownInline] AST for both iOS (SwiftUI/TextKit)
 * and Android (Jetpack Compose) native renderers.
 */
public object AntigravityMarkdownParser {

    private val githubPrLinkRegex = Regex(
        pattern = """https?://github\.com/([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)/pull/([0-9]+)""",
        option = RegexOption.IGNORE_CASE,
    )
    private val githubPrExactUrlRegex = Regex(
        pattern = """^https?://github\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/pull/[0-9]+(?:[/?#][^\s]*)?$""",
        option = RegexOption.IGNORE_CASE,
    )
    private val whitespaceSplitRegex = Regex("\\s+")
    private val referenceLinkDefRegex = Regex("^\\[([^\\]^][^\\]]*)\\]:\\s*(\\S+)(?:\\s+.*)?$")
    private val footnoteDefRegex = Regex("^\\[\\^([^\\]]+)\\]:\\s*(.*)$")
    private val codeLanguageClassRegex = Regex("(?:^|\\s)(?:language|lang)-([A-Za-z0-9_+.#-]+)", RegexOption.IGNORE_CASE)
    private val htmlNestingBlocks = setOf("blockquote", "details", "figure")

    /** Blocks that stay in one piece in a figure: a picture or a caption in them is theirs. */
    private val figureRegions = htmlNestingBlocks + setOf("table", "pre", "ul", "ol")
    private val htmlTableParts = setOf("tr", "td", "th", "thead", "tbody", "tfoot")
    private val htmlLineBreakRegex = Regex("[ \\t]*\\n[ \\t]*")
    private val textAlignStyleRegex = Regex("text-align\\s*:\\s*(left|start|center|right|end)", RegexOption.IGNORE_CASE)
    private val atxHeadingRegex = Regex("^(#{1,6})\\s+(.*?)(?:\\s+#+\\s*)?$")
    private val githubAlertRegex = Regex(
        "^\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\\]\\s*(.*)$",
        RegexOption.IGNORE_CASE,
    )
    private val carouselSlideSepRegex = Regex("<!--\\s*slide\\s*-->", RegexOption.IGNORE_CASE)
    private val htmlAttributeRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val standaloneMarkdownImageRegex = Regex("""^!\[([^\]]*)\]\(([^)\s]+)(?:\s+"([^"]*)")?\)$""")
    private val taskListItemRegex = Regex("^[-*+]\\s+\\[([ xX/])\\]\\s+(.*)$")
    private val bulletListItemRegex = Regex("^[-*+]\\s+(.*)$")
    private val orderedListItemRegex = Regex("^(\\d+)[.)]\\s+(.*)$")
    private val blockBoundaryHeadingRegex = Regex("^#{1,6}\\s+")

    /** Quotes, folds, figures, carousels and inline styles inside each other go this deep; below that their marks go and
     * their content stays (a carousel is shown as code). Each level reads its inside once more and takes stack, and a
     * phone has no width for more.
     * Same number as `deepestNesting` in `AntigravityMarkdownParser.swift`. */
    private const val DEEPEST_NESTING = 8

    private class IdCounter(var value: Int = 0) {
        fun next(): Int = value++
    }

    private class ParseContext(
        val referenceLinks: MutableMap<String, String> = linkedMapOf(),
        val footnoteDefs: MutableList<Pair<String, String>> = mutableListOf(),
    )

    private val uppercaseAcronyms = setOf(
        "api", "ui", "ux", "sql", "cli", "rpc", "mcp", "cpu", "gpu", "svg",
        "html", "json", "http", "ts", "go", "ios", "esdd", "gfm", "dag", "kmp",
    )

    /**
     * Returns `true` when [url] is a direct GitHub Pull Request URL
     * (`https://github.com/<owner>/<repo>/pull/<number>`, with optional sub-path, query, or fragment).
     */
    public fun isGitHubPullRequestUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.contains("github.com/", ignoreCase = true) || !trimmed.contains("/pull/", ignoreCase = true)) {
            return false
        }
        return githubPrExactUrlRegex.matches(trimmed)
    }

    /**
     * Extracts deduplicated GitHub Pull Request links (`https://github.com/<owner>/<repo>/pull/<number>`)
     * from markdown prose. Initial state is `"UNKNOWN"` (never hardcoded `"OPEN"`) until live status
     * is resolved from GitHub API or backend Conversation Overview.
     */
    public fun extractGitHubPRLinks(text: String): List<GitHubPullRequestInfo> {
        if (!text.contains("github.com/", ignoreCase = true) || !text.contains("/pull/", ignoreCase = true)) {
            return emptyList()
        }
        val seen = linkedSetOf<String>()
        val results = mutableListOf<GitHubPullRequestInfo>()
        for (match in githubPrLinkRegex.findAll(text)) {
            val fullUrl = match.value
            val repo = match.groupValues.getOrNull(1).orEmpty()
            val number = match.groupValues.getOrNull(2)?.toIntOrNull() ?: continue
            if (repo.isEmpty()) continue
            val key = "${repo.lowercase()}#$number"
            if (!seen.add(key)) continue
            results.add(
                GitHubPullRequestInfo(
                    number = number,
                    title = "Pull Request #$number",
                    url = fullUrl,
                    state = "UNKNOWN",
                    checksStatus = "",
                    ownerRepo = repo,
                ),
            )
        }
        return results
    }

    public fun humanReadableEmbedTitle(src: String, explicitTitle: String? = null): String {
        explicitTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val cleaned = ResolvedEmbedResource.normalizePath(src).trimEnd('/')
        val lastComp = cleaned.substringAfterLast('/')
        if (lastComp.isEmpty()) return "Interactive Widget"
        val dotIdx = lastComp.lastIndexOf('.')
        val stem = if (dotIdx > 0) lastComp.substring(0, dotIdx) else lastComp
        if (stem.isEmpty()) return lastComp

        val rawTokens = stem.replace('_', ' ').replace('-', ' ')
            .split(whitespaceSplitRegex).filter { it.isNotEmpty() }
        if (rawTokens.isEmpty()) return lastComp

        val formatted = rawTokens.mapIndexed { idx, token ->
            val lower = token.lowercase()
            when {
                idx == 0 && lower.startsWith("fig") && lower.length > 3 &&
                    lower.drop(3).all { it.isDigit() } -> "Fig ${lower.drop(3)} ·"
                lower in uppercaseAcronyms -> lower.uppercase()
                else -> token.replaceFirstChar { it.uppercaseChar() }
            }
        }
        return formatted.joinToString(" ").replace("· ", "· ")
    }

    public fun parse(markdown: String): List<MarkdownBlock> {
        val normalized = markdown.replace("\r\n", "\n").replace("\r", "\n")
        if (normalized.trim().isEmpty()) return emptyList()

        val idCounter = IdCounter()
        val ctx = ParseContext()
        val blocks = mutableListOf<MarkdownBlock>()

        var rawLines = normalized.split('\n')

        // 1. Optional YAML frontmatter
        if (rawLines.size >= 3 && rawLines[0].trim() == "---") {
            val closeIdx = (1 until rawLines.size).firstOrNull {
                val t = rawLines[it].trim()
                t == "---" || t == "..."
            }
            if (closeIdx != null && closeIdx > 1) {
                val entries = rawLines.subList(1, closeIdx).mapNotNull { line ->
                    val colon = line.indexOf(':')
                    if (colon <= 0) return@mapNotNull null
                    val k = line.substring(0, colon).trim()
                    val v = line.substring(colon + 1).trim().trim('"', '\'')
                    if (k.isNotEmpty()) MarkdownFrontmatterEntry(k, v) else null
                }
                if (entries.isNotEmpty()) {
                    blocks.add(MarkdownBlock.Frontmatter(idCounter.next(), entries))
                    rawLines = rawLines.subList(closeIdx + 1, rawLines.size)
                }
            }
        }

        // 2. Collect link reference definitions & footnote definitions (skipping fenced blocks)
        val filteredLines = extractDefinitions(rawLines, ctx)

        // 3. Parse block stream
        blocks.addAll(parseBlocks(filteredLines, idCounter, ctx))

        // 4. Append footnote section if definitions exist
        if (ctx.footnoteDefs.isNotEmpty()) {
            val items = ctx.footnoteDefs.map { (label, body) ->
                MarkdownFootnoteItem(label = label, inlines = parseInlines(body, ctx))
            }
            blocks.add(MarkdownBlock.FootnoteSection(idCounter.next(), items))
        }

        return blocks
    }

    private fun extractDefinitions(lines: List<String>, ctx: ParseContext): List<String> {
        val out = mutableListOf<String>()
        var inFence = false
        var fenceChar = '`'
        var fenceLen = 3

        for (line in lines) {
            val trimmed = line.trim()
            val fence = matchFenceOpen(trimmed)
            if (!inFence && fence != null) {
                inFence = true
                fenceChar = fence.first
                fenceLen = fence.second
                out.add(line)
                continue
            } else if (inFence) {
                if (isFenceClose(trimmed, fenceChar, fenceLen)) {
                    inFence = false
                }
                out.add(line)
                continue
            }

            val fnMatch = footnoteDefRegex.matchEntire(trimmed)
            if (fnMatch != null) {
                ctx.footnoteDefs.add(fnMatch.groupValues[1] to fnMatch.groupValues[2].trim())
                continue
            }
            val refMatch = referenceLinkDefRegex.matchEntire(trimmed)
            if (refMatch != null) {
                ctx.referenceLinks[refMatch.groupValues[1].trim().lowercase()] = refMatch.groupValues[2].trim().trim('<', '>')
                continue
            }
            out.add(line)
        }
        return out
    }

    private fun parseBlocks(
        rawLines: List<String>,
        idCounter: IdCounter,
        ctx: ParseContext,
        depth: Int = 0,
    ): List<MarkdownBlock> {
        val lines = MarkdownHtml.isolateBlockTags(
            lines = rawLines,
            fenceOpen = ::matchFenceOpen,
            isFenceClose = ::isFenceClose,
            keepsItsLine = ::keepsItsLine,
        )
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0
        val n = lines.size

        while (i < n) {
            val line = lines[i]
            val trimmed = line.trim()

            // Blank line
            if (trimmed.isEmpty()) {
                i += 1
                continue
            }

            // Standalone HTML comment (<!-- ... -->)
            if (trimmed.startsWith("<!--")) {
                var endLine = i
                while (endLine < n && !lines[endLine].contains("-->")) endLine += 1
                i = endLine + 1
                continue
            }

            // Fenced code / mermaid / carousel
            val fence = matchFenceOpen(trimmed)
            if (fence != null) {
                val (fChar, fLen, info) = fence
                val lang = info.trim().split(whitespaceSplitRegex).firstOrNull()?.takeIf { it.isNotEmpty() }
                val bodyLines = mutableListOf<String>()
                i += 1
                while (i < n && !isFenceClose(lines[i].trim(), fChar, fLen)) {
                    bodyLines.add(lines[i])
                    i += 1
                }
                if (i < n) i += 1 // consume closing fence if present
                val body = bodyLines.joinToString("\n")
                val kind = lang?.lowercase()
                when {
                    kind == "mermaid" -> blocks.add(MarkdownBlock.Mermaid(idCounter.next(), body))
                    kind == "carousel" && depth < DEEPEST_NESTING -> {
                        val slides = splitCarouselSlides(body).map { slideText ->
                            parseBlocks(slideText.split('\n'), idCounter, ctx, depth + 1)
                        }.filter { it.isNotEmpty() }
                        blocks.add(MarkdownBlock.Carousel(idCounter.next(), slides))
                    }
                    else -> blocks.add(MarkdownBlock.CodeBlock(idCounter.next(), lang, body))
                }
                continue
            }

            // Display math block ($$ ... $$ or \[ ... \])
            if (trimmed.startsWith("$$") || trimmed == "\\[") {
                val isDollar = trimmed.startsWith("$$")
                if (isDollar && trimmed.length > 4 && trimmed.endsWith("$$")) {
                    blocks.add(MarkdownBlock.MathBlock(idCounter.next(), trimmed.drop(2).dropLast(2).trim()))
                    i += 1
                    continue
                }
                val mathLines = mutableListOf<String>()
                val firstRemainder = if (isDollar) trimmed.drop(2).trim() else ""
                if (firstRemainder.isNotEmpty()) mathLines.add(firstRemainder)
                i += 1
                while (i < n) {
                    val t = lines[i].trim()
                    if ((isDollar && t.endsWith("$$")) || (!isDollar && t == "\\]")) {
                        val before = if (isDollar) t.dropLast(2).trim() else ""
                        if (before.isNotEmpty()) mathLines.add(before)
                        i += 1
                        break
                    }
                    mathLines.add(lines[i])
                    i += 1
                }
                blocks.add(MarkdownBlock.MathBlock(idCounter.next(), mathLines.joinToString("\n").trim()))
                continue
            }

            // The guard on a leading '<' keeps plain Markdown lines away from the tag reader.
            if (trimmed.startsWith('<')) {
                // Every known block tag starts a line by now, see MarkdownHtml.isolateBlockTags
                val tag = MarkdownHtml.tagAt(trimmed, 0)
                // While its `>` still arrives, an opening tag is text.
                if (tag != null && MarkdownHtml.isBlock(tag.name) && (tag.isClose || tag.end >= 0)) {
                    i = parseHtmlBlock(lines, i, tag, blocks, idCounter, ctx, depth)
                    continue
                }

                // Standalone <plugin-card ...>
                if (trimmed.startsWith("<plugin-card", ignoreCase = true)) {
                    val attrs = parseHtmlAttributes(trimmed)
                    val catalogId = attrs["catalog-id"] ?: attrs["catalogid"] ?: ""
                    blocks.add(MarkdownBlock.PluginCard(idCounter.next(), catalogId, attrs["title"]))
                    i += 1
                    continue
                }

                // Standalone <credential-card ...>
                if (trimmed.startsWith("<credential-card", ignoreCase = true)) {
                    val sb = StringBuilder(trimmed)
                    var endIdx = i
                    if (!trimmed.contains("/>") && !trimmed.contains("</credential-card>", ignoreCase = true)) {
                        var j = i + 1
                        while (j < lines.size && !lines[j].trim().endsWith(">") && !lines[j].contains("</credential-card>", ignoreCase = true)) {
                            sb.append(' ').append(lines[j].trim())
                            j += 1
                        }
                        if (j < lines.size && (lines[j].trim().endsWith(">") || lines[j].contains("</credential-card>", ignoreCase = true))) {
                            sb.append(' ').append(lines[j].trim())
                            endIdx = j
                        }
                    }
                    val attrs = parseHtmlAttributes(sb.toString())
                    blocks.add(
                        MarkdownBlock.CredentialCard(
                            id = idCounter.next(),
                            kind = attrs["kind"]?.ifBlank { null } ?: "credential",
                            label = attrs["label"]?.ifBlank { null },
                            pluginId = attrs["plugin-id"]?.ifBlank { null },
                            envVar = attrs["env-var"]?.ifBlank { null },
                            allowedHosts = attrs["allowed-hosts"]?.ifBlank { null },
                            headerName = attrs["header-name"]?.ifBlank { null },
                            headerPrefix = attrs["header-prefix"]?.ifBlank { null },
                            location = attrs["location"]?.ifBlank { null },
                            projectId = attrs["project-id"]?.ifBlank { null },
                            reason = attrs["reason"]?.ifBlank { null },
                        ),
                    )
                    i = endIdx + 1
                    continue
                }

                // Standalone <agent-embed ...> (complete or streaming incomplete)
                if (trimmed.startsWith("<agent-embed", ignoreCase = true)) {
                    val block = parseStandaloneAgentEmbed(trimmed, idCounter)
                    blocks.add(block)
                    i += 1
                    continue
                }

                // <img> alone on its line
                val pictures = parseImageTags(trimmed, idCounter)
                if (pictures != null) {
                    blocks.addAll(pictures)
                    i += 1
                    continue
                }
            }

            // Standalone Markdown image: ![alt](src "title")
            val standaloneImg = matchStandaloneMarkdownImage(trimmed)
            if (standaloneImg != null) {
                blocks.add(MarkdownBlock.Image(idCounter.next(), standaloneImg.first, standaloneImg.second, standaloneImg.third))
                i += 1
                continue
            }

            // ATX Heading (# .. ######)
            val atxMatch = atxHeadingRegex.matchEntire(trimmed)
            if (atxMatch != null) {
                val level = atxMatch.groupValues[1].length
                blocks.add(MarkdownBlock.Heading(idCounter.next(), level, parseInlines(atxMatch.groupValues[2], ctx)))
                i += 1
                continue
            }

            // Setext Heading (Title followed by === or ---)
            if (i + 1 < n && !isListStart(line) && !trimmed.startsWith(">")) {
                val nextTrimmed = lines[i + 1].trim()
                val setextLevel = when {
                    nextTrimmed.length >= 3 && nextTrimmed.all { it == '=' } -> 1
                    nextTrimmed.length >= 3 && nextTrimmed.all { it == '-' } -> 2
                    else -> null
                }
                if (setextLevel != null) {
                    blocks.add(MarkdownBlock.Heading(idCounter.next(), setextLevel, parseInlines(trimmed, ctx)))
                    i += 2
                    continue
                }
            }

            // Thematic Break (---, ***, ___)
            if (isThematicBreak(trimmed)) {
                blocks.add(MarkdownBlock.ThematicBreak(idCounter.next()))
                i += 1
                continue
            }

            // Blockquote / GitHub Alert Callout
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < n && lines[i].trim().startsWith(">")) {
                    val stripped = lines[i].trim().removePrefix(">").removePrefix(" ")
                    quoteLines.add(stripped)
                    i += 1
                }
                if (depth < DEEPEST_NESTING) {
                    blocks.add(makeQuote(quoteLines, idCounter, ctx, depth))
                } else {
                    val text = quoteLines.joinToString("\n") { it.trimStart('>', ' ') }.trim()
                    if (text.isNotEmpty()) blocks.add(MarkdownBlock.Paragraph(idCounter.next(), parseInlines(text, ctx)))
                }
                continue
            }

            // GFM Pipe Table
            if (i + 1 < n && line.contains('|') && isGfmTableSeparator(lines[i + 1])) {
                val headerCells = splitGfmTableRow(line).map { parseInlines(it, ctx).trimBreaks() }
                val alignments = parseGfmTableAlignments(lines[i + 1])
                i += 2
                val rows = mutableListOf<List<List<MarkdownInline>>>()
                while (i < n && lines[i].trim().isNotEmpty() && lines[i].contains('|') && !isBlockBoundary(lines[i])) {
                    rows.add(splitGfmTableRow(lines[i]).map { parseInlines(it, ctx).trimBreaks() })
                    i += 1
                }
                blocks.add(MarkdownBlock.Table(idCounter.next(), headerCells, alignments, rows))
                continue
            }

            // List item (bullet, ordered, task)
            val listItem = matchListItem(line)
            if (listItem != null) {
                blocks.add(
                    MarkdownBlock.ListItem(
                        id = idCounter.next(),
                        indentLevel = listItem.indentLevel,
                        marker = listItem.marker,
                        inlines = parseInlines(listItem.content, ctx).trimBreaks(),
                    )
                )
                i += 1
                continue
            }

            // Paragraph (collect consecutive non-boundary lines)
            val paraLines = mutableListOf(trimmed)
            i += 1
            while (i < n) {
                val candidate = lines[i]
                val candTrim = candidate.trim()
                if (candTrim.isEmpty() || isBlockBoundary(candidate) || isSetextUnderlineAhead(lines, i)) {
                    break
                }
                paraLines.add(candTrim)
                i += 1
            }
            val paraText = paraLines.joinToString("\n")
            blocks.addAll(splitParagraphWithInlineEmbeds(paraText, idCounter, ctx))
        }

        return blocks
    }

    /** A quote or a list item holds its tags in one line, and so do our own tags. */
    private fun keepsItsLine(line: String): Boolean {
        val t = line.trimStart()
        if (t.startsWith(">") || isListStart(line)) return true
        return t.startsWith("<") && (
            t.startsWith("<agent-embed", ignoreCase = true) ||
                t.startsWith("<plugin-card", ignoreCase = true) ||
                t.startsWith("<credential-card", ignoreCase = true)
            )
    }

    private fun makeQuote(quoteLines: List<String>, idCounter: IdCounter, ctx: ParseContext, depth: Int): MarkdownBlock.Blockquote {
        val alertMatch = quoteLines.firstOrNull()?.let { githubAlertRegex.matchEntire(it.trim()) }
            ?: return MarkdownBlock.Blockquote(idCounter.next(), null, parseBlocks(quoteLines, idCounter, ctx, depth + 1))
        val remainder = alertMatch.groupValues[2].trim()
        val rest = quoteLines.drop(1)
        val content = if (remainder.isNotEmpty()) listOf(remainder) + rest else rest
        return MarkdownBlock.Blockquote(
            id = idCounter.next(),
            alert = MarkdownAlertKind.fromTag(alertMatch.groupValues[1]),
            blocks = parseBlocks(content, idCounter, ctx, depth + 1),
        )
    }

    // MARK: - HTML blocks

    /** Reads the block that [tag] starts at line [start] and returns the index of the line after it. */
    private fun parseHtmlBlock(
        lines: List<String>,
        start: Int,
        tag: MarkdownHtml.Tag,
        out: MutableList<MarkdownBlock>,
        idCounter: IdCounter,
        ctx: ParseContext,
        depth: Int,
    ): Int {
        // A close without its open.
        if (tag.isClose) return start + 1
        val n = lines.size
        when (tag.name) {
            "hr" -> {
                out.add(MarkdownBlock.ThematicBreak(idCounter.next()))
                return start + 1
            }

            "p" -> {
                val end = endOfHtmlText(lines, start + 1)
                val text = joinHtmlText(lines, start + 1, end)
                out.addAll(parseImageTags(text, idCounter) ?: splitParagraphWithInlineEmbeds(text, idCounter, ctx))
                return if (isHtmlTag(lines, end, "p", isClose = true)) end + 1 else end
            }

            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                val end = endOfHtmlText(lines, start + 1)
                val inlines = parseInlines(joinHtmlText(lines, start + 1, end), ctx)
                if (inlines.isNotEmpty()) out.add(MarkdownBlock.Heading(idCounter.next(), tag.name[1] - '0', inlines))
                return if (isHtmlTag(lines, end, tag.name, isClose = true)) end + 1 else end
            }

            "ul", "ol", "li" -> return parseHtmlList(lines, start, out, idCounter, ctx, depth)

            "pre" -> {
                val end = endOfHtmlPiece(lines, start, "pre")
                val full = lines.subList(start, end).joinToString("\n").trimStart()
                val open = MarkdownHtml.tagAt(full, 0) ?: return end
                var from = open.end
                var language = codeLanguage(open)
                val codeAt = full.indexOf('<', from)
                if (codeAt >= 0 && full.substring(from, codeAt).isBlank()) {
                    val code = MarkdownHtml.tagAt(full, codeAt)
                    if (code != null && code.name == "code" && !code.isClose && code.end > 0) {
                        language = codeLanguage(code) ?: language
                        from = code.end
                    }
                }
                var until = full.lastIndexOf("</pre", ignoreCase = true).let { if (it < from) full.length else it }
                val codeClose = full.lastIndexOf("</code", ignoreCase = true)
                if (codeClose in from until until && full.indexOf('>', codeClose) in 0 until until) {
                    if (full.substring(full.indexOf('>', codeClose) + 1, until).isBlank()) until = codeClose
                }
                val code = full.substring(from, until).removePrefix("\n").trimEnd('\n')
                out.add(MarkdownBlock.CodeBlock(idCounter.next(), language, MarkdownHtml.decodeEntities(code)))
                return end
            }

            "table" -> {
                val end = endOfHtmlPiece(lines, start, "table")
                val piece = lines.subList(start, end).joinToString("\n")
                val table = parseHtmlTable(piece, idCounter, ctx)
                if (table != null) {
                    out.add(table)
                } else {
                    // No rows (yet, or at all): what it holds is still shown.
                    val inlines = parseInlines(piece.trim(), ctx).trimBreaks()
                    if (inlines.isNotEmpty()) out.add(MarkdownBlock.Paragraph(idCounter.next(), inlines))
                }
                return end
            }

            "blockquote" -> {
                if (depth >= DEEPEST_NESTING) return start + 1
                val end = endOfHtmlRegion(lines, start, tag.name)
                val inner = lines.subList(start + 1, end).dropWhile { it.isBlank() }
                if (inner.any { it.isNotBlank() }) out.add(makeQuote(inner, idCounter, ctx, depth))
                return minOf(end + 1, n)
            }

            "details" -> {
                if (depth >= DEEPEST_NESTING) return start + 1
                val end = endOfHtmlRegion(lines, start, tag.name)
                var body = start + 1
                while (body < end && lines[body].isBlank()) body += 1
                var summary: List<MarkdownInline> = emptyList()
                if (isHtmlTag(lines, body, "summary", isClose = false)) {
                    val from = body + 1
                    var to = from
                    while (to < end && lines[to].isNotBlank() && !isHtmlTag(lines, to, "summary", isClose = true)) to += 1
                    val title = lines.subList(from, to).filterNot { MarkdownHtml.startsWithBlockTag(it.trim()) }
                    summary = parseInlines(title.joinToString(" ") { it.trim() }.trim(), ctx).trimBreaks()
                    body = if (isHtmlTag(lines, to, "summary", isClose = true)) to + 1 else to
                }
                out.add(
                    MarkdownBlock.Details(
                        id = idCounter.next(),
                        summary = summary.ifEmpty { listOf(MarkdownInline.Text("Details")) },
                        blocks = parseBlocks(lines.subList(minOf(body, end), end), idCounter, ctx, depth + 1),
                        isOpenByDefault = "open" in tag.attributes,
                    ),
                )
                return minOf(end + 1, n)
            }

            "figure" -> {
                if (depth >= DEEPEST_NESTING) return start + 1
                val end = endOfHtmlRegion(lines, start, tag.name)
                parseHtmlFigure(lines.subList(start + 1, end), isOpen = end == n, out, idCounter, ctx, depth)
                return minOf(end + 1, n)
            }

            // A wrapper goes, its content stays.
            else -> return start + 1
        }
    }

    private fun codeLanguage(tag: MarkdownHtml.Tag): String? =
        tag.attributes["class"]?.let { codeLanguageClassRegex.find(it)?.groupValues?.get(1) }

    private fun isHtmlTag(lines: List<String>, index: Int, name: String, isClose: Boolean): Boolean {
        val line = lines.getOrNull(index)?.trim() ?: return false
        if (!line.startsWith("<")) return false
        val tag = MarkdownHtml.tagAt(line, 0) ?: return false
        return tag.name == name && tag.isClose == isClose
    }

    /** Text goes on up to a blank line, a fence or the next block tag. */
    private fun endOfHtmlText(lines: List<String>, from: Int): Int {
        var i = from
        while (i < lines.size) {
            val t = lines[i].trim()
            if (t.isEmpty() || MarkdownHtml.startsWithBlockTag(t) || matchFenceOpen(t) != null) break
            i += 1
        }
        return i
    }

    private fun joinHtmlText(lines: List<String>, from: Int, until: Int): String =
        if (until - from == 1) lines[from].trim() else lines.subList(from, until).joinToString(" ") { it.trim() }

    /** The line after the `<table>` or `<pre>` that starts at [start]: it ends with a line. */
    private fun endOfHtmlPiece(lines: List<String>, start: Int, name: String): Int {
        var open = 0
        for (i in start until lines.size) {
            var at = 0
            while (true) {
                val tag = MarkdownHtml.nextTag(lines[i], at, name) ?: break
                open += if (tag.isClose) -1 else if (name == "pre" && open > 0) 0 else 1
                at = tag.end
                if (open <= 0) return i + 1
            }
        }
        return lines.size
    }

    /** The line with the close of the region that starts at [start], or the end while it is still being written. */
    private fun endOfHtmlRegion(lines: List<String>, start: Int, name: String): Int {
        var open = 0
        var i = start
        while (i < lines.size) {
            val t = lines[i].trim()
            val fence = matchFenceOpen(t)
            if (fence != null) {
                i += 1
                while (i < lines.size && !isFenceClose(lines[i].trim(), fence.first, fence.second)) i += 1
                i += 1
                continue
            }
            if (MarkdownHtml.startsWithBlockTag(t)) {
                val tag = MarkdownHtml.tagAt(t, 0)
                if (tag != null && !tag.isClose && (tag.name == "table" || tag.name == "pre")) {
                    i = endOfHtmlPiece(lines, i, tag.name)
                    continue
                }
                if (tag != null && tag.name == name) {
                    open += if (tag.isClose) -1 else 1
                    if (open <= 0) return i
                }
            }
            i += 1
        }
        return lines.size
    }

    private class HtmlListLevel(val isOrdered: Boolean, var next: Int)

    /** `<ul>`, `<ol>` and `<li>`, nested ones included. An item holds the text before its nested list. */
    private fun parseHtmlList(
        lines: List<String>,
        start: Int,
        out: MutableList<MarkdownBlock>,
        idCounter: IdCounter,
        ctx: ParseContext,
        depth: Int,
    ): Int {
        val levels = mutableListOf<HtmlListLevel>()
        val content = mutableListOf<String>()
        var marker: MarkdownListMarker? = null
        var isBareItem = false

        fun flush() {
            val itemMarker = marker
            marker = null
            if (content.none { it.isNotBlank() }) {
                content.clear()
                return
            }
            val held = content.toList()
            content.clear()
            var from = 0
            if (itemMarker != null) {
                while (from < held.size) {
                    val t = held[from].trim()
                    val isLead = t.isEmpty() || (MarkdownHtml.startsWithBlockTag(t) && isPlainWrapper(t))
                    if (!isLead) break
                    from += 1
                }
                val end = endOfHtmlText(held, from)
                val inlines = parseInlines(joinHtmlText(held, from, end), ctx).trimBreaks()
                out.add(MarkdownBlock.ListItem(idCounter.next(), (levels.size - 1).coerceAtLeast(0), itemMarker, inlines))
                from = end
            }
            if (from < held.size) out.addAll(parseBlocks(held.subList(from, held.size), idCounter, ctx, depth + 1))
        }

        var i = start
        while (i < lines.size) {
            val t = lines[i].trim()
            val fence = matchFenceOpen(t)
            if (fence != null) {
                val from = i
                i += 1
                while (i < lines.size && !isFenceClose(lines[i].trim(), fence.first, fence.second)) i += 1
                i = minOf(i + 1, lines.size)
                content.addAll(lines.subList(from, i))
                continue
            }
            val tag = if (t.startsWith("<") && MarkdownHtml.startsWithBlockTag(t)) MarkdownHtml.tagAt(t, 0) else null
            when {
                tag == null -> {
                    if (isBareItem && t.isEmpty()) {
                        flush()
                        return i + 1
                    }
                    content.add(lines[i])
                }

                tag.name == "ul" || tag.name == "ol" -> {
                    flush()
                    if (tag.isClose) {
                        levels.removeLastOrNull()
                        if (levels.isEmpty()) return i + 1
                    } else {
                        levels.add(HtmlListLevel(tag.name == "ol", tag.attributes["start"]?.toIntOrNull() ?: 1))
                    }
                }

                tag.name == "li" -> {
                    flush()
                    if (tag.isClose) {
                        if (isBareItem && levels.size == 1) return i + 1
                    } else {
                        if (levels.isEmpty()) {
                            // An item without its list.
                            isBareItem = true
                            levels.add(HtmlListLevel(isOrdered = false, next = 1))
                        }
                        val level = levels.last()
                        tag.attributes["value"]?.toIntOrNull()?.let { level.next = it }
                        marker = if (level.isOrdered) MarkdownListMarker.Ordered(level.next++) else MarkdownListMarker.Bullet
                    }
                }

                !tag.isClose && (tag.name == "table" || tag.name == "pre") -> {
                    val end = endOfHtmlPiece(lines, i, tag.name)
                    content.addAll(lines.subList(i, end))
                    i = end
                    continue
                }

                // Below the deepest level their tags go, and a list inside them is read here.
                depth >= DEEPEST_NESTING && tag.name in htmlNestingBlocks -> content.add("")

                !tag.isClose && tag.name in htmlNestingBlocks -> {
                    val end = minOf(endOfHtmlRegion(lines, i, tag.name) + 1, lines.size)
                    content.addAll(lines.subList(i, end))
                    i = end
                    continue
                }

                else -> content.add(lines[i])
            }
            i += 1
        }
        flush()
        return lines.size
    }

    private fun isPlainWrapper(trimmed: String): Boolean {
        val tag = MarkdownHtml.tagAt(trimmed, 0) ?: return false
        return tag.name == "p" || tag.name in MarkdownHtml.BLOCK_WRAPPERS
    }

    /** A piece of a figure: a picture with its caption, or lines that are read like any others. */
    private class FigurePart(val picture: MarkdownHtml.Tag?, var lines: List<String>, var caption: String? = null)

    /**
     * The pictures of a `<figure>`, each with its caption. Whatever else it holds is kept as ordinary blocks in its place,
     * whether the figure is closed or not: no text goes when `</figure>` arrives, and none waits for it.
     * Same rules as `parseHTMLFigure` in `AntigravityMarkdownParser.swift`.
     */
    private fun parseHtmlFigure(
        inner: List<String>,
        isOpen: Boolean,
        out: MutableList<MarkdownBlock>,
        idCounter: IdCounter,
        ctx: ParseContext,
        depth: Int,
    ) {
        val lines = MarkdownHtml.isolateBlockTags(
            lines = if (isOpen) MarkdownHtml.withoutArrivingTag(inner) { isInCode(inner, it) } else inner,
            fenceOpen = ::matchFenceOpen,
            isFenceClose = ::isFenceClose,
            keepsItsLine = ::keepsItsLine,
            isInFigure = true,
        )
        val parts = mutableListOf<FigurePart>()
        // The last picture, while it has no caption.
        var bare: FigurePart? = null
        // The caption that came before its picture.
        var waiting: FigurePart? = null
        val text = mutableListOf<String>()

        fun flushText() {
            if (text.isNotEmpty()) parts.add(FigurePart(picture = null, lines = text.toList()))
            text.clear()
        }

        var i = 0
        while (i < lines.size) {
            val t = lines[i].trim()
            val fence = matchFenceOpen(t)
            if (fence != null) {
                val end = endOfFence(lines, i, fence)
                text.addAll(lines.subList(i, end))
                i = end
                continue
            }
            val tag = if (t.startsWith("<")) MarkdownHtml.tagAt(t, 0, isInFigure = true)?.takeIf { it.end >= 0 } else null
            when {
                tag == null -> text.add(lines[i])

                !tag.isClose && tag.name in figureRegions -> {
                    val end = when (tag.name) {
                        "table", "pre" -> endOfHtmlPiece(lines, i, tag.name)
                        else -> minOf(endOfHtmlRegion(lines, i, tag.name) + 1, lines.size)
                    }
                    text.addAll(lines.subList(i, end))
                    i = end
                    continue
                }

                // A line that starts with a picture may be the head of a pipe table.
                tag.end < t.length -> text.add(lines[i])

                tag.name == "img" && !tag.attributes["src"].isNullOrEmpty() -> {
                    flushText()
                    val above = waiting
                    val picture = FigurePart(tag, lines = emptyList(), caption = above?.caption)
                    parts.add(picture)
                    if (above == null) bare = picture else above.lines = emptyList()
                    waiting = null
                }

                tag.name == "figcaption" && !tag.isClose -> {
                    flushText()
                    val (end, next) = endOfCaption(lines, i + 1)
                    val caption = lines.subList(i + 1, end)
                    val words = captionWords(caption, ctx)
                    val picture = bare
                    if (words.isEmpty() || picture == null) {
                        val part = FigurePart(picture = null, lines = caption, caption = words)
                        parts.add(part)
                        if (words.isNotEmpty() && waiting == null) waiting = part
                    } else {
                        picture.caption = words
                        bare = null
                    }
                    i = next
                    continue
                }

                tag.name == "picture" || tag.name == "source" || tag.name == "figcaption" -> Unit

                else -> text.add(lines[i])
            }
            i += 1
        }
        flushText()

        for (part in parts) {
            val attributes = part.picture?.attributes
            if (attributes == null) {
                out.addAll(parseBlocks(part.lines, idCounter, ctx, depth + 1))
            } else {
                val title = part.caption ?: attributes["title"]
                out.add(MarkdownBlock.Image(idCounter.next(), attributes["alt"].orEmpty(), attributes["src"].orEmpty(), title))
            }
        }
    }

    /**
     * Where the caption that starts at line [start] ends, and the line to go on with. One that is still open ends like a
     * paragraph: at a blank line, a picture or the next block.
     */
    private fun endOfCaption(lines: List<String>, start: Int): Pair<Int, Int> {
        for (i in start until lines.size) {
            if (isHtmlTag(lines, i, "figcaption", isClose = true)) return i to i + 1
            if (isHtmlTag(lines, i, "figcaption", isClose = false)) break
            if (isHtmlTag(lines, i, "figure", isClose = false) || isHtmlTag(lines, i, "figure", isClose = true)) break
        }
        var end = start
        var hasWords = false
        while (end < lines.size) {
            val t = lines[end].trim()
            val tag = if (t.startsWith("<")) MarkdownHtml.tagAt(t, 0, isInFigure = true) else null
            when {
                t.isEmpty() -> if (hasWords) break
                tag != null && (MarkdownHtml.isBlock(tag.name) || MarkdownHtml.isPicture(tag.name)) -> if (!isPlainWrapper(t)) break
                matchFenceOpen(t) != null -> break
                else -> hasWords = true
            }
            end += 1
        }
        return end to end
    }

    private fun captionWords(lines: List<String>, ctx: ParseContext): String {
        val words = lines.map { it.trim() }.filterNot { it.isEmpty() || isPlainWrapper(it) }
        return parseInlines(words.joinToString(" "), ctx).joinToString("") { it.plainText }.trim()
    }

    /** The line after the fence that opens at line [start]. */
    private fun endOfFence(lines: List<String>, start: Int, fence: Triple<Char, Int, String>): Int {
        var i = start + 1
        while (i < lines.size && !isFenceClose(lines[i].trim(), fence.first, fence.second)) i += 1
        return minOf(i + 1, lines.size)
    }

    /** Whether line [row] stands in a fence or a `<pre>`. */
    private fun isInCode(lines: List<String>, row: Int): Boolean {
        fun last(tag: String) = lines.subList(0, row).indexOfLast { it.contains(tag, ignoreCase = true) }
        if (last("<pre") > last("</pre")) return true
        var i = 0
        while (i < row) {
            val fence = matchFenceOpen(lines[i].trim())
            i = if (fence == null) i + 1 else endOfFence(lines, i, fence)
        }
        return i > row
    }

    /** The pictures of a text that is nothing but `<img>` tags, or null when it holds anything else. */
    private fun parseImageTags(text: String, idCounter: IdCounter): List<MarkdownBlock.Image>? {
        if (!text.startsWith("<img", ignoreCase = true)) return null
        var at = 0
        var count = 0
        while (at < text.length) {
            if (text[at].isWhitespace()) {
                at += 1
                continue
            }
            val tag = if (text[at] == '<') MarkdownHtml.tagAt(text, at) else null
            if (tag == null || tag.name != "img" || tag.end < 0 || tag.attributes["src"].isNullOrEmpty()) return null
            count += 1
            at = tag.end
        }
        return if (count == 0) null else findImageTags(text, idCounter)
    }

    private fun findImageTags(text: String, idCounter: IdCounter): List<MarkdownBlock.Image> {
        val found = mutableListOf<MarkdownBlock.Image>()
        var at = 0
        while (true) {
            val tag = MarkdownHtml.nextTag(text, at, "img") ?: return found
            at = tag.end
            val src = tag.attributes["src"].orEmpty()
            if (src.isEmpty()) continue
            found.add(MarkdownBlock.Image(idCounter.next(), tag.attributes["alt"].orEmpty(), src, tag.attributes["title"]))
        }
    }

    private fun List<MarkdownInline>.trimBreaks(): List<MarkdownInline> {
        fun isAir(node: MarkdownInline) = node is MarkdownInline.SoftBreak || (node is MarkdownInline.Text && node.value.isBlank())
        if (isEmpty() || (!isAir(first()) && !isAir(last()))) return this
        return dropWhile(::isAir).dropLastWhile(::isAir)
    }

    private fun splitParagraphWithInlineEmbeds(
        text: String,
        idCounter: IdCounter,
        ctx: ParseContext,
    ): List<MarkdownBlock> {
        // Protect backticked inline code spans so `<agent-embed>` inside code stays literal
        val segments = mutableListOf<MarkdownBlock>()
        var idx = 0
        val currentText = StringBuilder()
        // Behind the last closing tag no card is closed any more, so none needs a search to the end of the text.
        val lastCloseTag by lazy(LazyThreadSafetyMode.NONE) { text.lastIndexOf("</agent-embed>", ignoreCase = true) }

        fun flushText() {
            val s = currentText.toString().trim()
            currentText.clear()
            if (s.isNotEmpty()) {
                val inlines = parseInlines(s, ctx).trimBreaks()
                if (inlines.isNotEmpty()) segments.add(MarkdownBlock.Paragraph(idCounter.next(), inlines))
            }
        }

        while (idx < text.length) {
            if (text[idx] == '`') {
                var ticks = 0
                while (idx + ticks < text.length && text[idx + ticks] == '`') ticks += 1
                val delim = "`".repeat(ticks)
                val close = text.indexOf(delim, idx + ticks)
                if (close >= 0) {
                    currentText.append(text, idx, close + ticks)
                    idx = close + ticks
                    continue
                }
            }
            if (text.regionMatches(idx, "<agent-embed", 0, "<agent-embed".length, ignoreCase = true)) {
                flushText()
                val gtIdx = text.indexOf('>', idx)
                val tagEnd: Int
                val tagRaw: String
                if (gtIdx >= 0 && text.substring(idx, gtIdx + 1).trimEnd().endsWith("/>")) {
                    tagEnd = gtIdx + 1
                    tagRaw = text.substring(idx, tagEnd)
                } else if (idx < lastCloseTag) {
                    tagEnd = text.indexOf("</agent-embed>", idx, ignoreCase = true) + "</agent-embed>".length
                    tagRaw = text.substring(idx, tagEnd)
                } else if (gtIdx >= 0) {
                    tagEnd = gtIdx + 1
                    tagRaw = text.substring(idx, tagEnd)
                } else {
                    tagEnd = text.length
                    tagRaw = text.substring(idx)
                }
                segments.add(parseStandaloneAgentEmbed(tagRaw, idCounter))
                idx = tagEnd
                continue
            }
            currentText.append(text[idx])
            idx += 1
        }
        flushText()
        return segments
    }

    private fun parseStandaloneAgentEmbed(raw: String, idCounter: IdCounter): MarkdownBlock.AgentEmbed {
        val trimmed = raw.trim()
        val isComplete = trimmed.endsWith("/>") || trimmed.lowercase().endsWith("</agent-embed>") ||
            (trimmed.contains('>') && !trimmed.substringAfterLast('>').contains('<'))
        val attrs = parseHtmlAttributes(trimmed)
        val src = attrs["src"].orEmpty()
        val title = attrs["title"]?.takeIf { it.isNotEmpty() }
        return MarkdownBlock.AgentEmbed(
            id = idCounter.next(),
            src = src,
            title = title,
            kind = MarkdownEmbedKind.detect(src),
            attributes = attrs,
            isStreamingIncomplete = !isComplete,
        )
    }

    private class HtmlCell(val isHead: Boolean, val alignment: MarkdownTableAlignment?, val from: Int) {
        var until: Int = -1
    }

    private fun parseHtmlTable(raw: String, idCounter: IdCounter, ctx: ParseContext): MarkdownBlock.Table? {
        val rows = mutableListOf<MutableList<HtmlCell>>()
        var cell: HtmlCell? = null
        var isInHead = false
        var headRows = 0
        // A table inside a cell is that cell's text.
        var inner = -1
        var at = raw.indexOf('<')
        while (at >= 0) {
            val tag = MarkdownHtml.tagAt(raw, at)
            if (tag == null || tag.end < 0) {
                at = raw.indexOf('<', at + 1)
                continue
            }
            var isPart = tag.name in htmlTableParts && inner <= 0
            if (tag.name == "table") {
                inner += if (tag.isClose) -1 else 1
                isPart = if (tag.isClose) inner < 0 else inner <= 0
            }
            if (isPart) {
                cell?.let { if (it.until < 0) it.until = at }
                cell = null
                when (tag.name) {
                    "thead" -> isInHead = !tag.isClose
                    "tr" -> if (!tag.isClose) {
                        rows.add(mutableListOf())
                        if (isInHead) headRows = rows.size
                    }
                    "td", "th" -> if (!tag.isClose) {
                        if (rows.isEmpty()) rows.add(mutableListOf())
                        cell = HtmlCell(tag.name == "th", cellAlignment(tag), tag.end).also { rows.last().add(it) }
                    }
                }
            }
            at = raw.indexOf('<', tag.end)
        }
        cell?.let { if (it.until < 0) it.until = raw.length }

        val filled = rows.filter { it.isNotEmpty() }
        if (filled.isEmpty()) return null
        val head = filled.first().takeIf { row -> headRows > 0 || row.all { it.isHead } }
        val body = if (head != null) filled.drop(1) else filled
        fun inlines(cell: HtmlCell): List<MarkdownInline> =
            parseInlines(raw.substring(cell.from, maxOf(cell.from, cell.until)).trim().replace(htmlLineBreakRegex, " "), ctx).trimBreaks()
        val columns = filled.maxOf { it.size }
        val aligned = head ?: filled.first()
        return MarkdownBlock.Table(
            id = idCounter.next(),
            headers = head?.map(::inlines).orEmpty(),
            alignments = List(columns) { column -> aligned.getOrNull(column)?.alignment },
            rows = body.map { row -> row.map(::inlines) },
        )
    }

    private fun cellAlignment(tag: MarkdownHtml.Tag): MarkdownTableAlignment? {
        val given = tag.attributes["align"]
            ?: tag.attributes["style"]?.let { textAlignStyleRegex.find(it)?.groupValues?.get(1) }
        return when (given?.trim()?.lowercase()) {
            "left", "start" -> MarkdownTableAlignment.LEADING
            "center" -> MarkdownTableAlignment.CENTER
            "right", "end" -> MarkdownTableAlignment.TRAILING
            else -> null
        }
    }

    // MARK: - Inline Parser

    private fun parseInlines(raw: String, ctx: ParseContext, depth: Int = 0): List<MarkdownInline> {
        // Open HTML tags hold their children here until their close; the last one takes what is read.
        val frames = mutableListOf(HtmlFrame(tag = null))
        var result = frames.last().children
        // Tags without a close from here on: looked for once.
        val unclosed = HashSet<String>()
        val textBuf = StringBuilder()
        var i = 0
        val n = raw.length

        fun flushText() {
            if (textBuf.isNotEmpty()) {
                result.add(MarkdownInline.Text(MarkdownHtml.decodeEntities(textBuf.toString())))
                textBuf.clear()
            }
        }

        /** A tag without its close goes and its content stays. */
        fun closeFramesDownTo(count: Int) {
            while (frames.size > count) {
                val children = frames.removeAt(frames.size - 1).children
                frames.last().children.addAll(children)
            }
            result = frames.last().children
        }

        /** Open tags are levels too. */
        fun canNest(): Boolean = depth + frames.size <= DEEPEST_NESTING

        // Below the deepest level: where the closing mark of a dropped pair starts, and where the text goes on.
        val droppedCloses = mutableMapOf<Int, Int>()

        /** Goes on behind a pair of marks and returns what stands between them. Null below the deepest level: the marks
         * go, and what stands between them is read here. */
        fun readInside(from: Int, to: Int, next: Int): List<MarkdownInline>? {
            if (!canNest()) {
                droppedCloses[to] = next
                i = from
                return null
            }
            flushText()
            i = next
            return parseInlines(raw.substring(from, to), ctx, depth + frames.size)
        }

        /** Two spaces around something that went are one. */
        fun afterDropped(end: Int): Int =
            if (end < n && raw[end] == ' ' && (textBuf.isEmpty() || textBuf.last() == ' ')) end + 1 else end

        fun isClosedLater(name: String, from: Int): Boolean {
            if (name in unclosed) return false
            val isClosed = raw.indexOf("</$name", from, ignoreCase = true) >= 0
            if (!isClosed) unclosed.add(name)
            return isClosed
        }

        /** Reads a known tag at [start]. Returns the index after it, or -1 when it stays text. */
        fun readTag(start: Int): Int {
            if (raw.startsWith("<!--", start)) {
                val close = raw.indexOf("-->", start + 4)
                return if (close >= 0) afterDropped(close + 3) else n
            }
            val tag = MarkdownHtml.tagAt(raw, start) ?: return -1
            // Still being written: gone until it is whole. `a <b` at the end may just be text.
            if (tag.end < 0) return if (tag.isClose || tag.hasValue) n else -1
            when (val name = tag.name) {
                "br" -> {
                    flushText()
                    result.add(MarkdownInline.SoftBreak)
                    var next = tag.end
                    while (next < n && (raw[next] == ' ' || raw[next] == '\t')) next += 1
                    return if (next < n && raw[next] == '\n') next + 1 else tag.end
                }

                "img" -> {
                    val src = tag.attributes["src"].orEmpty()
                    val alt = tag.attributes["alt"].orEmpty()
                    if (src.isEmpty()) {
                        textBuf.append(alt)
                    } else {
                        flushText()
                        result.add(MarkdownInline.InlineImage(alt, src))
                    }
                }

                in MarkdownHtml.INLINE_LITERAL -> {
                    if (tag.isClose) return tag.end
                    if (!isClosedLater(name, tag.end)) return tag.end
                    val closeTag = "</$name>"
                    val close = raw.indexOf(closeTag, tag.end, ignoreCase = true)
                    if (close < 0) return tag.end
                    flushText()
                    val content = MarkdownHtml.decodeEntities(raw.substring(tag.end, close))
                    result.add(if (name == "kbd") MarkdownInline.KeyboardKey(content) else MarkdownInline.Code(content))
                    return close + closeTag.length
                }

                in MarkdownHtml.INLINE_PAIRED -> if (!tag.isClose) {
                    // One that isn't closed is no level.
                    if (canNest() && isClosedLater(name, tag.end)) {
                        flushText()
                        frames.add(HtmlFrame(tag))
                        result = frames.last().children
                    }
                } else {
                    val open = frames.indexOfLast { it.tag?.name == name }
                    if (open > 0) {
                        flushText()
                        closeFramesDownTo(open + 1)
                        val frame = frames.removeAt(open)
                        result = frames.last().children
                        addHtmlNode(frame, result)
                    }
                }

                // A block tag inside a sentence or a cell: what it holds gets a line of its own. One without its close is
                // only named there ("put it in a <table>").
                else -> {
                    val isBreak = MarkdownHtml.breaksTheLine(name) && (tag.isClose || isClosedLater(name, tag.end))
                    if (!isBreak) return afterDropped(tag.end)
                    if (textBuf.isNotBlank()) flushText()
                    if (result.isNotEmpty() && result.last() !is MarkdownInline.SoftBreak) result.add(MarkdownInline.SoftBreak)
                }
            }
            return tag.end
        }

        while (i < n) {
            val afterClose = if (droppedCloses.isEmpty()) null else droppedCloses[i]
            if (afterClose != null) {
                i = afterClose
                continue
            }
            val ch = raw[i]

            // Newline -> SoftBreak
            if (ch == '\n') {
                flushText()
                result.add(MarkdownInline.SoftBreak)
                i += 1
                continue
            }

            // Backslash escape for ASCII punctuation
            if (ch == '\\' && i + 1 < n) {
                val nxt = raw[i + 1]
                // Inline LaTeX \( ... \)
                if (nxt == '(') {
                    val close = raw.indexOf("\\)", i + 2)
                    if (close >= 0) {
                        flushText()
                        result.add(MarkdownInline.InlineMath(raw.substring(i + 2, close).trim()))
                        i = close + 2
                        continue
                    }
                }
                if (nxt in "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~") {
                    textBuf.append(nxt)
                    i += 2
                    continue
                }
            }

            // Inline code span (`...` or ``...``)
            if (ch == '`') {
                var ticks = 0
                while (i + ticks < n && raw[i + ticks] == '`') ticks += 1
                val delim = "`".repeat(ticks)
                val close = raw.indexOf(delim, i + ticks)
                if (close >= 0) {
                    flushText()
                    var content = raw.substring(i + ticks, close)
                    if (content.length >= 2 && content.startsWith(' ') && content.endsWith(' ') && content.any { it != ' ' }) {
                        content = content.substring(1, content.length - 1)
                    }
                    result.add(MarkdownInline.Code(content))
                    i = close + ticks
                    continue
                }
            }

            // Inline HTML tags & autolinks (<...>) — preserves programming generics like Array<String>
            if (ch == '<') {
                val autolink = matchAutolink(raw, i)
                if (autolink != null) {
                    flushText()
                    result.add(MarkdownInline.Link(listOf(MarkdownInline.Text(autolink.first)), autolink.first))
                    i = autolink.second
                    continue
                }
                val mention = matchChatMention(raw, i)
                if (mention != null) {
                    flushText()
                    result.add(mention.first)
                    i = mention.second
                    continue
                }
                val next = readTag(i)
                if (next >= 0) {
                    i = next
                    continue
                }
            }

            // Inline image: ![alt](src)
            if (ch == '!' && i + 1 < n && raw[i + 1] == '[') {
                val closeBracket = findMatchingBracket(raw, i + 1)
                if (closeBracket != null && closeBracket + 1 < n && raw[closeBracket + 1] == '(') {
                    val closeParen = findMatchingParen(raw, closeBracket + 1)
                    if (closeParen != null) {
                        flushText()
                        val alt = raw.substring(i + 2, closeBracket)
                        val src = raw.substring(closeBracket + 2, closeParen).trim().substringBefore(' ')
                        result.add(MarkdownInline.InlineImage(alt, src))
                        i = closeParen + 1
                        continue
                    }
                }
            }

            // Footnote reference [^label] or Link [label](dest) / [label][ref]
            if (ch == '[') {
                // Footnote ref [^1]
                if (i + 1 < n && raw[i + 1] == '^') {
                    val close = raw.indexOf(']', i + 2)
                    if (close > i + 2) {
                        val label = raw.substring(i + 2, close)
                        if (!label.any { it.isWhitespace() }) {
                            flushText()
                            result.add(MarkdownInline.FootnoteRef(label))
                            i = close + 1
                            continue
                        }
                    }
                }
                val closeBracket = findMatchingBracket(raw, i)
                if (closeBracket != null) {
                    val labelRaw = raw.substring(i + 1, closeBracket)
                    // Inline link [label](url)
                    if (closeBracket + 1 < n && raw[closeBracket + 1] == '(') {
                        val closeParen = findMatchingParen(raw, closeBracket + 1)
                        if (closeParen != null) {
                            val dest = raw.substring(closeBracket + 2, closeParen).trim()
                                .substringBefore(' ').trim('<', '>')
                            readInside(i + 1, closeBracket, closeParen + 1)?.let { result.add(MarkdownInline.Link(it, dest)) }
                            continue
                        }
                    }
                    // Reference link [label][ref]
                    if (closeBracket + 1 < n && raw[closeBracket + 1] == '[') {
                        val closeRef = raw.indexOf(']', closeBracket + 2)
                        if (closeRef > closeBracket + 1) {
                            val refKey = raw.substring(closeBracket + 2, closeRef).ifEmpty { labelRaw }.trim().lowercase()
                            val dest = ctx.referenceLinks[refKey]
                            if (dest != null) {
                                readInside(i + 1, closeBracket, closeRef + 1)?.let { result.add(MarkdownInline.Link(it, dest)) }
                                continue
                            }
                        }
                    }
                }
            }

            // Bare HTTP/HTTPS URL autolink (parity with iOS AntigravityMarkdownParser)
            if ((ch == 'h' || ch == 'H') && frames.none { it.tag?.name == "a" }) {
                val bareUrl = matchBareHttpUrl(raw, i, n)
                if (bareUrl != null) {
                    flushText()
                    result.add(MarkdownInline.Link(listOf(MarkdownInline.Text(bareUrl.first)), bareUrl.first))
                    i = bareUrl.second
                    continue
                }
            }

            // Strikethrough ~~...~~
            if (ch == '~' && i + 1 < n && raw[i + 1] == '~') {
                val close = raw.indexOf("~~", i + 2)
                if (close > i + 2) {
                    readInside(i + 2, close, close + 2)?.let { result.add(MarkdownInline.Strikethrough(it)) }
                    continue
                }
            }

            // Strong **...** or __...__ (intraword underscore protected!)
            if ((ch == '*' || ch == '_') && i + 1 < n && raw[i + 1] == ch) {
                val canOpen = ch == '*' || (i == 0 || !raw[i - 1].isLetterOrDigit())
                if (canOpen) {
                    val delim = "$ch$ch"
                    val close = findClosingDelim(raw, i + 2, delim, intrawordSafe = (ch == '_'))
                    if (close != null && close > i + 2) {
                        readInside(i + 2, close, close + 2)?.let { result.add(MarkdownInline.Strong(it)) }
                        continue
                    }
                }
            }

            // Emphasis *...* or _..._ (intraword underscore protected so snake_case stays intact!)
            if (ch == '*' || ch == '_') {
                val canOpen = (ch == '*' || i == 0 || !raw[i - 1].isLetterOrDigit()) &&
                    (i + 1 < n && !raw[i + 1].isWhitespace())
                if (canOpen) {
                    val close = findClosingDelim(raw, i + 1, ch.toString(), intrawordSafe = (ch == '_'))
                    if (close != null && close > i + 1 && !raw[close - 1].isWhitespace()) {
                        readInside(i + 1, close, close + 1)?.let { result.add(MarkdownInline.Emphasis(it)) }
                        continue
                    }
                }
            }

            // Inline LaTeX $...$
            if (ch == '$' && (i == 0 || raw[i - 1] != '$') && i + 1 < n && raw[i + 1] != '$' && !raw[i + 1].isWhitespace()) {
                val close = raw.indexOf('$', i + 1)
                if (close > i + 1 && !raw[close - 1].isWhitespace() && !raw.substring(i + 1, close).contains('\n')) {
                    flushText()
                    result.add(MarkdownInline.InlineMath(raw.substring(i + 1, close)))
                    i = close + 1
                    continue
                }
            }

            textBuf.append(ch)
            i += 1
        }

        flushText()
        closeFramesDownTo(1)
        return frames.first().children
    }

    private class HtmlFrame(val tag: MarkdownHtml.Tag?) {
        val children: MutableList<MarkdownInline> = mutableListOf()
    }

    private fun addHtmlNode(frame: HtmlFrame, into: MutableList<MarkdownInline>) {
        val children = frame.children
        if (children.isEmpty()) return
        when (frame.tag?.name) {
            "b", "strong" -> into.add(MarkdownInline.Strong(children))
            "i", "em", "cite", "var" -> into.add(MarkdownInline.Emphasis(children))
            "s", "del", "strike" -> into.add(MarkdownInline.Strikethrough(children))
            "u", "ins" -> into.add(MarkdownInline.Underline(children))
            "mark" -> into.add(MarkdownInline.Highlight(children))
            "sup" -> into.add(MarkdownInline.Superscript(children.joinToString("") { it.plainText }))
            "sub" -> into.add(MarkdownInline.SubscriptText(children.joinToString("") { it.plainText }))
            "a" -> {
                val href = frame.tag.attributes["href"].orEmpty()
                if (href.isEmpty()) into.addAll(children) else into.add(MarkdownInline.Link(children, href))
            }
            else -> into.addAll(children)
        }
    }

    private fun matchAutolink(raw: String, start: Int): Pair<String, Int>? {
        if (!raw.startsWith("http", start + 1, ignoreCase = true)) return null
        val close = raw.indexOf('>', start + 1)
        if (close <= start + 1) return null
        val inner = raw.substring(start + 1, close)
        if (inner.any { it.isWhitespace() || it == '<' }) return null
        if (inner.startsWith("https://", ignoreCase = true) || inner.startsWith("http://", ignoreCase = true)) {
            return inner to (close + 1)
        }
        return null
    }

    private fun isAsciiAlphanumeric(ch: Char): Boolean =
        ch in '0'..'9' || ch in 'A'..'Z' || ch in 'a'..'z'

    private fun isBareHttpUrlChar(ch: Char): Boolean {
        val code = ch.code
        if (code <= 0x20 || code >= 0x7F) return false
        return when (ch) {
            '"', '<', '>', '\\', '^', '`', '{', '|', '}' -> false
            else -> true
        }
    }

    private fun matchBareHttpUrl(raw: String, start: Int, end: Int): Pair<String, Int>? {
        val remaining = end - start
        if (remaining < 9) return null
        val schemeLen = when {
            raw.startsWith("https://", startIndex = start, ignoreCase = true) -> 8
            raw.startsWith("http://", startIndex = start, ignoreCase = true) -> 7
            else -> return null
        }

        if (start > 0) {
            val prev = raw[start - 1]
            if (isAsciiAlphanumeric(prev) || prev == '/' || prev == '(' || prev == '[' || prev == '<') {
                return null
            }
        }

        val hostStart = start + schemeLen
        var i = hostStart
        while (i < end && isBareHttpUrlChar(raw[i])) {
            i += 1
        }

        var openParens = 0
        var closeParens = 0
        var openBrackets = 0
        var closeBrackets = 0
        for (idx in hostStart until i) {
            when (raw[idx]) {
                '(' -> openParens += 1
                ')' -> closeParens += 1
                '[' -> openBrackets += 1
                ']' -> closeBrackets += 1
            }
        }

        while (i > hostStart) {
            val last = raw[i - 1]
            if (last in ".,;:!?*_~'") {
                i -= 1
                continue
            }
            if (last == ')' && closeParens > openParens) {
                closeParens -= 1
                i -= 1
                continue
            }
            if (last == ']' && closeBrackets > openBrackets) {
                closeBrackets -= 1
                i -= 1
                continue
            }
            if (openParens > 0 || openBrackets > 0) {
                val unmatchedParens = mutableListOf<Int>()
                val unmatchedBrackets = mutableListOf<Int>()
                for (idx in hostStart until i) {
                    when (raw[idx]) {
                        '(' -> unmatchedParens.add(idx)
                        ')' -> if (unmatchedParens.isNotEmpty()) unmatchedParens.removeAt(unmatchedParens.lastIndex)
                        '[' -> unmatchedBrackets.add(idx)
                        ']' -> if (unmatchedBrackets.isNotEmpty()) unmatchedBrackets.removeAt(unmatchedBrackets.lastIndex)
                    }
                }
                val earliestUnmatched = listOfNotNull(
                    unmatchedParens.firstOrNull(),
                    unmatchedBrackets.firstOrNull(),
                ).minOrNull()
                if (earliestUnmatched != null) {
                    for (idx in earliestUnmatched until i) {
                        when (raw[idx]) {
                            '(' -> openParens -= 1
                            ')' -> closeParens -= 1
                            '[' -> openBrackets -= 1
                            ']' -> closeBrackets -= 1
                        }
                    }
                    i = earliestUnmatched
                    continue
                }
            }
            break
        }

        if (i <= hostStart) return null
        var hostEnd = hostStart
        var inIpv6Bracket = false
        while (hostEnd < i) {
            val ch = raw[hostEnd]
            if (ch == '[' && hostEnd == hostStart) {
                inIpv6Bracket = true
                hostEnd += 1
                continue
            }
            if (ch == ']' && inIpv6Bracket) {
                hostEnd += 1
                break
            }
            if (!inIpv6Bracket && (ch == '/' || ch == '?' || ch == '#' || ch == ':')) {
                break
            }
            hostEnd += 1
        }
        val hostLen = hostEnd - hostStart
        if (hostLen < 2) return null
        val firstHostChar = raw[hostStart]
        if (!isAsciiAlphanumeric(firstHostChar) && !(firstHostChar == '[' && raw[hostEnd - 1] == ']')) {
            return null
        }
        var hasAlnum = false
        for (idx in hostStart until hostEnd) {
            if (isAsciiAlphanumeric(raw[idx])) {
                hasAlnum = true
                break
            }
        }
        if (!hasAlnum) return null
        return raw.substring(start, i) to i
    }

    /** Swarm `<chat-mention data-handle="..." data-raw="...">` (self-closing or paired). */
    private fun matchChatMention(raw: String, start: Int): Pair<MarkdownInline, Int>? {
        if (!raw.startsWith("<chat-mention", start, ignoreCase = true)) return null
        val gt = raw.indexOf('>', start + 1)
        if (gt < 0) return null
        val tagBody = raw.substring(start + 1, gt).trim()
        val attrs = parseHtmlAttributes(tagBody)
        val closeTag = "</chat-mention>"
        val closeIdx = if (tagBody.endsWith("/")) -1 else raw.indexOf(closeTag, gt + 1, ignoreCase = true)
        val inner = if (closeIdx >= 0) MarkdownHtml.decodeEntities(raw.substring(gt + 1, closeIdx)).trim() else ""
        val endPos = if (closeIdx >= 0) closeIdx + closeTag.length else gt + 1
        val handle = attrs["data-handle"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: attrs["handle"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: inner.removePrefix("@").takeIf { it.isNotEmpty() }
            ?: return null
        val rawAttr = attrs["data-raw"]?.trim()?.takeIf { it.isNotEmpty() } ?: inner.takeIf { it.isNotEmpty() }
        return MarkdownInline.ChatMention(handle = handle.removePrefix("@"), raw = rawAttr) to endPos
    }

    // MARK: - Block & Helper Utilities

    private fun matchFenceOpen(trimmed: String): Triple<Char, Int, String>? {
        if (trimmed.length < 3) return null
        val ch = trimmed[0]
        if (ch != '`' && ch != '~') return null
        var count = 0
        while (count < trimmed.length && trimmed[count] == ch) count += 1
        if (count < 3) return null
        val info = trimmed.substring(count)
        if (ch == '`' && info.contains('`')) return null
        return Triple(ch, count, info)
    }

    private fun isFenceClose(trimmed: String, fenceChar: Char, minLen: Int): Boolean =
        trimmed.length >= minLen && trimmed.all { it == fenceChar }

    private fun splitCarouselSlides(body: String): List<String> =
        body.split(carouselSlideSepRegex)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun parseHtmlAttributes(rawTag: String): Map<String, String> {
        val attrs = linkedMapOf<String, String>()
        for (m in htmlAttributeRegex.findAll(rawTag)) {
            val key = m.groupValues[1].lowercase()
            val value = m.groupValues[2].ifEmpty { m.groupValues[3] }
            attrs[key] = MarkdownHtml.decodeEntities(value)
        }
        return attrs
    }

    private fun matchStandaloneMarkdownImage(trimmed: String): Triple<String, String, String?>? {
        val m = standaloneMarkdownImageRegex.matchEntire(trimmed) ?: return null
        return Triple(m.groupValues[1], m.groupValues[2], m.groupValues[3].takeIf { it.isNotEmpty() })
    }

    private fun isThematicBreak(trimmed: String): Boolean {
        val compact = trimmed.filterNot { it.isWhitespace() }
        return compact.length >= 3 && (compact.all { it == '-' } || compact.all { it == '*' } || compact.all { it == '_' })
    }

    private fun isGfmTableSeparator(line: String): Boolean {
        val trimmed = line.trim()
        if (!trimmed.contains('|') && !trimmed.contains('-')) return false
        val cells = splitGfmTableRow(trimmed)
        return cells.isNotEmpty() && cells.all { cell ->
            val c = cell.trim()
            c.isNotEmpty() && c.all { it == '-' || it == ':' } && c.contains('-')
        }
    }

    private fun parseGfmTableAlignments(line: String): List<MarkdownTableAlignment?> =
        splitGfmTableRow(line.trim()).map { cell ->
            val c = cell.trim()
            val left = c.startsWith(':')
            val right = c.endsWith(':')
            when {
                left && right -> MarkdownTableAlignment.CENTER
                right -> MarkdownTableAlignment.TRAILING
                left -> MarkdownTableAlignment.LEADING
                else -> null
            }
        }

    private fun splitGfmTableRow(line: String): List<String> {
        var s = line.trim()
        if (s.startsWith('|')) s = s.drop(1)
        if (s.endsWith('|') && !s.endsWith("\\|")) s = s.dropLast(1)
        val cells = mutableListOf<String>()
        val buf = StringBuilder()
        var inCodeTicks = 0
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length && inCodeTicks == 0 && s[i + 1] == '|') {
                buf.append('|')
                i += 2
                continue
            }
            if (ch == '`') {
                var ticks = 0
                while (i + ticks < s.length && s[i + ticks] == '`') {
                    ticks += 1
                }
                if (inCodeTicks == 0) {
                    inCodeTicks = ticks
                } else if (ticks == inCodeTicks) {
                    inCodeTicks = 0
                }
                repeat(ticks) { buf.append('`') }
                i += ticks
                continue
            }
            if (ch == '|' && inCodeTicks == 0) {
                cells.add(buf.toString().trim())
                buf.clear()
                i += 1
                continue
            }
            buf.append(ch)
            i += 1
        }
        cells.add(buf.toString().trim())
        return cells
    }

    private data class ParsedListItem(
        val indentLevel: Int,
        val marker: MarkdownListMarker,
        val content: String,
    )

    private fun isListStart(line: String): Boolean = matchListItem(line) != null

    private fun matchListItem(line: String): ParsedListItem? {
        var spaces = 0
        while (spaces < line.length && (line[spaces] == ' ' || line[spaces] == '\t')) {
            spaces += if (line[spaces] == '\t') 2 else 1
        }
        val indentLevel = spaces / 2
        val rest = line.trimStart()

        // Task list: - [x] / - [ ]
        val taskMatch = taskListItemRegex.matchEntire(rest)
        if (taskMatch != null) {
            val token = taskMatch.groupValues[1]
            val checked = token.equals("x", ignoreCase = true)
            val inProgress = token == "/"
            return ParsedListItem(
                indentLevel,
                MarkdownListMarker.Task(checked = checked, inProgress = inProgress),
                taskMatch.groupValues[2],
            )
        }

        // Bullet list: - / * / +
        val bulletMatch = bulletListItemRegex.matchEntire(rest)
        if (bulletMatch != null) {
            return ParsedListItem(indentLevel, MarkdownListMarker.Bullet, bulletMatch.groupValues[1])
        }

        // Ordered list: 1. / 2)
        val orderedMatch = orderedListItemRegex.matchEntire(rest)
        if (orderedMatch != null) {
            val num = orderedMatch.groupValues[1].toIntOrNull() ?: 1
            return ParsedListItem(indentLevel, MarkdownListMarker.Ordered(num), orderedMatch.groupValues[2])
        }
        return null
    }

    private fun isBlockBoundary(line: String): Boolean {
        val t = line.trim()
        return matchFenceOpen(t) != null ||
            t.startsWith(">") ||
            t.startsWith("$$") ||
            t == "\\[" ||
            t.startsWith("<!--") ||
            blockBoundaryHeadingRegex.containsMatchIn(t) ||
            isThematicBreak(t) ||
            isListStart(line) ||
            (
                t.startsWith("<") && (
                    MarkdownHtml.startsWithBlockTag(t) ||
                        t.startsWith("<agent-embed", ignoreCase = true) ||
                        t.startsWith("<plugin-card", ignoreCase = true) ||
                        t.startsWith("<credential-card", ignoreCase = true)
                    )
                )
    }

    private fun isSetextUnderlineAhead(lines: List<String>, idx: Int): Boolean {
        if (idx + 1 >= lines.size) return false
        val next = lines[idx + 1].trim()
        return next.length >= 3 && (next.all { it == '=' } || next.all { it == '-' })
    }

    private fun findMatchingBracket(s: String, openIdx: Int): Int? {
        var depth = 0
        var i = openIdx
        while (i < s.length) {
            when (s[i]) {
                '\\' -> i += 2
                '`' -> {
                    val end = s.indexOf('`', i + 1)
                    i = if (end >= 0) end + 1 else i + 1
                }
                '[' -> { depth += 1; i += 1 }
                ']' -> {
                    depth -= 1
                    if (depth == 0) return i
                    i += 1
                }
                else -> i += 1
            }
        }
        return null
    }

    private fun findMatchingParen(s: String, openIdx: Int): Int? {
        var depth = 0
        var i = openIdx
        while (i < s.length) {
            when (s[i]) {
                '\\' -> i += 2
                '(' -> { depth += 1; i += 1 }
                ')' -> {
                    depth -= 1
                    if (depth == 0) return i
                    i += 1
                }
                else -> i += 1
            }
        }
        return null
    }

    private fun findClosingDelim(s: String, from: Int, delim: String, intrawordSafe: Boolean): Int? {
        var idx = from
        while (idx <= s.length - delim.length) {
            val found = s.indexOf(delim, idx)
            if (found < 0) return null
            val after = found + delim.length
            if (!intrawordSafe || after >= s.length || !s[after].isLetterOrDigit()) {
                return found
            }
            idx = found + 1
        }
        return null
    }
}
