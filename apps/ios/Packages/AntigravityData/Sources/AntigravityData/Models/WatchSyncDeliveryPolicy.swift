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

    public struct RefreshDecision: Equatable, Sendable {
        public let shouldAttemptLiveMessage: Bool
        public let shouldQueueUserInfoFallbackOnFailure: Bool

        public init(
            shouldAttemptLiveMessage: Bool,
            shouldQueueUserInfoFallbackOnFailure: Bool
        ) {
            self.shouldAttemptLiveMessage = shouldAttemptLiveMessage
            self.shouldQueueUserInfoFallbackOnFailure = shouldQueueUserInfoFallbackOnFailure
        }
    }

    /// Grace window during which a recent successful live Watch<->iPhone exchange keeps effective
    /// reachability `true` even when `WCSession.isReachable` lags `false` on watchOS.
    public static let liveContactReachabilityGraceInterval: TimeInterval = 20.0
    /// Minimum cooldown between automatic unreachable wake probes while the Watch app is active.
    public static let unreachableProbeCooldownInterval: TimeInterval = 15.0

    /// Resolves effective Watch<->iPhone reachability without letting stale `WCSession.isReachable == false`
    /// ticks immediately overwrite a just-completed live exchange.
    public static func resolveEffectivePhoneReachable(
        sessionReachable: Bool,
        isCompanionAppInstalled: Bool,
        needsUnlockAfterReboot: Bool,
        lastLiveContactAt: Date?,
        now: Date = Date()
    ) -> Bool {
        if sessionReachable {
            return true
        }
        guard isCompanionAppInstalled, !needsUnlockAfterReboot, let lastLiveContactAt else {
            return false
        }
        let elapsed = now.timeIntervalSince(lastLiveContactAt)
        return elapsed >= 0 && elapsed < liveContactReachabilityGraceInterval
    }

    /// Returns true when the Watch may send a rate-limited wake probe while `isReachable` is `false`.
    public static func shouldProbeWhenUnreachable(
        isCompanionAppInstalled: Bool,
        needsUnlockAfterReboot: Bool,
        lastProbeAt: Date,
        now: Date = Date()
    ) -> Bool {
        guard isCompanionAppInstalled, !needsUnlockAfterReboot else { return false }
        return remaining(of: unreachableProbeCooldownInterval, since: lastProbeAt, now: now) <= 0
    }

    /// Decides whether the Watch should attempt a live `sendMessage` refresh (and whether to queue
    /// a coalesced `transferUserInfo` wake fallback if `sendMessage` fails).
    ///
    /// On watchOS, `WCSession.isReachable` can lag behind actual connectivity or stay `false` while
    /// the companion iOS app is suspended or freshly installed, whereas `sendMessage` wakes the iOS
    /// app in the background. Explicit user taps (`Sync now`), first-sync attempts, and rate-limited
    /// foreground wake probes while the companion is installed therefore still attempt live delivery
    /// instead of failing immediately.
    public static func decideWatchRefresh(
        isReachable: Bool,
        isCompanionAppInstalled: Bool,
        hasSyncedFromPhone: Bool,
        userInitiated: Bool,
        allowUnreachableProbe: Bool = false
    ) -> RefreshDecision {
        let shouldAttemptLive = isReachable
            || userInitiated
            || (isCompanionAppInstalled && (!hasSyncedFromPhone || allowUnreachableProbe))
        let shouldQueueFallback = shouldAttemptLive && isCompanionAppInstalled
        return RefreshDecision(
            shouldAttemptLiveMessage: shouldAttemptLive,
            shouldQueueUserInfoFallbackOnFailure: shouldQueueFallback
        )
    }

    /// A clock that was set back must not stretch the wait, so a date in the future counts as passed.
    private static func remaining(of interval: TimeInterval, since date: Date, now: Date) -> TimeInterval {
        let elapsed = now.timeIntervalSince(date)
        return elapsed < 0 ? 0 : interval - elapsed
    }
}
