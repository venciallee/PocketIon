package dev.antigravity.shared.markdown

/**
 * The HTML a reply may carry: which tags are known, how one is read, and how block tags get a line of their own.
 *
 * A known tag looks like its Markdown twin, an unknown tag stays text exactly as written, and nothing inside a code span
 * or a fence is touched. Everything here walks forward once.
 */
internal object MarkdownHtml {

    /** In a sentence, open and close. */
    val INLINE_PAIRED: Set<String> = setOf(
        "b", "strong", "i", "em", "cite", "var", "s", "del", "strike", "u", "ins", "mark", "sup", "sub", "a",
    )

    /** Their content is literal: tags and Markdown inside stay text. */
    val INLINE_LITERAL: Set<String> = setOf("code", "samp", "kbd")

    /** The tag goes, the content stays, and the line goes on. */
    private val INLINE_WRAPPERS = setOf("span", "small", "abbr", "q", "wbr")

    /** The tag goes, the content stays, on lines of its own. */
    val BLOCK_WRAPPERS: Set<String> = setOf("div", "section", "article", "aside", "header", "footer", "nav")

    /** Blocks with a shape of their own. */
    private val BLOCKS = setOf(
        "p", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "blockquote", "hr", "pre", "table", "details", "summary",
        "figure", "figcaption",
    )

    private val TABLE_PARTS = setOf("thead", "tbody", "tfoot", "tr", "th", "td", "caption", "colgroup", "col")

    private val BLOCK_TAGS = BLOCKS + BLOCK_WRAPPERS

    private val KNOWN = INLINE_PAIRED + INLINE_LITERAL + INLINE_WRAPPERS + BLOCK_TAGS + TABLE_PARTS + setOf("br", "img")

    /** A picture in a figure. `<picture>` and `<source>` only say which file it is; anywhere else they are unknown. */
    private val PICTURE_TAGS = setOf("img", "picture", "source")

    private val KNOWN_IN_FIGURE = KNOWN + PICTURE_TAGS

    /** Attributes that come without a value. Any other bare word means it was no tag: `if a<b and c>d`. */
    private val BARE_ATTRIBUTES = setOf(
        "open", "hidden", "download", "reversed", "nowrap", "noshade", "border", "controls", "itemscope", "ismap",
    )

    private const val LONGEST_NAME = 12

    fun isBlock(name: String): Boolean = name in BLOCK_TAGS

    fun isKnown(name: String): Boolean = name in KNOWN

    fun isPicture(name: String): Boolean = name in PICTURE_TAGS

    /** A block tag that, met inside a sentence or a table cell, starts a new line there. */
    fun breaksTheLine(name: String): Boolean = name in BLOCKS || name == "tr"

    /**
     * One known tag at [start] of [source].
     *
     * @property end the index after `>`, or -1 while the tag is still being written.
     */
    class Tag(
        private val source: String,
        val name: String,
        val isClose: Boolean,
        val start: Int,
        val end: Int,
        val hasValue: Boolean,
    ) {
        val attributes: Map<String, String> by lazy(LazyThreadSafetyMode.NONE) { readAttributes(source, start, end) }
    }

    /**
     * Reads the tag that opens at `source[start] == '<'`. Null when it is not a tag of ours, so the text stays as it is:
     * `Array<String>`, `a < b`, `<my-widget>`.
     */
    fun tagAt(source: String, start: Int, isInFigure: Boolean = false): Tag? {
        var i = start + 1
        val n = source.length
        val isClose = i < n && source[i] == '/'
        if (isClose) i += 1
        val nameStart = i
        while (i < n && i - nameStart <= LONGEST_NAME && isNameChar(source[i])) i += 1
        if (i == nameStart || i - nameStart > LONGEST_NAME || source[nameStart] in '0'..'9' || source[nameStart] == '-') return null
        if (i < n && source[i] != '>' && source[i] != '/' && !source[i].isWhitespace()) return null
        val name = source.substring(nameStart, i).lowercase()
        if (name !in (if (isInFigure) KNOWN_IN_FIGURE else KNOWN)) return null

        var hasValue = false
        while (true) {
            while (i < n && source[i].isWhitespace()) i += 1
            if (i >= n) return Tag(source, name, isClose, start, -1, hasValue)
            if (source[i] == '>') return Tag(source, name, isClose, start, i + 1, hasValue)
            if (source[i] == '/') {
                i += 1
                continue
            }
            if (isClose) return null
            val attributeStart = i
            while (i < n && isAttributeChar(source[i])) i += 1
            if (i == attributeStart) return null
            val attributeEnd = i
            while (i < n && source[i].isWhitespace()) i += 1
            if (i < n && source[i] == '=') {
                hasValue = true
                i = skipValue(source, i + 1)
                if (i < 0) return Tag(source, name, isClose = false, start, -1, hasValue = true)
            } else if (i < n && source.substring(attributeStart, attributeEnd).lowercase() !in BARE_ATTRIBUTES) {
                return null
            }
        }
    }

