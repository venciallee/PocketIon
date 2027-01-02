import Foundation

/// How often the Watch asks iPhone for news while its screen is on. iPhone also sends changes by itself,
/// but only while its own app is running, which it usually is not when the phone is in a pocket.
public enum WatchForegroundPolling: Equatable, Sendable {
    /// A conversation that is running is on screen. What iPhone sends by itself only holds a preview, so
    /// the text on screen moves along with the replies to these requests.
    case runningChat
    /// Another conversation is on screen, or something in the list is running or waiting.
    case active
    case idle

    /// How often to look whether a request is due.
    public static let tick: TimeInterval = 4

    public init(
        openChatStatus: WatchSessionStatus?,
        hasActiveWork: Bool,
        hasSyncedFromPhone: Bool = true,
        hasInFlightLocalMessages: Bool = false
    ) {
        if !hasSyncedFromPhone {
            self = .runningChat
            return
        }
        switch openChatStatus {
        case .running: self = .runningChat
        case .some: self = .active
        case nil: self = (hasActiveWork || hasInFlightLocalMessages) ? .active : .idle
        }
    }

    public var interval: TimeInterval {
        switch self {
        case .runningChat: return Self.tick
        case .active: return 8
        case .idle: return 30
        }
    }

    /// Stretches polling cadence under watchOS Low Power Mode or serious/critical thermal states
    /// while keeping idle cadence strictly below `WatchSyncDeliveryPolicy.liveContactReachabilityGraceInterval` (45s).
    public func effectiveInterval(
        isLowPowerMode: Bool = false,
        isThermalThrottled: Bool = false
    ) -> TimeInterval {
        guard isLowPowerMode || isThermalThrottled else { return interval }
        switch self {
        case .runningChat: return 8
        case .active: return 16
        case .idle: return 38
        }
    }

    public func isDue(
        lastRequestAt: Date,
        lastSnapshotAt: Date,
        now: Date,
        isLowPowerMode: Bool = false,
        isThermalThrottled: Bool = false
    ) -> Bool {
        let lastNews = self == .runningChat ? lastRequestAt : max(lastRequestAt, lastSnapshotAt)
        let elapsed = now.timeIntervalSince(lastNews)
        let dueInterval = effectiveInterval(
            isLowPowerMode: isLowPowerMode,
            isThermalThrottled: isThermalThrottled
        )
        // A clock that was set back must not stop the requests.
        return elapsed < 0 || elapsed >= dueInterval
    }
}
