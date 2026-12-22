import Foundation

/// Splits oversized text, Markdown inline streams, and user-prompt segment streams into bounded
/// visual chunks so no single SwiftUI `Text` exceeds iOS CoreAnimation's `8192px` `CGDrawingLayer`
/// backing-store height limit (`~2730pt @3x`).
///
/// Short content (<= `maxCharacters` and `< maxLines` newlines) takes an O(N) zero-allocation fast
/// path returning `[input]` unchanged.
public enum SafeTextChunker: Sendable {
    /// Safe per-chunk limits for body prose, user bubbles, and inline Markdown (`15pt`–`20pt` text).
    /// Even at worst-case `20pt` CJK on a `320pt` viewport, `800` chars wraps to ~57 lines (~1500pt
    /// = ~4500px @3x), well below CoreAnimation's `8192px` backing-store ceiling.
    public static let defaultMaxLines: Int = 20
    public static let defaultMaxCharacters: Int = 800

    /// Safe per-chunk limits for monospaced fenced code blocks (`12.5pt` font, `2.5pt` line spacing).
    public static let codeBlockMaxLines: Int = 40
    public static let codeBlockMaxCharacters: Int = 2_400

    // MARK: - Plain Text Chunking

    public static func splitPlainText(
        _ text: String,
        maxLines: Int = defaultMaxLines,
        maxCharacters: Int = defaultMaxCharacters
    ) -> [String] {
        let safeMaxLines = max(1, maxLines)
        let safeMaxChars = max(64, maxCharacters)
        guard !text.isEmpty else { return [text] }

        if text.utf8.count <= safeMaxChars {
            var newlineCount = 0
            for byte in text.utf8 where byte == 0x0A {
                newlineCount += 1
                if newlineCount >= safeMaxLines { break }
            }
            if newlineCount < safeMaxLines {
                return [text]
            }
        }

        let rawLines = text.split(separator: "\n", omittingEmptySubsequences: false)
        var chunks: [String] = []
        chunks.reserveCapacity(max(2, rawLines.count / safeMaxLines + 1))

        var currentLines: [String] = []
        currentLines.reserveCapacity(safeMaxLines)
        var currentCharCount = 0

        func flushCurrent() {
            guard !currentLines.isEmpty else { return }
            if currentLines.count == 1 && currentLines[0].isEmpty {
                chunks.append(" ")
            } else {
                chunks.append(currentLines.joined(separator: "\n"))
            }
            currentLines.removeAll(keepingCapacity: true)
            currentCharCount = 0
        }

        for rawLine in rawLines {
            let line = String(rawLine)
            let lineLen = line.count
            if lineLen > safeMaxChars {
                flushCurrent()
                let pieces = splitSingleLongLine(line, maxCharacters: safeMaxChars)
                chunks.append(contentsOf: pieces)
                continue
            }
            let addedChars = currentLines.isEmpty ? lineLen : (lineLen + 1)
            if !currentLines.isEmpty && (currentLines.count >= safeMaxLines || currentCharCount + addedChars > safeMaxChars) {
                flushCurrent()
            }
            currentLines.append(line)
            currentCharCount += (currentLines.count == 1 ? lineLen : lineLen + 1)
        }
        flushCurrent()

        return chunks.isEmpty ? [text] : chunks
    }

    // MARK: - Markdown Inline Chunking

