package dev.antigravity.shared.model

import kotlin.math.floor
import kotlin.math.max

/**
 * Presentation layout for a dedicated long-text reading page.
 */
public enum class LongTextLayout {
    MARKDOWN,
    MONO,
    PROSE,
}

/**
 * Unit used to summarize a long-text attachment's size.
 */
public enum class LongTextSizeUnit {
    LINES,
    WORDS,
}

/**
 * Human-readable size summary for a long-text attachment.
 */
public data class LongTextSize(
    public val count: Int,
    public val unit: LongTextSizeUnit,
) {
    public fun formatted(isChinese: Boolean = false): String {
        val grouped = LongText.formatGroupedNumber(count)
        return if (isChinese) {
            when (unit) {
                LongTextSizeUnit.LINES -> "$grouped 行"
                LongTextSizeUnit.WORDS -> "$grouped 字"
            }
        } else {
            when (unit) {
                LongTextSizeUnit.LINES -> if (count == 1) "1 line" else "$grouped lines"
                LongTextSizeUnit.WORDS -> if (count == 1) "1 word" else "$grouped words"
            }
        }
    }

    public fun subtitle(isChinese: Boolean = false): String {
        val sizeText = formatted(isChinese = isChinese)
        return if (isChinese) "文本 · $sizeText" else "Text · $sizeText"
    }
}

/**
 * Single long-text card extracted from a user prompt.
 */
public data class LongTextCard(
    public val index: Int,
    public val text: String,
    public val title: String,
    public val size: LongTextSize,
    public val layout: LongTextLayout,
)

/**
 * Result of splitting a user prompt into long-text cards and remaining bubble content.
 */
public data class LongTextSplitResult(
    public val cards: List<LongTextCard>,
    public val bubblePromptText: String?,
    public val bubbleUserInputItems: List<UserInputItem>,
) {
    public val hasCards: Boolean
        get() = cards.isNotEmpty()

    public val hasBubbleContent: Boolean
        get() = bubbleUserInputItems.any { it.isScopeItem || !it.text.isNullOrBlank() } ||
            !bubblePromptText.isNullOrBlank()
}

/**
 * Result of extracting a newly pasted long text block from a composer edit delta.
 */
public data class LongPasteExtraction(
    public val card: LongTextCard,
    public val remainingText: String,
    public val cursorOffset: Int,
)

/**
 * Single source of truth for assembling typed text and pasted-text cards into both wire items
 * and local optimistic/echo prompt text.
 */
public data class AssembledLongTextPrompt(
    public val fullPromptText: String,
    public val pastedTextItems: List<String>,
    public val typedText: String,
    public val orderedTextItems: List<UserInputItem>,
) {
    public val hasPastedTexts: Boolean
        get() = pastedTextItems.isNotEmpty()
}

/**
 * Pure functions for detecting, summarizing, classifying, and splitting long user messages into
 * compact cards with a dedicated reading page.
 *
 * Mirrors `AntigravityData.LongText` 1:1.
 */
public object LongText {
    public const val GOLDEN_RATIO_MINOR: Double = 0.382
    public const val DEFAULT_COLUMNS: Int = 36
    public const val DEFAULT_LIMIT: Int = 20
    public const val DEFAULT_VERTICAL_PADDING: Double = 20.0
    public const val DEFAULT_MIN_LINES: Int = 8
    public const val IOS_LINE_PITCH: Double = 21.0
    public const val ANDROID_LINE_PITCH: Double = 24.0
    public const val MAX_TITLE_LENGTH: Int = 120

    /**
     * Computes the phone/tablet line limit from portrait full screen height using the golden ratio
     * minor segment (`0.382`), floored and clamped to [minLines].
     *
     * Callers must compute this once from the device's portrait full screen height and default
     * typography scale so cards never flicker on rotation, keyboard toggle, split-screen, or
     * Dynamic Type changes.
     */
    public fun lineLimit(
        portraitScreenHeight: Double,
        linePitch: Double,
        verticalPadding: Double = DEFAULT_VERTICAL_PADDING,
        minLines: Int = DEFAULT_MIN_LINES,
    ): Int {
        if (!portraitScreenHeight.isFinite() ||
            !linePitch.isFinite() ||
            !verticalPadding.isFinite() ||
            linePitch <= 0.0
        ) {
            return minLines
        }
        val computed = floor((portraitScreenHeight * GOLDEN_RATIO_MINOR - verticalPadding) / linePitch).toInt()
        return max(minLines, computed)
    }

