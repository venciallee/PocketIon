import Foundation

/// Semantic category for all 29 `exa.codeium_common_pb.ContextScopeItem` `oneof scope_item` cases
/// (plus structured sub-forms of `text_block` and `slash_command`), forward-compatible via
/// `ResilientStringEnum`. Mirrors `dev.antigravity.shared.model.ContextScopeKind`.
public enum ContextScopeKind: String, ResilientStringEnum, Hashable {
    case file
    case directory
    case repository
    case codeContext
    case cciWithSubrange
    case repositoryPath
    case slack
    case github
    case fileLineRange
    case textBlock
    case quote
    case sideQuestion
    case codeBlock
    case mcpApp
    case jira
    case googleDrive
    case consoleLog
    case domElement
    case recipe
    case knowledge
    case rule
    case mcpResource
    case browserPage
    case browserCodeBlock
    case browserText
    case conversation
    case userActivity
    case terminal
    case mcpPrompt
    case slashCommand
    case skill
    case dynamicContext
    case link
    case plugin
    case unknown

    public static var unknownFallback: ContextScopeKind { .unknown }

    /// Parses either Swift camelCase raw values or Kotlin `ContextScopeKind.name` SCREAMING_SNAKE_CASE.
    public static func fromWireName(_ raw: String) -> ContextScopeKind {
        if let direct = ContextScopeKind(rawValue: raw) { return direct }
        switch raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
        case "FILE": return .file
        case "DIRECTORY": return .directory
        case "REPOSITORY": return .repository
        case "CODE_CONTEXT": return .codeContext
        case "CCI_WITH_SUBRANGE": return .cciWithSubrange
        case "REPOSITORY_PATH": return .repositoryPath
        case "SLACK": return .slack
        case "GITHUB": return .github
        case "FILE_LINE_RANGE": return .fileLineRange
        case "TEXT_BLOCK": return .textBlock
        case "QUOTE": return .quote
        case "SIDE_QUESTION": return .sideQuestion
        case "CODE_BLOCK": return .codeBlock
        case "MCP_APP": return .mcpApp
        case "JIRA": return .jira
        case "GOOGLE_DRIVE": return .googleDrive
        case "CONSOLE_LOG": return .consoleLog
        case "DOM_ELEMENT": return .domElement
        case "RECIPE": return .recipe
        case "KNOWLEDGE": return .knowledge
        case "RULE": return .rule
        case "MCP_RESOURCE": return .mcpResource
        case "BROWSER_PAGE": return .browserPage
        case "BROWSER_CODE_BLOCK": return .browserCodeBlock
        case "BROWSER_TEXT": return .browserText
        case "CONVERSATION": return .conversation
        case "USER_ACTIVITY": return .userActivity
        case "TERMINAL": return .terminal
        case "MCP_PROMPT": return .mcpPrompt
        case "SLASH_COMMAND": return .slashCommand
        case "SKILL": return .skill
        case "DYNAMIC_CONTEXT": return .dynamicContext
        case "LINK": return .link
        case "PLUGIN": return .plugin
        default: return .unknown
        }
    }

    public var promptCapsuleKind: PromptCapsuleKind {
        switch self {
        case .file, .fileLineRange: return .file
        case .directory, .repositoryPath: return .folder
        case .repository: return .repository
        case .codeContext, .cciWithSubrange, .codeBlock, .domElement, .browserCodeBlock: return .code
        case .quote, .textBlock, .browserText: return .quote
        case .conversation, .sideQuestion: return .conversation
        case .rule: return .rule
        case .terminal: return .terminal
        case .consoleLog: return .console
        case .browserPage: return .browser
        case .googleDrive: return .googleDrive
        case .link, .github, .jira, .slack: return .link
        case .knowledge, .recipe: return .knowledge
        case .plugin: return .plugin
        case .mcpResource, .mcpApp, .mcpPrompt: return .mcp
        case .userActivity: return .activity
        case .slashCommand: return .slashCommand
        case .skill: return .skill
        case .dynamicContext: return .dynamicContext
        case .unknown: return .mention
        }
    }
}

/// Ordered inline chunk from `CortexStepUserInput.items` (`repeated TextOrScopeItem`).
/// Either a plain text run (`scopeKind == nil`) or a typed `ContextScopeItem` reference
/// (`scopeKind != nil`). Mirrors `dev.antigravity.shared.model.UserInputItem`.
public struct UserInputItem: Codable, Sendable, Equatable, Hashable {
    public let text: String?
    public let scopeKind: ContextScopeKind?
    public let label: String?
    public let targetUri: String?
    public let secondaryLabel: String?

    public init(
        text: String? = nil,
        scopeKind: ContextScopeKind? = nil,
        label: String? = nil,
        targetUri: String? = nil,
        secondaryLabel: String? = nil
    ) {
        self.text = text
        self.scopeKind = scopeKind
        self.label = label
        self.targetUri = targetUri
        self.secondaryLabel = secondaryLabel
    }

    public static func text(_ value: String) -> UserInputItem {
        UserInputItem(text: value)
    }

    public static func scope(
        _ kind: ContextScopeKind,
        label: String,
        targetUri: String? = nil,
        secondaryLabel: String? = nil
    ) -> UserInputItem {
        let cleanUri = targetUri?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanSecondary = secondaryLabel?.trimmingCharacters(in: .whitespacesAndNewlines)
        return UserInputItem(
            scopeKind: kind,
            label: label,
            targetUri: (cleanUri?.isEmpty == false) ? cleanUri : nil,
            secondaryLabel: (cleanSecondary?.isEmpty == false) ? cleanSecondary : nil
        )
    }

    public var isText: Bool { scopeKind == nil }
    public var isScopeItem: Bool { scopeKind != nil }

    public var plainText: String {
        if isText { return text ?? "" }
        if let kind = scopeKind?.promptCapsuleKind,
           (kind == .link || kind == .browser || kind == .googleDrive),
           let raw = targetUri?.trimmingCharacters(in: .whitespacesAndNewlines),
           !raw.isEmpty {
            let lower = raw.lowercased()
            if lower.hasPrefix("https://") || lower.hasPrefix("http://") {
                return raw
            }
        }
        let clean = (label ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return "" }
        return scopeKind == .slashCommand ? clean : "@\(clean)"
    }

