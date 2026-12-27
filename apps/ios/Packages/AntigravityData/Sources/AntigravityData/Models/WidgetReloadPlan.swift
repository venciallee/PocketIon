import Foundation

/// Decides when the Home Screen and Lock Screen widgets are drawn again. iOS allows only so many redraws a day, so
/// progress waits for its turn. A dot that goes on or out doesn't: it has to go out when the conversation is opened.
public struct WidgetReloadPlan: Equatable, Sendable {
    public struct Row: Equatable, Sendable {
        let id: String
        let phase: AntigravityActivityAttributes.Phase
        let currentStepIndex: Int
        let totalSteps: Int

        public init(id: String, phase: AntigravityActivityAttributes.Phase, currentStepIndex: Int, totalSteps: Int) {
            self.id = id
            self.phase = phase
            self.currentStepIndex = currentStepIndex
            self.totalSteps = totalSteps
        }
    }

    public struct Content: Equatable, Sendable {
        let isHostOnline: Bool
        let waitingCount: Int
        let runningCount: Int
        let rows: [Row]

        public init(isHostOnline: Bool, waitingCount: Int, runningCount: Int, rows: [Row]) {
            self.isHostOnline = isHostOnline
            self.waitingCount = waitingCount
            self.runningCount = runningCount
            self.rows = rows
        }

        /// Which conversations are shown, and how they are. Running ones only count: each step puts another one of
        /// them first, and that is progress.
        private var states: (settled: Set<String>, running: Int) {
            let settled = rows.filter { $0.phase != .running }.map { "\($0.phase.rawValue):\($0.id)" }
            return (Set(settled), rows.count - settled.count)
        }

        func showsSameStates(as other: Content) -> Bool {
            states == other.states
        }
    }

    /// Shortest time between redraws that only move the progress along.
    public static let progressInterval: TimeInterval = 60

    private struct Shown: Equatable, Sendable {
        let content: Content
        let reloadedAt: Date
    }

    private var shown: Shown?

    public init() {}

    public func isDue(for content: Content, now: Date) -> Bool {
        guard let shown else { return true }
        if content != shown.content {
            if content.waitingCount > 0 || !content.isHostOnline || !shown.content.isHostOnline { return true }
            if !content.showsSameStates(as: shown.content) { return true }
        }
        return !(0..<Self.progressInterval).contains(now.timeIntervalSince(shown.reloadedAt))
    }

    public func showing(_ content: Content, at date: Date) -> WidgetReloadPlan {
        var next = self
        next.shown = Shown(content: content, reloadedAt: date)
        return next
    }
}
