import Foundation

/// A named item that stands inside a composer sentence as one atomic word: a command, skill, workflow,
/// plugin, MCP prompt, file or folder on the computer, rule, or conversation.
///
/// Mirrors Kotlin `dev.antigravity.shared.model.ComposerNameRef` 1:1.
public struct ComposerNameRef: Codable, Sendable, Equatable, Hashable {
    public var kind: PromptCapsuleKind
    public var label: String
    public var address: String
    public var scopeKind: ContextScopeKind?

    public init(
        kind: PromptCapsuleKind,
        label: String,
        address: String = "",
        scopeKind: ContextScopeKind? = nil
    ) {
        self.kind = kind
        self.label = label
        self.address = address
        self.scopeKind = scopeKind
    }

    /// Display capsule shared with sent message bubbles (`UserPromptCapsuleParser`).
    public var capsule: PromptCapsule {
        PromptCapsule(
            kind: kind,
            label: label,
            rawToken: copyToken,
            targetUri: address.isEmpty ? nil : address,
            scopeKind: scopeKind
        )
    }

    /// Leading glyph and colour (the only chromatic part of the inline capsule).
    public var glyph: PromptCapsuleGlyph { capsule.glyph }

    /// True for slash commands, workflows, skills, and MCP prompts invoked with `/name`.
    public var isCommandOrSkill: Bool {
        kind == .slashCommand || kind == .skill
    }

    /// Plain text used for Copy, Cut, fallback serialization, and legacy interop (`/plan`, `@bucket.go`).
    public var copyToken: String {
        switch kind {
        case .slashCommand:
            return label.hasPrefix("/") ? label : "/\(label)"
        case .skill:
            let clean = label.hasPrefix("/") ? String(label.dropFirst()) : label
            return "/\(clean)"
        default:
            let clean = label.hasPrefix("@") ? String(label.dropFirst()) : label
            return "@\(clean)"
        }
    }

    /// Spoken description for VoiceOver (`"/plan, command"`, `"bucket.go, file"`).
    public func spokenName(_ language: AppLanguage) -> String {
        capsule.spokenName(language)
    }

    /// Converts this inline name to an ordered `UserInputItem` matching server-returned steps.
    public func toUserInputItem() -> UserInputItem {
        let resolvedScope = scopeKind ?? Self.defaultScopeKind(for: kind)
        let wireLabel: String = {
            if kind == .slashCommand, label.hasPrefix("/") {
                return String(label.dropFirst())
            }
            return label
        }()
        return .scope(
            resolvedScope,
            label: wireLabel,
            targetUri: address.isEmpty ? nil : address
        )
    }

    public static func defaultScopeKind(for kind: PromptCapsuleKind) -> ContextScopeKind {
        switch kind {
        case .slashCommand: return .slashCommand
        case .skill: return .skill
        case .file: return .file
        case .folder: return .directory
        case .rule: return .rule
        case .conversation: return .conversation
        case .plugin: return .plugin
        case .mcp: return .mcpPrompt
        case .repository: return .repository
        case .googleDrive: return .googleDrive
        case .browser: return .browserPage
        case .terminal: return .terminal
        case .console: return .consoleLog
        case .link: return .link
        case .knowledge: return .knowledge
        case .activity: return .userActivity
        case .dynamicContext: return .dynamicContext
        case .code: return .codeContext
        case .quote: return .quote
        case .mention: return .unknown
        }
    }

