import Foundation

/// Encodes user prompts containing inline `/command` and `/skill` tokens into upstream
/// Antigravity Desktop `TextOrScopeItem` (`SendUserCascadeMessage.items`) JSON objects.
///
/// Mirrors KMP `SlashCommandPromptEncoder` 1:1 so iOS direct Swift RPCs and KMP/Android
/// emit identical wire payloads (`{"text": ...}` interleaved with
/// `{"item": {"slashCommand": {"info": {...}}}}`).
public enum SlashCommandPromptEncoder: Sendable {
    public struct EncodedPrompt: Sendable, Equatable {
        public let items: [JSONValue]
        public let matchedCommandNamesLowercased: Set<String>

        public init(items: [JSONValue], matchedCommandNamesLowercased: Set<String>) {
            self.items = items
            self.matchedCommandNamesLowercased = matchedCommandNamesLowercased
        }
    }

    private static let trailingPunctuation: Set<Character> = [",", ".", ";", "!", "?", ")", "]", "}"]

    private static func enrich(_ existing: SlashCommandItem, with incoming: SlashCommandItem) -> SlashCommandItem {
        var merged = existing
        if (merged.definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
           let incomingPath = incoming.definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines),
           !incomingPath.isEmpty {
            merged.definitionPath = incomingPath
        }
        if (merged.modelFacingText?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
           let incomingMft = incoming.modelFacingText?.trimmingCharacters(in: .whitespacesAndNewlines),
           !incomingMft.isEmpty {
            merged.modelFacingText = incomingMft
        }
        if (merged.slashCommandType?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
           let incomingType = incoming.slashCommandType?.trimmingCharacters(in: .whitespacesAndNewlines),
           !incomingType.isEmpty {
            merged.slashCommandType = incomingType
        }
        if (merged.wireName?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
           let incomingWire = incoming.wireName?.trimmingCharacters(in: .whitespacesAndNewlines),
           !incomingWire.isEmpty {
            merged.wireName = incomingWire
        }
        return merged
    }

    /// Builds a lowercase lookup map from `/command`, `wireName`, and `aliases` to `SlashCommandItem`,
    /// excluding local `.clientAction` and `.pocketIon` commands that are never sent as agent scope items.
    /// On duplicate keys, backfills missing `definitionPath`, `modelFacingText`, `slashCommandType`, and `wireName`.
    public static func buildLookup(from knownSlashCommands: [SlashCommandItem]) -> [String: SlashCommandItem] {
        var lookup: [String: SlashCommandItem] = [:]

        func upsert(_ rawKey: String, item: SlashCommandItem) {
            let key = normalizedCommandKey(rawKey)
            guard !key.isEmpty else { return }
            if let existing = lookup[key] {
                lookup[key] = enrich(existing, with: item)
            } else {
                lookup[key] = item
            }
        }

        for item in knownSlashCommands {
            guard item.executionKind != .clientAction, item.category != .pocketIon else { continue }
            upsert(item.command, item: item)
            if let wire = item.wireName, !wire.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                upsert(wire, item: item)
            }
        }
        for item in knownSlashCommands {
            guard item.executionKind != .clientAction, item.category != .pocketIon else { continue }
            for alias in item.aliases {
                upsert(alias, item: item)
            }
        }
        return lookup
    }

    /// Tokenizes `message` around single-segment `/command` tokens occurring at start-of-string
    /// or after whitespace that match `knownSlashCommands` (excluding `.clientAction` and `.pocketIon`).
    /// When exact lookup misses, strips trailing punctuation (`,.;!?)]}`) so prose like `"use /gemini-app, please"`
    /// matches `/gemini-app` and preserves `", please"` in the following text run.
    /// When no slash command matches, emits `[.object(["text": .string(message)])]` unchanged.
    public static func encodeMessageItems(
        message: String,
        knownSlashCommands: [SlashCommandItem]
    ) -> EncodedPrompt {
        let lookup = buildLookup(from: knownSlashCommands)
        guard !lookup.isEmpty, !message.isEmpty else {
            return EncodedPrompt(
                items: [.object(["text": .string(message)])],
                matchedCommandNamesLowercased: []
            )
        }

        var items: [JSONValue] = []
        var matchedNames = Set<String>()
        var pendingTextStart = message.startIndex
        var cursor = message.startIndex
        var didMatchAny = false

        while cursor < message.endIndex {
            let atBoundary = (cursor == message.startIndex) || message[message.index(before: cursor)].isWhitespace
            if atBoundary, message[cursor] == "/" {
                var tokenEnd = message.index(after: cursor)
                while tokenEnd < message.endIndex, !message[tokenEnd].isWhitespace {
                    tokenEnd = message.index(after: tokenEnd)
                }

                var matchedEnd: String.Index? = nil
                var matchedItem: SlashCommandItem? = nil

                let exactToken = message[cursor..<tokenEnd]
                let exactBody = exactToken.dropFirst()
                if !exactBody.isEmpty,
                   !exactBody.contains("/"),
                   let exact = lookup[String(exactToken).lowercased()] {
                    matchedEnd = tokenEnd
                    matchedItem = exact
                } else {
                    var trimmedEnd = tokenEnd
                    while trimmedEnd > message.index(after: cursor) {
                        let prev = message.index(before: trimmedEnd)
                        guard trailingPunctuation.contains(message[prev]) else { break }
                        trimmedEnd = prev
                    }
                    if trimmedEnd < tokenEnd {
                        let trimmedToken = message[cursor..<trimmedEnd]
                        let trimmedBody = trimmedToken.dropFirst()
                        if !trimmedBody.isEmpty,
                           !trimmedBody.contains("/"),
                           let trimmedMatch = lookup[String(trimmedToken).lowercased()] {
                            matchedEnd = trimmedEnd
                            matchedItem = trimmedMatch
                        }
                    }
                }

                if let matchedEnd, let matched = matchedItem {
                    if pendingTextStart < cursor {
                        items.append(.object(["text": .string(String(message[pendingTextStart..<cursor]))]))
                    }
                    let matchedBody = message[cursor..<matchedEnd].dropFirst()
                    items.append(makeSlashCommandScopeItem(for: matched))
                    matchedNames.insert(matched.resolvedWireName.lowercased())
                    matchedNames.insert(String(matchedBody).lowercased())
                    didMatchAny = true
                    pendingTextStart = matchedEnd
                    cursor = matchedEnd
                    continue
                }
                cursor = tokenEnd
                continue
            }
            cursor = message.index(after: cursor)
        }

        guard didMatchAny else {
            return EncodedPrompt(
                items: [.object(["text": .string(message)])],
                matchedCommandNamesLowercased: []
            )
        }

        if pendingTextStart < message.endIndex {
            items.append(.object(["text": .string(String(message[pendingTextStart..<message.endIndex]))]))
        }
        return EncodedPrompt(items: items, matchedCommandNamesLowercased: matchedNames)
    }

    /// Builds a structured `TextOrScopeItem` JSON object for a `SlashCommandItem`.
    public static func makeSlashCommandScopeItem(for item: SlashCommandItem) -> JSONValue {
        let name = item.resolvedWireName
        let type: String = {
            if let explicit = item.slashCommandType?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            return item.isSkillSection ? "SLASH_COMMAND_TYPE_SKILL" : "SLASH_COMMAND_TYPE_SYSTEM"
        }()

        var info: [String: JSONValue] = [
            "name": .string(name),
            "type": .string(type)
        ]
        if let mft = item.resolvedModelFacingText, !mft.isEmpty {
            info["modelFacingText"] = .string(mft)
        }
        if let defPath = item.definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines), !defPath.isEmpty {
            info["definitionPath"] = .string(defPath)
        }
        let displayName = item.title.trimmingCharacters(in: .whitespacesAndNewlines)
        if !displayName.isEmpty {
            info["displayName"] = .string(displayName)
        }

        return .object([
            "item": .object([
                "slashCommand": .object([
                    "info": .object(info)
                ])
            ])
        ])
    }

    /// Builds an enriched `TextOrScopeItem` for an inline `ComposerNameRef`
    /// (command, skill, workflow, or MCP prompt), looking up live wire metadata from `knownSlashCommands`.
    public static func makeNameSlashCommandScopeItem(
        ref: ComposerNameRef,
        knownSlashCommands: [SlashCommandItem] = []
    ) -> JSONValue? {
        var cmdName = ref.label.trimmingCharacters(in: .whitespacesAndNewlines)
        if cmdName.hasPrefix("/") || cmdName.hasPrefix("@") {
            cmdName = String(cmdName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        let rawAddr = ref.address.trimmingCharacters(in: .whitespacesAndNewlines)
        let rawName = cmdName.isEmpty ? rawAddr : cmdName
        guard !rawName.isEmpty else { return nil }

        let lookup = buildLookup(from: knownSlashCommands)
        let matched = lookup["/\(rawName.lowercased())"]
            ?? (!rawAddr.isEmpty && !rawAddr.contains("/") ? lookup["/\(rawAddr.lowercased())"] : nil)
        let resolvedName = matched?.resolvedWireName ?? rawName

        let cmdType: String = {
            if let explicit = matched?.slashCommandType?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            return (ref.kind == .skill || matched?.isSkillSection == true)
                ? "SLASH_COMMAND_TYPE_SKILL"
                : "SLASH_COMMAND_TYPE_SYSTEM"
        }()

        let addrPath: String? = {
            if rawAddr.lowercased().hasPrefix("file://") {
                let normalized = RemoteFolderPathUtils.fileUriToPath(rawAddr).trimmingCharacters(in: .whitespacesAndNewlines)
                return normalized.isEmpty ? nil : normalized
            }
            return rawAddr.hasPrefix("/") ? rawAddr : nil
        }()
        let definitionPath: String? = {
            if let matchedPath = matched?.definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines), !matchedPath.isEmpty {
                return matchedPath
            }
            return addrPath
        }()

        let modelFacingText: String? = {
            if let matchedMft = matched?.resolvedModelFacingText, !matchedMft.isEmpty {
                return matchedMft
            }
            if cmdType.uppercased().contains("SKILL"), let definitionPath, !definitionPath.isEmpty {
                return "<SKILL>The user requested you read and use the \"\(resolvedName)\" skill. The path to the skill file is:\n\(definitionPath)</SKILL>"
            }
            return nil
        }()

        let displayName: String? = {
            if let title = matched?.title.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty {
                return title
            }
            return cmdName.isEmpty ? nil : cmdName
        }()

        var info: [String: JSONValue] = [
            "name": .string(resolvedName),
            "type": .string(cmdType)
        ]
        if let modelFacingText, !modelFacingText.isEmpty {
            info["modelFacingText"] = .string(modelFacingText)
        }
        if let definitionPath, !definitionPath.isEmpty {
            info["definitionPath"] = .string(definitionPath)
        }
        if let displayName, !displayName.isEmpty {
            info["displayName"] = .string(displayName)
        }

        return .object([
            "item": .object([
                "slashCommand": .object([
                    "info": .object(info)
                ])
            ])
        ])
    }

    /// Builds an enriched `TextOrScopeItem` for an attached `.skill` or `.action` chip,
    /// returning `nil` if the command was already emitted inline (deduped by lowercased name).
    public static func makeAttachmentSlashCommandScopeItem(
        chip: ComposerAttachmentChip,
        knownSlashCommands: [SlashCommandItem],
        alreadyEmittedLowercased: inout Set<String>
    ) -> JSONValue? {
        var cmdName = chip.label.trimmingCharacters(in: .whitespacesAndNewlines)
        if cmdName.hasPrefix("/") || cmdName.hasPrefix("@") {
            cmdName = String(cmdName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        let rawName = cmdName.isEmpty ? chip.targetUri.trimmingCharacters(in: .whitespacesAndNewlines) : cmdName
        guard !rawName.isEmpty else { return nil }

        let lookup = buildLookup(from: knownSlashCommands)
        let matched = lookup["/\(rawName.lowercased())"]
        let resolvedName = matched?.resolvedWireName ?? rawName
        let dedupKey = resolvedName.lowercased()
        if alreadyEmittedLowercased.contains(dedupKey) || alreadyEmittedLowercased.contains(rawName.lowercased()) {
            return nil
        }
        alreadyEmittedLowercased.insert(dedupKey)
        alreadyEmittedLowercased.insert(rawName.lowercased())

        let cmdType: String = {
            if let explicit = matched?.slashCommandType?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            return chip.kind == .skill ? "SLASH_COMMAND_TYPE_SKILL" : "SLASH_COMMAND_TYPE_SYSTEM"
        }()

        let chipUri = chip.targetUri.trimmingCharacters(in: .whitespacesAndNewlines)
        let chipPath: String? = {
            if chipUri.lowercased().hasPrefix("file://") {
                let normalized = RemoteFolderPathUtils.fileUriToPath(chipUri).trimmingCharacters(in: .whitespacesAndNewlines)
                return normalized.isEmpty ? nil : normalized
            }
            return chipUri.hasPrefix("/") ? chipUri : nil
        }()
        let definitionPath: String? = {
            if let matchedPath = matched?.definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines), !matchedPath.isEmpty {
                return matchedPath
            }
            return chipPath
        }()

        let modelFacingText: String? = {
            if let matchedMft = matched?.resolvedModelFacingText, !matchedMft.isEmpty {
                return matchedMft
            }
            if cmdType.uppercased().contains("SKILL"), let definitionPath, !definitionPath.isEmpty {
                return "<SKILL>The user requested you read and use the \"\(resolvedName)\" skill. The path to the skill file is:\n\(definitionPath)</SKILL>"
            }
            return nil
        }()

        let displayName: String? = {
            if let title = matched?.title.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty {
                return title
            }
            return cmdName.isEmpty ? nil : cmdName
        }()

        var info: [String: JSONValue] = [
            "name": .string(resolvedName),
            "type": .string(cmdType)
        ]
        if let modelFacingText, !modelFacingText.isEmpty {
            info["modelFacingText"] = .string(modelFacingText)
        }
        if let definitionPath, !definitionPath.isEmpty {
            info["definitionPath"] = .string(definitionPath)
        }
        if let displayName, !displayName.isEmpty {
            info["displayName"] = .string(displayName)
        }

        return .object([
            "item": .object([
                "slashCommand": .object([
                    "info": .object(info)
                ])
            ])
        ])
    }

    private static func normalizedCommandKey(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !trimmed.isEmpty else { return "" }
        return trimmed.hasPrefix("/") ? trimmed : "/\(trimmed)"
    }
}