    public static func splitInlineNodes(
        _ inlines: [MarkdownInline],
        maxLines: Int = defaultMaxLines,
        maxCharacters: Int = defaultMaxCharacters
    ) -> [[MarkdownInline]] {
        let safeMaxLines = max(1, maxLines)
        let safeMaxChars = max(64, maxCharacters)
        guard !inlines.isEmpty else { return [inlines] }

        var measuredChars = 0
        var measuredNewlines = 0
        if !exceedsInlineBudget(
            inlines,
            maxLines: safeMaxLines,
            maxCharacters: safeMaxChars,
            chars: &measuredChars,
            newlines: &measuredNewlines
        ) {
            return [inlines]
        }

        var logicalLines: [[MarkdownInline]] = [[]]
        appendInlineLines(inlines, into: &logicalLines, maxCharacters: safeMaxChars)

        var boundedLines: [[MarkdownInline]] = []
        boundedLines.reserveCapacity(logicalLines.count)
        for line in logicalLines {
            boundedLines.append(contentsOf: splitOversizedInlineLine(line, maxCharacters: safeMaxChars))
        }

        var chunks: [[MarkdownInline]] = []
        var currentChunk: [MarkdownInline] = []
        var currentLineCount = 0
        var currentCharCount = 0

        func flushChunk() {
            guard currentLineCount > 0 else { return }
            if currentChunk.isEmpty {
                chunks.append([.text(" ")])
            } else {
                chunks.append(currentChunk)
            }
            currentChunk.removeAll(keepingCapacity: true)
            currentLineCount = 0
            currentCharCount = 0
        }

        for line in boundedLines {
            let lineChars = inlineLineCharCount(line)
            let addedChars = currentLineCount == 0 ? lineChars : (lineChars + 1)
            if currentLineCount > 0 && (currentLineCount >= safeMaxLines || currentCharCount + addedChars > safeMaxChars) {
                flushChunk()
            }
            if currentLineCount > 0 {
                currentChunk.append(.softBreak)
                currentCharCount += 1
            }
            currentChunk.append(contentsOf: line)
            currentLineCount += 1
            currentCharCount += lineChars
        }
        flushChunk()

        return chunks.isEmpty ? [inlines] : chunks
    }

    // MARK: - User Prompt Inline Segment Chunking

    public static func splitPromptSegments(
        _ segments: [UserPromptInlineSegment],
        maxLines: Int = defaultMaxLines,
        maxCharacters: Int = defaultMaxCharacters
    ) -> [[UserPromptInlineSegment]] {
        let safeMaxLines = max(1, maxLines)
        let safeMaxChars = max(64, maxCharacters)
        guard !segments.isEmpty else { return [segments] }

        var totalChars = 0
        var totalNewlines = 0
        var exceeded = false
        for segment in segments {
            switch segment {
            case .text(let s):
                totalChars += s.count
                for byte in s.utf8 where byte == 0x0A {
                    totalNewlines += 1
                }
            case .capsule(let capsule):
                totalChars += capsule.label.count + 4
            }
            if totalChars > safeMaxChars || totalNewlines >= safeMaxLines {
                exceeded = true
                break
            }
        }
        if !exceeded {
            return [segments]
        }

        var logicalLines: [[UserPromptInlineSegment]] = [[]]
        for segment in segments {
            switch segment {
            case .capsule:
                logicalLines[logicalLines.count - 1].append(segment)
            case .text(let s):
                let parts = s.split(separator: "\n", omittingEmptySubsequences: false)
                for (partIdx, rawPart) in parts.enumerated() {
                    if partIdx > 0 {
                        logicalLines.append([])
                    }
                    let part = String(rawPart)
                    guard !part.isEmpty else { continue }
                    if part.count > safeMaxChars {
                        let pieces = splitSingleLongLine(part, maxCharacters: safeMaxChars)
                        for (pieceIdx, piece) in pieces.enumerated() {
                            if pieceIdx > 0 {
                                logicalLines.append([])
                            }
                            logicalLines[logicalLines.count - 1].append(.text(piece))
                        }
                    } else {
                        logicalLines[logicalLines.count - 1].append(.text(part))
                    }
                }
            }
        }

        var boundedLines: [[UserPromptInlineSegment]] = []
        boundedLines.reserveCapacity(logicalLines.count)
        for line in logicalLines {
            boundedLines.append(contentsOf: splitOversizedPromptLine(line, maxCharacters: safeMaxChars))
        }

        var chunks: [[UserPromptInlineSegment]] = []
        var currentChunk: [UserPromptInlineSegment] = []
        var currentLineCount = 0
        var currentCharCount = 0

        func flushChunk() {
            guard currentLineCount > 0 else { return }
            if currentChunk.isEmpty {
                chunks.append([.text(" ")])
            } else {
                chunks.append(currentChunk)
            }
            currentChunk.removeAll(keepingCapacity: true)
            currentLineCount = 0
            currentCharCount = 0
        }

        for line in boundedLines {
            let lineChars = promptLineCharCount(line)
            let addedChars = currentLineCount == 0 ? lineChars : (lineChars + 1)
            if currentLineCount > 0 && (currentLineCount >= safeMaxLines || currentCharCount + addedChars > safeMaxChars) {
                flushChunk()
            }
            if currentLineCount > 0 {
                currentChunk.append(.text("\n"))
                currentCharCount += 1
            }
            currentChunk.append(contentsOf: line)
            currentLineCount += 1
            currentCharCount += lineChars
        }
        flushChunk()

        return chunks.isEmpty ? [segments] : chunks
    }

