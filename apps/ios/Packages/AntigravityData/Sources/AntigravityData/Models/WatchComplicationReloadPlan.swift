import Foundation

/// Decides when the status complication is redrawn. It has no timer of its own, so a change that is not
/// passed on here stays invisible on the watch face.
public struct WatchComplicationReloadPlan: Equatable, Sendable {
    public enum Step: Equatable, Sendable {
        case none
        case now
        case later(TimeInterval)
    }

    private struct Shown: Equatable, Sendable {
        let content: String
        let status: String
        let generatedAt: Date
        let reloadedAt: Date
    }

    /// Progress of a running task older than this is shown as out of date.
    public static let staleAfter: TimeInterval = 600
    /// Shortest time between redraws that only move the progress along.
    public static let progressInterval: TimeInterval = 60

    private var shown: Shown?

    public init() {}

    public func step(for snapshot: WatchCompanionSnapshot, now: Date) -> Step {
        guard let shown else { return .now }
        guard snapshot.complicationStatusSignature == shown.status else { return .now }
        if snapshot.complicationContentSignature != shown.content {
            let elapsed = now.timeIntervalSince(shown.reloadedAt)
            return (0..<Self.progressInterval).contains(elapsed) ? .later(Self.progressInterval - elapsed) : .now
        }
        return snapshot.confirmsLongRunningWork(since: shown.generatedAt) ? .now : .none
    }

    public func showing(_ snapshot: WatchCompanionSnapshot, at date: Date) -> WatchComplicationReloadPlan {
        var next = self
        next.shown = Shown(
            content: snapshot.complicationContentSignature,
            status: snapshot.complicationStatusSignature,
            generatedAt: snapshot.generatedAt,
            reloadedAt: date
        )
        return next
    }
}

extension WatchCompanionSnapshot {
    /// Whether nothing but time has passed, yet the watch face needs to hear that work still goes on. It
    /// would otherwise call a long step out of date.
    func confirmsLongRunningWork(since lastGeneratedAt: Date?) -> Bool {
        guard hasActiveWork, let lastGeneratedAt else { return false }
        return generatedAt.timeIntervalSince(lastGeneratedAt) >= WatchComplicationReloadPlan.staleAfter / 2
    }
}