    public static func fromSlashCommand(_ item: SlashCommandItem) -> ComposerNameRef {
        let isSkill = item.isSkillSection
        let trimmed = item.command.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanCommand = trimmed.hasPrefix("/") ? trimmed : "/\(trimmed)"
        let bare = String(cleanCommand.dropFirst())
        let label = isSkill ? bare : cleanCommand
        let address: String = {
            if let defPath = item.definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines), !defPath.isEmpty {
                return defPath
            }
            if let wire = item.wireName?.trimmingCharacters(in: .whitespacesAndNewlines), !wire.isEmpty {
                return wire
            }
            return bare
        }()
        return ComposerNameRef(
            kind: isSkill ? .skill : .slashCommand,
            label: label,
            address: address,
            scopeKind: isSkill ? .skill : .slashCommand
        )
    }

    public static func command(
        label: String,
        kind: PromptCapsuleKind = .slashCommand
    ) -> ComposerNameRef {
        let trimmed = label.trimmingCharacters(in: .whitespacesAndNewlines)
        let bare = trimmed.hasPrefix("/") ? String(trimmed.dropFirst()) : trimmed
        let displayLabel = kind == .skill ? bare : (trimmed.hasPrefix("/") ? trimmed : "/\(trimmed)")
        return ComposerNameRef(
            kind: kind,
            label: displayLabel,
            address: bare,
            scopeKind: kind == .skill ? .skill : .slashCommand
        )
    }

    public static func fromCommandToken(
        _ token: String,
        known: KnownCommands = .builtIn
    ) -> ComposerNameRef? {
        guard let capsule = PromptCapsule.ofCommand(token, known: known) else { return nil }
        let isSkill = capsule.kind == .skill
        let bare = capsule.label.hasPrefix("/") ? String(capsule.label.dropFirst()) : capsule.label
        return ComposerNameRef(
            kind: capsule.kind,
            label: capsule.label,
            address: bare,
            scopeKind: isSkill ? .skill : .slashCommand
        )
    }

    public static func fromMentionCandidate(
        _ candidate: ContextCandidateItem,
        workspaceUri: String
    ) -> ComposerNameRef {
        let chip = MentionAutocompleteEngine.toAttachmentChip(candidate: candidate, workspaceUri: workspaceUri)
        if let ref = fromAttachmentChip(chip) {
            return ref
        }
        let cleanTitle = candidate.title.trimmingCharacters(in: .whitespacesAndNewlines)
        let label = cleanTitle.hasPrefix("@") ? String(cleanTitle.dropFirst()) : cleanTitle
        return ComposerNameRef(
            kind: .file,
            label: label,
            address: candidate.targetUri ?? "",
            scopeKind: .file
        )
    }

    public static func fromAttachmentChip(
        _ chip: ComposerAttachmentChip,
        known: KnownCommands = .builtIn
    ) -> ComposerNameRef? {
        guard chip.isInlineName else { return nil }
        let capsule = UserPromptCapsuleParser.fromComposerChip(chip)
        let resolvedKind: PromptCapsuleKind = (capsule.kind == .slashCommand && known.isSkill(capsule.label))
            ? .skill
            : capsule.kind
        let label: String = (resolvedKind == .skill && capsule.label.hasPrefix("/"))
            ? String(capsule.label.dropFirst())
            : capsule.label
        return ComposerNameRef(
            kind: resolvedKind,
            label: label,
            address: chip.targetUri,
            scopeKind: defaultScopeKind(for: resolvedKind)
        )
    }

    public static func fromUserInputItem(
        _ item: UserInputItem,
        known: KnownCommands = .builtIn
    ) -> ComposerNameRef? {
        guard let capsule = item.toPromptCapsule() else { return nil }
        let resolvedKind: PromptCapsuleKind = (capsule.kind == .slashCommand && known.isSkill(capsule.label))
            ? .skill
            : capsule.kind
        let label: String = (resolvedKind == .skill && capsule.label.hasPrefix("/"))
            ? String(capsule.label.dropFirst())
            : capsule.label
        return ComposerNameRef(
            kind: resolvedKind,
            label: label,
            address: item.targetUri ?? "",
            scopeKind: item.scopeKind ?? defaultScopeKind(for: resolvedKind)
        )
    }

    public static func fromPromptCapsule(_ capsule: PromptCapsule) -> ComposerNameRef {
        ComposerNameRef(
            kind: capsule.kind,
            label: capsule.label,
            address: capsule.targetUri ?? "",
            scopeKind: capsule.scopeKind ?? defaultScopeKind(for: capsule.kind)
        )
    }
}

/// Single ordered segment of a `ComposerDraft`: either plain text or an atomic inline name.
public enum ComposerDraftPart: Codable, Sendable, Equatable, Hashable {
    case text(String)
    case name(ComposerNameRef)

    private enum CodingKeys: String, CodingKey {
        case type
        case value
        case ref
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let type = try container.decode(String.self, forKey: .type)
        switch type {
        case "name":
            self = .name(try container.decode(ComposerNameRef.self, forKey: .ref))
        default:
            self = .text(try container.decodeIfPresent(String.self, forKey: .value) ?? "")
        }
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .text(let value):
            try container.encode("text", forKey: .type)
            try container.encode(value, forKey: .value)
        case .name(let ref):
            try container.encode("name", forKey: .type)
            try container.encode(ref, forKey: .ref)
        }
    }
}

/// Active `/query` or `@query` token currently being typed at the cursor.
/// Offsets are UTF-16 code units in the attachment-slot text (`NSRange(location: start, length: endExclusive - start)`).
public enum ActiveComposerTrigger: Sendable, Equatable {
    case slash(query: String, start: Int, endExclusive: Int)
    case mention(query: String, start: Int, endExclusive: Int)

    public var query: String {
        switch self {
        case .slash(let q, _, _), .mention(let q, _, _): return q
        }
    }

    public var start: Int {
        switch self {
        case .slash(_, let s, _), .mention(_, let s, _): return s
        }
    }

    public var endExclusive: Int {
        switch self {
        case .slash(_, _, let e), .mention(_, _, let e): return e
        }
    }