    /** The known block tag a (trimmed) line starts with, without reading its attributes. */
    fun startsWithBlockTag(trimmed: String): Boolean {
        if (trimmed.length < 3 || trimmed[0] != '<') return false
        val nameStart = if (trimmed[1] == '/') 2 else 1
        var i = nameStart
        while (i < trimmed.length && i - nameStart <= LONGEST_NAME && isNameChar(trimmed[i])) i += 1
        if (i < trimmed.length && trimmed[i] != '>' && trimmed[i] != '/' && !trimmed[i].isWhitespace()) return false
        return trimmed.substring(nameStart, i).lowercase() in BLOCK_TAGS
    }

    private fun isNameChar(ch: Char): Boolean = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '-'

    private fun isAttributeChar(ch: Char): Boolean = isNameChar(ch) || ch == '_' || ch == ':' || ch == '.' || ch == '@'

    /** The index after the value that starts at or after [from], or -1 if it has no end yet. */
    private fun skipValue(source: String, from: Int): Int {
        var i = from
        while (i < source.length && source[i].isWhitespace()) i += 1
        if (i >= source.length) return -1
        val quote = source[i]
        if (quote == '"' || quote == '\'') {
            val close = source.indexOf(quote, i + 1)
            return if (close < 0) -1 else close + 1
        }
        // A `<` ends it too: `<a x=<a x=` is no tag, and reading on would read the rest of the text for each of them.
        while (i < source.length && source[i] != '>' && source[i] != '<' && !source[i].isWhitespace()) i += 1
        return i
    }

    private fun readAttributes(source: String, start: Int, end: Int): Map<String, String> {
        val limit = if (end < 0) source.length else end - 1
        val attributes = linkedMapOf<String, String>()
        var i = start + 1
        while (i < limit && isNameChar(source[i])) i += 1
        while (i < limit) {
            if (!isAttributeChar(source[i])) {
                i += 1
                continue
            }
            val nameStart = i
            while (i < limit && isAttributeChar(source[i])) i += 1
            val name = source.substring(nameStart, i).lowercase()
            while (i < limit && source[i].isWhitespace()) i += 1
            if (i >= limit || source[i] != '=') {
                attributes[name] = ""
                continue
            }
            val valueStart = i + 1
            val valueEnd = skipValue(source, valueStart).let { if (it < 0 || it > limit) limit else it }
            attributes[name] = decodeEntities(unquote(source.substring(valueStart, valueEnd).trim()))
            i = valueEnd
        }
        return attributes
    }

    private fun unquote(raw: String): String =
        if (raw.length >= 2 && (raw[0] == '"' || raw[0] == '\'') && raw.last() == raw[0]) {
            raw.substring(1, raw.length - 1)
        } else {
            raw.trimStart('"', '\'')
        }

    // MARK: - A line for every block tag

