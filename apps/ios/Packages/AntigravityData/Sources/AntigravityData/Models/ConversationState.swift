import Foundation

extension AntigravityActivityAttributes.Phase {
    /// The state of a conversation, from what the app knows about it. The mark, the island and the widgets take
    /// their dot, colour and word from the state, so one conversation says the same everywhere.
    ///
    /// Mirrors `ConversationState.kt`.
    public func conversationState(isConnected: Bool = true) -> PocketIonConversationState {
        PocketIonConversationState.of(
            needsYou: self == .waitingApproval,
            running: self == .running,
            failed: self == .failed,
            unread: self == .unread,
            connected: isConnected
        )
    }
}

extension AntigravityActivityAttributes.Phase {
    /// What the widgets show of a conversation. Opening it or marking it as read puts the dot out, also after a
    /// failure, as in the lists (`SidebarTaskStatusHelper`).
    ///
    /// Mirrors `CascadeSummary.conversationState` in `ConversationState.kt`.
    public init(of summary: CascadeSummary) {
        if summary.status == .waiting || summary.status == .blocked {
            self = .waitingApproval
        } else if summary.isEffectivelyRunning {
            self = .running
        } else if summary.isUnread {
            self = summary.status == .error ? .failed : .unread
        } else {
            self = .completed
        }
    }
}

extension PocketIonConversationState {
    /// Grey says that it can't be trusted to be up to date. A failure and a new reply can't get old, so they keep the mark's colours.
    public func hasGreyMark(isConnected: Bool) -> Bool {
        !isConnected && accent == nil
    }
}
