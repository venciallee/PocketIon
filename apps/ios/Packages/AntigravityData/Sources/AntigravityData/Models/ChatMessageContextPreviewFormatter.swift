import Foundation

/// Pure-Swift formatter & eligibility helper for iOS `.contextMenu` message previews.
///
/// Produces a concise, bounded, human-readable excerpt from assistant Markdown or user
/// prompt steps so long-pressing a chat message lifts a crisp opaque card instead of a
/// transparent, full-height cell that overlaps the navigation bar and blurred messages.
///
/// Extension-safe: Foundation-only, zero UIKit/SwiftUI imports.
public enum ChatMessageContextPreviewFormatter {
    public static let defaultAssistantMaxCharacters: Int = 420
    public static let defaultAssistantMaxLines: Int = 9
    public static let defaultUserMaxCharacters: Int = 280
    public static let defaultUserMaxLines: Int = 6
    private static let maxScanCharacters: Int = 2400

    /// Returns `true` when `step` exposes at least one action in the chat timeline `.contextMenu`.
    public static func hasContextMenuActions(
        for step: CascadeStep,
        isRevertible: Bool
    ) -> Bool {
        switch step.type {
        case .userInput:
            let hasText = !(step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            return hasText || isRevertible
        case .plannerResponse, .notifyUser, .generateImage:
            return !(step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        default:
            return false
        }
    }

    /// Returns `true` when `step.type` is a conversational message type eligible for cell-level `.contextMenu`.
    /// Checking by immutable `step.type` avoids structural view-identity churn while streaming tokens arrive.
    public static func isConversationalContextMenuStepType(_ type: CortexStepType) -> Bool {
        switch type {
        case .userInput, .plannerResponse, .notifyUser, .generateImage:
            return true
        default:
            return false
        }
    }

    /// Formats assistant Markdown prose into a clean, bounded excerpt suitable for a context menu preview card.
    public static func assistantExcerpt(
        from rawMarkdown: String,
        maxCharacters: Int = defaultAssistantMaxCharacters,
        maxLines: Int = defaultAssistantMaxLines
    ) -> String {
        let trimmed = rawMarkdown.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }

        let scanLimit = max(maxScanCharacters, maxCharacters * 4)
        let scannedWasClipped = trimmed.count > scanLimit
        var working = scannedWasClipped ? String(trimmed.prefix(scanLimit)) : trimmed
        working = working
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
        working = stripAgentEmbedTags(from: working)

        let rawLines = working.split(separator: "\n", omittingEmptySubsequences: false)
        var cleanedLines: [String] = []
        cleanedLines.reserveCapacity(min(rawLines.count, maxLines + 2))
        var wasTruncated = scannedWasClipped
        var consecutiveBlankLines = 0

        for rawLine in rawLines {
            let lineStr = String(rawLine)
            let strippedWhitespace = lineStr.trimmingCharacters(in: .whitespaces)

            // Skip fenced code delimiters (``` or ~~~) and horizontal rules (---, ***, ___).
            if isFenceDelimiter(strippedWhitespace) || isHorizontalRule(strippedWhitespace) {
                continue
            }

            if strippedWhitespace.isEmpty {
                if !cleanedLines.isEmpty && consecutiveBlankLines == 0 {
                    cleanedLines.append("")
                    consecutiveBlankLines = 1
                }
                continue
            }

            let normalizedLine = normalizeMarkdownLine(lineStr)
            guard !normalizedLine.isEmpty else { continue }

            consecutiveBlankLines = 0
            if cleanedLines.count >= maxLines {
                wasTruncated = true
                break
            }
            cleanedLines.append(normalizedLine)
        }

        while cleanedLines.last?.isEmpty == true {
            cleanedLines.removeLast()
        }

        let joined = cleanedLines.joined(separator: "\n")
        return clampExcerpt(joined, maxCharacters: maxCharacters, alreadyTruncated: wasTruncated)
    }

    /// Formats a user message step into a clean, bounded excerpt for a user-bubble context menu preview.
    public static func userExcerpt(
        promptText: String?,
        contextChips: [String] = [],
        userInputItems: [UserInputItem] = [],
        attachmentCount: Int = 0,
        isChinese: Bool = false,
        known: KnownCommands = .builtIn,
        maxCharacters: Int = defaultUserMaxCharacters,
        maxLines: Int = defaultUserMaxLines
    ) -> String {
        let rawTrimmed = promptText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let resolvedText: String = {
            if !rawTrimmed.isEmpty || !userInputItems.isEmpty {
                let longSplit = LongText.split(
                    promptText: rawTrimmed.isEmpty ? nil : rawTrimmed,
                    userInputItems: userInputItems
                )
                if longSplit.hasCards {
                    let typed = longSplit.bubblePromptText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    if !typed.isEmpty {
                        return typed
                    }
                    if let firstCard = longSplit.cards.first {
                        return "\(firstCard.title)\n\(firstCard.size.subtitle(isChinese: isChinese))"
                    }
                }
                let parsed = UserPromptCapsuleParser.parse(
                    promptText: rawTrimmed.isEmpty ? nil : rawTrimmed,
                    attachedMentions: contextChips,
                    userInputItems: userInputItems,
                    known: known
                )
                let candidate = parsed.hasInlineCapsules ? parsed.accessibilityText : rawTrimmed
                let cleaned = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
                if !cleaned.isEmpty {
                    return cleaned
                }
            }
            if attachmentCount == 1 {
                return isChinese ? "1 个附件" : "1 attachment"
            }
            if attachmentCount > 1 {
                return isChinese ? "\(attachmentCount) 个附件" : "\(attachmentCount) attachments"
            }
            return ""
        }()

        guard !resolvedText.isEmpty else { return "" }

        let normalized = resolvedText
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
        let rawLines = normalized.split(separator: "\n", omittingEmptySubsequences: false)
        var lines: [String] = []
        lines.reserveCapacity(min(rawLines.count, maxLines))
        var truncated = false
        var previousWasBlank = false

        for rawLine in rawLines {
            let trimmedLine = rawLine.trimmingCharacters(in: .whitespaces)
            if trimmedLine.isEmpty {
                if !lines.isEmpty && !previousWasBlank {
                    lines.append("")
                    previousWasBlank = true
                }
                continue
            }
            previousWasBlank = false
            if lines.count >= maxLines {
                truncated = true
                break
            }
            lines.append(trimmedLine)
        }

        while lines.last?.isEmpty == true {
            lines.removeLast()
        }

        return clampExcerpt(
            lines.joined(separator: "\n"),
            maxCharacters: maxCharacters,
            alreadyTruncated: truncated
        )
    }

    // MARK: - Helpers

    private static func stripAgentEmbedTags(from text: String) -> String {
        guard text.contains("<agent-embed") else { return text }
        var result = text
        if let pairedRegex = try? NSRegularExpression(
            pattern: "<agent-embed\\b[^>]*>[\\s\\S]*?</agent-embed>",
            options: [.caseInsensitive]
        ) {
            let range = NSRange(result.startIndex..<result.endIndex, in: result)
            result = pairedRegex.stringByReplacingMatches(in: result, range: range, withTemplate: "")
        }
        if let selfClosingRegex = try? NSRegularExpression(
            pattern: "<agent-embed\\b[^>]*/>",
            options: [.caseInsensitive]
        ) {
            let range = NSRange(result.startIndex..<result.endIndex, in: result)
            result = selfClosingRegex.stringByReplacingMatches(in: result, range: range, withTemplate: "")
        }
        return result
    }

    private static func isFenceDelimiter(_ trimmedLine: String) -> Bool {
        trimmedLine.hasPrefix("```") || trimmedLine.hasPrefix("~~~")
    }

    private static func isHorizontalRule(_ trimmedLine: String) -> Bool {
        let compact = trimmedLine.replacingOccurrences(of: " ", with: "")
        guard compact.count >= 3 else { return false }
        return compact.allSatisfy { $0 == "-" }
            || compact.allSatisfy { $0 == "*" }
            || compact.allSatisfy { $0 == "_" }
    }

    private static func normalizeMarkdownLine(_ line: String) -> String {
        let leadingSpaces = line.prefix(while: { $0 == " " || $0 == "\t" })
        let indentWidth = leadingSpaces.reduce(0) { $0 + ($1 == "\t" ? 4 : 1) }
        var body = String(line.dropFirst(leadingSpaces.count))

        // Strip blockquote prefixes (`> `).
        while body.hasPrefix(">") {
            body.removeFirst()
            if body.hasPrefix(" ") {
                body.removeFirst()
            }
        }

        // Strip ATX heading prefixes (`# ` .. `###### `).
        var hashCount = 0
        for ch in body {
            if ch == "#" { hashCount += 1 } else { break }
        }
        if (1...6).contains(hashCount),
           body.count > hashCount,
           body[body.index(body.startIndex, offsetBy: hashCount)] == " " {
            body = String(body.dropFirst(hashCount + 1))
        }

        // Convert unordered list bullets into clean glyphs (`•` / nested `◦`).
        var prefix = ""
        if body.hasPrefix("- ") || body.hasPrefix("* ") || body.hasPrefix("+ ") {
            body = String(body.dropFirst(2))
            prefix = indentWidth >= 2 ? "  ◦ " : "• "
        }

        body = stripInlineMarkdownSyntax(body)
            .trimmingCharacters(in: .whitespaces)
        guard !body.isEmpty else { return "" }
        return prefix + body
    }

    private static func stripInlineMarkdownSyntax(_ text: String) -> String {
        var result = text

        // Replace Markdown images `![alt](url)` with `alt` and links `[label](url)` with `label`.
        result = replaceMarkdownLinks(in: result)

        // Strip paired formatting markers (`**`, `__`, `~~`, inline code backticks).
        for marker in ["**", "__", "~~", "`"] {
            if result.contains(marker) {
                result = result.replacingOccurrences(of: marker, with: "")
            }
        }

        return result
    }

    private static func replaceMarkdownLinks(in text: String) -> String {
        guard text.contains("[") && text.contains("](") else { return text }
        var output = ""
        output.reserveCapacity(text.count)
        var index = text.startIndex

        while index < text.endIndex {
            let isImage = text[index] == "!"
            let bracketStart: String.Index
            if isImage {
                let next = text.index(after: index)
                if next < text.endIndex && text[next] == "[" {
                    bracketStart = next
                } else {
                    output.append(text[index])
                    index = next
                    continue
                }
            } else if text[index] == "[" {
                bracketStart = index
            } else {
                output.append(text[index])
                index = text.index(after: index)
                continue
            }

            let labelStart = text.index(after: bracketStart)
            if let bracketEnd = text[labelStart...].firstIndex(of: "]") {
                let afterBracket = text.index(after: bracketEnd)
                if afterBracket < text.endIndex && text[afterBracket] == "(" {
                    let urlStart = text.index(after: afterBracket)
                    if let parenEnd = text[urlStart...].firstIndex(of: ")") {
                        let label = text[labelStart..<bracketEnd]
                        output.append(contentsOf: label)
                        index = text.index(after: parenEnd)
                        continue
                    }
                }
            }

            output.append(text[index])
            index = text.index(after: index)
        }

        return output
    }

    private static func clampExcerpt(
        _ text: String,
        maxCharacters: Int,
        alreadyTruncated: Bool
    ) -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }

        if trimmed.count > maxCharacters {
            let prefix = String(trimmed.prefix(maxCharacters))
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return prefix.hasSuffix("…") ? prefix : prefix + "…"
        }

        if alreadyTruncated {
            return trimmed.hasSuffix("…") ? trimmed : trimmed + "…"
        }

        return trimmed
    }
}