    public var nsRange: NSRange {
        NSRange(location: start, length: max(0, endExclusive - start))
    }
}

/// Attachment-slot projection of a `ComposerDraft` where each `.name` occupies 1 UTF-16 `\u{FFFC}` code unit.
public struct AttachmentSlotSnapshot: Sendable, Equatable {
    public let text: String
    public let namesByOffset: [Int: ComposerNameRef]

    public init(text: String, namesByOffset: [Int: ComposerNameRef]) {
        self.text = text
        self.namesByOffset = namesByOffset
    }
}

/// Result of an edit in attachment-slot UTF-16 coordinates.
public struct AttachmentEditResult: Sendable, Equatable {
    public let draft: ComposerDraft
    public let cursor: Int

    public init(draft: ComposerDraft, cursor: Int) {
        self.draft = draft
        self.cursor = cursor
    }
}

/// Single ordered draft model shared across Swift/iOS and KMP/Android:
/// an ordered list of `.text` and `.name` parts.
///
/// Replaces `ComposerBoxText`, `pickedCommandsByDraft`, and `composerWorkflowCommand`.
public struct ComposerDraft: Codable, Sendable, Equatable, Hashable {
    public static let attachmentScalar: UnicodeScalar = "\u{FFFC}"
    public static let attachmentString: String = "\u{FFFC}"
    public static let attachmentUTF16: UInt16 = 0xFFFC
    public static let empty = ComposerDraft(parts: [])

    public let parts: [ComposerDraftPart]

    public init(parts: [ComposerDraftPart] = []) {
        self.parts = Self.normalize(parts)
    }

    public var isEmpty: Bool { parts.isEmpty }

    public var isBlank: Bool {
        parts.allSatisfy { part in
            if case .text(let value) = part {
                return value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            }
            return false
        }
    }

    public var hasNames: Bool {
        parts.contains { if case .name = $0 { return true }; return false }
    }

    public var names: [ComposerNameRef] {
        parts.compactMap { if case .name(let ref) = $0 { return ref }; return nil }
    }

    /// Plain copyable text with names serialized as `/command` or `@name` in exact order.
    public var plainText: String {
        parts.map { part in
            switch part {
            case .text(let value): return value
            case .name(let ref): return ref.copyToken
            }
        }.joined()
    }

    /// Spoken description for VoiceOver (`"/plan, command Compare bucket.go, file"`).
    public func accessibilityText(_ language: AppLanguage) -> String {
        parts.map { part in
            switch part {
            case .text(let value): return value
            case .name(let ref): return ref.spokenName(language)
            }
        }.joined()
    }

    /// Trims leading/trailing whitespace from outer text parts before sending, preserving interior spacing.
    public func trimmedForSend() -> ComposerDraft {
        guard !parts.isEmpty else { return .empty }
        var mutable = parts
        while let first = mutable.first, case .text(let value) = first {
            let trimmed = String(value.drop(while: { $0.isWhitespace }))
            if trimmed.isEmpty {
                mutable.removeFirst()
            } else {
                mutable[0] = .text(trimmed)
                break
            }
        }
        while let last = mutable.last, case .text(let value) = last {
            var end = value.endIndex
            while end > value.startIndex, value[value.index(before: end)].isWhitespace {
                end = value.index(before: end)
            }
            let trimmed = String(value[..<end])
            if trimmed.isEmpty {
                mutable.removeLast()
            } else {
                mutable[mutable.count - 1] = .text(trimmed)
                break
            }
        }
        return ComposerDraft(parts: mutable)
    }

    /// Converts this draft into ordered `UserInputItem` entries matching server trajectories.
    public func toUserInputItems() -> [UserInputItem] {
        parts.compactMap { part in
            switch part {
            case .text(let value): return value.isEmpty ? nil : .text(value)
            case .name(let ref): return ref.toUserInputItem()
            }
        }
    }

    /// Converts this draft directly into a `ParsedUserPrompt` with identical segment order.
    public func toParsedUserPrompt() -> ParsedUserPrompt {
        ParsedUserPrompt(
            segments: parts.map { part in
                switch part {
                case .text(let value): return .text(value)
                case .name(let ref): return .capsule(ref.capsule)
                }
            },
            remainingChips: []
        )
    }

    // MARK: - Attachment-slot projection (UTF-16 offsets, 1 unit `\u{FFFC}` per Name)

    public func toAttachmentSnapshot() -> AttachmentSlotSnapshot {
        var text = ""
        var utf16Count = 0
        var map: [Int: ComposerNameRef] = [:]
        for part in parts {
            switch part {
            case .text(let value):
                text.append(value)
                utf16Count += value.utf16.count
            case .name(let ref):
                map[utf16Count] = ref
                text.append(Self.attachmentString)
                utf16Count += 1
            }
        }
        return AttachmentSlotSnapshot(text: text, namesByOffset: map)
    }

