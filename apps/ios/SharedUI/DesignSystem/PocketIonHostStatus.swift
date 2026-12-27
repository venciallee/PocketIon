import AntigravityData
import SwiftUI

/// The words and the colour of what is shown of a computer. Kotlin twin: `HostStatusPresentation.kt`.
extension HostStatusShown {
    /// How a computer is, in one word: read aloud, and in lists that always say it.
    func hostStatusText(_ lang: AppLanguage) -> String {
        switch state {
        case .online: return PocketIonWords.online(lang)
        case .catchingUp, .syncing: return PocketIonWords.syncing(lang)
        case .delayed: return PocketIonWords.delayed(lang)
        case .trying: return reason == .reconnecting ? PocketIonWords.reconnecting(lang) : PocketIonWords.connecting(lang)
        case .offline: return PocketIonWords.offline(lang)
        }
    }

    /// For places that only speak up when something isn't as usual. Nil while a word would come too early.
    func hostStatusWord(_ lang: AppLanguage) -> String? {
        state == .online || state == .catchingUp ? nil : hostStatusText(lang)
    }

    /// What VoiceOver says about the selected computer.
    func selectedHostStatusText(_ lang: AppLanguage) -> String {
        switch reason {
        case .noNetwork: return PocketIonWords.noNetwork(lang)
        case .signIn: return PocketIonWords.signInNeeded(lang)
        case .none, .reconnecting: return hostStatusText(lang)
        }
    }

    /// The word next to the name in the capsule. The ring says enough, and "No Network" takes the place of the name.
    func hostPillWord(_ lang: AppLanguage) -> String? {
        guard state != .trying, reason != .noNetwork, hostStatusWord(lang) != nil else { return nil }
        return selectedHostStatusText(lang)
    }

    /// The cloud has the same colours: blue is only for what opens something (`STANDARD.md`, Colours).
    func hostStatusSlot() -> PocketIonAccentSlot {
        if state == .offline { return .coral }
        return state == .delayed || reason == .reconnecting ? .amber : .emerald
    }

    /// For the callers that still say which one it is.
    func hostStatusSlot(cloud _: Bool) -> PocketIonAccentSlot { hostStatusSlot() }
}
