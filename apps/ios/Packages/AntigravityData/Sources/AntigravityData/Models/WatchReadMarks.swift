import Foundation

/// Conversations opened on the Watch. The dot goes out at once and stays out, although iPhone may go on calling them
/// unread until it has heard of it.
public struct WatchReadMarks: Equatable, Sendable {
    /// After this time iPhone has heard of it. If it still says unread, the computer has refused.
    static let answerTime: TimeInterval = 60

    private enum Delivery: Equatable, Sendable {
        case waiting
        case sent(at: Date)
        case answered
    }

    private struct Mark: Equatable, Sendable {
        let status: WatchSessionStatus
        let lastStepIndex: Int
        var delivery: Delivery

        func isAbout(_ session: WatchSessionSnapshot) -> Bool {
            status == session.status && lastStepIndex == session.lastStepIndex
        }
    }

    private var marks: [String: Mark] = [:]

    public init() {}

    /// Whether there is something in it that was not on the Watch yet when it was read last. If iPhone calls the same
    /// content unread again, somebody wanted it to be.
    public func isNews(_ session: WatchSessionSnapshot) -> Bool {
        session.hasUnread && marks[session.cascadeId]?.isAbout(session) != true
    }

    public func reading(_ session: WatchSessionSnapshot) -> WatchReadMarks {
        setting(Mark(status: session.status, lastStepIndex: session.lastStepIndex, delivery: .waiting), for: session.cascadeId)
    }

    /// What iPhone has to be told: the conversation and the step it was read up to.
    public var waiting: [String: Int] {
        marks.filter { $0.value.delivery == .waiting }.mapValues(\.lastStepIndex)
    }

    public func sent(_ cascadeId: String, at date: Date) -> WatchReadMarks {
        guard var mark = marks[cascadeId], mark.delivery == .waiting else { return self }
        mark.delivery = .sent(at: date)
        return setting(mark, for: cascadeId)
    }

    /// What iPhone said about a conversation at `date`, with the dot out where it was read here.
    public func received(
        _ session: WatchSessionSnapshot,
        from date: Date
    ) -> (marks: WatchReadMarks, session: WatchSessionSnapshot) {
        guard var mark = marks[session.cascadeId], mark.isAbout(session), mark.delivery != .answered else {
            return (self, session)
        }
        let isOverdue = if case .sent(let sentAt) = mark.delivery {
            date.timeIntervalSince(sentAt) >= Self.answerTime
        } else {
            false
        }
        guard session.hasUnread, !isOverdue else {
            mark.delivery = .answered
            return (setting(mark, for: session.cascadeId), session)
        }
        var read = session
        read.hasUnread = false
        return (self, read)
    }

    private func setting(_ mark: Mark, for cascadeId: String) -> WatchReadMarks {
        var next = self
        next.marks[cascadeId] = mark
        return next
    }
}