    public func activeTrigger(atAttachmentCursor cursor: Int) -> ActiveComposerTrigger? {
        guard !parts.isEmpty, cursor > 0 else { return nil }
        if parts.count == 1, case .text(let raw) = parts[0] {
            guard raw.utf8.contains(0x2F) || raw.utf8.contains(0x40) else { return nil }
            return Self.findActiveTrigger(in: raw, namesByOffset: [:], cursor: cursor)
        }
        let hasCandidateTriggerChar = parts.contains { part in
            if case .text(let value) = part {
                return value.utf8.contains(0x2F) || value.utf8.contains(0x40)
            }
            return false
        }
        guard hasCandidateTriggerChar else { return nil }
        let snap = toAttachmentSnapshot()
        return Self.findActiveTrigger(in: snap.text, namesByOffset: snap.namesByOffset, cursor: cursor)
    }

    private static func findActiveTrigger(
        in text: String,
        namesByOffset: [Int: ComposerNameRef],
        cursor: Int
    ) -> ActiveComposerTrigger? {
        let ns = text as NSString
        let len = ns.length
        let safeCursor = max(0, min(cursor, len))
        guard safeCursor > 0 else { return nil }

        var start = safeCursor
        while start > 0 {
            let prevIdx = start - 1
            let unit = ns.character(at: prevIdx)
            if unit == Self.attachmentUTF16 || (!namesByOffset.isEmpty && namesByOffset[prevIdx] != nil) || Self.isUTF16Whitespace(unit) {
                break
            }
            start -= 1
        }
        guard start < safeCursor else { return nil }
        let first = ns.character(at: start)
        let isSlash = first == 0x2F // '/'
        let isAt = first == 0x40 // '@'
        guard isSlash || isAt else { return nil }

        if start > 0 {
            let before = start - 1
            let beforeUnit = ns.character(at: before)
            if beforeUnit != Self.attachmentUTF16 && (namesByOffset.isEmpty || namesByOffset[before] == nil) && !Self.isUTF16Whitespace(beforeUnit) {
                return nil
            }
        }

        var end = safeCursor
        while end < len {
            let unit = ns.character(at: end)
            if unit == Self.attachmentUTF16 || (!namesByOffset.isEmpty && namesByOffset[end] != nil) || Self.isUTF16Whitespace(unit) {
                break
            }
            end += 1
        }

        let queryRange = NSRange(location: start + 1, length: max(0, safeCursor - (start + 1)))
        let query = ns.substring(with: queryRange)
        if isSlash {
            if query.contains("/") { return nil }
            return .slash(query: query, start: start, endExclusive: end)
        } else {
            return .mention(query: query, start: start, endExclusive: end)
        }
    }

    public func picking(
        _ name: ComposerNameRef,
        replacingAttachmentRange start: Int,
        endExclusive: Int
    ) -> AttachmentEditResult {
        let snap = toAttachmentSnapshot()
        let ns = snap.text as NSString
        let safeStart = max(0, min(start, ns.length))
        let safeEnd = max(safeStart, min(endExclusive, ns.length))
        let prefix = Self.sliceAttachment(snap, start: 0, endExclusive: safeStart)
        let suffix = Self.sliceAttachment(snap, start: safeEnd, endExclusive: ns.length)
        let suffixText = ns.substring(from: safeEnd)
        let needsSpace = !suffixText.hasPrefix(" ")
        var combined = prefix.parts
        combined.append(.name(name))
        if needsSpace {
            combined.append(.text(" "))
        }
        combined.append(contentsOf: suffix.parts)
        let nextDraft = ComposerDraft(parts: combined)
        let nextLen = (nextDraft.toAttachmentSnapshot().text as NSString).length
        return AttachmentEditResult(draft: nextDraft, cursor: min(safeStart + 2, nextLen))
    }

    public func insertingText(
        _ insertion: String,
        atAttachmentCursor cursor: Int
    ) -> AttachmentEditResult {
        guard !insertion.isEmpty else {
            let len = (toAttachmentSnapshot().text as NSString).length
            return AttachmentEditResult(draft: self, cursor: max(0, min(cursor, len)))
        }
        let snap = toAttachmentSnapshot()
        let ns = snap.text as NSString
        let safeCursor = max(0, min(cursor, ns.length))
        let prefix = Self.sliceAttachment(snap, start: 0, endExclusive: safeCursor)
        let suffix = Self.sliceAttachment(snap, start: safeCursor, endExclusive: ns.length)
        var combined = prefix.parts
        combined.append(.text(insertion))
        combined.append(contentsOf: suffix.parts)
        let next = ComposerDraft(parts: combined)
        return AttachmentEditResult(draft: next, cursor: safeCursor + (insertion as NSString).length)
    }

