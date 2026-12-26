import Foundation

public extension PendingDraftConversation {
    var isAutomation: Bool {
        workflowCommand?.lowercased() == "/automation"
    }

    func barTitle(_ language: AppLanguage) -> String { StoredTitle.shown(title, language) }
}

/// What is stored until a conversation has a name is a mark for the code that sends it, not a word for people.
public enum StoredTitle {
    public static func shown(_ title: String, _ language: AppLanguage) -> String {
        switch title {
        case "New Automation": return PocketIonWords.newAutomation(language)
        case CascadeSummaryTitleResolver.placeholderTitle: return PocketIonWords.newConversation(language)
        default: return title
        }
    }
}

/// What stands in the middle of a page nobody has written in yet. The same as `NewPageMiddle` in the shared module.
public enum NewPageMiddle: Equatable, Sendable {
    case automation
    case conversation
    case computerOffline(name: String, canPickAnother: Bool)
    case noInternet

    /// `computers` is how many can be picked below, the one that is picked included.
    public static func of(
        _ draft: PendingDraftConversation,
        isComputerOffline: Bool,
        hasInternet: Bool,
        computerName: String,
        computers: Int
    ) -> Self {
        if isComputerOffline {
            return hasInternet ? .computerOffline(name: computerName, canPickAnother: computers > 1) : .noInternet
        }
        return draft.isAutomation ? .automation : .conversation
    }

    /// Nothing can be sent now, and looking again may change that.
    public var canRetry: Bool {
        switch self {
        case .automation, .conversation: return false
        case .computerOffline, .noInternet: return true
        }
    }

    public func title(_ language: AppLanguage) -> String {
        switch self {
        case .automation: return PocketIonWords.whatToRun(language)
        case .conversation: return PocketIonWords.whatToBuild(language)
        case .computerOffline(let name, _): return PocketIonWords.isOffline(name, language)
        case .noInternet: return PocketIonWords.noInternet(language)
        }
    }

    /// nil: the title says it all.
    public func line(_ language: AppLanguage) -> String? {
        switch self {
        case .automation: return PocketIonWords.agentSetsItUp(language)
        case .conversation: return nil
        case .computerOffline(_, let canPickAnother):
            return canPickAnother ? PocketIonWords.sendWhenItIsBackOrPick(language) : PocketIonWords.sendWhenItIsBack(language)
        case .noInternet: return PocketIonWords.sendWhenOnline(language)
        }
    }
}
