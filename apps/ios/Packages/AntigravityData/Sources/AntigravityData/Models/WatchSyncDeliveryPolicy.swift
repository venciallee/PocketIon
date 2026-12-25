import Foundation

/// Decides when iPhone sends a snapshot to the Watch, and how. Sending to a closed Watch app wakes it
/// in the background, so that path only carries changes worth a wake-up.
public enum WatchSyncDeliveryPolicy {
    /// Shortest time between routine checks while the Watch app is open.
    public static let liveCoalescedPushInterval: TimeInterval = 1.0
    /// Shortest time between routine checks while the Watch app is closed. A check compares the state
    /// with what was last sent, so streamed text costs one comparison per interval and sends nothing.
    public static let backgroundCheckInterval: TimeInterval = 2.0
    /// Shortest time between routine updates to a closed Watch app. Urgent changes do not wait.
    public static let backgroundContextMinInterval: TimeInterval = 30.0

    public struct DeliveryDecision: Equatable, Sendable {
        public let shouldSendLiveMessage: Bool
        public let shouldUpdateApplicationContext: Bool
        /// Set when a change is held back: check again after this long, or it may never be sent.
        public let contextRetryDelay: TimeInterval?

        public init(
            shouldSendLiveMessage: Bool,
            shouldUpdateApplicationContext: Bool,
            contextRetryDelay: TimeInterval? = nil
        ) {
            self.shouldSendLiveMessage = shouldSendLiveMessage
            self.shouldUpdateApplicationContext = shouldUpdateApplicationContext
            self.contextRetryDelay = contextRetryDelay
        }
    }

    /// How long a routine check still has to wait. Zero or less means it can run now.
    public static func checkDelay(isReachable: Bool, lastCheckedAt: Date, now: Date) -> TimeInterval {
        let interval = isReachable ? liveCoalescedPushInterval : backgroundCheckInterval
        return remaining(of: interval, since: lastCheckedAt, now: now)
    }

    public static func decide(
        snapshot: WatchCompanionSnapshot,
        lastLiveSnapshot: WatchCompanionSnapshot?,
        lastContextSnapshot: WatchCompanionSnapshot?,
        lastContextDispatchedAt: Date,
        now: Date = Date(),
        isReachable: Bool,
        isWatchAppInstalled: Bool,
        suppressLiveMessage: Bool,
        immediate: Bool,
        force: Bool
    ) -> DeliveryDecision {
        let isNewToOpenApp = force || lastLiveSnapshot?.contentEquals(snapshot) != true
        let sendsLive = isReachable && !suppressLiveMessage && isNewToOpenApp

        // An open Watch app gets the snapshot live or in a reply and saves it itself, so it never
        // needs the background copy as well.
        guard isWatchAppInstalled, !isReachable, !suppressLiveMessage,
              force || lastContextSnapshot?.backgroundContextEquals(snapshot) != true
                || snapshot.confirmsLongRunningWork(since: lastContextSnapshot?.generatedAt) else {
            return DeliveryDecision(shouldSendLiveMessage: sendsLive, shouldUpdateApplicationContext: false)
        }

        let isUrgent = immediate || force || snapshot.hasUrgentBackgroundTransition(from: lastContextSnapshot)
        let wait = remaining(of: backgroundContextMinInterval, since: lastContextDispatchedAt, now: now)
        guard isUrgent || wait <= 0 else {
            return DeliveryDecision(
                shouldSendLiveMessage: sendsLive,
                shouldUpdateApplicationContext: false,
                contextRetryDelay: wait
            )
        }
        return DeliveryDecision(shouldSendLiveMessage: sendsLive, shouldUpdateApplicationContext: true)
    }

    /// A clock that was set back must not stretch the wait, so a date in the future counts as passed.
    private static func remaining(of interval: TimeInterval, since date: Date, now: Date) -> TimeInterval {
        let elapsed = now.timeIntervalSince(date)
        return elapsed < 0 ? 0 : interval - elapsed
    }
}
