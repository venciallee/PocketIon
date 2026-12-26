import Foundation

/// A reply as the Watch gets it: the same words in plain Markdown, names in place of paths and addresses, and a row
/// where something stood that the Watch only names. Read with the parser of the iPhone, so both agree on what is what.
struct WatchReplyProjector {
    struct Reply: Equatable {
        var text = ""
        var rows: [WatchReplyRow] = []
        var isTruncated = false
    }

    /// One block in Markdown. `room` cuts it at a word.
    private struct Piece {
        var text: String
        var isListItem = false
        var row: WatchReplyRow?
    }

    let maxCharacters: Int

    static func reply(from markdown: String, maxCharacters: Int) -> Reply {
        WatchReplyProjector(maxCharacters: maxCharacters).project(AntigravityMarkdownParser.parse(markdown))
    }

    /// Ends after a whole block, or inside one that is longer than all there is room for.
    private func project(_ blocks: [MarkdownBlock]) -> Reply {
        var reply = Reply()
        var count = 0
        var wasListItem = false
        for block in blocks {
            for (index, build) in builders(for: block).enumerated() {
                let left = maxCharacters - count
                var piece = build(nil)
                guard !piece.text.isEmpty else { continue }
                if piece.text.count > left {
                    reply.isTruncated = true
                    // A block that only sticks out a little is left for the iPhone.
                    guard index == 0, count < maxCharacters / 2 else { return reply }
                    piece = build(left)
                    guard !piece.text.isEmpty else { return reply }
                }
                if !reply.text.isEmpty { reply.text += wasListItem && piece.isListItem ? "\n" : "\n\n" }
                reply.text += piece.text
                if let row = piece.row { reply.rows.append(row) }
                if reply.isTruncated { return reply }
                count += piece.text.count
                wasListItem = piece.isListItem
            }
        }
        return reply
    }

    // MARK: - Blocks

    private typealias Builder = (_ room: Int?) -> Piece

    private func builders(for block: MarkdownBlock) -> [Builder] {
        switch block {
        case .heading(_, let level, let inlines):
            return [{ room in Piece(text: line(inlines, room, before: String(repeating: "#", count: level) + " ")) }]
        case .paragraph(_, let inlines):
            return [{ room in Piece(text: line(inlines, room)) }]
        case .listItem(_, let level, let marker, let inlines):
            let before = String(repeating: "    ", count: level) + Self.mark(marker) + " "
            return [{ room in
                Piece(text: line(inlines, room, before: before).replacingOccurrences(of: "\n", with: " "), isListItem: true)
            }]
        case .blockquote(_, let alert, let blocks):
            return quote(blocks, alert: alert)
        case .details(_, let summary, _, _):
            return [{ room in Piece(text: line(summary, room)) }]
        case .frontmatter, .thematicBreak, .footnoteSection:
            return []
        default:
            return Self.row(for: block).map { row in [{ _ in Piece(text: WatchReplyRow.placeholder, row: row) }] } ?? []
        }
    }

    private static func mark(_ marker: MarkdownListMarker) -> String {
        switch marker {
        case .bullet: return "-"
        case .ordered(let number): return "\(number)."
        case .task(let isChecked): return isChecked ? "- [x]" : "- [ ]"
        case .taskInProgress: return "- [/]"
        }
    }

    /// A quote gets quotation marks. A note, a tip or a warning keeps its name.
    private func quote(_ blocks: [MarkdownBlock], alert: MarkdownAlertKind?) -> [Builder] {
        if let alert {
            return [{ room in
                let inner = WatchReplyProjector(maxCharacters: room ?? .max).project(blocks)
                guard !inner.text.isEmpty else { return Piece(text: "") }
                let words = inner.text.replacingOccurrences(of: WatchReplyRow.placeholder, with: "")
                    .split(separator: "\n").map { "> \($0)" }.joined(separator: "\n>\n")
                return Piece(text: "> [!\(alert.rawValue)]\n\(words)")
            }]
        }
        let isWords = blocks.map { block -> Bool in
            if case .paragraph = block { return true }
            return false
        }
        let first = isWords.firstIndex(of: true)
        let last = isWords.lastIndex(of: true)
        return blocks.enumerated().flatMap { index, block -> [Builder] in
            guard case .paragraph(let id, let inlines) = block else { return builders(for: block) }
            var quoted = inlines
            if index == first { quoted.insert(.text("“"), at: 0) }
            if index == last { quoted.append(.text("”")) }
            return builders(for: .paragraph(id: id, inlines: quoted))
        }
    }

