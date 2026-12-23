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
    private val detailsOpenAttrRegex = Regex("\\bopen\\b", RegexOption.IGNORE_CASE)
    private val detailsOpenTagRegex = Regex("^\\s*<details[^>]*>", RegexOption.IGNORE_CASE)
    private val detailsCloseTagRegex = Regex("</details>\\s*$", RegexOption.IGNORE_CASE)
    private val summaryTagRegex = Regex(
        "<summary[^>]*>(.*?)</summary>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val preLanguageClassRegex = Regex(
        "class=[\"'][^\"']*language-([A-Za-z0-9_+.-]+)",
        RegexOption.IGNORE_CASE,
    )
    private val preOpenTagRegex = Regex("^\\s*<pre[^>]*>(?:\\s*<code[^>]*>)?", RegexOption.IGNORE_CASE)
    private val preCloseTagRegex = Regex("(?:</code>\\s*)?</pre>\\s*$", RegexOption.IGNORE_CASE)
    private val htmlImgTagRegex = Regex("<img\\b([^>]*)/?>", RegexOption.IGNORE_CASE)
    private val figcaptionTagRegex = Regex(
        "<figcaption[^>]*>(.*?)</figcaption>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val atxHeadingRegex = Regex("^(#{1,6})\\s+(.*?)(?:\\s+#+\\s*)?$")
    private val githubAlertRegex = Regex(
        "^\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\\]\\s*(.*)$",
        RegexOption.IGNORE_CASE,
    )
    private val htmlTableRowRegex = Regex(
        "<tr[^>]*>(.*?)</tr>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val htmlTableCellRegex = Regex(
        "<(th|td)[^>]*>(.*?)</\\1>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val carouselSlideSepRegex = Regex("<!--\\s*slide\\s*-->", RegexOption.IGNORE_CASE)
    private val htmlAttributeRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val standaloneMarkdownImageRegex = Regex("""^!\[([^\]]*)\]\(([^)\s]+)(?:\s+"([^"]*)")?\)$""")
    private val taskListItemRegex = Regex("^[-*+]\\s+\\[([ xX/])\\]\\s+(.*)$")
    private val bulletListItemRegex = Regex("^[-*+]\\s+(.*)$")
    private val orderedListItemRegex = Regex("^(\\d+)[.)]\\s+(.*)$")
    private val blockBoundaryHeadingRegex = Regex("^#{1,6}\\s+")
    private val supportedInlineHtmlPairedTags = setOf(
        "b", "strong", "i", "em", "code", "kbd", "s", "del", "strike", "u", "ins", "mark", "sup", "sub", "a",
    )

    /** Quotes, folds, carousels and inline styles inside each other go this deep; below that their marks go and their
     * content stays (a carousel is shown as code). Each level reads its inside once more and takes stack, and a phone has
     * no width for more.
     * Same number as `deepestNesting` in `AntigravityMarkdownParser.swift`. */
    private const val DEEPEST_NESTING = 8
    private val foldTagRegex = Regex("</?(?:details|summary)(?:\\s[^<>]*)?>", RegexOption.IGNORE_CASE)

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

    /** Takes the fold tags out of lines that start with one. What stood between two tags is a block of its own. */
    private fun droppingFoldTags(lines: List<String>): List<String> {
        var openFence: Triple<Char, Int, String>? = null
        return lines.flatMap { line ->
            val trimmed = line.trim()
            val fence = openFence
            if (fence != null) {
                if (isFenceClose(trimmed, fence.first, fence.second)) openFence = null
                return@flatMap listOf(line)
            }
            openFence = matchFenceOpen(trimmed)
            if (foldTagRegex.matchesAt(trimmed, 0)) trimmed.split(foldTagRegex).flatMap { listOf(it, "") } else listOf(line)
        }
    }

    private fun parseBlocks(
        source: List<String>,
        idCounter: IdCounter,
        ctx: ParseContext,
        depth: Int = 0,
    ): List<MarkdownBlock> {
        val canNest = depth < DEEPEST_NESTING
        val lines = if (canNest) source else droppingFoldTags(source)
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
                    kind == "carousel" && canNest -> {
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

            // HTML block tags: fast-path guard on leading '<' avoids allocating 7 lowercased
            // copies of every plain Markdown line on Android/KMP.
            if (trimmed.startsWith('<')) {
                // HTML <details>...</details>
                if (canNest && trimmed.startsWith("<details", ignoreCase = true)) {
                    val openByDefault = detailsOpenAttrRegex.containsMatchIn(trimmed)
                    val collected = mutableListOf(line)
                    var next = i + 1
                    if (!trimmed.contains("</details>", ignoreCase = true)) {
                        while (next < n) {
                            collected.add(lines[next])
                            next += 1
                            if (lines[next - 1].contains("</details>", ignoreCase = true)) break
                        }
                    }
                    val full = collected.joinToString("\n")
                    // While its `>` still arrives the tag is text. Without this its inside would be itself, forever.
                    val openTag = detailsOpenTagRegex.find(full)
                    if (openTag != null) {
                        i = next
                        val inner = full.removeRange(openTag.range).replaceFirst(detailsCloseTagRegex, "")
                        val summaryMatch = summaryTagRegex.find(inner)
                        val summaryInlines = if (summaryMatch != null) {
                            parseInlines(summaryMatch.groupValues[1].trim(), ctx)
                        } else {
                            listOf(MarkdownInline.Text("Details"))
                        }
                        val restBody = if (summaryMatch != null) inner.removeRange(summaryMatch.range) else inner
                        val innerBlocks = parseBlocks(restBody.split('\n'), idCounter, ctx, depth + 1)
                        blocks.add(MarkdownBlock.Details(idCounter.next(), summaryInlines, innerBlocks, openByDefault))
                        continue
                    }
                }

                // HTML <table>...</table>
                if (trimmed.startsWith("<table", ignoreCase = true)) {
                    val collected = mutableListOf(line)
                    i += 1
                    if (!trimmed.contains("</table>", ignoreCase = true)) {
                        while (i < n) {
                            collected.add(lines[i])
                            if (lines[i].contains("</table>", ignoreCase = true)) {
                                i += 1
                                break
                            }
                            i += 1
                        }
                    }
                    parseHtmlTable(collected.joinToString("\n"), idCounter, ctx)?.let { blocks.add(it) }
                    continue
                }

                // HTML <pre><code>...</code></pre>
                if (trimmed.startsWith("<pre", ignoreCase = true)) {
                    val collected = mutableListOf(line)
                    i += 1
                    if (!trimmed.contains("</pre>", ignoreCase = true)) {
                        while (i < n) {
                            collected.add(lines[i])
                            if (lines[i].contains("</pre>", ignoreCase = true)) {
                                i += 1
                                break
                            }
                            i += 1
                        }
                    }
                    val full = collected.joinToString("\n")
                    val langMatch = preLanguageClassRegex.find(full)
                    val lang = langMatch?.groupValues?.get(1)
                    val codeInner = full
                        .replaceFirst(preOpenTagRegex, "")
                        .replaceFirst(preCloseTagRegex, "")
                    blocks.add(MarkdownBlock.CodeBlock(idCounter.next(), lang, decodeHtmlEntities(codeInner)))
                    continue
                }

                // HTML <figure>...</figure>
                if (trimmed.startsWith("<figure", ignoreCase = true)) {
                    val collected = mutableListOf(line)
                    i += 1
                    if (!trimmed.contains("</figure>", ignoreCase = true)) {
                        while (i < n) {
                            collected.add(lines[i])
                            if (lines[i].contains("</figure>", ignoreCase = true)) {
                                i += 1
                                break
                            }
                            i += 1
                        }
                    }
                    val full = collected.joinToString("\n")
                    val imgTag = htmlImgTagRegex.find(full)
                    if (imgTag != null) {
                        val attrs = parseHtmlAttributes(imgTag.groupValues[1])
                        val caption = figcaptionTagRegex
                            .find(full)?.groupValues?.get(1)?.trim()
                        blocks.add(
                            MarkdownBlock.Image(
                                id = idCounter.next(),
                                alt = attrs["alt"].orEmpty(),
                                src = attrs["src"].orEmpty(),
                                title = caption ?: attrs["title"],
                            )
                        )
                        continue
                    }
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

                // Standalone HTML <img ... />
                if (trimmed.startsWith("<img", ignoreCase = true) && trimmed.endsWith(">")) {
                    val attrs = parseHtmlAttributes(trimmed)
                    val src = attrs["src"].orEmpty()
                    if (src.isNotEmpty()) {
                        blocks.add(MarkdownBlock.Image(idCounter.next(), attrs["alt"].orEmpty(), src, attrs["title"]))
                        i += 1
                        continue
                    }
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
                if (!canNest) {
                    val text = droppingFoldTags(quoteLines.map { it.trimStart('>', ' ') })
                        .joinToString("\n") { it.trimStart('>', ' ') }
                        .trim()
                    if (text.isNotEmpty()) blocks.add(MarkdownBlock.Paragraph(idCounter.next(), parseInlines(text, ctx)))
                    continue
                }
                var alertKind: MarkdownAlertKind? = null
                val contentLines = if (quoteLines.isNotEmpty()) {
                    val alertMatch = githubAlertRegex
                        .matchEntire(quoteLines[0].trim())
                    if (alertMatch != null) {
                        alertKind = MarkdownAlertKind.fromTag(alertMatch.groupValues[1])
                        val remainder = alertMatch.groupValues[2].trim()
                        val rest = quoteLines.drop(1)
                        if (remainder.isNotEmpty()) listOf(remainder) + rest else rest
                    } else {
                        quoteLines
                    }
                } else {
                    quoteLines
                }
                val innerBlocks = parseBlocks(contentLines, idCounter, ctx, depth + 1)
                blocks.add(MarkdownBlock.Blockquote(idCounter.next(), alertKind, innerBlocks))
                continue
            }

            // GFM Pipe Table
            if (i + 1 < n && line.contains('|') && isGfmTableSeparator(lines[i + 1])) {
                val headerCells = splitGfmTableRow(line).map { parseInlines(it, ctx) }
                val alignments = parseGfmTableAlignments(lines[i + 1])
                i += 2
                val rows = mutableListOf<List<List<MarkdownInline>>>()
                while (i < n && lines[i].trim().isNotEmpty() && lines[i].contains('|') && !isBlockBoundary(lines[i])) {
                    rows.add(splitGfmTableRow(lines[i]).map { parseInlines(it, ctx) })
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
                        inlines = parseInlines(listItem.content, ctx),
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
                segments.add(MarkdownBlock.Paragraph(idCounter.next(), parseInlines(s, ctx)))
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

    private fun parseHtmlTable(raw: String, idCounter: IdCounter, ctx: ParseContext): MarkdownBlock.Table? {
        val allRows = htmlTableRowRegex.findAll(raw).map { rowMatch ->
            htmlTableCellRegex.findAll(rowMatch.groupValues[1]).map { cell ->
                val isHeader = cell.groupValues[1].equals("th", ignoreCase = true)
                isHeader to parseInlines(cell.groupValues[2].trim(), ctx)
            }.toList()
        }.filter { it.isNotEmpty() }.toList()
        if (allRows.isEmpty()) return null

        val firstIsHeader = allRows[0].all { it.first }
        val headers = if (firstIsHeader) allRows[0].map { it.second } else emptyList()
        val bodyRows = (if (firstIsHeader) allRows.drop(1) else allRows).map { row -> row.map { it.second } }
        val colCount = maxOf(headers.size, bodyRows.maxOfOrNull { it.size } ?: 0)
        val alignments = List(colCount) { MarkdownTableAlignment.LEADING }
        return MarkdownBlock.Table(idCounter.next(), headers, alignments, bodyRows)
    }

    // MARK: - Inline Parser

    private fun parseInlines(raw: String, ctx: ParseContext, depth: Int = 0): List<MarkdownInline> {
        val result = mutableListOf<MarkdownInline>()
        val textBuf = StringBuilder()
        var i = 0
        val n = raw.length

        fun flushText() {
            if (textBuf.isNotEmpty()) {
                result.add(MarkdownInline.Text(decodeHtmlEntities(textBuf.toString())))
                textBuf.clear()
            }
        }

        // Below the deepest level: where the closing mark of a dropped pair starts, and where the text goes on.
        val droppedCloses = mutableMapOf<Int, Int>()

        /** Goes on behind a pair of marks and returns what stands between them. Null below the deepest level: the marks
         * go, and what stands between them is read here. */
        fun readInside(from: Int, to: Int, next: Int): List<MarkdownInline>? {
            if (depth >= DEEPEST_NESTING) {
                droppedCloses[to] = next
                i = from
                return null
            }
            flushText()
            i = next
            return parseInlines(raw.substring(from, to), ctx, depth + 1)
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
                val htmlInline = matchInlineHtml(raw, i, ctx, depth)
                if (htmlInline != null) {
                    flushText()
                    result.add(htmlInline.first)
                    i = htmlInline.second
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
        return result
    }

    private fun matchAutolink(raw: String, start: Int): Pair<String, Int>? {
        val close = raw.indexOf('>', start + 1)
        if (close <= start + 1) return null
        val inner = raw.substring(start + 1, close)
        if (inner.any { it.isWhitespace() || it == '<' }) return null
        if (inner.startsWith("https://", ignoreCase = true) || inner.startsWith("http://", ignoreCase = true)) {
            return inner to (close + 1)
        }
        return null
    }

    private fun matchInlineHtml(raw: String, start: Int, ctx: ParseContext, depth: Int): Pair<MarkdownInline, Int>? {
        val gt = raw.indexOf('>', start + 1)
        if (gt <= start + 1) return null
        val tagBody = raw.substring(start + 1, gt).trim()
        if (tagBody.isEmpty() || tagBody.startsWith('/')) return null
        val tagName = tagBody.takeWhile { it.isLetterOrDigit() || it == '-' }.lowercase()

        // Self-closing <br> / <br/>
        if (tagName == "br") {
            return MarkdownInline.SoftBreak to (gt + 1)
        }

        // Swarm <chat-mention data-handle="..." data-raw="..."> (self-closing or paired)
        if (tagName == "chat-mention") {
            val attrs = parseHtmlAttributes(tagBody)
            val isSelfClosing = tagBody.trimEnd().endsWith("/")
            val closeTag = "</chat-mention>"
            val closeIdx = if (isSelfClosing) -1 else raw.indexOf(closeTag, gt + 1, ignoreCase = true)
            val inner = if (closeIdx >= 0) decodeHtmlEntities(raw.substring(gt + 1, closeIdx)).trim() else ""
            val endPos = if (closeIdx >= 0) closeIdx + closeTag.length else gt + 1
            val handle = attrs["data-handle"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: attrs["handle"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: inner.removePrefix("@").takeIf { it.isNotEmpty() }
                ?: return null
            val rawAttr = attrs["data-raw"]?.trim()?.takeIf { it.isNotEmpty() } ?: inner.takeIf { it.isNotEmpty() }
            return MarkdownInline.ChatMention(handle = handle.removePrefix("@"), raw = rawAttr) to endPos
        }

        if (tagName !in supportedInlineHtmlPairedTags) return null

        val closeTag = "</$tagName>"
        val closeIdx = raw.indexOf(closeTag, gt + 1, ignoreCase = true)
        if (closeIdx < 0) return null
        val inner = raw.substring(gt + 1, closeIdx)
        val endPos = closeIdx + closeTag.length

        val node: MarkdownInline = when (tagName) {
            "b", "strong" -> MarkdownInline.Strong(parseInlines(inner, ctx, depth + 1))
            "i", "em" -> MarkdownInline.Emphasis(parseInlines(inner, ctx, depth + 1))
            "code" -> MarkdownInline.Code(decodeHtmlEntities(inner))
            "kbd" -> MarkdownInline.KeyboardKey(decodeHtmlEntities(inner))
            "s", "del", "strike" -> MarkdownInline.Strikethrough(parseInlines(inner, ctx, depth + 1))
            "u", "ins" -> MarkdownInline.Underline(parseInlines(inner, ctx, depth + 1))
            "mark" -> MarkdownInline.Highlight(parseInlines(inner, ctx, depth + 1))
            "sup" -> MarkdownInline.Superscript(decodeHtmlEntities(inner))
            "sub" -> MarkdownInline.SubscriptText(decodeHtmlEntities(inner))
            "a" -> {
                val attrs = parseHtmlAttributes(tagBody)
                MarkdownInline.Link(parseInlines(inner, ctx, depth + 1), attrs["href"].orEmpty())
            }
            else -> return null
        }
        return node to endPos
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
            attrs[key] = decodeHtmlEntities(value)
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

    private fun parseGfmTableAlignments(line: String): List<MarkdownTableAlignment> =
        splitGfmTableRow(line.trim()).map { cell ->
            val c = cell.trim()
            val left = c.startsWith(':')
            val right = c.endsWith(':')
            when {
                left && right -> MarkdownTableAlignment.CENTER
                right -> MarkdownTableAlignment.TRAILING
                else -> MarkdownTableAlignment.LEADING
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
        val lower = t.lowercase()
        return matchFenceOpen(t) != null ||
            t.startsWith(">") ||
            t.startsWith("$$") ||
            t == "\\[" ||
            t.startsWith("<!--") ||
            blockBoundaryHeadingRegex.containsMatchIn(t) ||
            isThematicBreak(t) ||
            isListStart(line) ||
            lower.startsWith("<agent-embed") ||
            lower.startsWith("<plugin-card") ||
            lower.startsWith("<credential-card") ||
            lower.startsWith("<details") ||
            lower.startsWith("<table") ||
            lower.startsWith("<pre") ||
            lower.startsWith("<figure")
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

    private fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        return input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&rarr;", "→")
            .replace("&larr;", "←")
            .replace("&harr;", "↔")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
    }
}
