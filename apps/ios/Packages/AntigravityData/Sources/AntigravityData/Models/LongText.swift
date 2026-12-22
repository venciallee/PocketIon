import Foundation

/// Presentation layout for a dedicated long-text reading page.
/// Mirrors `dev.antigravity.shared.model.LongTextLayout`.
public enum LongTextLayout: String, Sendable, Equatable, Hashable {
    case markdown
    case mono
    case prose
}

/// Unit used to summarize a long-text attachment's size.
/// Mirrors `dev.antigravity.shared.model.LongTextSizeUnit`.
public enum LongTextSizeUnit: String, Sendable, Equatable, Hashable {
    case lines
    case words
}

/// Human-readable size summary for a long-text attachment.
/// Mirrors `dev.antigravity.shared.model.LongTextSize`.
public struct LongTextSize: Sendable, Equatable, Hashable {
    public let count: Int
    public let unit: LongTextSizeUnit

    public init(count: Int, unit: LongTextSizeUnit) {
        self.count = count
        self.unit = unit
    }

    public func formatted(isChinese: Bool = false) -> String {
        let grouped = LongText.formatGroupedNumber(count)
        if isChinese {
            switch unit {
            case .lines: return "\(grouped) 行"
            case .words: return "\(grouped) 字"
            }
        } else {
            switch unit {
            case .lines: return count == 1 ? "1 line" : "\(grouped) lines"
            case .words: return count == 1 ? "1 word" : "\(grouped) words"
            }
        }
    }

    public func subtitle(isChinese: Bool = false) -> String {
        let sizeText = formatted(isChinese: isChinese)
        return isChinese ? "文本 · \(sizeText)" : "Text · \(sizeText)"
    }
}

/// Single long-text card extracted from a user prompt.
/// Mirrors `dev.antigravity.shared.model.LongTextCard`.
public struct LongTextCard: Sendable, Equatable, Hashable, Identifiable {
    public let index: Int
    public let text: String
    public let title: String
    public let size: LongTextSize
    public let layout: LongTextLayout

    public var id: Int { index }

    public init(
        index: Int,
        text: String,
        title: String,
        size: LongTextSize,
        layout: LongTextLayout
    ) {
        self.index = index
        self.text = text
        self.title = title
        self.size = size
        self.layout = layout
    }
}

/// Result of splitting a user prompt into long-text cards and remaining bubble content.
/// Mirrors `dev.antigravity.shared.model.LongTextSplitResult`.
public struct LongTextSplitResult: Sendable, Equatable {
    public let cards: [LongTextCard]
    public let bubblePromptText: String?
    public let bubbleUserInputItems: [UserInputItem]

    public var hasCards: Bool { !cards.isEmpty }

