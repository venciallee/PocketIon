import Foundation

extension AntigravitySessionStore {
    /// `openConversationComputerName` for an answer that may come after another conversation was opened: then it is
    /// `nil`, because it isn't certain any more.
    func conversationComputerName(of cascadeId: String) -> String? {
        cascadeId == activeCascadeId ? openConversationComputerName(appearancePreferences.language) : nil
    }
}