    public func insertingFromSheet(
        _ name: ComposerNameRef,
        atAttachmentCursor cursor: Int?,
        wasTouched: Bool
    ) -> AttachmentEditResult {
        let snap = toAttachmentSnapshot()
        let ns = snap.text as NSString
        let insertAt: Int
        if wasTouched, let cursor {
            insertAt = max(0, min(cursor, ns.length))
        } else if name.isCommandOrSkill {
            insertAt = Self.leadingCommandInsertOffset(snap)
        } else {
            insertAt = ns.length
        }
        let prefix = Self.sliceAttachment(snap, start: 0, endExclusive: insertAt)
        let suffix = Self.sliceAttachment(snap, start: insertAt, endExclusive: ns.length)
        let needsLeadingSpace = insertAt > 0 && !Self.isUTF16Whitespace(ns.character(at: insertAt - 1))
        let needsTrailingSpace = insertAt >= ns.length || !Self.isUTF16Whitespace(ns.character(at: insertAt))
        var combined = prefix.parts
        if needsLeadingSpace { combined.append(.text(" ")) }
        combined.append(.name(name))
        if needsTrailingSpace { combined.append(.text(" ")) }
        combined.append(contentsOf: suffix.parts)
        let nextDraft = ComposerDraft(parts: combined)
        let nextLen = (nextDraft.toAttachmentSnapshot().text as NSString).length
        let nextCursor = insertAt + (needsLeadingSpace ? 1 : 0) + 2
        return AttachmentEditResult(draft: nextDraft, cursor: min(nextCursor, nextLen))
    }

    public func committingTypedToken(
        atAttachmentCursor cursorAfterDelimiter: Int,
        known: KnownCommands,
        knownRefs: [String: ComposerNameRef] = [:]
    ) -> AttachmentEditResult? {
        let snap = toAttachmentSnapshot()
        let ns = snap.text as NSString
        guard cursorAfterDelimiter > 1, cursorAfterDelimiter <= ns.length else { return nil }
        let delimiter = ns.character(at: cursorAfterDelimiter - 1)
        guard delimiter == 0x20 || delimiter == 0x0A else { return nil } // ' ' or '\n'
        let wordEnd = cursorAfterDelimiter - 1
        var wordStart = wordEnd
        while wordStart > 0 {
            let prev = ns.character(at: wordStart - 1)
            if Self.isUTF16Whitespace(prev) || prev == Self.attachmentUTF16 { break }
            wordStart -= 1
        }
        guard wordStart < wordEnd else { return nil }
        let word = ns.substring(with: NSRange(location: wordStart, length: wordEnd - wordStart))
        guard let resolved = Self.resolveTypedToken(word, known: known, knownRefs: knownRefs) else { return nil }
        let prefix = Self.sliceAttachment(snap, start: 0, endExclusive: wordStart)
        let suffix = Self.sliceAttachment(snap, start: wordEnd, endExclusive: ns.length)
        let nextDraft = ComposerDraft(parts: prefix.parts + [.name(resolved)] + suffix.parts)
        return AttachmentEditResult(draft: nextDraft, cursor: wordStart + 2)
    }

    public func pasting(
        _ pastedText: String,
        replacingAttachmentRange start: Int,
        endExclusive: Int,
        known: KnownCommands,
        knownRefs: [String: ComposerNameRef] = [:]
    ) -> AttachmentEditResult {
        let snap = toAttachmentSnapshot()
        let ns = snap.text as NSString
        let safeStart = max(0, min(start, ns.length))
        let safeEnd = max(safeStart, min(endExclusive, ns.length))
        let prefix = Self.sliceAttachment(snap, start: 0, endExclusive: safeStart)
        let suffix = Self.sliceAttachment(snap, start: safeEnd, endExclusive: ns.length)
        let pastedParts = Self.parsePastedText(pastedText, known: known, knownRefs: knownRefs)
        let pastedLen = (ComposerDraft(parts: pastedParts).toAttachmentSnapshot().text as NSString).length
        let nextDraft = ComposerDraft(parts: prefix.parts + pastedParts + suffix.parts)
        return AttachmentEditResult(draft: nextDraft, cursor: safeStart + pastedLen)
    }

    public func copyText(forAttachmentRange start: Int, endExclusive: Int) -> String {
        let snap = toAttachmentSnapshot()
        let ns = snap.text as NSString
        let safeStart = max(0, min(start, ns.length))
        let safeEnd = max(safeStart, min(endExclusive, ns.length))
        return Self.sliceAttachment(snap, start: safeStart, endExclusive: safeEnd).plainText
    }

