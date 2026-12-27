import Foundation

/// A stretch of a reply that looks the same from end to end.
public struct WatchReplyRun: Sendable, Equatable, Hashable {
    /// Drawn in place of letters, in the size of small text.
    public enum Sign: String, Sendable, Equatable, Hashable {
        case done, inProgress, open
        case note, tip, important, warning, caution

        init(_ alert: MarkdownAlertKind) {
            switch alert {
            case .note: self = .note
            case .tip: self = .tip
            case .important: self = .important
            case .warning: self = .warning
            case .caution: self = .caution
            }
        }
    }

    public var text: String
    public var isBold = false
    public var isItalic = false
    public var isStruck = false
    public var isCode = false
    /// The dot of a list.
    public var isSoft = false
    public var sign: Sign?

    public init(
        _ text: String,
        isBold: Bool = false,
        isItalic: Bool = false,
        isStruck: Bool = false,
        isCode: Bool = false,
        isSoft: Bool = false,
        sign: Sign? = nil
    ) {
        self.text = text
        self.isBold = isBold
        self.isItalic = isItalic
        self.isStruck = isStruck
        self.isCode = isCode
        self.isSoft = isSoft
        self.sign = sign
    }

    fileprivate func looksLike(_ other: WatchReplyRun) -> Bool {
        var same = other
        same.text = text
        return sign == nil && self == same
    }
}

/// What a reply is made of on the Watch, from top to bottom. A gap of 8 is between two of them.
public enum WatchReplyPart: Sendable, Equatable, Hashable {
    /// Lines without a gap between them: a paragraph, a list, a heading with what follows it.
    case words([WatchReplyRun])
    /// Something the Watch only names.
    case row(WatchReplyRow)
}

public extension WatchChatBubbleItem {
    /// The reply as it is drawn. One from an older iPhone comes as it was written and is made simple here.
    var replyParts: [WatchReplyPart] {
        if let rows { return WatchReplyPart.parts(of: text, rows: rows) }
        let reply = WatchReplyProjector.reply(from: text, maxCharacters: .max)
        return WatchReplyPart.parts(of: reply.text, rows: reply.rows)
    }
}

public extension WatchReplyPart {
    /// `rows` in the order of their placeholders in `text`.
    static func parts(of text: String, rows: [WatchReplyRow]) -> [WatchReplyPart] {
        var parts: [WatchReplyPart] = []
        var waiting = rows[...]
        var joinsNext = false
        var wasListItem = false
        for block in AntigravityMarkdownParser.parse(text) {
            if case .paragraph(_, let inlines) = block, isPlaceholder(inlines) {
                if let row = waiting.popFirst() { parts.append(.row(row)) }
                (joinsNext, wasListItem) = (false, false)
                continue
            }
            let (runs, isListItem, isHeading) = line(of: block)
            guard !runs.isEmpty else { continue }
            if joinsNext || (wasListItem && isListItem), case .words(let before)? = parts.last {
                parts[parts.count - 1] = .words(merged(before + [WatchReplyRun("\n")] + runs))
            } else {
                parts.append(.words(merged(runs)))
            }
            (joinsNext, wasListItem) = (isHeading, isListItem)
        }
        return parts
    }

    private static func isPlaceholder(_ inlines: [MarkdownInline]) -> Bool {
        guard case .text(let words)? = inlines.first, inlines.count == 1 else { return false }
        return words.trimmingCharacters(in: .whitespaces) == WatchReplyRow.placeholder
    }