    /**
     * Returns `true` when [text] wraps to more than [limit] lines at [columns] visual columns.
     *
     * - CJK, full-width characters, and emoji count as 2 columns.
     * - Leading and trailing blank lines are ignored.
     * - Each non-trimmed line (including internal blank lines) counts as at least 1 line.
     * - Stops scanning as soon as the count reaches `limit + 1` so 1 MB text costs < 5 ms.
     */
    public fun isLong(
        text: String,
        columns: Int = DEFAULT_COLUMNS,
        limit: Int = DEFAULT_LIMIT,
    ): Boolean {
        if (text.isEmpty()) return false
        val cols = max(1, columns)
        val effectiveLimit = max(0, limit)

        var seenNonBlank = false
        var totalLines = 0
        var pendingBlankLines = 0

        var lineHasNonWhitespace = false
        var lineWidth = 0
        var afterZwj = false
        var pendingRegionalIndicator = false

        val len = text.length
        var i = 0

        fun finishLine(): Boolean {
            if (!lineHasNonWhitespace) {
                if (seenNonBlank) {
                    pendingBlankLines += 1
                }
            } else {
                if (seenNonBlank) {
                    totalLines += pendingBlankLines
                    pendingBlankLines = 0
                }
                seenNonBlank = true
                val wrapped = if (lineWidth <= 0) 1 else (lineWidth + cols - 1) / cols
                totalLines += wrapped
                if (totalLines > effectiveLimit) {
                    return true
                }
            }
            lineHasNonWhitespace = false
            lineWidth = 0
            afterZwj = false
            pendingRegionalIndicator = false
            return false
        }

        while (i < len) {
            val c = text[i]
            if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < len && text[i + 1] == '\n') {
                    i += 2
                } else {
                    i += 1
                }
                if (finishLine()) return true
                continue
            }

            val codePoint: Int
            if (c.isHighSurrogate() && i + 1 < len && text[i + 1].isLowSurrogate()) {
                val high = c.code
                val low = text[i + 1].code
                codePoint = 0x10000 + ((high - 0xD800) shl 10) + (low - 0xDC00)
                i += 2
            } else {
                codePoint = c.code
                i += 1
            }

            if (!lineHasNonWhitespace && !isWhitespaceCodePoint(codePoint)) {
                lineHasNonWhitespace = true
            }

            val width = codePointColumnWidth(
                codePoint = codePoint,
                afterZwj = afterZwj,
                pendingRegionalIndicator = pendingRegionalIndicator,
            )
            afterZwj = codePoint == 0x200D
            pendingRegionalIndicator = isRegionalIndicator(codePoint) && !pendingRegionalIndicator

            lineWidth += width