    public func removingName(atAttachmentOffset offset: Int) -> ComposerDraft {
        let snap = toAttachmentSnapshot()
        guard snap.namesByOffset[offset] != nil else { return self }
        let ns = snap.text as NSString
        let prefix = Self.sliceAttachment(snap, start: 0, endExclusive: offset)
        let hasTrailingSpace = offset + 1 < ns.length && ns.character(at: offset + 1) == 0x20
        let precededByBoundary = offset == 0 || Self.isUTF16Whitespace(ns.character(at: offset - 1))
        let suffixStart = min(ns.length, offset + (hasTrailingSpace && precededByBoundary ? 2 : 1))
        let suffix = Self.sliceAttachment(snap, start: suffixStart, endExclusive: ns.length)
        return ComposerDraft(parts: prefix.parts + suffix.parts)
    }

    /// Merges a restored/refused/answered/queued message underneath this draft without duplicating.
    public func restoring(
        message: String,
        userInputItems: [UserInputItem] = [],
        attachments: [ComposerAttachmentChip] = [],
        known: KnownCommands = .builtIn
    ) -> (draft: ComposerDraft, aboveTextAttachments: [ComposerAttachmentChip]) {
        let (restoredDraft, aboveAttachments) = Self.fromMessage(
            message: message,
            userInputItems: userInputItems,
            attachments: attachments,
            known: known
        )
        guard !restoredDraft.isEmpty else { return (self, aboveAttachments) }
        let existingPlain = plainText.trimmingCharacters(in: .whitespacesAndNewlines)
        let restoredPlain = restoredDraft.plainText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !existingPlain.isEmpty, !restoredPlain.isEmpty, existingPlain.hasPrefix(restoredPlain),
           existingPlain.dropFirst(restoredPlain.count).first?.isWhitespace != false {
            return (self, aboveAttachments)
        }
        if isBlank {
            return (restoredDraft, aboveAttachments)
        }
        var merged = parts
        let endsWithNewline: Bool = {
            if case .text(let last) = parts.last { return last.hasSuffix("\n") }
            return false
        }()
        if !endsWithNewline { merged.append(.text("\n")) }
        merged.append(contentsOf: restoredDraft.parts)
        return (ComposerDraft(parts: merged), aboveAttachments)
    }

    // MARK: - Constructors & Legacy Migration

    public static func plain(_ text: String) -> ComposerDraft {
        text.isEmpty ? .empty : ComposerDraft(parts: [.text(text)])
    }

    public static func fromAttachmentSnapshot(
        text: String,
        namesByOffset: [Int: ComposerNameRef]
    ) -> ComposerDraft {
        let ns = text as NSString
        guard ns.length > 0 else { return .empty }
        var parts: [ComposerDraftPart] = []
        var runStart = 0

        func flushRun(upTo end: Int) {
            guard end > runStart else { return }
            let sub = ns.substring(with: NSRange(location: runStart, length: end - runStart))
                .replacingOccurrences(of: attachmentString, with: "")
            if !sub.isEmpty {
                parts.append(.text(sub))
            }
        }

        for offset in 0..<ns.length {
            if ns.character(at: offset) == attachmentUTF16, let ref = namesByOffset[offset] {
                flushRun(upTo: offset)
                parts.append(.name(ref))
                runStart = offset + 1
            }
        }
        flushRun(upTo: ns.length)
        return ComposerDraft(parts: parts)
    }

    /// Reads an old saved draft (plain string + optional leading workflow/picked commands +
    /// optional legacy attachments): commands at the start become names, inline mention
    /// attachments go to the end, and above-text attachments stay in the returned array.
    public static func fromLegacy(
        text: String,
        pickedCommands: Set<String> = [],
        workflowCommand: String? = nil,
        legacyAttachments: [ComposerAttachmentChip] = [],
        known: KnownCommands = .builtIn
    ) -> (draft: ComposerDraft, aboveTextAttachments: [ComposerAttachmentChip]) {
        var parts: [ComposerDraftPart] = []
        var seenLeadingLower = Set<String>()

        if let wf = workflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines), !wf.isEmpty,
           let wfRef = ComposerNameRef.fromCommandToken(wf, known: known) {
            parts.append(.name(wfRef))
            seenLeadingLower.insert(wfRef.copyToken.lowercased())
        }