    public var hasBubbleContent: Bool {
        let hasItemContent = bubbleUserInputItems.contains { item in
            item.isScopeItem || !(item.text?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        }
        if hasItemContent { return true }
        return !(bubblePromptText?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
    }

    public init(
        cards: [LongTextCard],
        bubblePromptText: String?,
        bubbleUserInputItems: [UserInputItem]
    ) {
        self.cards = cards
        self.bubblePromptText = bubblePromptText
        self.bubbleUserInputItems = bubbleUserInputItems
    }
}

/// Result of extracting a newly pasted long text block from a composer edit delta.
/// Mirrors `dev.antigravity.shared.model.LongPasteExtraction`.
public struct LongPasteExtraction: Sendable, Equatable {
    public let card: LongTextCard
    public let remainingText: String
    public let cursorOffset: Int

    public init(
        card: LongTextCard,
        remainingText: String,
        cursorOffset: Int
    ) {
        self.card = card
        self.remainingText = remainingText
        self.cursorOffset = cursorOffset
    }
}

/// Single source of truth for assembling typed text and pasted-text cards into both wire items
/// and local optimistic/echo prompt text.
/// Mirrors `dev.antigravity.shared.model.AssembledLongTextPrompt`.
public struct AssembledLongTextPrompt: Sendable, Equatable {
    public let fullPromptText: String
    public let pastedTextItems: [String]
    public let typedText: String
    public let orderedTextItems: [UserInputItem]

    public var hasPastedTexts: Bool { !pastedTextItems.isEmpty }

    public init(
        fullPromptText: String,
        pastedTextItems: [String],
        typedText: String,
        orderedTextItems: [UserInputItem]
    ) {
        self.fullPromptText = fullPromptText
        self.pastedTextItems = pastedTextItems
        self.typedText = typedText
        self.orderedTextItems = orderedTextItems
    }
}

/// Pure functions (1:1 twin of KMP `dev.antigravity.shared.model.LongText`) for detecting,
/// summarizing, classifying, and splitting long user messages into compact cards with a
/// dedicated reading page.
public enum LongText {
    public static let goldenRatioMinor: Double = 0.382
    public static let defaultColumns: Int = 36
    public static let defaultLimit: Int = 20
    public static let defaultVerticalPadding: Double = 20.0
    public static let defaultMinLines: Int = 8
    public static let iOSLinePitch: Double = 21.0
    public static let androidLinePitch: Double = 24.0
    public static let maxTitleLength: Int = 120

    private struct SplitCacheKey: Hashable, Sendable {
        let promptText: String
        let userInputItems: [UserInputItem]
        let columns: Int
        let limit: Int
    }

    private final class SplitCache: @unchecked Sendable {
        private let lock = NSLock()
        private var entries: [SplitCacheKey: LongTextSplitResult] = [:]
        private let maxEntries = 256

        func get(_ key: SplitCacheKey) -> LongTextSplitResult? {
            lock.lock()
            defer { lock.unlock() }
            return entries[key]
        }

        func set(_ value: LongTextSplitResult, for key: SplitCacheKey) {
            lock.lock()
            defer { lock.unlock() }
            if entries.count >= maxEntries {
                entries.removeAll(keepingCapacity: true)
            }
            entries[key] = value
        }
    }

    private static let splitCache = SplitCache()

    /// Computes the phone/tablet line limit from portrait full screen height using the golden ratio
    /// minor segment (`0.382`), floored and clamped to `minLines`.
    public static func lineLimit(
        portraitScreenHeight: Double,
        linePitch: Double,
        verticalPadding: Double = defaultVerticalPadding,
        minLines: Int = defaultMinLines
    ) -> Int {
        guard portraitScreenHeight.isFinite,
              linePitch.isFinite,
              verticalPadding.isFinite,
              linePitch > 0.0 else {
            return minLines
        }
        let computed = Int(floor((portraitScreenHeight * goldenRatioMinor - verticalPadding) / linePitch))
        return max(minLines, computed)
    }

    /// Returns `true` when `text` wraps to more than `limit` lines at `columns` visual columns.
    ///
    /// - CJK, full-width characters, and emoji count as 2 columns.
    /// - Leading and trailing blank lines are ignored.
    /// - Each non-trimmed line counts as at least 1 line.
    /// - Stops scanning as soon as the count reaches `limit + 1` so 1 MB text costs < 5 ms.
    public static func isLong(
        _ text: String,
        columns: Int = defaultColumns,
        limit: Int = defaultLimit
    ) -> Bool {
        guard !text.isEmpty else { return false }
        let cols = max(1, columns)
        let effectiveLimit = max(0, limit)

        var seenNonBlank = false
        var totalLines = 0
        var pendingBlankLines = 0

        var lineHasNonWhitespace = false
        var lineWidth = 0
        var afterZwj = false
        var pendingRegionalIndicator = false

        func finishLine() -> Bool {
            if !lineHasNonWhitespace {
                if seenNonBlank {
                    pendingBlankLines += 1
                }
            } else {
                if seenNonBlank {
                    totalLines += pendingBlankLines
                    pendingBlankLines = 0
                }
                seenNonBlank = true
                let wrapped = lineWidth <= 0 ? 1 : (lineWidth + cols - 1) / cols
                totalLines += wrapped
                if totalLines > effectiveLimit {
                    return true
                }
            }
            lineHasNonWhitespace = false
            lineWidth = 0
            afterZwj = false
            pendingRegionalIndicator = false
            return false
        }

        let scalars = text.unicodeScalars
        var idx = scalars.startIndex
        let end = scalars.endIndex

        while idx < end {
            let cp = scalars[idx].value
            if cp == 0x0A || cp == 0x0D {
                let next = scalars.index(after: idx)
                if cp == 0x0D && next < end && scalars[next].value == 0x0A {
                    idx = scalars.index(after: next)
                } else {
                    idx = next
                }
                if finishLine() { return true }
                continue
            }

            idx = scalars.index(after: idx)

            if !lineHasNonWhitespace && !isWhitespaceCodePoint(cp) {
                lineHasNonWhitespace = true
            }

            let width = codePointColumnWidth(
                codePoint: cp,
                afterZwj: afterZwj,
                pendingRegionalIndicator: pendingRegionalIndicator
            )
            afterZwj = (cp == 0x200D)
            pendingRegionalIndicator = isRegionalIndicator(cp) && !pendingRegionalIndicator

            lineWidth += width

            if lineHasNonWhitespace && lineWidth > cols {
                let projectedLines = totalLines
                    + (seenNonBlank ? pendingBlankLines : 0)
                    + ((lineWidth + cols - 1) / cols)
                if projectedLines > effectiveLimit {
                    return true
                }
            }
        }

        return finishLine()
    }

    /// Extracts a clean single-line title from the first line containing a letter or digit.
    /// Strips leading `#`, `>`, list markers, `**`, backticks, converts `[label](url)` to `label`,
    /// and caps at 120 characters.
    public static func title(_ text: String) -> String {
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return "Text" }
        var firstNonBlankFallback: String?

        var start = text.startIndex
        let end = text.endIndex
        while start <= end {
            let nlIdx = findLineBreak(in: text, from: start)
            let lineEnd = nlIdx ?? end
            let rawLine = String(text[start..<lineEnd])
            let trimmed = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                if firstNonBlankFallback == nil {
                    firstNonBlankFallback = trimmed
                }
                if containsLetterOrDigit(trimmed) {
                    let cleaned = cleanTitleLine(trimmed)
                    if !cleaned.isEmpty && containsLetterOrDigit(cleaned) {
                        return clampTitle(cleaned)
                    }
                }
            }
            guard let nl = nlIdx else { break }
            let next = text.index(after: nl)
            if text[nl] == "\r" && next < end && text[next] == "\n" {
                start = text.index(after: next)
            } else {
                start = next
            }
        }

        if let fallback = firstNonBlankFallback {
            let cleaned = cleanTitleLine(fallback)
            return clampTitle(cleaned.isEmpty ? fallback : cleaned)
        }
        return "Text"
    }