    /**
     * Puts every block tag on a line of its own, so the block parser reads HTML the way it reads Markdown: line by line,
     * once. `<table>` and `<pre>` stay in one piece, fences and code spans stay as they are, comments go.
     * Text without a `<` comes back as the same list.
     *
     * @param isInFigure pictures get a line of their own too.
     */
    fun isolateBlockTags(
        lines: List<String>,
        fenceOpen: (String) -> Triple<Char, Int, String>?,
        isFenceClose: (String, Char, Int) -> Boolean,
        keepsItsLine: (String) -> Boolean,
        isInFigure: Boolean = false,
    ): List<String> {
        if (lines.none { it.contains('<') }) return lines
        val out = ArrayList<String>(lines.size + 8)
        val closes = LastCloses(lines)
        var inTable = false
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            val trimmed = line.trim()

            val fence = fenceOpen(trimmed)
            if (fence != null) {
                out.add(line)
                index += 1
                while (index < lines.size) {
                    out.add(lines[index])
                    index += 1
                    if (isFenceClose(lines[index - 1].trim(), fence.first, fence.second)) break
                }
                continue
            }

            // A line that starts with a block tag is that block, not a row.
            inTable = line.contains('|') && !startsWithBlockTag(trimmed) &&
                (inTable || (index + 1 < lines.size && looksLikeTableRule(lines[index + 1])))
            if (inTable || !line.contains('<') || keepsItsLine(line)) {
                out.add(line)
                index += 1
                continue
            }

            index = splitLine(lines, index, closes, out, isInFigure)
        }
        return out
    }

    /** Splits the line at [index] and returns the index of the next line to read. */
    private fun splitLine(
        lines: List<String>,
        index: Int,
        closes: LastCloses,
        out: MutableList<String>,
        isInFigure: Boolean,
    ): Int {
        var text = lines[index]
        var row = index
        var from = 0
        var i = 0
        // The first character from `from` on that is not a space. It only moves forward within a line.
        var ink = 0
        val startsWithTag = text.trimStart().let { startsWithBlockTag(it) || it.startsWith("<!--") }

        /** Whether nothing but spaces waits before [until]. Asked for every tag, so nothing is copied or read twice. */
        fun isBlankBefore(until: Int): Boolean {
            if (ink < from) ink = from
            while (ink < until && text[ink].isWhitespace()) ink += 1
            return ink >= until
        }

        fun addText(until: Int) {
            if (until <= from) return
            val piece = text.substring(from, until)
            if (piece.isNotBlank()) out.add(piece)
        }

        while (i < text.length) {
            val ch = text[i]
            if (ch == '`') {
                i = afterCodeSpan(text, i)
                continue
            }
            if (ch != '<') {
                i += 1
                continue
            }

            if (text.startsWith("<!--", i)) {
                val isInSentence = !isBlankBefore(i)
                val close = text.indexOf("-->", i + 4)
                if (isInSentence && close >= 0) {
                    i = close + 3
                    continue
                }
                addText(i)
                if (close >= 0) {
                    from = close + 3
                    i = from
                    continue
                }
                // The comment goes on over the next lines.
                row += 1
                while (row < lines.size && !lines[row].contains("-->")) row += 1
                if (row >= lines.size) return row
                text = lines[row]
                from = text.indexOf("-->") + 3
                ink = from
                i = from
                continue
            }

            var tag = tagAt(text, i, isInFigure)
            if (tag != null && tag.end < 0 && (isBlock(tag.name) || isPicture(tag.name) || tag.name == "a")) {
                // A tag written over several lines.
                var joined = text
                var last = row
                while (last + 1 < lines.size && last - row < LONGEST_TAG_LINES && !lines[last].isBlank()) {
                    last += 1
                    joined += " " + lines[last].trim()
                    if (lines[last].contains('>')) break
                }
                val whole = tagAt(joined, i, isInFigure)
                if (whole != null && whole.end > 0) {
                    text = joined
                    row = last
                    tag = whole
                }
            }
            if (tag == null || tag.end < 0) {
                i += 1
                continue
            }
            val isPictureInFigure = isInFigure && isPicture(tag.name)
            val splits = isPictureInFigure || isBlock(tag.name) && when {
                startsWithTag || isBlankBefore(i) -> true
                tag.isClose -> tag.name !in BLOCK_WRAPPERS
                // In a sentence only a tag that is closed later means a block: "use <table> for that" is a sentence.
                else -> tag.name == "hr" || (tag.name !in BLOCK_WRAPPERS && closes.isClosedAfter(tag.name, row, text, tag.end))
            }
            if (!splits) {
                i = tag.end
                continue
            }

            addText(i)
            if (!tag.isClose && (tag.name == "table" || tag.name == "pre")) {
                // In one piece, up to its own close.
                var depth = 0
                var at = i
                from = i
                while (true) {
                    val next = nextTag(text, at, tag.name)
                    if (next == null) {
                        out.add(text.substring(from))
                        row += 1
                        if (row >= lines.size) return row
                        text = lines[row]
                        from = 0
                        ink = 0
                        at = 0
                        continue
                    }
                    depth += if (next.isClose) -1 else if (tag.name == "pre" && depth > 0) 0 else 1
                    at = next.end
                    if (depth <= 0) break
                }
                out.add(text.substring(from, at))
                from = at
                i = at
                continue
            }
            out.add(text.substring(tag.start, tag.end))
            from = tag.end
            i = tag.end
        }
        addText(text.length)
        return row + 1
    }

    /**
     * Takes the tag away that is still being written at the end of an open figure, so `<figcap` doesn't show under a
     * picture for a moment. Only a tag: `a <` and `Array<S` are text.
     */
    fun withoutArrivingTag(lines: List<String>, isCode: (Int) -> Boolean): List<String> {
        val row = lines.indexOfLast { it.contains('<') || it.isBlank() }
        if (row < 0) return lines
        val lt = lines[row].lastIndexOf('<')
        if (lt < 0) return lines
        val tag = (listOf(lines[row].substring(lt + 1)) + lines.subList(row + 1, lines.size)).joinToString("\n")
        if (tag.contains('>')) return lines
        val isClose = tag.startsWith('/')
        val content = tag.removePrefix("/")
        val name = content.takeWhile(::isNameChar).lowercase()
        val after = content.getOrNull(name.length)
        val isTag = when {
            after == null -> KNOWN_IN_FIGURE.any { it.startsWith(name) }
            else -> !isClose && name in KNOWN_IN_FIGURE && (after.isWhitespace() || after == '/')
        }
        // Behind a word it is a tag once it closes one or has a value.
        val lead = lines[row].substring(0, lt).trimEnd()
        val isArriving = isTag && (isClose || lead.isBlank() || lead.endsWith('>') || '=' in content)
        if (!isArriving || isCode(row)) return lines
        return lines.subList(0, row) + lines[row].substring(0, lt)
    }

    /** The next open or close tag called [name] in [line], from [from] on. */
    fun nextTag(line: String, from: Int, name: String): Tag? {
        var i = line.indexOf('<', from)
        while (i >= 0) {
            val nameStart = if (i + 1 < line.length && line[i + 1] == '/') i + 2 else i + 1
            if (line.startsWith(name, nameStart, ignoreCase = true)) {
                val tag = tagAt(line, i)
                if (tag != null && tag.name == name && tag.end > 0) return tag
            }
            i = line.indexOf('<', i + 1)
        }
        return null
    }

    /** The index after the code span that opens at [start], or after its backticks if it never closes. */
    private fun afterCodeSpan(text: String, start: Int): Int {
        var ticks = 0
        while (start + ticks < text.length && text[start + ticks] == '`') ticks += 1
        val close = text.indexOf("`".repeat(ticks), start + ticks)
        return if (close < 0) start + ticks else close + ticks
    }

    private fun looksLikeTableRule(line: String): Boolean {
        var hasDash = false
        for (ch in line) {
            when (ch) {
                '-' -> hasDash = true
                '|', ':', ' ', '\t' -> Unit
                else -> return false
            }
        }
        return hasDash
    }

    private const val LONGEST_TAG_LINES = 20

    /** Where each tag is closed for the last time. Each name is looked up once, and once more in the line at hand. */
    private class LastCloses(private val lines: List<String>) {
        private val lastLine = HashMap<String, Int>()
        private val lastInText = HashMap<String, Int>()
        private var textRow = -1

        fun isClosedAfter(name: String, row: Int, text: String, from: Int): Boolean {
            val close = "</$name"
            val last = lastLine.getOrPut(name) { lines.indexOfLast { it.contains(close, ignoreCase = true) } }
            if (last != row) return last > row
            if (textRow != row) {
                textRow = row
                lastInText.clear()
            }
            return lastInText.getOrPut(name) { text.lastIndexOf(close, ignoreCase = true) } >= from
        }
    }

    // MARK: - Entities

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "rarr" to "→", "larr" to "←", "harr" to "↔", "uarr" to "↑", "darr" to "↓",
        "mdash" to "—", "ndash" to "–", "hellip" to "…", "middot" to "·", "bull" to "•", "times" to "×",
        "copy" to "©", "reg" to "®", "trade" to "™", "deg" to "°", "plusmn" to "±", "le" to "≤", "ge" to "≥", "ne" to "≠",
        "laquo" to "«", "raquo" to "»", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”",
    )

    fun decodeEntities(input: String): String {
        var amp = input.indexOf('&')
        if (amp < 0) return input
        val out = StringBuilder(input.length)
        var from = 0
        while (amp >= 0) {
            val end = entityEnd(input, amp)
            val decoded = if (end > 0) decodeEntity(input.substring(amp + 1, end)) else null
            if (decoded != null) {
                out.append(input, from, amp).append(decoded)
                from = end + 1
            }
            amp = input.indexOf('&', if (decoded != null) from else amp + 1)
        }
        return out.append(input, from, input.length).toString()
    }

    private fun entityEnd(input: String, amp: Int): Int {
        var i = amp + 1
        while (i < input.length && i - amp <= 9) {
            if (input[i] == ';') return i
            i += 1
        }
        return -1
    }

    private fun decodeEntity(name: String): String? {
        if (name.isEmpty()) return null
        if (name[0] != '#') return NAMED_ENTITIES[name]
        val isHex = name.length > 1 && (name[1] == 'x' || name[1] == 'X')
        val code = if (isHex) name.substring(2).toIntOrNull(16) else name.substring(1).toIntOrNull()
        return when {
            code == null || code <= 0 || code > 0x10FFFF || code in 0xD800..0xDFFF -> null
            code == 0xA0 -> " "
            code < 0x10000 -> code.toChar().toString()
            else -> charArrayOf(
                (0xD800 + ((code - 0x10000) shr 10)).toChar(),
                (0xDC00 + ((code - 0x10000) and 0x3FF)).toChar(),
            ).concatToString()
        }
    }
}