        var restIndex = text.startIndex
        if !pickedCommands.isEmpty {
            let pickedLower = Set(pickedCommands.map { $0.lowercased() })
            while restIndex < text.endIndex,
                  let spaceIdx = text[restIndex...].firstIndex(of: " "),
                  spaceIdx > restIndex {
                let word = String(text[restIndex..<spaceIdx])
                guard pickedLower.contains(word.lowercased()),
                      let ref = ComposerNameRef.fromCommandToken(word, known: known) else { break }
                if seenLeadingLower.insert(ref.copyToken.lowercased()).inserted {
                    if !parts.isEmpty { parts.append(.text(" ")) }
                    parts.append(.name(ref))
                }
                restIndex = text.index(after: spaceIdx)
            }
        } else {
            let leadingRanges = UserPromptCapsuleParser.leadingSlashCommandRanges(text)
            let leadingKnown = leadingRanges.prefix { known.contains(String(text[$0])) }
            if let last = leadingKnown.last {
                for range in leadingKnown {
                    let token = String(text[range])
                    guard let ref = ComposerNameRef.fromCommandToken(token, known: known) else { continue }
                    if seenLeadingLower.insert(ref.copyToken.lowercased()).inserted {
                        if !parts.isEmpty { parts.append(.text(" ")) }
                        parts.append(.name(ref))
                    }
                }
                restIndex = last.upperBound
                if restIndex < text.endIndex, text[restIndex] == " " {
                    restIndex = text.index(after: restIndex)
                }
            }
        }

        let remaining = String(text[restIndex...])
        if !parts.isEmpty {
            parts.append(.text(" "))
        }
        if !remaining.isEmpty {
            parts.append(.text(remaining))
        }

        var aboveText: [ComposerAttachmentChip] = []
        for chip in legacyAttachments {
            if let ref = ComposerNameRef.fromAttachmentChip(chip, known: known) {
                let needsSpace: Bool = {
                    guard let last = parts.last else { return false }
                    if case .text(let s) = last { return s.last?.isWhitespace != true }
                    return true
                }()
                if needsSpace { parts.append(.text(" ")) }
                parts.append(.name(ref))
                parts.append(.text(" "))
            } else {
                aboveText.append(chip)
            }
        }

