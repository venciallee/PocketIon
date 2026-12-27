import Foundation

/// A part of a command that can do harm, found in its words alone.
public struct CommandRiskToken: Hashable, Sendable {
    public let token: String
    public let isCritical: Bool

    public init(token: String, isCritical: Bool) {
        self.token = token
        self.isCritical = isCritical
    }

    private static let rules: [(needle: String, token: String, isCritical: Bool)] = [
        ("rm -rf", "rm -rf", true),
        ("rm -r ", "rm -r", true),
        ("rm -fr", "rm -fr", true),
        ("git reset --hard", "git reset --hard", true),
        ("git push --force", "git push --force", true),
        ("git push -f", "git push -f", true),
        ("chmod 777", "chmod 777", true),
        ("mkfs", "mkfs", true),
        ("dd if=", "dd if=", true),
        ("--network host", "--network host", false),
        ("--network=host", "--network=host", false),
        ("--privileged", "--privileged", true),
        ("sudo ", "sudo", true),
        ("curl ", "curl", false),
        ("wget ", "wget", false),
        ("ssh ", "ssh", false),
        ("scp ", "scp", false),
        ("docker run", "docker run", false),
        ("chmod ", "chmod", false),
        ("chown ", "chown", false),
    ]

    public static func found(in command: String) -> [CommandRiskToken] {
        let command = command.lowercased()
        return rules.reduce(into: []) { found, rule in
            guard command.contains(rule.needle), !found.contains(where: { $0.token == rule.token }) else { return }
            found.append(CommandRiskToken(token: rule.token, isCritical: rule.isCritical))
        }
    }
}

/// What a command can do that has no way back. iPhone and Watch say it with the same words.
public enum CommandDanger: CaseIterable, Sendable {
    case deletes, git, privileges

    public func isIn(_ tokens: [CommandRiskToken]) -> Bool {
        tokens.contains { token in
            switch self {
            case .deletes: return token.token.hasPrefix("rm ") || token.token == "mkfs" || token.token == "dd if="
            case .git: return token.token.hasPrefix("git ")
            case .privileges: return ["sudo", "--privileged", "chmod 777", "chmod", "chown"].contains(token.token)
            }
        }
    }

    public static func found(in command: String) -> [CommandDanger] {
        let tokens = CommandRiskToken.found(in: command)
        return allCases.filter { $0.isIn(tokens) }
    }

    public func words(_ language: AppLanguage) -> String {
        switch self {
        case .deletes: return PocketIonWords.deletesFiles(language)
        case .git: return PocketIonWords.destructiveGit(language)
        case .privileges: return PocketIonWords.elevatedPrivileges(language)
        }
    }
}

public extension WatchPendingApproval {
    /// The question over a command names the computer it runs on. Anything else has its own.
    func question(_ language: AppLanguage) -> String {
        if let question = subject?.question(language) { return question }
        if isWholeCommand == true {
            return hostName.map { PocketIonWords.runOn($0, language) } ?? PocketIonWords.runThisCommand(language)
        }
        // Older iPhones and requests without words of their own send a placeholder in English.
        let placeholders = ["", "Approval required", "Run this command?"]
        return placeholders.contains(promptTitle) ? PocketIonConversationState.needsYou.word(language) ?? "" : promptTitle
    }

    /// `nil` when nothing in it is known to do harm.
    func dangerWords(_ language: AppLanguage) -> String? {
        let dangers = CommandDanger.found(in: commandLine)
        return dangers.isEmpty ? nil : dangers.map { $0.words(language) }.joined(separator: " · ")
    }
}
