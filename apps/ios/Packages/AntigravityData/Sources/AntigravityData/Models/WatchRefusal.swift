import Foundation

/// Why the iPhone didn't do what the Watch asked for. The Watch shows the words as they come.
public enum WatchRefusal: Equatable, Sendable {
    case notSent
    /// Somebody else was faster, or it was withdrawn.
    case alreadyAnswered
    /// It may have arrived.
    case notConfirmed
    case signIn
    case phoneOffline
    case offline(name: String)
    /// The Watch was locked, or not on the wrist.
    case unlockWatch
    /// Something waits that the Watch didn't show.
    case onlyOnIPhone
    /// The iPhone app has just been started and isn't there yet.
    case notReady

    public func words(_ language: AppLanguage) -> String {
        switch self {
        case .notSent: return PocketIonWords.notSent(language)
        case .alreadyAnswered: return PocketIonWords.alreadyAnswered(language)
        case .notConfirmed: return PocketIonWords.notConfirmed(language)
        case .signIn: return PocketIonWords.signInOnIPhone(language)
        case .phoneOffline: return PocketIonWords.iPhoneNoNetwork(language)
        case .offline(let name): return PocketIonWords.isOffline(name, language)
        case .unlockWatch: return PocketIonWords.unlockWatch(language)
        case .onlyOnIPhone: return PocketIonWords.approveOnIPhone(language)
        case .notReady: return PocketIonWords.openIPhoneToSync(language)
        }
    }
}

public extension WatchApprovalOutcome {
    var refusal: WatchRefusal? {
        switch self {
        case .resolved: return nil
        case .alreadySettled: return .alreadyAnswered
        case .unconfirmed: return .notConfirmed
        case .signInRequired: return .signIn
        case .notSent: return .notSent
        }
    }
}

public extension WatchCommandAck {
    static func refused(
        _ refusal: WatchRefusal,
        _ language: AppLanguage,
        updatedSnapshot: WatchCompanionSnapshot? = nil
    ) -> WatchCommandAck {
        WatchCommandAck(accepted: false, reason: refusal.words(language), updatedSnapshot: updatedSnapshot)
    }
}