    // MARK: - Private Helpers

    private static func splitSingleLongLine(_ line: String, maxCharacters: Int) -> [String] {
        guard line.count > maxCharacters else { return [line] }
        var pieces: [String] = []
        var start = line.startIndex
        let end = line.endIndex
        let lookbackLimit = max(1, maxCharacters / 4)

        while start < end {
            guard let targetEnd = line.index(start, offsetBy: maxCharacters, limitedBy: end) else {
                pieces.append(String(line[start..<end]))
                break
            }
            if targetEnd == end {
                pieces.append(String(line[start..<end]))
                break
            }

            var splitAt = targetEnd
            var cursor = targetEnd
            var stepsBack = 0
            while cursor > start && stepsBack < lookbackLimit {
                let prev = line.index(before: cursor)
                if isNaturalSplitBoundary(line[prev]) {
                    splitAt = cursor
                    break
                }
                cursor = prev
                stepsBack += 1
            }
            if splitAt <= start {
                splitAt = targetEnd
            }
            pieces.append(String(line[start..<splitAt]))
            start = splitAt
        }
        return pieces
    }

    private static func isNaturalSplitBoundary(_ ch: Character) -> Bool {
        if ch.isWhitespace { return true }
        switch ch {
        case ",", ";", ":", "/", "\\", "|", ")", "]", "}", "，", "。", "、", "；", "：", "！", "？", "）", "】", "」":
            return true
        default:
            return false
        }
    }

    private static func exceedsInlineBudget(
        _ nodes: [MarkdownInline],
        maxLines: Int,
        maxCharacters: Int,
        chars: inout Int,
        newlines: inout Int
    ) -> Bool {
        for node in nodes {
            switch node {
            case .softBreak:
                newlines += 1
                chars += 1
            case .text(let s), .code(let s):
                chars += s.count
                for byte in s.utf8 where byte == 0x0A {
                    newlines += 1
                }
            case .strong(let children),
                 .emphasis(let children),
                 .strikethrough(let children),
                 .underline(let children),
                 .highlight(let children),
                 .link(let children, _):
                if exceedsInlineBudget(children, maxLines: maxLines, maxCharacters: maxCharacters, chars: &chars, newlines: &newlines) {
                    return true
                }
            case .superscript(let s), .subscriptText(let s), .keyboardKey(let s), .inlineMath(let s):
                chars += s.count
            case .inlineImage(let alt, let src):
                chars += (alt.isEmpty ? src.count : alt.count) + 4
            case .footnoteRef(let label):
                chars += label.count + 2
            case .chatMention(let handle, let raw):
                chars += (raw?.isEmpty == false ? raw!.count : handle.count + 1)
            }
            if chars > maxCharacters || newlines >= maxLines {
                return true
            }
        }
        return false
    }

    private static func appendInlineLines(
        _ nodes: [MarkdownInline],
        into lines: inout [[MarkdownInline]],
        maxCharacters: Int
    ) {
        for node in nodes {
            switch node {
            case .softBreak:
                lines.append([])

            case .text(let s):
                appendSplitTextLike(s, maxCharacters: maxCharacters, into: &lines) { .text($0) }

            case .code(let c):
                appendSplitTextLike(c, maxCharacters: maxCharacters, into: &lines) { .code($0) }

            case .strong(let children):
                appendWrappedContainer(children, into: &lines, maxCharacters: maxCharacters) { .strong($0) }

            case .emphasis(let children):
                appendWrappedContainer(children, into: &lines, maxCharacters: maxCharacters) { .emphasis($0) }

            case .strikethrough(let children):
                appendWrappedContainer(children, into: &lines, maxCharacters: maxCharacters) { .strikethrough($0) }

            case .underline(let children):
                appendWrappedContainer(children, into: &lines, maxCharacters: maxCharacters) { .underline($0) }

            case .highlight(let children):
                appendWrappedContainer(children, into: &lines, maxCharacters: maxCharacters) { .highlight($0) }

            case .link(let children, let destination):
                appendWrappedContainer(children, into: &lines, maxCharacters: maxCharacters) { .link(label: $0, destination: destination) }

            case .superscript, .subscriptText, .keyboardKey, .inlineMath, .inlineImage, .footnoteRef, .chatMention:
                lines[lines.count - 1].append(node)
            }
        }
    }