    /// Summarizes `text` as line count when it has more than `lineThreshold` line breaks,
    /// otherwise as word count (where each CJK character counts as 1 word).
    public static func size(
        _ text: String,
        lineThreshold: Int = defaultLimit
    ) -> LongTextSize {
        let breaks = countLineBreaks(text)
        if breaks > lineThreshold {
            return LongTextSize(count: breaks + 1, unit: .lines)
        }
        return LongTextSize(count: countWords(text), unit: .words)
    }

    /// Classifies the reading-page layout for `text`.
    public static func layout(
        _ text: String,
        monoLineThreshold: Int = defaultLimit
    ) -> LongTextLayout {
        var hasHeading = false
        var hasFence = false
        var hasTableSeparator = false
        var hasBold = false
        var hasLink = false
        var signalCount = 0

        var start = text.startIndex
        let end = text.endIndex
        while start <= end {
            let nlIdx = findLineBreak(in: text, from: start)
            let lineEnd = nlIdx ?? end
            let line = String(text[start..<lineEnd])

            if !hasHeading && isMarkdownSubheadingLine(line) {
                hasHeading = true
                signalCount += 1
            }
            if !hasFence && isMarkdownFenceLine(line) {
                hasFence = true
                signalCount += 1
            }
            if !hasTableSeparator && isMarkdownTableSeparatorLine(line) {
                hasTableSeparator = true
                signalCount += 1
            }
            if !hasBold && hasMarkdownBold(line) {
                hasBold = true
                signalCount += 1
            }
            if !hasLink && hasMarkdownLink(line) {
                hasLink = true
                signalCount += 1
            }
            if signalCount >= 2 {
                return .markdown
            }

            guard let nl = nlIdx else { break }
            let next = text.index(after: nl)
            if text[nl] == "\r" && next < end && text[next] == "\n" {
                start = text.index(after: next)
            } else {
                start = next
            }
        }

        return countLineBreaks(text) > monoLineThreshold ? .mono : .prose
    }

    /// Splits a user message into long-text cards and remaining bubble content.
    /// Results are cached in-memory so scrolling never recomputes `split`.
    public static func split(
        promptText: String?,
        userInputItems: [UserInputItem] = [],
        columns: Int = defaultColumns,
        limit: Int = defaultLimit
    ) -> LongTextSplitResult {
        let cacheKey = SplitCacheKey(
            promptText: promptText ?? "",
            userInputItems: userInputItems,
            columns: columns,
            limit: limit
        )
        if let cached = splitCache.get(cacheKey) {
            return cached
        }
        let result = splitUncached(
            promptText: promptText,
            userInputItems: userInputItems,
            columns: columns,
            limit: limit
        )
        splitCache.set(result, for: cacheKey)
        return result
    }

