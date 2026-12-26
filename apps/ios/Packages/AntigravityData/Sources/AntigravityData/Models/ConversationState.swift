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
    /// What the widgets and the Watch show of a conversation.
    ///
    /// Mirrors `CascadeSummary.conversationState` in `ConversationState.kt`.
    public init(of summary: CascadeSummary) {
        let state = PocketIonConversationState.of(
            status: summary.status,
            hasPendingInteraction: summary.hasPendingInteraction,
            isUnread: summary.isUnread,
            isBackgroundWorking: summary.isBackgroundWorking,
            hasRunningSubagents: summary.hasRunningSubagents,
            isConnected: true
        )
        switch state {
        case .needsYou: self = .waitingApproval
        case .running: self = .running
        case .failed: self = .failed
        case .unread: self = .unread
        case .read, .notConnected: self = .completed
        }
    }
}

extension CascadeSummary {
    /// `statusSubtitle` after your Deny, until the computer sends the next state.
    static let deniedSubtitle = "Denied · Awaiting instructions"

    var hasPendingInteraction: Bool {
        !(pendingInteractionTitle ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}

extension PocketIonConversationState {
    /// The one rule for the lists (`SidebarTaskStatusHelper`), the mark, the widgets and the Watch.
    static func of(
        status: CortexStepStatus,
        hasPendingInteraction: Bool,
        isUnread: Bool,
        isBackgroundWorking: Bool,
        hasRunningSubagents: Bool,
        isConnected: Bool
    ) -> PocketIonConversationState {
        of(
            // An agent that ended can still have a helper that asks or works.
            needsYou: hasPendingInteraction || status == .waiting || status == .blocked,
            running: status == .inProgress || status == .pending || isBackgroundWorking || hasRunningSubagents,
            // Opening it or marking it as read puts the dot out, as it does for every other end.
            failed: status == .error && isUnread,
            unread: isUnread,
            connected: isConnected
        )
    }
}

extension PocketIonConversationState {
    /// Grey says that it can't be trusted to be up to date. A failure and a new reply can't get old, so they keep the mark's colours.
    public func hasGreyMark(isConnected: Bool) -> Bool {
        !isConnected && accent == nil
    }
}
