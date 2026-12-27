import Foundation

/// The names that can be called with `/name`. They tell a skill from a command, and a command in the middle of a
/// sentence from a path. Mirrors `dev.antigravity.shared.model.KnownCommands`.
public struct KnownCommands: Sendable, Hashable {
    private let skills: Set<String>
    private let others: Set<String>
    /// Made once, because these names are part of the key under which every message is kept.
    private let digest: Int

    private init(skills: Set<String>, others: Set<String>) {
        self.skills = skills
        self.others = others
        var hasher = Hasher()
        hasher.combine(skills)
        hasher.combine(others)
        digest = hasher.finalize()
    }

    /// What can be called as long as the computer hasn't said more.
    public static let builtIn = KnownCommands([])

    /// The `commands` of the computer and those of Antigravity. What the app does by itself is never sent.
    public init(_ commands: [SlashCommandItem]) {
        let sent = (commands + SlashCommandItem.allCommands).filter { $0.executionKind != .clientAction && !$0.isPocketIonSection }
        self.init(skills: Self.names(sent.filter(\.isSkillSection)), others: Self.names(sent.filter { !$0.isSkillSection }))
    }

    public func contains(_ name: String) -> Bool {
        let key = Self.key(name)
        return skills.contains(key) || others.contains(key)
    }

    public func isSkill(_ name: String) -> Bool { skills.contains(Self.key(name)) }

    /// The same with one more `name`, for a skill that is gone from the computer.
    public func including(_ name: String?) -> KnownCommands {
        guard let name, !contains(name) else { return self }
        return KnownCommands(skills: skills, others: others.union([Self.key(name)]))
    }

    public func hash(into hasher: inout Hasher) { hasher.combine(digest) }

    private static func names(_ commands: [SlashCommandItem]) -> Set<String> {
        Set(commands.flatMap { $0.aliases + [$0.command, $0.wireName ?? ""] }.map(key)).subtracting([""])
    }

    private static func key(_ name: String) -> String {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return trimmed.hasPrefix("/") ? String(trimmed.dropFirst()) : trimmed
    }
}
