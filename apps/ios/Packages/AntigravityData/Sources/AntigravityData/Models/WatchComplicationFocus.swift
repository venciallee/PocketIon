import Foundation

/// The one thing the watch face says about all conversations: the first that is true. Offline and stale take the
/// place of needs you and running only, as on the mark (`PocketIonConversationState`).
public enum WatchComplicationFocus: Equatable, Sendable {
    case needsApproval(WatchPendingApproval)
    case running(WatchSessionSnapshot)
    case failed(WatchSessionSnapshot)
    case unread(WatchSessionSnapshot)
    case offline
    /// Something ran or waited, but iPhone has not confirmed it for a while.
    case stale
    case done(WatchSessionSnapshot)
    case ready
}

extension WatchCompanionSnapshot {
    public func complicationFocus(at date: Date) -> WatchComplicationFocus {
        let approval = activeApproval ?? sessions.first(where: { $0.status == .waitingApproval })?.pendingApproval
        let running = sessions.first(where: { $0.status == .running })
        let isStale = hasActiveWork && date.timeIntervalSince(generatedAt) >= WatchComplicationReloadPlan.staleAfter
        if activeDeviceOnline, !isStale {
            if let approval { return .needsApproval(approval) }
            if let running { return .running(running) }
        }
        let ended = firstEnded
        if let ended, ended.hasUnread { return ended.status == .error ? .failed(ended) : .unread(ended) }
        if !activeDeviceOnline { return .offline }
        if isStale { return .stale }
        return ended.map(WatchComplicationFocus.done) ?? .ready
    }

    /// The ended conversation the watch face can show: a failure nobody opened, then a new reply, then the last one done.
    var firstEnded: WatchSessionSnapshot? {
        sessions.first(where: { $0.status == .error && $0.hasUnread })
            ?? sessions.first(where: { $0.status == .done && $0.hasUnread })
            ?? sessions.first(where: { $0.status == .done })
    }
}