            // Early-exit inside a very long single line (e.g. 1 MB log without newlines)
            if (lineHasNonWhitespace && lineWidth > cols) {
                val projectedLines = totalLines +
                    (if (seenNonBlank) pendingBlankLines else 0) +
                    ((lineWidth + cols - 1) / cols)
                if (projectedLines > effectiveLimit) {
                    return true
                }
            }
        }

        return finishLine()
    }

    /**
     * Extracts a clean single-line title from the first line containing a letter or digit.
     * Strips leading `#`, `>`, list markers, `**`, backticks, converts `[label](url)` to `label`,
     * and caps at 120 characters.
     */
    public fun title(text: String): String {
        if (text.isBlank()) return "Text"
        var firstNonBlankFallback: String? = null
        val len = text.length
        var start = 0
        while (start <= len) {
            val nlIdx = findLineBreak(text, start)
            val end = if (nlIdx < 0) len else nlIdx
            val rawLine = text.substring(start, end)
            val trimmed = rawLine.trim()
            if (trimmed.isNotEmpty()) {
                if (firstNonBlankFallback == null) {
                    firstNonBlankFallback = trimmed
                }
                if (containsLetterOrDigit(trimmed)) {
                    val cleaned = cleanTitleLine(trimmed)
                    if (cleaned.isNotEmpty() && containsLetterOrDigit(cleaned)) {
                        return clampTitle(cleaned)
                    }
                }
            }
            if (nlIdx < 0) break
            start = if (text[nlIdx] == '\r' && nlIdx + 1 < len && text[nlIdx + 1] == '\n') {
                nlIdx + 2
            } else {
                nlIdx + 1
            }
        }
        val fallback = firstNonBlankFallback?.let { cleanTitleLine(it).ifEmpty { it } } ?: "Text"
        return clampTitle(fallback)
    }

    /**
     * Summarizes [text] as line count when it has more than [lineThreshold] line breaks,
     * otherwise as word count (where each CJK character counts as 1 word).
     */
    public fun size(
        text: String,
        lineThreshold: Int = DEFAULT_LIMIT,
    ): LongTextSize {
        val breaks = countLineBreaks(text)
        if (breaks > lineThreshold) {
            return LongTextSize(count = breaks + 1, unit = LongTextSizeUnit.LINES)
        }
        return LongTextSize(count = countWords(text), unit = LongTextSizeUnit.WORDS)
    }

    /**
     * Classifies the reading-page layout for [text]:
     * - [LongTextLayout.MARKDOWN]: at least 2 distinct signals of `##`+ heading, ``` fence,
     *   Markdown table separator row, `**bold**`, or `[link](...)`. Single `#` or `-` at line
     *   start does NOT count as Markdown.
     * - [LongTextLayout.MONO]: otherwise, with more than [monoLineThreshold] line breaks.
     * - [LongTextLayout.PROSE]: otherwise.
     */
    public fun layout(
        text: String,
        monoLineThreshold: Int = DEFAULT_LIMIT,
    ): LongTextLayout {
        var hasHeading = false
        var hasFence = false
        var hasTableSeparator = false
        var hasBold = false
        var hasLink = false
        var signalCount = 0

        val len = text.length
        var start = 0
        while (start <= len) {
            val nlIdx = findLineBreak(text, start)
            val end = if (nlIdx < 0) len else nlIdx
            val line = text.substring(start, end)

            if (!hasHeading && isMarkdownSubheadingLine(line)) {
                hasHeading = true
                signalCount += 1
            }
            if (!hasFence && isMarkdownFenceLine(line)) {
                hasFence = true
                signalCount += 1
            }
            if (!hasTableSeparator && isMarkdownTableSeparatorLine(line)) {
                hasTableSeparator = true
                signalCount += 1
            }
            if (!hasBold && hasMarkdownBold(line)) {
                hasBold = true
                signalCount += 1
            }
            if (!hasLink && hasMarkdownLink(line)) {
                hasLink = true
                signalCount += 1
            }
            if (signalCount >= 2) {
                return LongTextLayout.MARKDOWN
            }

            if (nlIdx < 0) break
            start = if (text[nlIdx] == '\r' && nlIdx + 1 < len && text[nlIdx + 1] == '\n') {
                nlIdx + 2
            } else {
                nlIdx + 1
            }
        }

        return if (countLineBreaks(text) > monoLineThreshold) {
            LongTextLayout.MONO
        } else {
            LongTextLayout.PROSE
        }
    }

    /**
     * Splits a user message into long-text cards and remaining bubble content.
     *
     * When [userInputItems] is non-empty, inspects each text item on its own (long text becomes
     * a card; everything else stays in [LongTextSplitResult.bubbleUserInputItems] for
     * [UserPromptCapsuleParser]). Without items, inspects [promptText] as a single text (keeping
     * any leading valid `/command` in the bubble if followed by a long body).
     */
    public fun split(
        promptText: String?,
        userInputItems: List<UserInputItem> = emptyList(),
        columns: Int = DEFAULT_COLUMNS,
        limit: Int = DEFAULT_LIMIT,
    ): LongTextSplitResult {
        if (userInputItems.isNotEmpty()) {
            val cards = mutableListOf<LongTextCard>()
            val remaining = mutableListOf<UserInputItem>()
            var checkedLeadingSlash = false

            for (item in userInputItems) {
                if (item.isScopeItem) {
                    remaining.add(item)
                    checkedLeadingSlash = true
                    continue
                }
                val chunk = item.text.orEmpty()
                if (!checkedLeadingSlash && remaining.isEmpty() && chunk.isNotEmpty()) {
                    checkedLeadingSlash = true
                    val slashSplit = trySplitLeadingSlashAndLongBody(chunk, columns = columns, limit = limit)
                    if (slashSplit != null) {
                        remaining.add(UserInputItem.text(slashSplit.first))
                        cards.add(makeCard(index = cards.size, text = slashSplit.second, limit = limit))
                        continue
                    }
                }
                if (isLong(chunk, columns = columns, limit = limit)) {
                    cards.add(makeCard(index = cards.size, text = chunk, limit = limit))
                } else {
                    remaining.add(item)
                }
                if (chunk.isNotBlank()) {
                    checkedLeadingSlash = true
                }
            }

            if (cards.isEmpty()) {
                return LongTextSplitResult(
                    cards = emptyList(),
                    bubblePromptText = promptText,
                    bubbleUserInputItems = userInputItems,
                )
            }

            val trimmedRemaining = trimEdgeWhitespaceItems(remaining)
            val remainingText = trimmedRemaining
                .joinToString("") { it.plainText }
                .trim()
                .ifEmpty { null }
            return LongTextSplitResult(
                cards = cards,
                bubblePromptText = remainingText,
                bubbleUserInputItems = trimmedRemaining,
            )
        }

        val raw = promptText.orEmpty()
        if (raw.isEmpty()) {
            return LongTextSplitResult(
                cards = emptyList(),
                bubblePromptText = promptText,
                bubbleUserInputItems = emptyList(),
            )
        }

        val slashSplit = trySplitLeadingSlashAndLongBody(raw, columns = columns, limit = limit)
        if (slashSplit != null) {
            return LongTextSplitResult(
                cards = listOf(makeCard(index = 0, text = slashSplit.second, limit = limit)),
                bubblePromptText = slashSplit.first,
                bubbleUserInputItems = emptyList(),
            )
        }

        if (isLong(raw, columns = columns, limit = limit)) {
            return LongTextSplitResult(
                cards = listOf(makeCard(index = 0, text = raw, limit = limit)),
                bubblePromptText = null,
                bubbleUserInputItems = emptyList(),
            )
        }

        return LongTextSplitResult(
            cards = emptyList(),
            bubblePromptText = promptText,
            bubbleUserInputItems = emptyList(),
        )
    }

    /**
     * Single-line preview for Home, search, and notifications: returns typed words if present,
     * otherwise the first card's title. For non-long messages returns the collapsed single-line text.
     */
    public fun singleLinePreview(
        promptText: String?,
        userInputItems: List<UserInputItem> = emptyList(),
        columns: Int = DEFAULT_COLUMNS,
        limit: Int = DEFAULT_LIMIT,
    ): String? {
        val result = split(
            promptText = promptText,
            userInputItems = userInputItems,
            columns = columns,
            limit = limit,
        )
        if (result.hasCards) {
            val typed = result.bubblePromptText
                ?.let { collapseWhitespace(it) }
                ?.takeIf { it.isNotEmpty() }
            return typed ?: result.cards.first().title
        }
        val raw = promptText?.takeIf { it.isNotBlank() }
            ?: userInputItems.joinToString("") { it.plainText }.takeIf { it.isNotBlank() }
            ?: return null
        return collapseWhitespace(raw).ifEmpty { null }
    }

    /**
     * Extracts a newly pasted long text block from a single contiguous edit delta between
     * [previous] and [updated].
     *
     * Only triggers when the inserted substring is multi-character (so typing the `(limit + 1)`-th
     * line by hand never creates a card) AND [isLong] returns `true` for the inserted substring.
     */
    public fun extractLongPaste(
        previous: String,
        updated: String,
        columns: Int = DEFAULT_COLUMNS,
        limit: Int = DEFAULT_LIMIT,
    ): LongPasteExtraction? {
        if (updated == previous || updated.isEmpty()) return null

        val prevLen = previous.length
        val updLen = updated.length

        var prefixLen = 0
        val minLen = kotlin.math.min(prevLen, updLen)
        while (prefixLen < minLen && previous[prefixLen] == updated[prefixLen]) {
            prefixLen += 1
        }
        if (prefixLen > 0 && previous[prefixLen - 1].isHighSurrogate()) {
            prefixLen -= 1
        }

        val maxSuffix = kotlin.math.min(prevLen - prefixLen, updLen - prefixLen)
        var suffixLen = 0
        while (suffixLen < maxSuffix &&
            previous[prevLen - 1 - suffixLen] == updated[updLen - 1 - suffixLen]
        ) {
            suffixLen += 1
        }
        if (suffixLen > 0 && previous[prevLen - suffixLen].isLowSurrogate()) {
            suffixLen -= 1
        }

        val insertedEnd = updLen - suffixLen
        if (insertedEnd <= prefixLen) return null
        val inserted = updated.substring(prefixLen, insertedEnd)

        if (!isMultiCharacterInsertion(inserted)) return null
        if (!isLong(inserted, columns = columns, limit = limit)) return null

        val remainingText = previous.substring(0, prefixLen) +
            previous.substring(prevLen - suffixLen)
        val card = makeCard(index = 0, text = inserted, limit = limit)
        return LongPasteExtraction(
            card = card,
            remainingText = remainingText,
            cursorOffset = prefixLen,
        )
    }

    /**
     * Single source of truth for assembling typed text and pasted-text cards into wire text items
     * and full prompt text for both encoders and optimistic/echo message construction.
     */
    public fun assemblePrompt(
        typedText: String,
        pastedTexts: List<String>,
        @Suppress("UNUSED_PARAMETER") limit: Int = DEFAULT_LIMIT,
    ): AssembledLongTextPrompt {
        val nonEmptyPastes = pastedTexts.filter { it.isNotEmpty() }
        val trimmedTyped = typedText.trim()
        if (nonEmptyPastes.isEmpty()) {
            val ordered = if (trimmedTyped.isNotEmpty()) {
                listOf(UserInputItem.text(trimmedTyped))
            } else {
                emptyList()
            }
            return AssembledLongTextPrompt(
                fullPromptText = trimmedTyped,
                pastedTextItems = emptyList(),
                typedText = trimmedTyped,
                orderedTextItems = ordered,
            )
        }

        val pastedItems = ArrayList<String>(nonEmptyPastes.size)
        val ordered = ArrayList<UserInputItem>(nonEmptyPastes.size + 1)
        val fullBuilder = StringBuilder()

        for (idx in nonEmptyPastes.indices) {
            val raw = nonEmptyPastes[idx]
            val hasFollowing = idx < nonEmptyPastes.lastIndex || trimmedTyped.isNotEmpty()
            val separator = when {
                !hasFollowing -> ""
                raw.endsWith("\n\n") -> ""
                raw.endsWith("\n") -> "\n"
                else -> "\n\n"
            }
            val itemText = raw + separator
            pastedItems.add(itemText)
            ordered.add(UserInputItem.text(itemText))
            fullBuilder.append(itemText)
        }

        if (trimmedTyped.isNotEmpty()) {
            ordered.add(UserInputItem.text(trimmedTyped))
            fullBuilder.append(trimmedTyped)
        }

        return AssembledLongTextPrompt(
            fullPromptText = fullBuilder.toString(),
            pastedTextItems = pastedItems,
            typedText = trimmedTyped,
            orderedTextItems = ordered,
        )
    }

    private fun isMultiCharacterInsertion(text: String): Boolean {
        if (text.length < 2) return false
        if (text == "\r\n") return false
        if (text.length == 2 && text[0].isHighSurrogate() && text[1].isLowSurrogate()) {
            return false
        }
        return true
    }

    public fun formatGroupedNumber(value: Int): String {
        val negative = value < 0
        val digits = if (value == Int.MIN_VALUE) "2147483648" else kotlin.math.abs(value).toString()
        if (digits.length <= 3) return if (negative) "-$digits" else digits
        val out = StringBuilder(digits.length + digits.length / 3 + 1)
        if (negative) out.append('-')
        val rem = digits.length % 3
        for (idx in digits.indices) {
            if (idx > 0 && (idx - rem) % 3 == 0) {
                out.append(',')
            }
            out.append(digits[idx])
        }
        return out.toString()
    }

    private fun makeCard(index: Int, text: String, limit: Int): LongTextCard = LongTextCard(
        index = index,
        text = text,
        title = title(text),
        size = size(text, lineThreshold = limit),
        layout = layout(text, monoLineThreshold = limit),
    )

    private fun trySplitLeadingSlashAndLongBody(
        text: String,
        columns: Int,
        limit: Int,
    ): Pair<String, String>? {
        val ranges = UserPromptCapsuleParser.leadingSlashCommandRanges(text)
        if (ranges.isEmpty()) return null
        val slashEnd = ranges.last().last + 1
        if (slashEnd >= text.length) return null
        var bodyStart = slashEnd
        while (bodyStart < text.length && text[bodyStart].isWhitespace()) {
            bodyStart += 1
        }
        if (bodyStart == slashEnd || bodyStart >= text.length) return null
        val body = text.substring(bodyStart)
        if (!isLong(body, columns = columns, limit = limit)) return null
        val slashPrefix = text.substring(0, slashEnd).trim()
        if (slashPrefix.isEmpty()) return null
        return slashPrefix to body
    }

    private fun trimEdgeWhitespaceItems(items: List<UserInputItem>): List<UserInputItem> {
        if (items.isEmpty()) return emptyList()
        val list = items.toMutableList()
        while (list.isNotEmpty() && list.first().isText && list.first().text.isNullOrBlank()) {
            list.removeAt(0)
        }
        while (list.isNotEmpty() && list.last().isText && list.last().text.isNullOrBlank()) {
            list.removeAt(list.lastIndex)
        }
        if (list.isNotEmpty() && list.first().isText) {
            val firstText = list.first().text.orEmpty().trimStart()
            if (firstText.isEmpty()) list.removeAt(0) else list[0] = UserInputItem.text(firstText)
        }
        if (list.isNotEmpty() && list.last().isText) {
            val lastText = list.last().text.orEmpty().trimEnd()
            if (lastText.isEmpty()) list.removeAt(list.lastIndex) else list[list.lastIndex] = UserInputItem.text(lastText)
        }
        return list
    }

    private fun countLineBreaks(text: String): Int {
        if (text.isEmpty()) return 0
        var end = text.length
        // Ignore a single trailing newline at EOF when counting line breaks.
        if (end >= 2 && text[end - 2] == '\r' && text[end - 1] == '\n') {
            end -= 2
        } else if (end >= 1 && (text[end - 1] == '\n' || text[end - 1] == '\r')) {
            end -= 1
        }
        var breaks = 0
        var i = 0
        while (i < end) {
            val c = text[i]
            if (c == '\n') {
                breaks += 1
                i += 1
            } else if (c == '\r') {
                breaks += 1
                i += if (i + 1 < end && text[i + 1] == '\n') 2 else 1
            } else {
                i += 1
            }
        }
        return breaks
    }

    private fun countWords(text: String): Int {
        var words = 0
        var inWord = false
        val len = text.length
        var i = 0
        while (i < len) {
            val c = text[i]
            val codePoint: Int
            if (c.isHighSurrogate() && i + 1 < len && text[i + 1].isLowSurrogate()) {
                codePoint = 0x10000 + ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
                i += 2
            } else {
                codePoint = c.code
                i += 1
            }

            if (isCjkWordCodePoint(codePoint)) {
                inWord = false
                words += 1
            } else if (isWhitespaceCodePoint(codePoint)) {
                inWord = false
            } else {
                if (!inWord) {
                    words += 1
                    inWord = true
                }
            }
        }
        return words
    }

    private fun findLineBreak(text: String, start: Int): Int {
        val len = text.length
        var i = start
        while (i < len) {
            val c = text[i]
            if (c == '\n' || c == '\r') return i
            i += 1
        }
        return -1
    }

    private fun containsLetterOrDigit(text: String): Boolean {
        for (c in text) {
            if (c.isLetterOrDigit()) return true
        }
        return false
    }

    private fun cleanTitleLine(raw: String): String {
        var s = raw.trim()
        var changed = true
        while (changed && s.isNotEmpty()) {
            changed = false
            val trimmed = s.trimStart()
            if (trimmed.length != s.length) {
                s = trimmed
                changed = true
            }
            if (s.startsWith("#")) {
                var idx = 0
                while (idx < s.length && s[idx] == '#') idx += 1
                s = s.substring(idx).trimStart()
                changed = true
                continue
            }
            if (s.startsWith(">")) {
                var idx = 0
                while (idx < s.length && s[idx] == '>') idx += 1
                s = s.substring(idx).trimStart()
                changed = true
                continue
            }
            // Task list markers `- [ ] `, `- [x] `, `* [X] `
            if (s.length >= 5 &&
                (s[0] == '-' || s[0] == '*' || s[0] == '+') &&
                s[1] == ' ' &&
                s[2] == '[' &&
                (s[3] == ' ' || s[3] == 'x' || s[3] == 'X') &&
                s[4] == ']'
            ) {
                s = s.substring(5).trimStart()
                changed = true
                continue
            }
            // Unordered list markers
            if (s.length >= 2 && (s[0] == '-' || s[0] == '*' || s[0] == '+' || s[0] == '•') && s[1] == ' ') {
                s = s.substring(2).trimStart()
                changed = true
                continue
            }
            // Ordered list markers (`1. `, `12) `)
            var digitEnd = 0
            while (digitEnd < s.length && s[digitEnd] in '0'..'9') digitEnd += 1
            if (digitEnd > 0 && digitEnd + 1 < s.length &&
                (s[digitEnd] == '.' || s[digitEnd] == ')') &&
                s[digitEnd + 1] == ' '
            ) {
                s = s.substring(digitEnd + 2).trimStart()
                changed = true
                continue
            }
        }

        s = replaceMarkdownLinks(s)
        s = s.replace("**", "")
            .replace("__", "")
            .replace("`", "")
        return collapseWhitespace(s)
    }

    private fun replaceMarkdownLinks(text: String): String {
        if (!text.contains("[") || !text.contains("](")) return text
        val out = StringBuilder(text.length)
        var i = 0
        val len = text.length
        while (i < len) {
            val isImage = text[i] == '!' && i + 1 < len && text[i + 1] == '['
            val bracketStart = if (isImage) i + 1 else if (text[i] == '[') i else -1
            if (bracketStart >= 0) {
                val closeBracket = text.indexOf(']', startIndex = bracketStart + 1)
                if (closeBracket > bracketStart + 1 && closeBracket + 1 < len && text[closeBracket + 1] == '(') {
                    val closeParen = text.indexOf(')', startIndex = closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        out.append(text, bracketStart + 1, closeBracket)
                        i = closeParen + 1
                        continue
                    }
                }
            }
            out.append(text[i])
            i += 1
        }
        return out.toString()
    }

    private fun collapseWhitespace(text: String): String {
        val out = StringBuilder(text.length)
        var prevSpace = true
        for (c in text) {
            if (c.isWhitespace()) {
                if (!prevSpace) {
                    out.append(' ')
                    prevSpace = true
                }
            } else {
                out.append(c)
                prevSpace = false
            }
        }
        if (out.isNotEmpty() && out[out.lastIndex] == ' ') {
            out.setLength(out.length - 1)
        }
        return out.toString()
    }

    private fun clampTitle(title: String): String {
        if (title.length <= MAX_TITLE_LENGTH) return title
        return title.substring(0, MAX_TITLE_LENGTH).trimEnd()
    }

    private fun isMarkdownSubheadingLine(line: String): Boolean {
        var i = 0
        while (i < line.length && i < 3 && line[i] == ' ') i += 1
        var hashes = 0
        while (i < line.length && line[i] == '#') {
            hashes += 1
            i += 1
        }
        if (hashes < 2 || hashes > 6) return false
        if (i >= line.length || (line[i] != ' ' && line[i] != '\t')) return false
        while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i += 1
        return i < line.length
    }

    private fun isMarkdownFenceLine(line: String): Boolean {
        val trimmed = line.trimStart()
        return trimmed.startsWith("```")
    }

    private fun isMarkdownTableSeparatorLine(line: String): Boolean {
        if (!line.contains('|')) return false
        val trimmed = line.trim()
        if (trimmed.length < 3) return false
        val stripped = trimmed.removePrefix("|").removeSuffix("|")
        val cells = stripped.split('|')
        if (cells.isEmpty()) return false
        var validCells = 0
        for (rawCell in cells) {
            val cell = rawCell.trim()
            if (cell.isEmpty()) return false
            var start = 0
            var end = cell.length
            if (cell[start] == ':') start += 1
            if (end > start && cell[end - 1] == ':') end -= 1
            if (end - start < 3) return false
            for (idx in start until end) {
                if (cell[idx] != '-') return false
            }
            validCells += 1
        }
        return validCells >= 1 && (trimmed.startsWith('|') || trimmed.endsWith('|') || validCells >= 2)
    }

    private fun hasMarkdownBold(line: String): Boolean {
        var searchFrom = 0
        while (searchFrom < line.length) {
            val open = line.indexOf("**", startIndex = searchFrom)
            if (open < 0 || open + 4 >= line.length) return false
            val contentStart = open + 2
            if (!line[contentStart].isWhitespace() && line[contentStart] != '*') {
                val close = line.indexOf("**", startIndex = contentStart + 1)
                if (close > contentStart && !line[close - 1].isWhitespace()) {
                    return true
                }
            }
            searchFrom = open + 2
        }
        return false
    }

    private fun hasMarkdownLink(line: String): Boolean {
        var searchFrom = 0
        while (searchFrom < line.length) {
            val openBracket = line.indexOf('[', startIndex = searchFrom)
            if (openBracket < 0) return false
            val closeBracket = line.indexOf(']', startIndex = openBracket + 1)
            if (closeBracket > openBracket + 1 && closeBracket + 1 < line.length && line[closeBracket + 1] == '(') {
                val urlStart = closeBracket + 2
                val closeParen = line.indexOf(')', startIndex = urlStart)
                if (closeParen > urlStart) {
                    var hasSpace = false
                    for (idx in urlStart until closeParen) {
                        if (line[idx].isWhitespace()) {
                            hasSpace = true
                            break
                        }
                    }
                    if (!hasSpace) return true
                }
            }
            searchFrom = openBracket + 1
        }
        return false
    }

    private fun isWhitespaceCodePoint(cp: Int): Boolean =
        cp == 0x20 || cp == 0x09 || cp == 0x0B || cp == 0x0C || cp == 0xA0 || cp == 0x3000 ||
            (cp in 0x2000..0x200A)

    private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

    private fun isZeroWidthCodePoint(cp: Int): Boolean =
        cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0xFEFF ||
            cp in 0xFE00..0xFE0F ||
            cp in 0xE0100..0xE01EF ||
            cp in 0x1F3FB..0x1F3FF ||
            cp in 0x0300..0x036F ||
            cp in 0x1AB0..0x1AFF ||
            cp in 0x1DC0..0x1DFF ||
            cp in 0x20D0..0x20FF ||
            cp in 0xFE20..0xFE2F

    private fun isCjkWordCodePoint(cp: Int): Boolean =
        cp in 0x3040..0x309F || // Hiragana
            cp in 0x30A0..0x30FF || // Katakana
            cp in 0x3400..0x4DBF || // CJK Ext A
            cp in 0x4E00..0x9FFF || // CJK Unified Ideographs
            cp in 0xAC00..0xD7A3 || // Hangul Syllables
            cp in 0xF900..0xFAFF || // CJK Compat Ideographs
            cp in 0x20000..0x2FFFD ||
            cp in 0x30000..0x3FFFD

    private fun isWideCodePoint(cp: Int): Boolean =
        cp in 0x1100..0x115F ||
            cp == 0x2329 || cp == 0x232A ||
            cp in 0x231A..0x231B ||
            cp in 0x23E9..0x23F3 ||
            cp in 0x23F8..0x23FA ||
            cp in 0x2600..0x27BF ||
            cp == 0x2B50 || cp == 0x2B55 ||
            cp in 0x2E80..0x303E ||
            cp in 0x3040..0x33FF ||
            cp in 0x3400..0x4DBF ||
            cp in 0x4E00..0x9FFF ||
            cp in 0xA000..0xA4CF ||
            cp in 0xAC00..0xD7A3 ||
            cp in 0xF900..0xFAFF ||
            cp in 0xFE10..0xFE19 ||
            cp in 0xFE30..0xFE6F ||
            cp in 0xFF00..0xFF60 ||
            cp in 0xFFE0..0xFFE6 ||
            cp == 0x1F004 || cp == 0x1F0CF ||
            cp in 0x1F1E6..0x1F1FF ||
            cp in 0x1F300..0x1F64F ||
            cp in 0x1F680..0x1F6FF ||
            cp in 0x1F900..0x1F9FF ||
            cp in 0x1FA00..0x1FAFF ||
            cp in 0x20000..0x2FFFD ||
            cp in 0x30000..0x3FFFD

    private fun codePointColumnWidth(
        codePoint: Int,
        afterZwj: Boolean,
        pendingRegionalIndicator: Boolean,
    ): Int {
        if (isZeroWidthCodePoint(codePoint)) return 0
        if (afterZwj) return 0
        if (isRegionalIndicator(codePoint) && pendingRegionalIndicator) return 0
        return if (isWideCodePoint(codePoint)) 2 else 1
    }
}
