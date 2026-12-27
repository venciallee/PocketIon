import Foundation

/// What the box shows of a draft: the commands at its start that were `picked` from a list are chips, `text` is the rest.
/// The draft itself keeps them as words, so it is saved, sent and queued like a typed one and none of them gets lost.
/// Mirrors `dev.antigravity.shared.model.ComposerBoxText`.
public struct ComposerBoxText: Sendable, Equatable {
    public let picked: [String]
    public let text: String

    public init(picked: [String], text: String) {
        self.picked = picked
        self.text = text
    }

    /// Takes `draft` apart. A command that isn't one of `picked` was typed by hand and stays text.
    public init(_ draft: String, picked: Set<String>) {
        var chips: [String] = []
        var rest = draft[...]
        while let end = rest.firstIndex(of: " ") {
            let word = String(rest[..<end])
            guard picked.contains(word.lowercased()), !chips.contains(word) else { break }
            chips.append(word)
            rest = rest[rest.index(after: end)...]
        }
        self.init(picked: chips, text: String(rest))
    }

    /// The whole draft.
    public var draft: String { draft(text) }

    /// The whole draft, with `text` behind the chips.
    public func draft(_ text: String) -> String { picked.map { "\($0) " }.joined() + text }

    /// The draft after the chip of `command` was removed.
    public func draftWithout(_ command: String) -> String {
        ComposerBoxText(picked: picked.filter { $0 != command }, text: text).draft
    }

    /// The box after `item` was picked from the list for the `/name` at the end of the draft.
    public func picking(_ item: SlashCommandItem) -> ComposerBoxText {
        ComposerBoxText(
            SlashCommandItem.applySelection(item, toDraft: draft),
            picked: Set((picked + [item.command]).map { $0.lowercased() })
        )
    }

    /// The box with a `message` back under its text. The commands of the message that are `known` become chips, unless
    /// the box has one already (`hasCommand`): then they stay words in front of the message. A message that the box
    /// begins with is there already.
    public func restoring(_ message: String, known: KnownCommands, hasCommand: Bool? = nil) -> ComposerBoxText {
        let trimmed = message.trimmingCharacters(in: .whitespacesAndNewlines)
        if draft.hasPrefix(trimmed), draft.dropFirst(trimmed.count).first?.isWhitespace != false { return self }
        let commands = (hasCommand ?? !picked.isEmpty)
            ? []
            : UserPromptCapsuleParser.leadingSlashCommandRanges(trimmed).prefix { known.contains(String(trimmed[$0])) }
        let words = trimmed[(commands.last?.upperBound ?? trimmed.startIndex)...]
        return ComposerBoxText(
            picked: picked + commands.map { String(trimmed[$0]) },
            text: UnsentQueuedMessageTombstone.merge(String(words), intoDraft: text)
        )
    }
}
