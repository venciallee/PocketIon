import Foundation

/// Rules for a queued message that is waiting for a connection. Matches KMP `OutboxRetryPolicy`.
///
/// Nothing was sent while a message waits, so waiting never uses up its send attempts. It ends when the
/// message is `AntigravitySessionStore.staleOutboxTTLSeconds` old and the user has to confirm sending it.
internal enum OutboxWaitPolicy {
    /// How long the replay loop keeps looking at a queue that stands still after every message should have left it.
    static let stuckMarginSeconds: TimeInterval = 60

    /// A message this close to its next attempt counts as due.
    static let dueToleranceSeconds: TimeInterval = 0.05

    /// Delay before looking again. It follows the age of the message: 2 s, 5 s, 12 s, then every 25 s.
    static func waitDelay(age: TimeInterval, delays: [TimeInterval]) -> TimeInterval {
        guard let longest = delays.last else { return 0 }
        var elapsed: TimeInterval = 0
        for delay in delays {
            elapsed += delay
            if elapsed > age { return delay }
        }
        return longest
    }

    static func hasWaitedTooLong(createdAt: Date, now: Date) -> Bool {
        now.timeIntervalSince(createdAt) > AntigravitySessionStore.staleOutboxTTLSeconds
    }

    /// The phone refused the request itself or never got it onto the network; the host cannot have seen it.
    static func isRefusedBeforeSending(_ error: Error) -> Bool {
        guard case let AntigravityRPCError.httpError(code, body) = error else { return false }
        return isNotSent(error)
            || (code == 503 && body.hasPrefix("CIRCUIT_OPEN:"))
            || (code == 503 && body.localizedCaseInsensitiveContains("Selected Antigravity Desktop host is offline"))
    }

    /// Matches KMP `HttpError.isNotSent`: sending the message again cannot duplicate it.
    static func isNotSent(_ error: Error) -> Bool {
        guard case let AntigravityRPCError.httpError(code, body) = error else { return false }
        return code == 504 && body.hasPrefix("Not sent: ") && body.contains("no answer on the phone network path")
    }
}