    // MARK: - Rows

    private static func row(for block: MarkdownBlock) -> WatchReplyRow? {
        if block.isMermaidDiagram { return WatchReplyRow(kind: .diagram, name: "Mermaid") }
        if block.isSVGDiagram { return WatchReplyRow(kind: .diagram, name: "SVG") }
        switch block {
        case .codeBlock(_, let language, let code):
            let lines = code.trimmingCharacters(in: .newlines).split(separator: "\n", omittingEmptySubsequences: false)
            return WatchReplyRow(kind: .code, name: WatchFileProjector.languageName(language), lineCount: lines.count)
        case .table(_, let headers, _, let rows):
            return WatchReplyRow(kind: .table, columnCount: headers.count, rowCount: rows.count)
        case .mathBlock:
            return WatchReplyRow(kind: .formula, name: "LaTeX")
        case .image(_, let alt, let src, let title):
            return WatchReplyRow(kind: .file, file: WatchFileProjector.picture(src: src, title: title ?? alt))
        case .agentEmbed(_, let src, let title, let kind, _, _):
            return embed(src: src, title: title, kind: kind)
        case .pluginCard(_, _, let title):
            return WatchReplyRow(kind: .plugin, name: title)
        case .credentialCard:
            return WatchReplyRow(kind: .signIn)
        case .carousel(_, let slides):
            return WatchReplyRow(kind: .slides, rowCount: slides.count)
        case .frontmatter, .heading, .paragraph, .listItem, .blockquote, .thematicBreak, .details, .mermaid,
             .footnoteSection:
            return nil
        }
    }

    private static func embed(src: String, title: String?, kind: MarkdownEmbedKind) -> WatchReplyRow {
        switch kind {
        case .htmlWidget: return WatchReplyRow(kind: .widget, name: title)
        case .sidecar: return WatchReplyRow(kind: .panel, name: title)
        case .image, .svg, .video, .audio, .pdf, .document, .markdown, .webURL, .generic:
            return WatchReplyRow(kind: .file, file: WatchFileProjector.card(path: src, title: title))
        }
    }

    // MARK: - Words

    private func line(_ inlines: [MarkdownInline], _ room: Int?, before: String = "") -> String {
        let plain = Self.simplified(inlines)
        let words = room.map { Self.cut(plain, to: max(0, $0 - before.count)) } ?? plain
        let markdown = Self.markdown(words)
        guard markdown.contains(where: { !$0.isWhitespace }) else { return "" }
        return before + markdown
    }

    /// Left are words, code, bold, italic and struck out. Everything else becomes one of these.
    static func simplified(_ inlines: [MarkdownInline]) -> [MarkdownInline] {
        inlines.flatMap { inline -> [MarkdownInline] in
            switch inline {
            case .text(let words): return [.text(WatchNameFormatter.shorteningPaths(in: words))]
            case .softBreak: return [.softBreak]
            case .code(let code): return [.code(WatchNameFormatter.shortName(ofPath: code) ?? code)]
            case .strong(let inner): return [.strong(simplified(inner))]
            case .emphasis(let inner): return [.emphasis(simplified(inner))]
            case .strikethrough(let inner): return [.strikethrough(simplified(inner))]
            case .underline(let inner), .highlight(let inner): return simplified(inner)
            case .superscript(let words), .subscriptText(let words): return [.text(words)]
            case .keyboardKey(let key): return [.code(key)]
            case .inlineMath(let formula): return [.code(formula)]
            case .link(let label, let destination): return link(label, to: destination)
            case .inlineImage(let alt, let src):
                return [.text(alt.isEmpty ? StepDisplayPathFormatter.shortDisplayName(src) : alt)]
            case .footnoteRef: return []
            case .chatMention(let handle, _): return [.text(handle.hasPrefix("@") ? handle : "@\(handle)")]
            }
        }
    }

    /// Its words. A file by its name, a bare address by its site.
    private static func link(_ label: [MarkdownInline], to destination: String) -> [MarkdownInline] {
        let words = plainText(label)
        switch MarkdownLinkKind.detect(from: destination) {
        case .file, .folder:
            guard !words.contains(where: \.isWhitespace) else { return simplified(label) }
            let name = WatchNameFormatter.shortName(ofPath: words) ?? words
            let line = name.contains(":") ? "" : WatchNameFormatter.lineSuffix(of: destination)
            return [.code(name + line)]
        default:
            guard words.contains("://") || words.isEmpty else { return simplified(label) }
            return [.text(StepDisplayPathFormatter.shortHostName(destination))]
        }
    }