    private static func line(of block: MarkdownBlock) -> (runs: [WatchReplyRun], isListItem: Bool, isHeading: Bool) {
        switch block {
        case .heading(_, _, let inlines):
            return (runs(inlines, WatchReplyRun("", isBold: true)), false, true)
        case .paragraph(_, let inlines):
            return (runs(inlines), false, isBoldLine(inlines))
        case .listItem(_, let level, let marker, let inlines):
            let indent = String(repeating: "\u{2003}", count: level)
            return (mark(marker, indent: indent) + runs(inlines), true, false)
        case .blockquote(_, let alert, let blocks):
            let inner = joined(blocks)
            guard let alert else { return (inner, false, false) }
            let name = [WatchReplyRun("", isSoft: true, sign: .init(alert)), WatchReplyRun(" \(alert.displayTitle)", isBold: true)]
            return (inner.isEmpty ? name : name + [WatchReplyRun("\n")] + inner, false, false)
        case .details(_, let summary, _, _):
            return (runs(summary), false, false)
        default:
            return ([], false, false)
        }
    }

    private static func joined(_ blocks: [MarkdownBlock]) -> [WatchReplyRun] {
        let lines = blocks.map { line(of: $0).runs }.filter { !$0.isEmpty }
        return Array(lines.joined(separator: [WatchReplyRun("\n")]))
    }

    /// People write a heading as a bold line too.
    private static func isBoldLine(_ inlines: [MarkdownInline]) -> Bool {
        guard case .strong? = inlines.first else { return false }
        return inlines.count == 1
    }

    private static func mark(_ marker: MarkdownListMarker, indent: String) -> [WatchReplyRun] {
        switch marker {
        case .bullet: return [WatchReplyRun("\(indent)•", isSoft: true), WatchReplyRun(" ")]
        case .ordered(let number): return [WatchReplyRun("\(indent)\(number). ")]
        case .task(let isChecked): return [WatchReplyRun(indent, sign: isChecked ? .done : .open), WatchReplyRun(" ")]
        case .taskInProgress: return [WatchReplyRun(indent, sign: .inProgress), WatchReplyRun(" ")]
        }
    }

    private static func runs(_ inlines: [MarkdownInline], _ look: WatchReplyRun = WatchReplyRun("")) -> [WatchReplyRun] {
        inlines.flatMap { inline -> [WatchReplyRun] in
            var next = look
            switch inline {
            case .text(let words): next.text = words
            case .softBreak: next.text = "\n"
            case .code(let code):
                next.text = code
                next.isCode = true
            case .strong(let inner):
                next.isBold = true
                return runs(inner, next)
            case .emphasis(let inner):
                next.isItalic = true
                return runs(inner, next)
            case .strikethrough(let inner):
                next.isStruck = true
                return runs(inner, next)
            default: next.text = WatchReplyProjector.plainText([inline])
            }
            return next.text.isEmpty ? [] : [next]
        }
    }

    private static func merged(_ runs: [WatchReplyRun]) -> [WatchReplyRun] {
        runs.reduce(into: []) { result, run in
            if let last = result.last, last.sign == nil, run.looksLike(last) {
                result[result.count - 1].text = last.text + run.text
            } else {
                result.append(run)
            }
        }
    }
}

public extension [WatchReplyRun] {
    var plainText: String { map(\.text).joined() }
}

/// The first lines of a long reply. The rest is behind the card under it.
public struct WatchReplyCut: Sendable, Equatable {
    /// More than this isn't read on a wrist.
    public static let maxLines = 10

    public struct Piece: Sendable, Equatable {
        public var part: WatchReplyPart
        /// `nil`: all of it.
        public var lineLimit: Int?
    }

    public private(set) var pieces: [Piece] = []
    public private(set) var isCut = false

    /// `lineCount` depends on the letters and the width, so the view knows it.
    public init(_ parts: [WatchReplyPart], maxLines: Int = Self.maxLines, lineCount: ([WatchReplyRun]) -> Int) {
        var left = maxLines
        for part in parts {
            guard left > 0 else {
                isCut = true
                return
            }
            guard case .words(let runs) = part else {
                pieces.append(Piece(part: part))
                continue
            }
            let count = lineCount(runs)
            guard count <= left else {
                pieces.append(Piece(part: part, lineLimit: left))
                isCut = true
                return
            }
            pieces.append(Piece(part: part))
            left -= count
        }
    }
}