    /// Single-line preview for Home, search, and notifications: returns typed words if present,
    /// otherwise the first card's title. For non-long messages returns the collapsed single-line text.
    public static func singleLinePreview(
        promptText: String?,
        userInputItems: [UserInputItem] = [],
        columns: Int = defaultColumns,
        limit: Int = defaultLimit
    ) -> String? {
        let result = split(
            promptText: promptText,
            userInputItems: userInputItems,
            columns: columns,
            limit: limit
        )
        if result.hasCards {
            if let typed = result.bubblePromptText {
                let collapsed = collapseWhitespace(typed)
                if !collapsed.isEmpty {
                    return collapsed
                }
            }
            return result.cards.first?.title
        }
        let raw: String? = {
            if let pt = promptText, !pt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return pt
            }
            let joined = userInputItems.map(\.plainText).joined()
            return joined.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : joined
        }()
        guard let raw else { return nil }
        let collapsed = collapseWhitespace(raw)
        return collapsed.isEmpty ? nil : collapsed
    }

    /// Extracts a newly pasted long text block from a single contiguous edit delta between
    /// `previous` and `updated`.
    ///
    /// Only triggers when the inserted substring is multi-character (so typing the `(limit + 1)`-th
    /// line by hand never creates a card) AND `isLong` returns `true` for the inserted substring.
    public static func extractLongPaste(
        previous: String,
        updated: String,
        columns: Int = defaultColumns,
        limit: Int = defaultLimit
    ) -> LongPasteExtraction? {
        guard updated != previous, !updated.isEmpty else { return nil }

        let prevUnits = Array(previous.utf16)
        let updUnits = Array(updated.utf16)
        let prevLen = prevUnits.count
        let updLen = updUnits.count

        var prefixLen = 0
        let minLen = min(prevLen, updLen)
        while prefixLen < minLen && prevUnits[prefixLen] == updUnits[prefixLen] {
            prefixLen += 1
        }
        if prefixLen > 0 && UTF16.isLeadSurrogate(prevUnits[prefixLen - 1]) {
            prefixLen -= 1
        }

        let maxSuffix = min(prevLen - prefixLen, updLen - prefixLen)
        var suffixLen = 0
        while suffixLen < maxSuffix &&
            prevUnits[prevLen - 1 - suffixLen] == updUnits[updLen - 1 - suffixLen] {
            suffixLen += 1
        }
        if suffixLen > 0 && UTF16.isTrailSurrogate(prevUnits[prevLen - suffixLen]) {
            suffixLen -= 1
        }

        let insertedEnd = updLen - suffixLen
        guard insertedEnd > prefixLen else { return nil }
        let inserted = String(decoding: updUnits[prefixLen..<insertedEnd], as: UTF16.self)

        guard isMultiCharacterInsertion(inserted) else { return nil }
        guard isLong(inserted, columns: columns, limit: limit) else { return nil }

        let prefixStr = String(decoding: prevUnits[0..<prefixLen], as: UTF16.self)
        let suffixStr = String(decoding: prevUnits[(prevLen - suffixLen)..<prevLen], as: UTF16.self)
        let card = makeCard(index: 0, text: inserted, limit: limit)
        return LongPasteExtraction(
            card: card,
            remainingText: prefixStr + suffixStr,
            cursorOffset: prefixLen
        )
    }

    /// Single source of truth for assembling typed text and pasted-text cards into wire text items
    /// and full prompt text for both encoders and optimistic/echo message construction.
    public static func assemblePrompt(
        typedText: String,
        pastedTexts: [String],
        limit: Int = defaultLimit
    ) -> AssembledLongTextPrompt {
        _ = limit
        let nonEmptyPastes = pastedTexts.filter { !$0.isEmpty }
        let trimmedTyped = typedText.trimmingCharacters(in: .whitespacesAndNewlines)
        if nonEmptyPastes.isEmpty {
            let ordered = trimmedTyped.isEmpty ? [] : [UserInputItem.text(trimmedTyped)]
            return AssembledLongTextPrompt(
                fullPromptText: trimmedTyped,
                pastedTextItems: [],
                typedText: trimmedTyped,
                orderedTextItems: ordered
            )
        }

        var pastedItems: [String] = []
        pastedItems.reserveCapacity(nonEmptyPastes.count)
        var ordered: [UserInputItem] = []
        ordered.reserveCapacity(nonEmptyPastes.count + 1)
        var fullPrompt = ""

        for (idx, raw) in nonEmptyPastes.enumerated() {
            let hasFollowing = idx < nonEmptyPastes.count - 1 || !trimmedTyped.isEmpty
            let separator: String
            if !hasFollowing {
                separator = ""
            } else if raw.hasSuffix("\n\n") {
                separator = ""
            } else if raw.hasSuffix("\n") {
                separator = "\n"
            } else {
                separator = "\n\n"
            }
            let itemText = raw + separator
            pastedItems.append(itemText)
            ordered.append(UserInputItem.text(itemText))
            fullPrompt += itemText
        }

        if !trimmedTyped.isEmpty {
            ordered.append(UserInputItem.text(trimmedTyped))
            fullPrompt += trimmedTyped
        }

        return AssembledLongTextPrompt(
            fullPromptText: fullPrompt,
            pastedTextItems: pastedItems,
            typedText: trimmedTyped,
            orderedTextItems: ordered
        )
    }

    private static func isMultiCharacterInsertion(_ text: String) -> Bool {
        let units = text.utf16
        guard units.count >= 2 else { return false }
        if text == "\r\n" { return false }
        if units.count == 2 {
            let first = units[units.startIndex]
            let second = units[units.index(after: units.startIndex)]
            if UTF16.isLeadSurrogate(first) && UTF16.isTrailSurrogate(second) {
                return false
            }
        }
        return true
    }

    public static func formatGroupedNumber(_ value: Int) -> String {
        let negative = value < 0
        let digits = value == Int.min ? "9223372036854775808" : String(abs(value))
        guard digits.count > 3 else {
            return negative ? "-\(digits)" : digits
        }
        var out = ""
        out.reserveCapacity(digits.count + digits.count / 3 + 1)
        if negative { out.append("-") }
        let rem = digits.count % 3
        for (idx, ch) in digits.enumerated() {
            if idx > 0 && (idx - rem) % 3 == 0 {
                out.append(",")
            }
            out.append(ch)
        }
        return out
    }

    // MARK: - Private Helpers

    private static func splitUncached(
        promptText: String?,
        userInputItems: [UserInputItem],
        columns: Int,
        limit: Int
    ) -> LongTextSplitResult {
        if !userInputItems.isEmpty {
            var cards: [LongTextCard] = []
            var remaining: [UserInputItem] = []
            var checkedLeadingSlash = false

            for item in userInputItems {
                if item.isScopeItem {
                    remaining.append(item)
                    checkedLeadingSlash = true
                    continue
                }
                let chunk = item.text ?? ""
                if !checkedLeadingSlash && remaining.isEmpty && !chunk.isEmpty {
                    checkedLeadingSlash = true
                    if let slashSplit = trySplitLeadingSlashAndLongBody(chunk, columns: columns, limit: limit) {
                        remaining.append(.text(slashSplit.0))
                        cards.append(makeCard(index: cards.count, text: slashSplit.1, limit: limit))
                        continue
                    }
                }
                if isLong(chunk, columns: columns, limit: limit) {
                    cards.append(makeCard(index: cards.count, text: chunk, limit: limit))
                } else {
                    remaining.append(item)
                }
                if !chunk.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    checkedLeadingSlash = true
                }
            }

            if cards.isEmpty {
                return LongTextSplitResult(
                    cards: [],
                    bubblePromptText: promptText,
                    bubbleUserInputItems: userInputItems
                )
            }

            let trimmedRemaining = trimEdgeWhitespaceItems(remaining)
            let joined = trimmedRemaining.map(\.plainText).joined()
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return LongTextSplitResult(
                cards: cards,
                bubblePromptText: joined.isEmpty ? nil : joined,
                bubbleUserInputItems: trimmedRemaining
            )
        }

        let raw = promptText ?? ""
        guard !raw.isEmpty else {
            return LongTextSplitResult(
                cards: [],
                bubblePromptText: promptText,
                bubbleUserInputItems: []
            )
        }

        if let slashSplit = trySplitLeadingSlashAndLongBody(raw, columns: columns, limit: limit) {
            return LongTextSplitResult(
                cards: [makeCard(index: 0, text: slashSplit.1, limit: limit)],
                bubblePromptText: slashSplit.0,
                bubbleUserInputItems: []
            )
        }

        if isLong(raw, columns: columns, limit: limit) {
            return LongTextSplitResult(
                cards: [makeCard(index: 0, text: raw, limit: limit)],
                bubblePromptText: nil,
                bubbleUserInputItems: []
            )
        }

        return LongTextSplitResult(
            cards: [],
            bubblePromptText: promptText,
            bubbleUserInputItems: []
        )
    }

    private static func makeCard(index: Int, text: String, limit: Int) -> LongTextCard {
        LongTextCard(
            index: index,
            text: text,
            title: title(text),
            size: size(text, lineThreshold: limit),
            layout: layout(text, monoLineThreshold: limit)
        )
    }

    private static func trySplitLeadingSlashAndLongBody(
        _ text: String,
        columns: Int,
        limit: Int
    ) -> (String, String)? {
        let chars = Array(text)
        let len = chars.count
        var scan = 0
        while scan < len && (chars[scan] == " " || chars[scan] == "\t") {
            scan += 1
        }
        var lastSlashEnd = -1
        while scan < len && chars[scan] == "/" {
            var end = scan
            while end < len && !chars[end].isWhitespace {
                end += 1
            }
            let token = String(chars[scan..<end])
            if !isValidSlashCommandToken(token) { break }
            lastSlashEnd = end
            var wsEnd = end
            while wsEnd < len && (chars[wsEnd] == " " || chars[wsEnd] == "\t") {
                wsEnd += 1
            }
            if wsEnd > end && wsEnd < len && chars[wsEnd] == "/" {
                scan = wsEnd
            } else {
                break
            }
        }
        guard lastSlashEnd > 0, lastSlashEnd < len else { return nil }
        var bodyStart = lastSlashEnd
        while bodyStart < len && chars[bodyStart].isWhitespace {
            bodyStart += 1
        }
        guard bodyStart > lastSlashEnd, bodyStart < len else { return nil }
        let body = String(chars[bodyStart..<len])
        guard isLong(body, columns: columns, limit: limit) else { return nil }
        let prefix = String(chars[0..<lastSlashEnd]).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !prefix.isEmpty else { return nil }
        return (prefix, body)
    }

    private static func isValidSlashCommandToken(_ token: String) -> Bool {
        let chars = Array(token)
        guard chars.count >= 2, chars[0] == "/" else { return false }
        let first = chars[1]
        guard (first >= "a" && first <= "z") || (first >= "A" && first <= "Z") else { return false }
        var seenColon = false
        for idx in 2..<chars.count {
            let c = chars[idx]
            if c == "/" { return false }
            if c == ":" {
                if seenColon || idx == chars.count - 1 { return false }
                seenColon = true
                continue
            }
            if !((c >= "a" && c <= "z") || (c >= "A" && c <= "Z") || (c >= "0" && c <= "9") || c == "_" || c == "-" || c == ".") {
                return false
            }
        }
        return true
    }

    private static func trimEdgeWhitespaceItems(_ items: [UserInputItem]) -> [UserInputItem] {
        guard !items.isEmpty else { return [] }
        var list = items
        while let first = list.first, first.isText,
              (first.text?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true) {
            list.removeFirst()
        }
        while let last = list.last, last.isText,
              (last.text?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true) {
            list.removeLast()
        }
        if let first = list.first, first.isText {
            let trimmed = trimLeadingWhitespace(first.text ?? "")
            if trimmed.isEmpty { list.removeFirst() } else { list[0] = .text(trimmed) }
        }
        if let last = list.last, last.isText {
            let trimmed = trimTrailingWhitespace(last.text ?? "")
            if trimmed.isEmpty { list.removeLast() } else { list[list.count - 1] = .text(trimmed) }
        }
        return list
    }

    private static func trimLeadingWhitespace(_ s: String) -> String {
        var idx = s.startIndex
        while idx < s.endIndex && s[idx].isWhitespace {
            idx = s.index(after: idx)
        }
        return String(s[idx...])
    }

    private static func trimTrailingWhitespace(_ s: String) -> String {
        var idx = s.endIndex
        while idx > s.startIndex {
            let prev = s.index(before: idx)
            if s[prev].isWhitespace {
                idx = prev
            } else {
                break
            }
        }
        return String(s[..<idx])
    }

    private static func countLineBreaks(_ text: String) -> Int {
        guard !text.isEmpty else { return 0 }
        let scalars = text.unicodeScalars
        var end = scalars.endIndex
        if end > scalars.startIndex {
            let lastIdx = scalars.index(before: end)
            let lastVal = scalars[lastIdx].value
            if lastVal == 0x0A {
                end = lastIdx
                if end > scalars.startIndex {
                    let prevIdx = scalars.index(before: end)
                    if scalars[prevIdx].value == 0x0D {
                        end = prevIdx
                    }
                }
            } else if lastVal == 0x0D {
                end = lastIdx
            }
        }
        var breaks = 0
        var idx = scalars.startIndex
        while idx < end {
            let val = scalars[idx].value
            if val == 0x0A {
                breaks += 1
                idx = scalars.index(after: idx)
            } else if val == 0x0D {
                breaks += 1
                let next = scalars.index(after: idx)
                if next < end && scalars[next].value == 0x0A {
                    idx = scalars.index(after: next)
                } else {
                    idx = next
                }
            } else {
                idx = scalars.index(after: idx)
            }
        }
        return breaks
    }

    private static func countWords(_ text: String) -> Int {
        var words = 0
        var inWord = false
        for scalar in text.unicodeScalars {
            let cp = scalar.value
            if isCjkWordCodePoint(cp) {
                inWord = false
                words += 1
            } else if isWhitespaceCodePoint(cp) || cp == 0x0A || cp == 0x0D {
                inWord = false
            } else {
                if !inWord {
                    words += 1
                    inWord = true
                }
            }
        }
        return words
    }

    private static func findLineBreak(in text: String, from start: String.Index) -> String.Index? {
        var idx = start
        while idx < text.endIndex {
            let ch = text[idx]
            if ch == "\n" || ch == "\r" || ch == "\r\n" {
                return idx
            }
            idx = text.index(after: idx)
        }
        return nil
    }

    private static func containsLetterOrDigit(_ text: String) -> Bool {
        text.unicodeScalars.contains { CharacterSet.alphanumerics.contains($0) }
    }

    private static func cleanTitleLine(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        var changed = true
        while changed && !s.isEmpty {
            changed = false
            let trimmed = trimLeadingWhitespace(s)
            if trimmed.count != s.count {
                s = trimmed
                changed = true
            }
            if s.hasPrefix("#") {
                while s.hasPrefix("#") { s.removeFirst() }
                s = trimLeadingWhitespace(s)
                changed = true
                continue
            }
            if s.hasPrefix(">") {
                while s.hasPrefix(">") { s.removeFirst() }
                s = trimLeadingWhitespace(s)
                changed = true
                continue
            }
            // Task list markers
            let chars = Array(s)
            if chars.count >= 5,
               (chars[0] == "-" || chars[0] == "*" || chars[0] == "+"),
               chars[1] == " ",
               chars[2] == "[",
               (chars[3] == " " || chars[3] == "x" || chars[3] == "X"),
               chars[4] == "]" {
                s = trimLeadingWhitespace(String(chars.dropFirst(5)))
                changed = true
                continue
            }
            // Unordered list markers
            if chars.count >= 2,
               (chars[0] == "-" || chars[0] == "*" || chars[0] == "+" || chars[0] == "•"),
               chars[1] == " " {
                s = trimLeadingWhitespace(String(chars.dropFirst(2)))
                changed = true
                continue
            }
            // Ordered list markers (`1. `, `12) `)
            var digitEnd = 0
            while digitEnd < chars.count && chars[digitEnd] >= "0" && chars[digitEnd] <= "9" {
                digitEnd += 1
            }
            if digitEnd > 0, digitEnd + 1 < chars.count,
               (chars[digitEnd] == "." || chars[digitEnd] == ")"),
               chars[digitEnd + 1] == " " {
                s = trimLeadingWhitespace(String(chars.dropFirst(digitEnd + 2)))
                changed = true
                continue
            }
        }

        s = replaceMarkdownLinks(in: s)
        s = s.replacingOccurrences(of: "**", with: "")
            .replacingOccurrences(of: "__", with: "")
            .replacingOccurrences(of: "`", with: "")
        return collapseWhitespace(s)
    }

    private static func replaceMarkdownLinks(in text: String) -> String {
        guard text.contains("[") && text.contains("](") else { return text }
        var out = ""
        out.reserveCapacity(text.count)
        var i = text.startIndex
        while i < text.endIndex {
            let isImage: Bool
            let bracketStart: String.Index?
            if text[i] == "!" {
                let next = text.index(after: i)
                if next < text.endIndex && text[next] == "[" {
                    isImage = true
                    bracketStart = next
                } else {
                    isImage = false
                    bracketStart = nil
                }
            } else if text[i] == "[" {
                isImage = false
                bracketStart = i
            } else {
                isImage = false
                bracketStart = nil
            }
            _ = isImage

            if let bStart = bracketStart {
                let labelStart = text.index(after: bStart)
                if let closeBracket = text[labelStart...].firstIndex(of: "]"),
                   closeBracket > labelStart {
                    let afterBracket = text.index(after: closeBracket)
                    if afterBracket < text.endIndex && text[afterBracket] == "(" {
                        let urlStart = text.index(after: afterBracket)
                        if let closeParen = text[urlStart...].firstIndex(of: ")"),
                           closeParen > urlStart {
                            out.append(contentsOf: text[labelStart..<closeBracket])
                            i = text.index(after: closeParen)
                            continue
                        }
                    }
                }
            }
            out.append(text[i])
            i = text.index(after: i)
        }
        return out
    }

    private static func collapseWhitespace(_ text: String) -> String {
        var out = ""
        out.reserveCapacity(text.count)
        var prevSpace = true
        for ch in text {
            if ch.isWhitespace {
                if !prevSpace {
                    out.append(" ")
                    prevSpace = true
                }
            } else {
                out.append(ch)
                prevSpace = false
            }
        }
        if out.last == " " {
            out.removeLast()
        }
        return out
    }

    private static func clampTitle(_ title: String) -> String {
        guard title.count > maxTitleLength else { return title }
        return trimTrailingWhitespace(String(title.prefix(maxTitleLength)))
    }

    private static func isMarkdownSubheadingLine(_ line: String) -> Bool {
        let chars = Array(line)
        var i = 0
        while i < chars.count && i < 3 && chars[i] == " " { i += 1 }
        var hashes = 0
        while i < chars.count && chars[i] == "#" {
            hashes += 1
            i += 1
        }
        guard (2...6).contains(hashes) else { return false }
        guard i < chars.count && (chars[i] == " " || chars[i] == "\t") else { return false }
        while i < chars.count && (chars[i] == " " || chars[i] == "\t") { i += 1 }
        return i < chars.count
    }

    private static func isMarkdownFenceLine(_ line: String) -> Bool {
        trimLeadingWhitespace(line).hasPrefix("```")
    }

    private static func isMarkdownTableSeparatorLine(_ line: String) -> Bool {
        guard line.contains("|") else { return false }
        let trimmed = line.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 3 else { return false }
        var stripped = trimmed
        if stripped.hasPrefix("|") { stripped.removeFirst() }
        if stripped.hasSuffix("|") { stripped.removeLast() }
        let cells = stripped.split(separator: "|", omittingEmptySubsequences: false)
        guard !cells.isEmpty else { return false }
        var validCells = 0
        for rawCell in cells {
            let cell = rawCell.trimmingCharacters(in: .whitespaces)
            guard !cell.isEmpty else { return false }
            let chars = Array(cell)
            var start = 0
            var end = chars.count
            if chars[start] == ":" { start += 1 }
            if end > start && chars[end - 1] == ":" { end -= 1 }
            guard end - start >= 3 else { return false }
            for idx in start..<end {
                if chars[idx] != "-" { return false }
            }
            validCells += 1
        }
        return validCells >= 1 && (trimmed.hasPrefix("|") || trimmed.hasSuffix("|") || validCells >= 2)
    }

    private static func hasMarkdownBold(_ line: String) -> Bool {
        var searchStart = line.startIndex
        while searchStart < line.endIndex,
              let openRange = line.range(of: "**", range: searchStart..<line.endIndex) {
            let contentStart = openRange.upperBound
            guard contentStart < line.endIndex else { return false }
            let first = line[contentStart]
            if !first.isWhitespace && first != "*" {
                let nextIdx = line.index(after: contentStart)
                if nextIdx < line.endIndex,
                   let closeRange = line.range(of: "**", range: nextIdx..<line.endIndex) {
                    let prevChar = line[line.index(before: closeRange.lowerBound)]
                    if !prevChar.isWhitespace {
                        return true
                    }
                }
            }
            searchStart = openRange.upperBound
        }
        return false
    }

    private static func hasMarkdownLink(_ line: String) -> Bool {
        var searchStart = line.startIndex
        while searchStart < line.endIndex,
              let openBracket = line[searchStart...].firstIndex(of: "[") {
            let afterOpen = line.index(after: openBracket)
            if afterOpen < line.endIndex,
               let closeBracket = line[afterOpen...].firstIndex(of: "]"),
               closeBracket > afterOpen {
                let afterClose = line.index(after: closeBracket)
                if afterClose < line.endIndex && line[afterClose] == "(" {
                    let urlStart = line.index(after: afterClose)
                    if urlStart < line.endIndex,
                       let closeParen = line[urlStart...].firstIndex(of: ")"),
                       closeParen > urlStart {
                        let urlSlice = line[urlStart..<closeParen]
                        if !urlSlice.contains(where: \.isWhitespace) {
                            return true
                        }
                    }
                }
            }
            searchStart = line.index(after: openBracket)
        }
        return false
    }

    private static func isWhitespaceCodePoint(_ cp: UInt32) -> Bool {
        cp == 0x20 || cp == 0x09 || cp == 0x0B || cp == 0x0C || cp == 0xA0 || cp == 0x3000 ||
            (cp >= 0x2000 && cp <= 0x200A)
    }

    private static func isRegionalIndicator(_ cp: UInt32) -> Bool {
        cp >= 0x1F1E6 && cp <= 0x1F1FF
    }

    private static func isZeroWidthCodePoint(_ cp: UInt32) -> Bool {
        cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0xFEFF ||
            (cp >= 0xFE00 && cp <= 0xFE0F) ||
            (cp >= 0xE0100 && cp <= 0xE01EF) ||
            (cp >= 0x1F3FB && cp <= 0x1F3FF) ||
            (cp >= 0x0300 && cp <= 0x036F) ||
            (cp >= 0x1AB0 && cp <= 0x1AFF) ||
            (cp >= 0x1DC0 && cp <= 0x1DFF) ||
            (cp >= 0x20D0 && cp <= 0x20FF) ||
            (cp >= 0xFE20 && cp <= 0xFE2F)
    }

    private static func isCjkWordCodePoint(_ cp: UInt32) -> Bool {
        (cp >= 0x3040 && cp <= 0x309F) ||
            (cp >= 0x30A0 && cp <= 0x30FF) ||
            (cp >= 0x3400 && cp <= 0x4DBF) ||
            (cp >= 0x4E00 && cp <= 0x9FFF) ||
            (cp >= 0xAC00 && cp <= 0xD7A3) ||
            (cp >= 0xF900 && cp <= 0xFAFF) ||
            (cp >= 0x20000 && cp <= 0x2FFFD) ||
            (cp >= 0x30000 && cp <= 0x3FFFD)
    }

    private static func isWideCodePoint(_ cp: UInt32) -> Bool {
        (cp >= 0x1100 && cp <= 0x115F) ||
            cp == 0x2329 || cp == 0x232A ||
            (cp >= 0x231A && cp <= 0x231B) ||
            (cp >= 0x23E9 && cp <= 0x23F3) ||
            (cp >= 0x23F8 && cp <= 0x23FA) ||
            (cp >= 0x2600 && cp <= 0x27BF) ||
            cp == 0x2B50 || cp == 0x2B55 ||
            (cp >= 0x2E80 && cp <= 0x303E) ||
            (cp >= 0x3040 && cp <= 0x33FF) ||
            (cp >= 0x3400 && cp <= 0x4DBF) ||
            (cp >= 0x4E00 && cp <= 0x9FFF) ||
            (cp >= 0xA000 && cp <= 0xA4CF) ||
            (cp >= 0xAC00 && cp <= 0xD7A3) ||
            (cp >= 0xF900 && cp <= 0xFAFF) ||
            (cp >= 0xFE10 && cp <= 0xFE19) ||
            (cp >= 0xFE30 && cp <= 0xFE6F) ||
            (cp >= 0xFF00 && cp <= 0xFF60) ||
            (cp >= 0xFFE0 && cp <= 0xFFE6) ||
            cp == 0x1F004 || cp == 0x1F0CF ||
            (cp >= 0x1F1E6 && cp <= 0x1F1FF) ||
            (cp >= 0x1F300 && cp <= 0x1F64F) ||
            (cp >= 0x1F680 && cp <= 0x1F6FF) ||
            (cp >= 0x1F900 && cp <= 0x1F9FF) ||
            (cp >= 0x1FA00 && cp <= 0x1FAFF) ||
            (cp >= 0x20000 && cp <= 0x2FFFD) ||
            (cp >= 0x30000 && cp <= 0x3FFFD)
    }

    private static func codePointColumnWidth(
        codePoint: UInt32,
        afterZwj: Bool,
        pendingRegionalIndicator: Bool
    ) -> Int {
        if isZeroWidthCodePoint(codePoint) { return 0 }
        if afterZwj { return 0 }
        if isRegionalIndicator(codePoint) && pendingRegionalIndicator { return 0 }
        return isWideCodePoint(codePoint) ? 2 : 1
    }
}
