import Foundation

// What the Watch says about the way to the agent: Watch, iPhone, internet, computer.

public extension WatchLinkState {
    /// In place of the computer's name: No iPhone.
    func shortWords(_ language: AppLanguage) -> String? {
        switch self {
        case .phoneUnreachable: return PocketIonWords.noIPhone(language)
        case .phoneNoNetwork: return PocketIonWords.noNetwork(language)
        case .ok, .hostOffline, .signInNeeded: return nil
        }
    }

    /// In place of the approval buttons while the way to the computer is broken.
    func dockWords(_ language: AppLanguage) -> String? {
        if let short = shortWords(language) { return short }
        switch self {
        case .hostOffline(let name): return PocketIonWords.whatOffline(name, language)
        case .signInNeeded: return PocketIonWords.signInOnIPhone(language)
        case .ok, .phoneUnreachable, .phoneNoNetwork: return nil
        }
    }

    /// What to do about it, on Computers.
    func helpWords(_ language: AppLanguage) -> String? {
        switch self {
        case .phoneUnreachable: return PocketIonWords.bringIPhoneNearby(language)
        case .phoneNoNetwork: return PocketIonWords.connectIPhone(language)
        case .signInNeeded: return PocketIonWords.openIPhoneToSignIn(language)
        case .ok, .hostOffline: return nil
        }
    }

    /// Over a locked Hold to allow.
    func blockedWords(_ language: AppLanguage) -> String? {
        if case .phoneUnreachable = self { return PocketIonWords.needsIPhoneToApprove(language) }
        return brokenWords(language)
    }

    /// Over a locked Hold to answer.
    func blockedAnswerWords(_ language: AppLanguage) -> String? {
        if case .phoneUnreachable = self { return PocketIonWords.needsIPhoneToAnswer(language) }
        return brokenWords(language)
    }

    private func brokenWords(_ language: AppLanguage) -> String? {
        switch self {
        case .phoneNoNetwork: return PocketIonWords.iPhoneNoNetwork(language)
        case .hostOffline(let name): return PocketIonWords.isOffline(name, language)
        case .signInNeeded: return PocketIonWords.signInOnIPhone(language)
        case .ok, .phoneUnreachable: return nil
        }
    }

    /// What a message waits for, after Queued.
    func queuedReason(_ language: AppLanguage) -> String {
        switch self {
        case .phoneUnreachable: return PocketIonWords.forIPhone(language)
        case .phoneNoNetwork: return PocketIonWords.noNetwork(language)
        case .hostOffline(let name): return PocketIonWords.whatOffline(name, language)
        case .signInNeeded: return PocketIonWords.signInNeeded(language)
        case .ok: return PocketIonWords.sending(language)
        }
    }
}

public extension WatchCompanionSnapshot {
    /// The chosen computer refuses the sign-in, or with all of them shown one of them does.
    var needsSignIn: Bool {
        isShowingAllHosts
            ? concreteDevices.contains { $0.needsSignIn == true }
            : devices.first { $0.id == activeDeviceId }?.needsSignIn == true
    }

    /// The Watch speaks the language of the iPhone app. Before the first sync there is only its own.
    var language: AppLanguage {
        SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: preferredLanguageCode) ? .zhHans : .english
    }
}
