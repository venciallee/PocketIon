import Foundation

extension AntigravitySessionStore {
    /// The computers are reached over the relay: a refusal there is about the Google sign-in, not about the pairing.
    public var isOverRelay: Bool { activeHost.channel == .cloudRelay }

    /// `openConversationComputerName` for an answer that may come after another conversation was opened: then it is
    /// `nil`, because it isn't certain any more.
    func conversationComputerName(of cascadeId: String) -> String? {
        cascadeId == activeCascadeId ? openConversationComputerName(appearancePreferences.language) : nil
    }
}