    private static func appendSplitTextLike(
        _ value: String,
        maxCharacters: Int,
        into lines: inout [[MarkdownInline]],
        wrap: (String) -> MarkdownInline
    ) {
        let parts = value.split(separator: "\n", omittingEmptySubsequences: false)
        for (partIdx, rawPart) in parts.enumerated() {
            if partIdx > 0 {
                lines.append([])
            }
            let part = String(rawPart)
            guard !part.isEmpty else { continue }
            if part.count > maxCharacters {
                let pieces = splitSingleLongLine(part, maxCharacters: maxCharacters)
                for (pieceIdx, piece) in pieces.enumerated() {
                    if pieceIdx > 0 {
                        lines.append([])
                    }
                    lines[lines.count - 1].append(wrap(piece))
                }
            } else {
                lines[lines.count - 1].append(wrap(part))
            }
        }
    }

    private static func appendWrappedContainer(
        _ children: [MarkdownInline],
        into lines: inout [[MarkdownInline]],
        maxCharacters: Int,
        wrap: ([MarkdownInline]) -> MarkdownInline
    ) {
        var childLines: [[MarkdownInline]] = [[]]
        appendInlineLines(children, into: &childLines, maxCharacters: maxCharacters)
        for (idx, childLine) in childLines.enumerated() {
            if idx > 0 {
                lines.append([])
            }
            if !childLine.isEmpty {
                lines[lines.count - 1].append(wrap(childLine))
            }
        }
    }

    private static func inlineNodeCharCount(_ node: MarkdownInline) -> Int {
        switch node {
        case .softBreak:
            return 1
        case .text(let s), .code(let s), .superscript(let s), .subscriptText(let s), .keyboardKey(let s), .inlineMath(let s):
            return s.count
        case .strong(let c), .emphasis(let c), .strikethrough(let c), .underline(let c), .highlight(let c), .link(let c, _):
            return inlineLineCharCount(c)
        case .inlineImage(let alt, let src):
            return (alt.isEmpty ? src.count : alt.count) + 4
        case .footnoteRef(let label):
            return label.count + 2
        case .chatMention(let handle, let raw):
            return raw?.isEmpty == false ? raw!.count : handle.count + 1
        }
    }

    private static func inlineLineCharCount(_ line: [MarkdownInline]) -> Int {
        line.reduce(0) { $0 + inlineNodeCharCount($1) }
    }

    private static func splitOversizedInlineLine(
        _ line: [MarkdownInline],
        maxCharacters: Int
    ) -> [[MarkdownInline]] {
        guard inlineLineCharCount(line) > maxCharacters, line.count > 1 else {
            return [line]
        }
        var result: [[MarkdownInline]] = []
        var current: [MarkdownInline] = []
        var currentChars = 0
        for node in line {
            let cost = inlineNodeCharCount(node)
            if !current.isEmpty && currentChars + cost > maxCharacters {
                result.append(current)
                current = []
                currentChars = 0
            }
            current.append(node)
            currentChars += cost
        }
        if !current.isEmpty {
            result.append(current)
        }
        return result.isEmpty ? [line] : result
    }

    private static func promptSegmentCharCount(_ segment: UserPromptInlineSegment) -> Int {
        switch segment {
        case .text(let s): return s.count
        case .capsule(let c): return c.label.count + 4
        }
    }

    private static func promptLineCharCount(_ line: [UserPromptInlineSegment]) -> Int {
        line.reduce(0) { $0 + promptSegmentCharCount($1) }
    }

    private static func splitOversizedPromptLine(
        _ line: [UserPromptInlineSegment],
        maxCharacters: Int
    ) -> [[UserPromptInlineSegment]] {
        guard promptLineCharCount(line) > maxCharacters, line.count > 1 else {
            return [line]
        }
        var result: [[UserPromptInlineSegment]] = []
        var current: [UserPromptInlineSegment] = []
        var currentChars = 0
        for seg in line {
            let cost = promptSegmentCharCount(seg)
            if !current.isEmpty && currentChars + cost > maxCharacters {
                result.append(current)
                current = []
                currentChars = 0
            }
            current.append(seg)
            currentChars += cost
        }
        if !current.isEmpty {
            result.append(current)
        }
        return result.isEmpty ? [line] : result
    }
}