    public func toPromptCapsule() -> PromptCapsule? {
        guard let kind = scopeKind else { return nil }
        let capsuleKind = kind.promptCapsuleKind
        let primary = (label ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let fallback = (secondaryLabel ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let display = primary.isEmpty ? fallback : primary
        guard !display.isEmpty else { return nil }
        let normalizedLabel = (capsuleKind == .slashCommand && !display.hasPrefix("/"))
            ? "/\(display)"
            : display
        let cleanUri = targetUri?.trimmingCharacters(in: .whitespacesAndNewlines)
        let nonEmptyUri = (cleanUri?.isEmpty == false) ? cleanUri : nil
        return PromptCapsule(
            kind: capsuleKind,
            label: normalizedLabel,
            rawToken: nonEmptyUri ?? normalizedLabel,
            targetUri: nonEmptyUri,
            scopeKind: kind
        )
    }
}

/// Semantic category for `/` slash command and `@` context mention capsules rendered inside
/// user prompt bubbles and the composer strip.
/// Mirrors `dev.antigravity.shared.model.PromptCapsuleKind`.
public enum PromptCapsuleKind: String, ResilientStringEnum, Hashable {
    case slashCommand
    case skill
    case conversation
    case file
    case folder
    case repository
    case code
    case quote
    case rule
    case plugin
    case mcp
    case terminal
    case console
    case browser
    case googleDrive
    case link
    case knowledge
    case activity
    case dynamicContext
    case mention

    public static var unknownFallback: PromptCapsuleKind { .mention }

    /// SF Symbol name representing this capsule's semantic kind.
    public var sfSymbolName: String? {
        switch self {
        case .slashCommand: return nil
        case .skill: return "sparkles"
        case .conversation: return "bubble.left"
        case .file: return "doc.text"
        case .folder: return "folder"
        case .repository: return "shippingbox"
        case .code: return "chevron.left.forwardslash.chevron.right"
        case .quote: return "quote.opening"
        case .rule: return "book.closed"
        case .plugin: return "puzzlepiece.extension"
        case .mcp: return "wrench.and.screwdriver"
        case .terminal: return "terminal"
        case .console: return "terminal"
        case .browser: return "globe"
        case .googleDrive: return "externaldrive"
        case .link: return "link"
        case .knowledge: return "doc.richtext"
        case .activity: return "point.topleft.down.to.point.bottomright.curvepath"
        case .dynamicContext: return "sparkles"
        case .mention: return "at"
        }
    }
}

/// Single parsed `/` command or `@` context capsule.
public struct PromptCapsule: Codable, Sendable, Equatable, Hashable {
    public let kind: PromptCapsuleKind
    public let label: String
    public let rawToken: String
    public let targetUri: String?
    public let scopeKind: ContextScopeKind?

    public init(
        kind: PromptCapsuleKind,
        label: String,
        rawToken: String? = nil,
        targetUri: String? = nil,
        scopeKind: ContextScopeKind? = nil
    ) {
        self.kind = kind
        self.label = label
        self.rawToken = rawToken ?? label
        self.targetUri = targetUri
        self.scopeKind = scopeKind
    }

    /// What stands in front of the name. It is the same before and after the computer has the message.
    public var glyph: PromptCapsuleGlyph {
        switch kind {
        case .skill: return .skill
        case .plugin: return .plugin
        case .browser: return .browser
        case .file, .folder: return .file
        case .slashCommand: return commandGlyph
        default: return .other
        }
    }

    /// A name nobody knows may be a workflow or a prompt of a server, so only what is known as a skill looks like one.
    private var commandGlyph: PromptCapsuleGlyph {
        let name = label.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        switch name.hasPrefix("/") ? String(name.dropFirst()) : name {
        case "automation": return .automation
        case "browser": return .browser
        default: return KnownCommands.builtIn.isSkill(name) ? .skill : .command
        }
    }

    /// The web URL string this capsule opens when tapped, if `targetUri` is an `http://` or `https://` address.
    public var webURLString: String? {
        guard let raw = targetUri?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let lower = raw.lowercased()
        guard lower.hasPrefix("https://") || lower.hasPrefix("http://") else { return nil }
        return raw
    }

    /// Parsed `URL` for `webURLString`, if valid.
    public var webURL: URL? {
        webURLString.flatMap(URL.init(string:))
    }

    /// Keeps what stands before and behind it on the same line.
    public static let wordJoiner = "\u{2060}"

    /// The name for the middle of a sentence. It is one word, so no line ends behind a `-` or a `/` in it.
    public var unbrokenLabel: String {
        label.replacingOccurrences(of: "-", with: "-\(Self.wordJoiner)")
            .replacingOccurrences(of: "/", with: "/\(Self.wordJoiner)")
    }

    /// What is read aloud: the name, then what it is.
    public func spokenName(_ language: AppLanguage) -> String {
        switch kind {
        case .slashCommand:
            return glyph == .skill ? PocketIonWords.skill(label, language) : PocketIonWords.command(label, language)
        case .skill: return PocketIonWords.skill(label, language)
        case .plugin: return PocketIonWords.plugin(label, language)
        case .file: return PocketIonWords.file(label, language)
        case .folder: return PocketIonWords.folder(label, language)
        default: return label
        }
    }

    /// The chip of a command that was picked for the whole message, nil without one.
    public static func ofCommand(_ command: String?, known: KnownCommands = .builtIn) -> PromptCapsule? {
        let trimmed = (command ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let name = trimmed.hasPrefix("/") ? String(trimmed.dropFirst()) : trimmed
        return name.isEmpty ? nil : called("/\(name)", known: known)
    }

    /// The `/name` in `token`. A skill goes by its name alone, as it does when the computer sends the message back.
    internal static func called(_ token: String, known: KnownCommands) -> PromptCapsule {
        guard known.isSkill(token) else { return PromptCapsule(kind: .slashCommand, label: token, rawToken: token) }
        let name = token.hasPrefix("/") ? String(token.dropFirst()) : token
        return PromptCapsule(kind: .skill, label: name, rawToken: token)
    }

    /// What goes out when `command` was picked for the whole message and `text` was typed.
    public static func messageOf(_ command: String?, text: String) -> String {
        let picked = (command ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if picked.isEmpty || text.lowercased().hasPrefix(picked.lowercased()) { return text }
        return text.isEmpty ? picked : "\(picked) \(text)"
    }
}

/// The glyph in front of a chip's name, the only thing on it that has a colour.
/// Mirrors `dev.antigravity.shared.model.PromptCapsuleGlyph`.
public enum PromptCapsuleGlyph: Sendable, CaseIterable {
    /// A clock, violet.
    case automation
    /// A sparkle, cyan.
    case skill
    /// A puzzle piece, cyan.
    case plugin
    /// A globe, green.
    case browser
    /// A terminal in ink.
    case command
    /// The icon of the file or folder in its own colours.
    case file
    /// The icon of its kind, grey.
    case other
}

/// Inline run inside a parsed user prompt bubble.
public enum UserPromptInlineSegment: Sendable, Equatable {
    case text(String)
    case capsule(PromptCapsule)
}

/// Result of parsing a user prompt's raw text and `attachedMentions` into inline capsule segments
/// plus deduplicated remaining attachment chips.
public struct ParsedUserPrompt: Sendable, Equatable {
    public let segments: [UserPromptInlineSegment]
    public let remainingChips: [PromptCapsule]

    public init(segments: [UserPromptInlineSegment], remainingChips: [PromptCapsule]) {
        self.segments = segments
        self.remainingChips = remainingChips
    }

    public var hasInlineCapsules: Bool {
        segments.contains {
            if case .capsule = $0 { return true }
            return false
        }
    }

    public var hasWebLinks: Bool {
        segments.contains {
            if case .capsule(let capsule) = $0 { return capsule.webURL != nil }
            return false
        }
    }

    /// The message as it is shown.
    public var accessibilityText: String { joined(\.label) }

    /// The message as it can be sent again: `/name` calls a command or a skill, web links keep their URL, and `@name` stands for anything else.
    public var copyText: String {
        joined { capsule in
            switch capsule.kind {
            case .slashCommand: return capsule.label
            case .skill: return capsule.label.hasPrefix("/") ? capsule.label : "/\(capsule.label)"
            case .link, .browser, .googleDrive: return capsule.webURLString ?? "@\(capsule.label)"
            default: return "@\(capsule.label)"
            }
        }
    }

    private func joined(_ name: (PromptCapsule) -> String) -> String {
        segments.map { segment in
            switch segment {
            case .text(let words): return words
            case .capsule(let capsule): return name(capsule)
            }
        }.joined()
    }
}

/// Linear-time parser (1:1 parity with KMP `UserPromptCapsuleParser`) that turns structured
/// `CortexStepUserInput.items` (or fallback leading `/command` tokens and inline `@[kind:"label"]`
/// / `@mention` references) into structured inline capsules while deduplicating `attachedMentions`.
public enum UserPromptCapsuleParser {

    private static let explicitPrefixes: [(String, PromptCapsuleKind)] = [
        ("@conversation:", .conversation),
        ("@rule:", .rule),
        ("@file:", .file),
        ("@folder:", .folder),
        ("@dir:", .folder),
        ("@directory:", .folder),
        ("@repo:", .repository),
        ("@repository:", .repository),
        ("@plugin:", .plugin),
        ("@mcp:", .mcp),
        ("@terminal:", .terminal),
        ("@console:", .console),
        ("@skill:", .skill),
        ("@workflow:", .knowledge),
        ("@knowledge:", .knowledge),
        ("@drive:", .googleDrive),
        ("@link:", .link),
        ("@browser:", .browser),
        ("@quote:", .quote),
        ("@code:", .code),
    ]

    private struct ParseCacheKey: Hashable, Sendable {
        let promptText: String
        let attachedMentions: [String]
        let userInputItems: [UserInputItem]
        let known: KnownCommands
    }

    private final class ParseCache: @unchecked Sendable {
        private let lock = NSLock()
        private var entries: [ParseCacheKey: ParsedUserPrompt] = [:]
        private let maxEntries = 256

        func get(_ key: ParseCacheKey) -> ParsedUserPrompt? {
            lock.lock()
            defer { lock.unlock() }
            return entries[key]
        }

        func set(_ value: ParsedUserPrompt, for key: ParseCacheKey) {
            lock.lock()
            defer { lock.unlock() }
            if entries.count >= maxEntries {
                entries.removeAll(keepingCapacity: true)
            }
            entries[key] = value
        }
    }

    private static let parseCache = ParseCache()

    /// Fast O(N) byte/code-unit scan avoiding `Array<Character>` allocation when a plain prompt has
    /// neither a `/` at its start or behind a blank nor any `@`.
    private static func mayContainInlineCapsuleSyntax(_ text: String) -> Bool {
        if let result = text.utf8.withContiguousStorageIfAvailable({ mayContainInlineCapsuleSyntax(units: $0) }) {
            return result
        }
        return mayContainInlineCapsuleSyntax(units: text.utf16)
    }

    private static func mayContainInlineCapsuleSyntax<Units: Sequence>(units: Units) -> Bool
    where Units.Element: BinaryInteger {
        var isAfterBlank = true
        for unit in units {
            if unit == 0x40 || (unit == 0x2F && isAfterBlank) { return true } // '@', '/'
            // Outside ASCII it may be a blank as well, the parser looks more closely.
            isAfterBlank = unit <= 0x20 || unit >= 0x80
        }
        return false
    }

    /// `known` tells a skill from a command, and a command further on in the message from a path.
    public static func parse(
        promptText: String?,
        attachedMentions: [String] = [],
        userInputItems: [UserInputItem] = [],
        known: KnownCommands = .builtIn
    ) -> ParsedUserPrompt {
        let text = promptText ?? ""
        if userInputItems.isEmpty && text.isEmpty && attachedMentions.isEmpty {
            return ParsedUserPrompt(segments: [], remainingChips: [])
        }
        if userInputItems.isEmpty && attachedMentions.isEmpty && !mayContainInlineCapsuleSyntax(text) {
            return ParsedUserPrompt(segments: [.text(text)], remainingChips: [])
        }
        let cacheKey = ParseCacheKey(
            promptText: text,
            attachedMentions: attachedMentions,
            userInputItems: userInputItems,
            known: known
        )
        if let cached = parseCache.get(cacheKey) {
            return cached
        }
        let parsed = userInputItems.isEmpty
            ? parseUncached(text: text, attachedMentions: attachedMentions, known: known)
            : parseFromStructuredItems(items: userInputItems, attachedMentions: attachedMentions, known: known)
        parseCache.set(parsed, for: cacheKey)
        return parsed
    }

    private static func parseFromStructuredItems(
        items: [UserInputItem],
        attachedMentions: [String],
        known: KnownCommands
    ) -> ParsedUserPrompt {
        var segments: [UserPromptInlineSegment] = []
        var consumedKeys = Set<String>()

        func recordConsumed(_ capsule: PromptCapsule) {
            consumedKeys.formUnion(normalizationKeys(capsule.rawToken))
            consumedKeys.formUnion(normalizationKeys(capsule.label))
            if let uri = capsule.targetUri {
                consumedKeys.formUnion(normalizationKeys(uri))
            }
        }

        var atStartBeforeAnyCapsule = true
        for item in items {
            if item.isScopeItem {
                guard let sent = item.toPromptCapsule() else { continue }
                let isSkill = sent.kind == .slashCommand && known.isSkill(sent.label)
                let capsule = isSkill ? PromptCapsule.called(sent.label, known: known) : sent
                segments.append(.capsule(capsule))
                recordConsumed(capsule)
                atStartBeforeAnyCapsule = false
            } else {
                let chunk = item.text ?? ""
                guard !chunk.isEmpty else { continue }
                if atStartBeforeAnyCapsule && mayContainInlineCapsuleSyntax(chunk) {
                    let sub = parseUncached(text: chunk, attachedMentions: [], known: known)
                    for seg in sub.segments {
                        switch seg {
                        case .text(let s):
                            appendTextSegment(&segments, s)
                        case .capsule(let c):
                            segments.append(.capsule(c))
                            recordConsumed(c)
                            atStartBeforeAnyCapsule = false
                        }
                    }
                    if chunk.contains(where: { !$0.isWhitespace }) {
                        atStartBeforeAnyCapsule = false
                    }
                } else {
                    appendTextSegment(&segments, chunk)
                    if chunk.contains(where: { !$0.isWhitespace }) {
                        atStartBeforeAnyCapsule = false
                    }
                }
            }
        }

        let remainingChips = deduplicateRemainingChips(attachedMentions: attachedMentions, consumedKeys: consumedKeys)
        return ParsedUserPrompt(segments: segments, remainingChips: remainingChips)
    }

    private static func parseUncached(
        text: String,
        attachedMentions: [String],
        known: KnownCommands
    ) -> ParsedUserPrompt {
        var consumedKeys = Set<String>()

        func recordConsumed(_ capsule: PromptCapsule) {
            consumedKeys.formUnion(normalizationKeys(capsule.rawToken))
            consumedKeys.formUnion(normalizationKeys(capsule.label))
            if let uri = capsule.targetUri {
                consumedKeys.formUnion(normalizationKeys(uri))
            }
        }

        var segments: [UserPromptInlineSegment] = []
        if !text.isEmpty {
            let chars = Array(text)
            let len = chars.count
            var idx = 0
            while idx < len && (chars[idx] == " " || chars[idx] == "\t") {
                idx += 1
            }
            let leadingWs = idx > 0 ? String(chars[0..<idx]) : ""
            var consumedAnySlash = false

            // 1. Parse leading /command (or composable chain `/plan /grill-me ...`)
            var scan = idx
            while scan < len && chars[scan] == "/" {
                let tokenEnd = findWhitespaceEnd(chars, from: scan)
                let token = String(chars[scan..<tokenEnd])
                if !isValidSlashCommandToken(token) {
                    break
                }
                if !consumedAnySlash && !leadingWs.isEmpty {
                    appendTextSegment(&segments, leadingWs)
                }
                consumedAnySlash = true
                let capsule = PromptCapsule.called(token, known: known)
                segments.append(.capsule(capsule))
                recordConsumed(capsule)
                scan = tokenEnd

                var wsEnd = scan
                while wsEnd < len && (chars[wsEnd] == " " || chars[wsEnd] == "\t") {
                    wsEnd += 1
                }
                if wsEnd > scan && wsEnd < len && chars[wsEnd] == "/" {
                    let nextEnd = findWhitespaceEnd(chars, from: wsEnd)
                    let nextToken = String(chars[wsEnd..<nextEnd])
                    if isValidSlashCommandToken(nextToken) {
                        appendTextSegment(&segments, String(chars[scan..<wsEnd]))
                        scan = wsEnd
                        continue
                    }
                }
                break
            }

            let bodyStart = consumedAnySlash ? scan : 0

            // Prepare known attached mention candidates (longest first)
            var seenTargetLower = Set<String>()
            var knownMatchers: [(chars: [Character], capsule: PromptCapsule)] = []
            for raw in attachedMentions {
                let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !trimmed.isEmpty, !trimmed.hasPrefix("/") else { continue }
                let capsule = classifyChip(trimmed)
                guard capsule.kind != .slashCommand, capsule.kind != .skill else { continue }
                let matchTarget = trimmed.hasPrefix("@") ? trimmed : "@\(capsule.label)"
                let key = matchTarget.lowercased()
                if seenTargetLower.insert(key).inserted {
                    knownMatchers.append((Array(matchTarget), capsule))
                }
            }
            knownMatchers.sort { $0.chars.count > $1.chars.count }

            // 2. Scan remaining body for known `/command`, `@[kind:"label"]`, explicit `@prefix:name`, and known `@mention`
            var plainChars: [Character] = []
            func flushPlain() {
                if !plainChars.isEmpty {
                    appendTextSegment(&segments, String(plainChars))
                    plainChars.removeAll(keepingCapacity: true)
                }
            }

            var i = bodyStart
            while i < len {
                let ch = chars[i]
                if ch == "/", let end = knownCommandEnd(chars, from: i, known: known) {
                    flushPlain()
                    let capsule = PromptCapsule.called(String(chars[i..<end]), known: known)
                    segments.append(.capsule(capsule))
                    recordConsumed(capsule)
                    i = end
                    continue
                }
                if ch == "@" {
                    if i + 1 < len && chars[i + 1] == "[" {
                        if let match = tryParseBracketMention(chars, from: i) {
                            flushPlain()
                            segments.append(.capsule(match.capsule))
                            recordConsumed(match.capsule)
                            i = match.nextIndex
                            continue
                        }
                    }

                    if isMentionBoundary(chars, at: i) {
                        if let match = tryParseExplicitPrefixMention(chars, from: i) {
                            flushPlain()
                            segments.append(.capsule(match.capsule))
                            recordConsumed(match.capsule)
                            i = match.nextIndex
                            continue
                        }
                        if let match = tryMatchKnownMention(chars, from: i, matchers: knownMatchers) {
                            flushPlain()
                            segments.append(.capsule(match.capsule))
                            recordConsumed(match.capsule)
                            i = match.nextIndex
                            continue
                        }
                    }
                }
                plainChars.append(ch)
                i += 1
            }
            flushPlain()
        }

        // 3. Deduplicate attachedMentions against inline capsules and against each other
        let remainingChips = deduplicateRemainingChips(attachedMentions: attachedMentions, consumedKeys: consumedKeys)
        return ParsedUserPrompt(segments: segments, remainingChips: remainingChips)
    }

    private static func deduplicateRemainingChips(
        attachedMentions: [String],
        consumedKeys: Set<String>
    ) -> [PromptCapsule] {
        var remainingChips: [PromptCapsule] = []
        var seenRemaining = Set<String>()
        for raw in attachedMentions {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            let capsule = classifyChip(trimmed)
            var keys = normalizationKeys(trimmed).union(normalizationKeys(capsule.label))
            if let uri = capsule.targetUri {
                keys.formUnion(normalizationKeys(uri))
            }
            if !keys.isDisjoint(with: consumedKeys) { continue }
            let dedupKey = "\(capsule.kind.rawValue):\(capsule.label.lowercased())"
            if seenRemaining.insert(dedupKey).inserted {
                remainingChips.append(capsule)
            }
        }
        return remainingChips
    }

    public static func classifyChip(_ raw: String) -> PromptCapsule {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            return PromptCapsule(kind: .mention, label: "", rawToken: raw)
        }
        if trimmed.hasPrefix("/") {
            if isValidSlashCommandToken(trimmed) {
                return PromptCapsule(kind: .slashCommand, label: trimmed, rawToken: trimmed)
            }
            if looksLikeAbsoluteUnixPath(trimmed) {
                return classifyPathLikeToken(trimmed, rawToken: trimmed)
            }
        }
        let lower = trimmed.lowercased()
        if lower.hasPrefix("skill · ") || lower.hasPrefix("skill:") {
            let clean = trimmed
                .replacingOccurrences(of: "Skill · ", with: "", options: [.caseInsensitive, .anchored])
                .replacingOccurrences(of: "skill:", with: "", options: [.caseInsensitive, .anchored])
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return PromptCapsule(kind: .skill, label: clean.isEmpty ? trimmed : clean, rawToken: trimmed)
        }
        if lower.hasPrefix("workflow · ") || lower.hasPrefix("workflow:") {
            let clean = trimmed
                .replacingOccurrences(of: "Workflow · ", with: "", options: [.caseInsensitive, .anchored])
                .replacingOccurrences(of: "workflow:", with: "", options: [.caseInsensitive, .anchored])
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return PromptCapsule(
                kind: .slashCommand,
                label: cleanDisplayLabel(kind: .slashCommand, rawPayload: clean.isEmpty ? trimmed : clean),
                rawToken: trimmed
            )
        }

        for (prefix, kind) in explicitPrefixes {
            if lower.hasPrefix(prefix) {
                let payload = String(trimmed.dropFirst(prefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
                let label = cleanDisplayLabel(kind: kind, rawPayload: payload)
                let fallback = trimmed.hasPrefix("@") ? String(trimmed.dropFirst()) : trimmed
                let uri = (payload.contains("/") || payload.contains("://")) ? payload : nil
                return PromptCapsule(kind: kind, label: label.isEmpty ? fallback : label, rawToken: trimmed, targetUri: uri)
            }
        }

        let withoutAt = (trimmed.hasPrefix("@") ? String(trimmed.dropFirst()) : trimmed)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let withoutAtLower = withoutAt.lowercased()
        if withoutAtLower.hasPrefix("file://") || looksLikeAbsoluteUnixPath(withoutAt) {
            return classifyPathLikeToken(withoutAt, rawToken: trimmed)
        }
        if withoutAtLower.hasPrefix("https://") || withoutAtLower.hasPrefix("http://") {
            return PromptCapsule(
                kind: .link,
                label: formatLinkDisplayLabel(withoutAt),
                rawToken: trimmed,
                targetUri: withoutAt
            )
        }
        if withoutAt.hasSuffix("/") && withoutAt.count > 1 {
            return PromptCapsule(
                kind: .folder,
                label: cleanDisplayLabel(kind: .folder, rawPayload: withoutAt),
                rawToken: trimmed,
                targetUri: withoutAt.dropLast().contains("/") ? withoutAt : nil
            )
        }
        if looksLikeFileReference(withoutAt) {
            return PromptCapsule(
                kind: .file,
                label: cleanDisplayLabel(kind: .file, rawPayload: withoutAt),
                rawToken: trimmed,
                targetUri: withoutAt.contains("/") ? withoutAt : nil
            )
        }
        return PromptCapsule(kind: .mention, label: withoutAt.isEmpty ? trimmed : withoutAt, rawToken: trimmed)
    }

    private static func classifyPathLikeToken(_ pathOrUri: String, rawToken: String) -> PromptCapsule {
        var clean = pathOrUri
        if clean.lowercased().hasPrefix("file://") {
            clean = String(clean.dropFirst("file://".count))
        }
        clean = clean.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasTrailingSlash = clean.hasSuffix("/") && clean.count > 1
        if !hasTrailingSlash && looksLikeFileReference(clean) {
            return PromptCapsule(
                kind: .file,
                label: cleanDisplayLabel(kind: .file, rawPayload: clean),
                rawToken: rawToken,
                targetUri: pathOrUri
            )
        }
        return PromptCapsule(
            kind: .folder,
            label: cleanDisplayLabel(kind: .folder, rawPayload: clean),
            rawToken: rawToken,
            targetUri: pathOrUri
        )
    }

    public static func fromComposerChip(_ chip: ComposerAttachmentChip) -> PromptCapsule {
        let trimmed = chip.label.trimmingCharacters(in: .whitespacesAndNewlines)
        let kind: PromptCapsuleKind
        switch chip.kind {
        case .conversationMention:
            kind = .conversation
        case .fileMention, .genericFile, .pdfDocument, .archiveZip, .codeQuote, .imageScreenshot, .audioRecording, .videoClip, .pastedText:
            kind = .file
        case .folder:
            kind = .folder
        case .ruleMention:
            kind = .rule
        case .pluginMention:
            kind = .plugin
        case .terminalLog:
            kind = .terminal
        case .skill:
            kind = .skill
        case .action:
            kind = .slashCommand
        }
        let stripped = stripKnownPrefix(trimmed)
        let name = kind == .skill && stripped.hasPrefix("/") ? String(stripped.dropFirst()) : stripped
        let cleaned = cleanDisplayLabel(kind: kind, rawPayload: name)
        let cleanLabel = cleaned.isEmpty ? (trimmed.hasPrefix("@") ? String(trimmed.dropFirst()) : trimmed) : cleaned
        let cleanUri = chip.targetUri.trimmingCharacters(in: .whitespacesAndNewlines)
        return PromptCapsule(
            kind: kind,
            label: cleanLabel,
            rawToken: trimmed,
            targetUri: cleanUri.isEmpty ? nil : cleanUri
        )
    }

    // MARK: - Link Label Formatter

    public static func formatLinkDisplayLabel(_ url: String) -> String {
        let trimmed = url.trimmingCharacters(in: .whitespacesAndNewlines)
        var stripped = trimmed
        if stripped.lowercased().hasPrefix("https://") {
            stripped = String(stripped.dropFirst(8))
        } else if stripped.lowercased().hasPrefix("http://") {
            stripped = String(stripped.dropFirst(7))
        }
        if stripped.lowercased().hasPrefix("www.") {
            stripped = String(stripped.dropFirst(4))
        }
        while stripped.hasSuffix("/") { stripped.removeLast() }

        let beforeQuery = stripped.split(separator: "?", maxSplits: 1).first.map(String.init) ?? stripped
        let cleanPath = beforeQuery.split(separator: "#", maxSplits: 1).first.map(String.init) ?? beforeQuery
        let segments = cleanPath.split(separator: "/").map(String.init)
        if !segments.isEmpty {
            let host = segments[0].lowercased()
            if host == "github.com", segments.count >= 5,
               (segments[3].caseInsensitiveCompare("pull") == .orderedSame
                || segments[3].caseInsensitiveCompare("issues") == .orderedSame),
               !segments[4].isEmpty,
               segments[4].allSatisfy(\.isNumber) {
                return "\(segments[1])/\(segments[2])#\(segments[4])"
            }
            if (host.contains("gerrit") || host.hasSuffix("-review.googlesource.com")),
               let plusIdx = segments.firstIndex(of: "+"),
               plusIdx + 1 < segments.count,
               !segments[plusIdx + 1].isEmpty,
               segments[plusIdx + 1].allSatisfy(\.isNumber) {
                return "CL \(segments[plusIdx + 1])"
            }
            if host == "chat.google.com" || host.hasSuffix(".chat.google.com") {
                return "Google Chat"
            }
        }
        return stripped.count <= 42 ? stripped : String(stripped.prefix(39)) + "…"
    }

    // MARK: - Private Helpers

    private struct InlineMatch {
        let capsule: PromptCapsule
        let nextIndex: Int
    }

    private static func tryParseBracketMention(_ chars: [Character], from start: Int) -> InlineMatch? {
        let len = chars.count
        guard start + 2 < len, chars[start] == "@", chars[start + 1] == "[" else { return nil }
        var i = start + 2
        var inQuotes = false
        var escaped = false
        var closeBracket = -1
        while i < len {
            let c = chars[i]
            if c == "\n" || c == "\r" { return nil }
            if escaped {
                escaped = false
            } else if c == "\\" && inQuotes {
                escaped = true
            } else if c == "\"" {
                inQuotes.toggle()
            } else if c == "]" && !inQuotes {
                closeBracket = i
                break
            }
            i += 1
        }
        guard closeBracket >= 0 else { return nil }
        let inner = String(chars[(start + 2)..<closeBracket]).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !inner.isEmpty else { return nil }
        let rawToken = String(chars[start...closeBracket])

        let kind: PromptCapsuleKind
        let rawPayload: String
        if let colonIdx = inner.firstIndex(of: ":") {
            let kindWord = String(inner[..<colonIdx])
            if isAsciiKindWord(kindWord) {
                let rest = String(inner[inner.index(after: colonIdx)...]).trimmingCharacters(in: .whitespacesAndNewlines)
                kind = mapBracketKind(kindWord.lowercased())
                rawPayload = unquote(rest)
            } else {
                let unquoted = unquote(inner)
                kind = classifyChip(unquoted).kind
                rawPayload = unquoted
            }
        } else {
            let unquoted = unquote(inner)
            kind = classifyChip(unquoted).kind
            rawPayload = unquoted
        }

        let label = cleanDisplayLabel(kind: kind, rawPayload: rawPayload)
        guard !label.isEmpty else { return nil }
        let uri = (rawPayload.hasPrefix("/") || rawPayload.contains("://")) ? rawPayload : nil
        return InlineMatch(
            capsule: PromptCapsule(kind: kind, label: label, rawToken: rawToken, targetUri: uri),
            nextIndex: closeBracket + 1
        )
    }

    private static func tryParseExplicitPrefixMention(_ chars: [Character], from start: Int) -> InlineMatch? {
        let slice = String(chars[start...])
        let lower = slice.lowercased()
        for (prefix, kind) in explicitPrefixes {
            guard lower.hasPrefix(prefix) else { continue }
            let payloadStart = start + prefix.count
            guard payloadStart < chars.count, !chars[payloadStart].isWhitespace else { return nil }
            var end = payloadStart
            while end < chars.count && !chars[end].isWhitespace && !isClosingBoundaryPunctuation(chars[end]) {
                end += 1
            }
            while end > payloadStart && ",.;:!?".contains(chars[end - 1]) {
                end -= 1
            }
            guard end > payloadStart else { return nil }
            let rawPayload = String(chars[payloadStart..<end])
            let label = cleanDisplayLabel(kind: kind, rawPayload: rawPayload)
            guard !label.isEmpty else { return nil }
            let rawToken = String(chars[start..<end])
            let uri = (rawPayload.hasPrefix("/") || rawPayload.contains("://")) ? rawPayload : nil
            return InlineMatch(
                capsule: PromptCapsule(kind: kind, label: label, rawToken: rawToken, targetUri: uri),
                nextIndex: end
            )
        }
        return nil
    }

    private static func tryMatchKnownMention(
        _ chars: [Character],
        from start: Int,
        matchers: [(chars: [Character], capsule: PromptCapsule)]
    ) -> InlineMatch? {
        for matcher in matchers {
            let end = start + matcher.chars.count
            guard end <= chars.count else { continue }
            let candidate = String(chars[start..<end])
            let target = String(matcher.chars)
            guard candidate.caseInsensitiveCompare(target) == .orderedSame else { continue }
            if end < chars.count && isAsciiWordChar(chars[end]) { continue }
            return InlineMatch(
                capsule: PromptCapsule(
                    kind: matcher.capsule.kind,
                    label: matcher.capsule.label,
                    rawToken: candidate,
                    targetUri: matcher.capsule.targetUri,
                    scopeKind: matcher.capsule.scopeKind
                ),
                nextIndex: end
            )
        }
        return nil
    }

    private static func mapBracketKind(_ kindWord: String) -> PromptCapsuleKind {
        switch kindWord {
        case "conversation", "chat", "cascade", "side_question": return .conversation
        case "file", "file_line_range", "artifact": return .file
        case "folder", "dir", "directory", "repository_path": return .folder
        case "repo", "repository": return .repository
        case "code", "code_context", "cci_with_subrange", "code_block", "dom_element", "browser_code_block": return .code
        case "quote", "text_block", "browser_text": return .quote
        case "rule": return .rule
        case "plugin": return .plugin
        case "mcp", "mcp_resource", "mcp_prompt", "mcp_app": return .mcp
        case "terminal": return .terminal
        case "console", "console_log": return .console
        case "browser", "browser_page": return .browser
        case "drive", "google_drive": return .googleDrive
        case "link", "github", "jira", "slack": return .link
        case "knowledge", "recipe", "workflow": return .knowledge
        case "user_activity", "activity": return .activity
        case "dynamic_context": return .dynamicContext
        case "skill": return .skill
        case "slash", "slash_command", "command": return .slashCommand
        default: return .mention
        }
    }

    private static func cleanDisplayLabel(kind: PromptCapsuleKind, rawPayload: String) -> String {
        let trimmed = rawPayload.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        switch kind {
        case .slashCommand:
            return trimmed.hasPrefix("/") ? trimmed : "/\(trimmed)"
        case .file:
            var normalized = trimmed
            if normalized.lowercased().hasPrefix("file://") {
                normalized = String(normalized.dropFirst("file://".count))
            }
            while normalized.hasSuffix("/") { normalized.removeLast() }
            if let lastSlash = normalized.lastIndex(of: "/") {
                return String(normalized[normalized.index(after: lastSlash)...])
            }
            return normalized
        case .folder:
            var normalized = trimmed
            if normalized.lowercased().hasPrefix("file://") {
                normalized = String(normalized.dropFirst("file://".count))
            }
            while normalized.hasSuffix("/") { normalized.removeLast() }
            let base: String
            if let lastSlash = normalized.lastIndex(of: "/") {
                base = String(normalized[normalized.index(after: lastSlash)...])
            } else {
                base = normalized
            }
            return base.isEmpty ? trimmed : base
        case .link:
            return formatLinkDisplayLabel(trimmed)
        default:
            return trimmed
        }
    }

    private static func stripKnownPrefix(_ raw: String) -> String {
        let lower = raw.lowercased()
        for (prefix, _) in explicitPrefixes {
            if lower.hasPrefix(prefix) {
                return String(raw.dropFirst(prefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
            }
        }
        if lower.hasPrefix("skill · ") || lower.hasPrefix("workflow · ") {
            if let dot = raw.firstIndex(of: "·") {
                return String(raw[raw.index(after: dot)...]).trimmingCharacters(in: .whitespacesAndNewlines)
            }
        }
        return (raw.hasPrefix("@") ? String(raw.dropFirst()) : raw).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func normalizationKeys(_ raw: String) -> Set<String> {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        var out = Set<String>()
        out.insert(trimmed.lowercased())
        let stripped = stripKnownPrefix(trimmed)
        if !stripped.isEmpty {
            out.insert(stripped.lowercased())
            out.insert("@\(stripped.lowercased())")
            var normalizedPath = stripped
            if normalizedPath.lowercased().hasPrefix("file://") {
                normalizedPath = String(normalizedPath.dropFirst("file://".count))
            }
            while normalizedPath.hasSuffix("/") { normalizedPath.removeLast() }
            if !normalizedPath.isEmpty {
                out.insert(normalizedPath.lowercased())
                out.insert("@\(normalizedPath.lowercased())")
            }
            if let lastSlash = normalizedPath.lastIndex(of: "/") {
                let base = String(normalizedPath[normalizedPath.index(after: lastSlash)...])
                if !base.isEmpty {
                    out.insert(base.lowercased())
                    out.insert("@\(base.lowercased())")
                    out.insert("\(base.lowercased())/")
                }
            }
        }
        if trimmed.hasPrefix("/") && isValidSlashCommandToken(trimmed) {
            out.insert(String(trimmed.dropFirst()).lowercased())
        }
        return out
    }

    private static func appendTextSegment(_ segments: inout [UserPromptInlineSegment], _ value: String) {
        guard !value.isEmpty else { return }
        if case .text(let existing) = segments.last {
            segments[segments.count - 1] = .text(existing + value)
        } else {
            segments.append(.text(value))
        }
    }

    private static func findWhitespaceEnd(_ chars: [Character], from start: Int) -> Int {
        var i = start
        while i < chars.count && !chars[i].isWhitespace {
            i += 1
        }
        return i
    }

    /// Where a `known` `/command` at `start` ends. The mark behind it isn't part of it, as in the message that goes out.
    private static func knownCommandEnd(_ chars: [Character], from start: Int, known: KnownCommands) -> Int? {
        guard start == 0 || chars[start - 1].isWhitespace else { return nil }
        var end = findWhitespaceEnd(chars, from: start)
        if known.contains(String(chars[start..<end])) { return end }
        while end > start + 1, ",.;!?)]}".contains(chars[end - 1]) { end -= 1 }
        return known.contains(String(chars[start..<end])) ? end : nil
    }

    /// Every `/command` a `message` calls: the ones at its start, and the ones further on that are `known`.
    public static func commandRanges(_ message: String, known: KnownCommands = .builtIn) -> [Range<String.Index>] {
        var ranges = leadingSlashCommandRanges(message)
        let body = message[(ranges.last?.upperBound ?? message.startIndex)...]
        guard body.contains("/") else { return ranges }
        // One blank or one letter of the command before the body tells whether its first `/` stands behind a blank.
        let start = body.startIndex > message.startIndex ? message.index(before: body.startIndex) : body.startIndex
        let chars = Array(message[start...])
        let indices = Array(message[start...].indices) + [message.endIndex]
        var i = start < body.startIndex ? 1 : 0
        while i < chars.count {
            if chars[i] == "/", let end = knownCommandEnd(chars, from: i, known: known) {
                ranges.append(indices[i]..<indices[end])
                i = end
            } else {
                i += 1
            }
        }
        return ranges
    }

    /// The `/commands` at the start of a draft.
    public static func leadingSlashCommandRanges(_ draft: String) -> [Range<String.Index>] {
        var ranges: [Range<String.Index>] = []
        var scan = skipBlanks(draft, from: draft.startIndex)
        while scan < draft.endIndex, draft[scan] == "/" {
            let end = draft[scan...].firstIndex(where: \.isWhitespace) ?? draft.endIndex
            guard isValidSlashCommandToken(String(draft[scan..<end])) else { break }
            ranges.append(scan..<end)
            let next = skipBlanks(draft, from: end)
            guard next > end else { break }
            scan = next
        }
        return ranges
    }

    /// Everything that is blue while it is typed: each `/command`, the `/` or `/name` that is being typed right now, and
    /// every `@name`. The same on both platforms.
    public static func typedTokenRanges(_ draft: String, known: KnownCommands = .builtIn) -> [Range<String.Index>] {
        let typedNow = SlashCommandItem.activeSlashContext(in: draft).map { $0.tokenStartIndex..<draft.endIndex }
        let commands = commandRanges(draft, known: known).filter { $0.lowerBound != typedNow?.lowerBound }
        return commands + [typedNow].compactMap { $0 } + typedMentionRanges(draft)
    }

    private static func typedMentionRanges(_ draft: String) -> [Range<String.Index>] {
        var ranges: [Range<String.Index>] = []
        var start = draft.firstIndex(of: "@")
        while let at = start {
            var end = draft.index(after: at)
            if at == draft.startIndex || draft[draft.index(before: at)].isWhitespace {
                end = draft[end...].firstIndex { !isTypedMentionChar($0) } ?? draft.endIndex
                ranges.append(at..<end)
            }
            start = draft[end...].firstIndex(of: "@")
        }
        return ranges
    }

    private static func isTypedMentionChar(_ c: Character) -> Bool {
        isAsciiWordChar(c) || "./:-".contains(c)
    }

    private static func skipBlanks(_ text: String, from start: String.Index) -> String.Index {
        text[start...].firstIndex { $0 != " " && $0 != "\t" } ?? text.endIndex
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

    private static func looksLikeAbsoluteUnixPath(_ token: String) -> Bool {
        guard token.count >= 2, token.hasPrefix("/") else { return false }
        let afterFirst = token.dropFirst()
        guard let secondSlash = afterFirst.firstIndex(of: "/") else { return false }
        return secondSlash > afterFirst.startIndex
    }

    private static func isMentionBoundary(_ chars: [Character], at index: Int) -> Bool {
        guard index > 0 else { return true }
        let prev = chars[index - 1]
        return !isAsciiWordChar(prev) && prev != "." && prev != "-" && prev != "+"
    }

    private static func isAsciiWordChar(_ c: Character) -> Bool {
        (c >= "a" && c <= "z") || (c >= "A" && c <= "Z") || (c >= "0" && c <= "9") || c == "_"
    }

    private static func isAsciiKindWord(_ s: String) -> Bool {
        !s.isEmpty && s.allSatisfy { ($0 >= "a" && $0 <= "z") || ($0 >= "A" && $0 <= "Z") || $0 == "_" || $0 == "-" }
    }

    private static func isClosingBoundaryPunctuation(_ c: Character) -> Bool {
        ")]})】」』\"'，。、；：？！".contains(c)
    }

    private static func unquote(_ s: String) -> String {
        if s.count >= 2 && s.first == "\"" && s.last == "\"" {
            return String(s.dropFirst().dropLast())
                .replacingOccurrences(of: "\\\"", with: "\"")
                .replacingOccurrences(of: "\\\\", with: "\\")
        }
        return s
    }

    private static func looksLikeFileReference(_ name: String) -> Bool {
        guard !name.isEmpty else { return false }
        let beforeHash = name.split(separator: "#", maxSplits: 1).first.map(String.init) ?? name
        let beforeColon = beforeHash.split(separator: ":", maxSplits: 1).first.map(String.init) ?? beforeHash
        let base = beforeColon.split(separator: "/").last.map(String.init) ?? beforeColon
        guard !base.isEmpty, !base.contains(" ") else { return false }
        guard let dot = base.lastIndex(of: "."), dot > base.startIndex else { return false }
        let ext = String(base[base.index(after: dot)...])
        return ext.count >= 1 && ext.count <= 10 && ext.allSatisfy {
            ($0 >= "a" && $0 <= "z") || ($0 >= "A" && $0 <= "Z") || ($0 >= "0" && $0 <= "9")
        }
    }
}