    static func plainText(_ inlines: [MarkdownInline]) -> String {
        inlines.map { inline in
            switch inline {
            case .text(let words), .code(let words), .superscript(let words), .subscriptText(let words),
                 .keyboardKey(let words), .inlineMath(let words):
                return words
            case .softBreak: return "\n"
            case .strong(let inner), .emphasis(let inner), .strikethrough(let inner), .underline(let inner),
                 .highlight(let inner), .link(let inner, _):
                return plainText(inner)
            case .inlineImage(let alt, _): return alt
            case .footnoteRef: return ""
            case .chatMention(let handle, _): return handle
            }
        }.joined()
    }

    /// The first `count` characters with every mark still closed, and "…" at the end.
    static func cut(_ inlines: [MarkdownInline], to count: Int) -> [MarkdownInline] {
        var left = max(1, count - 1)
        var isCut = false
        func taking(_ inlines: [MarkdownInline]) -> [MarkdownInline] {
            var kept: [MarkdownInline] = []
            for inline in inlines {
                guard !isCut else { break }
                switch inline {
                case .text(let words):
                    guard words.count > left else {
                        left -= words.count
                        kept.append(inline)
                        continue
                    }
                    isCut = true
                    kept.append(.text(WatchNameFormatter.prefix(of: words, characters: left) + "…"))
                case .code(let code):
                    guard code.count + 2 <= left else {
                        isCut = true
                        kept.append(.text("…"))
                        break
                    }
                    left -= code.count + 2
                    kept.append(inline)
                case .softBreak:
                    left -= 1
                    kept.append(inline)
                case .strong(let inner):
                    left -= 4
                    kept.append(.strong(taking(inner)))
                case .emphasis(let inner):
                    left -= 2
                    kept.append(.emphasis(taking(inner)))
                case .strikethrough(let inner):
                    left -= 4
                    kept.append(.strikethrough(taking(inner)))
                default:
                    kept.append(inline)
                }
            }
            return kept
        }
        return taking(inlines)
    }

    // MARK: - Back to Markdown

    static func markdown(_ inlines: [MarkdownInline]) -> String {
        let plain = joined(inlines, escaping: false)
        guard joined(merged(AntigravityMarkdownParser.parseInlines(plain)), escaping: false) != plain
            || merged(AntigravityMarkdownParser.parseInlines(plain)) != merged(inlines) else { return plain }
        return joined(inlines, escaping: true)
    }

    private static func joined(_ inlines: [MarkdownInline], escaping: Bool) -> String {
        inlines.map { inline in
            switch inline {
            case .text(let words): return escaping ? escaped(words) : words
            case .softBreak: return "\n"
            case .code(let code):
                let fence = code.contains("`") ? "``" : "`"
                return code.contains("`") ? "\(fence) \(code) \(fence)" : "\(fence)\(code)\(fence)"
            case .strong(let inner): return "**\(joined(inner, escaping: escaping))**"
            case .emphasis(let inner): return "*\(joined(inner, escaping: escaping))*"
            case .strikethrough(let inner): return "~~\(joined(inner, escaping: escaping))~~"
            default: return plainText([inline])
            }
        }.joined()
    }

    private static let marks: Set<Character> = ["\\", "`", "*", "_", "[", "]", "<", ">", "~", "=", "$", "^", "&", "!", "@", ":"]

    private static func escaped(_ words: String) -> String {
        words.reduce(into: "") { text, character in
            if marks.contains(character) { text.append("\\") }
            text.append(character)
        }
    }

    /// Neighbouring words as one, the way the parser gives them.
    private static func merged(_ inlines: [MarkdownInline]) -> [MarkdownInline] {
        inlines.reduce(into: []) { result, inline in
            switch inline {
            case .text(let words):
                if case .text(let before)? = result.last {
                    result[result.count - 1] = .text(before + words)
                } else if !words.isEmpty {
                    result.append(inline)
                }
            case .strong(let inner): result.append(.strong(merged(inner)))
            case .emphasis(let inner): result.append(.emphasis(merged(inner)))
            case .strikethrough(let inner): result.append(.strikethrough(merged(inner)))
            default: result.append(inline)
            }
        }
    }
}