        return (ComposerDraft(parts: parts), aboveText)
    }

    public static func fromMessage(
        message: String,
        userInputItems: [UserInputItem] = [],
        attachments: [ComposerAttachmentChip] = [],
        known: KnownCommands = .builtIn
    ) -> (draft: ComposerDraft, aboveTextAttachments: [ComposerAttachmentChip]) {
        var parts: [ComposerDraftPart] = []
        var consumedAddresses = Set<String>()
        var consumedLabels = Set<String>()

        if !userInputItems.isEmpty {
            for item in userInputItems {
                if item.isScopeItem {
                    guard let ref = ComposerNameRef.fromUserInputItem(item, known: known) else { continue }
                    parts.append(.name(ref))
                    if !ref.address.isEmpty { consumedAddresses.insert(ref.address.lowercased()) }
                    consumedLabels.insert(ref.label.lowercased())
                    consumedLabels.insert(ref.copyToken.lowercased())
                } else if let text = item.text, !text.isEmpty {
                    parts.append(.text(text))
                }
            }
        } else {
            let trimmed = message.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                let inlineLabels = attachments.filter(\.isInlineName).map(\.label)
                let parsed = UserPromptCapsuleParser.parse(
                    promptText: trimmed,
                    attachedMentions: inlineLabels,
                    known: known
                )
                for seg in parsed.segments {
                    switch seg {
                    case .text(let value):
                        parts.append(.text(value))
                    case .capsule(let capsule):
                        if (capsule.kind == .slashCommand || capsule.kind == .skill) && !known.contains(capsule.rawToken) {
                            parts.append(.text(capsule.rawToken))
                            continue
                        }
                        let matchedChip = attachments.first { chip in
                            guard chip.isInlineName else { return false }
                            let cleanChip = chip.label.hasPrefix("@") ? String(chip.label.dropFirst()) : chip.label
                            if cleanChip.caseInsensitiveCompare(capsule.label) == .orderedSame { return true }
                            if let uri = capsule.targetUri, !uri.isEmpty,
                               chip.targetUri.caseInsensitiveCompare(uri) == .orderedSame { return true }
                            return false
                        }
                        let ref = matchedChip.flatMap { ComposerNameRef.fromAttachmentChip($0, known: known) }
                            ?? ComposerNameRef.fromPromptCapsule(capsule)
                        parts.append(.name(ref))
                        if !ref.address.isEmpty { consumedAddresses.insert(ref.address.lowercased()) }
                        consumedLabels.insert(ref.label.lowercased())
                        consumedLabels.insert(ref.copyToken.lowercased())
                    }
                }
            }
        }

        var aboveText: [ComposerAttachmentChip] = []
        for chip in attachments {
            if let ref = ComposerNameRef.fromAttachmentChip(chip, known: known) {
                let alreadyInParts = (!ref.address.isEmpty && consumedAddresses.contains(ref.address.lowercased()))
                    || consumedLabels.contains(ref.label.lowercased())
                    || consumedLabels.contains(ref.copyToken.lowercased())
                if !alreadyInParts {
                    let needsSpace: Bool = {
                        guard let last = parts.last else { return false }
                        if case .text(let s) = last { return s.last?.isWhitespace != true }
                        return true
                    }()
                    if needsSpace { parts.append(.text(" ")) }
                    parts.append(.name(ref))
                }
            } else {
                aboveText.append(chip)
            }
        }

        return (ComposerDraft(parts: parts), aboveText)
    }

    // MARK: - Internal helpers

    private static func normalize(_ raw: [ComposerDraftPart]) -> [ComposerDraftPart] {
        guard !raw.isEmpty else { return [] }
        var out: [ComposerDraftPart] = []
        out.reserveCapacity(raw.count)
        for part in raw {
            switch part {
            case .text(let value):
                guard !value.isEmpty else { continue }
                if case .text(let prev) = out.last {
                    out[out.count - 1] = .text(prev + value)
                } else {
                    out.append(.text(value))
                }
            case .name:
                out.append(part)
            }
        }
        return out
    }

    private static func isUTF16Whitespace(_ unit: UInt16) -> Bool {
        guard let scalar = UnicodeScalar(unit) else { return false }
        return CharacterSet.whitespacesAndNewlines.contains(scalar)
    }

    private static func sliceAttachment(
        _ snap: AttachmentSlotSnapshot,
        start: Int,
        endExclusive: Int
    ) -> ComposerDraft {
        let ns = snap.text as NSString
        let subText = ns.substring(with: NSRange(location: start, length: max(0, endExclusive - start)))
        var subMap: [Int: ComposerNameRef] = [:]
        for (offset, ref) in snap.namesByOffset where offset >= start && offset < endExclusive {
            subMap[offset - start] = ref
        }
        return fromAttachmentSnapshot(text: subText, namesByOffset: subMap)
    }

    private static func leadingCommandInsertOffset(_ snap: AttachmentSlotSnapshot) -> Int {
        let ns = snap.text as NSString
        var pos = 0
        var afterLast = 0
        while pos < ns.length {
            let unit = ns.character(at: pos)
            if unit == 0x20 || unit == 0x09 {
                pos += 1
                continue
            }
            if unit == attachmentUTF16, let ref = snap.namesByOffset[pos], ref.isCommandOrSkill {
                pos += 1
                afterLast = pos
                continue
            }
            break
        }
        return afterLast
    }

    private static func resolveTypedToken(
        _ word: String,
        known: KnownCommands,
        knownRefs: [String: ComposerNameRef]
    ) -> ComposerNameRef? {
        guard word.count >= 2 else { return nil }
        if word.hasPrefix("/") {
            if word.dropFirst().contains("/") { return nil }
            if let exact = knownRefs[word.lowercased()] { return exact }
            if known.contains(word) { return ComposerNameRef.fromCommandToken(word, known: known) }
            return nil
        }
        if word.hasPrefix("@") {
            let lower = word.lowercased()
            let withoutAt = String(lower.dropFirst())
            return knownRefs[lower] ?? knownRefs[withoutAt]
        }
        return nil
    }

    private static func parsePastedText(
        _ text: String,
        known: KnownCommands,
        knownRefs: [String: ComposerNameRef]
    ) -> [ComposerDraftPart] {
        guard !text.isEmpty else { return [] }
        let trailingPunct: Set<Character> = [",", ".", ";", "!", "?", ")", "]", "}"]
        var parts: [ComposerDraftPart] = []
        var cursor = text.startIndex
        var plainStart = text.startIndex

        while cursor < text.endIndex {
            let ch = text[cursor]
            let atBoundary = cursor == text.startIndex || text[text.index(before: cursor)].isWhitespace
            if atBoundary && (ch == "/" || ch == "@") {
                var end = text.index(after: cursor)
                while end < text.endIndex && !text[end].isWhitespace {
                    end = text.index(after: end)
                }
                var candidateEnd = end
                var resolved = resolveTypedToken(String(text[cursor..<candidateEnd]), known: known, knownRefs: knownRefs)
                if resolved == nil {
                    while candidateEnd > text.index(after: cursor) && trailingPunct.contains(text[text.index(before: candidateEnd)]) {
                        candidateEnd = text.index(before: candidateEnd)
                    }
                    if candidateEnd > text.index(after: cursor) && candidateEnd < end {
                        resolved = resolveTypedToken(String(text[cursor..<candidateEnd]), known: known, knownRefs: knownRefs)
                    }
                }
                if let resolved {
                    if cursor > plainStart {
                        parts.append(.text(String(text[plainStart..<cursor])))
                    }
                    parts.append(.name(resolved))
                    plainStart = candidateEnd
                    cursor = candidateEnd
                    continue
                }
                cursor = end
            } else {
                cursor = text.index(after: cursor)
            }
        }
        if plainStart < text.endIndex {
            parts.append(.text(String(text[plainStart..<text.endIndex])))
        }
        return parts
    }
}
