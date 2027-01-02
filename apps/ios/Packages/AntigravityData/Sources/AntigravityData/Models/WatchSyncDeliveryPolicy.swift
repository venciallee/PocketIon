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
    /// Strictly exceeds `WatchForegroundPolling.idle.interval` (30s) plus a wake probe round-trip
    /// so an idle Home screen never flips to "No iPhone" before the next scheduled refresh renews contact.
    public static let liveContactReachabilityGraceInterval: TimeInterval = 45.0
    /// Elapsed time after the last live Watch<->iPhone exchange at which an active foreground loop
    /// quietly sends a renewal probe when `WCSession.isReachable` is still lagging `false`.
    public static let liveContactRenewalProbeInterval: TimeInterval = 25.0
    /// Minimum cooldown between automatic unreachable wake probes while the Watch app is active.
    public static let unreachableProbeCooldownInterval: TimeInterval = 15.0
    /// Watchdog timeout for a Watch `.requestRefresh` `sendMessage` round-trip so a stalled or
    /// dropped WCSession callback can never wedge `isRefreshingFromPhone == true` permanently.
    public static let refreshRequestTimeoutInterval: TimeInterval = 12.0
    /// Timeout for interactive live-reply Watch commands (`fetchSessionDetail`, `selectDevice`, etc.)
    /// so Watch loading rings never spin indefinitely when WCSession stalls.
    public static let liveCommandReplyTimeoutInterval: TimeInterval = 15.0
    /// Extended timeout for live-reply Watch commands that await a host-side approval or question RPC.
    public static let liveApprovalReplyTimeoutInterval: TimeInterval = 25.0

    /// Returns the bounded reply timeout for a live `WCSession.sendMessage` command from Watch.
    public static func liveReplyTimeout(for kind: WatchRemoteCommandKind) -> TimeInterval {
        kind.requiresLivePathOnly ? liveApprovalReplyTimeoutInterval : liveCommandReplyTimeoutInterval
    }

    /// Resolves effective Watch<->iPhone reachability without letting stale `WCSession.isReachable == false`
    /// ticks immediately overwrite a just-completed live exchange or flash "No iPhone" while an initial
    /// wake probe is in flight against a locked iPhone.
    public static func resolveEffectivePhoneReachable(
        sessionReachable: Bool,
        isCompanionAppInstalled: Bool,
        needsUnlockAfterReboot: Bool,
        lastLiveContactAt: Date?,
        isVerificationProbePending: Bool = false,
        hasConfirmedUnreachable: Bool = false,
        now: Date = Date()
    ) -> Bool {
        if sessionReachable {
            return true
        }
        if needsUnlockAfterReboot {
            return false
        }
        // A recent live two-way `sendMessage` reply proves the companion iOS app is installed and reachable,
        // even when watchOS lags `isReachable == false` or `isCompanionAppInstalled == false` on dev installs.
        if let lastLiveContactAt {
            let elapsed = now.timeIntervalSince(lastLiveContactAt)
            if elapsed >= 0 && elapsed < liveContactReachabilityGraceInterval {
                return true
            }
        }
        // While `WCSession` is activating or a wake probe is in flight (and no real `sendMessage` failure has
        // been confirmed yet), avoid flashing "No iPhone" before the locked iPhone has a chance to reply.
        if isVerificationProbePending && !hasConfirmedUnreachable && isCompanionAppInstalled {
            return true
        }
        return false
    }

    /// Returns true when the Watch is currently relying on live-contact grace while `WCSession.isReachable`
    /// is lagging `false`, and enough time has elapsed that an active foreground loop should quietly send
    /// a refresh probe to renew contact before `liveContactReachabilityGraceInterval` expires.
    public static func shouldRenewLiveContactProbe(
        sessionReachable: Bool,
        needsUnlockAfterReboot: Bool,
        lastLiveContactAt: Date?,
        lastProbeAt: Date,
        now: Date = Date()
    ) -> Bool {
        guard !sessionReachable, !needsUnlockAfterReboot, let lastLiveContactAt else {
            return false
        }
        let elapsed = now.timeIntervalSince(lastLiveContactAt)
        guard elapsed >= liveContactRenewalProbeInterval else {
            return false
        }
        return remaining(of: unreachableProbeCooldownInterval, since: lastProbeAt, now: now) <= 0
    }

    /// Returns true when the Watch may send a rate-limited wake probe while `isReachable` is `false`.
    public static func shouldProbeWhenUnreachable(
        isCompanionAppInstalled: Bool,
        needsUnlockAfterReboot: Bool,
        lastProbeAt: Date,
        hasSyncedFromPhone: Bool = false,
        hasConfirmedCompanionMissing: Bool = false,
        ignoreCooldown: Bool = false,
        now: Date = Date()
    ) -> Bool {
        let canAssumeCompanion = isCompanionAppInstalled || (hasSyncedFromPhone && !hasConfirmedCompanionMissing)
        guard canAssumeCompanion, !needsUnlockAfterReboot else { return false }
        if ignoreCooldown { return true }
        return remaining(of: unreachableProbeCooldownInterval, since: lastProbeAt, now: now) <= 0
    }

    /// Decides whether the Watch should attempt a live `sendMessage` refresh (and whether to queue
    /// a coalesced `transferUserInfo` wake fallback if `sendMessage` fails).
    ///
    /// On watchOS, `WCSession.isReachable` can lag behind actual connectivity or stay `false` while
    /// the companion iOS app is suspended or freshly installed, whereas `sendMessage` wakes the iOS
    /// app in the background. Explicit user taps (`Sync now`), first-sync attempts, and rate-limited
    /// foreground wake probes therefore still attempt live delivery instead of failing immediately.
    public static func decideWatchRefresh(
        isReachable: Bool,
        isCompanionAppInstalled: Bool,
        hasSyncedFromPhone: Bool,
        userInitiated: Bool,
        allowUnreachableProbe: Bool = false,
        hasConfirmedCompanionMissing: Bool = false
    ) -> RefreshDecision {
        let canAssumeCompanion = isCompanionAppInstalled || (hasSyncedFromPhone && !hasConfirmedCompanionMissing)
        let shouldAttemptLive = isReachable
            || userInitiated
            || (canAssumeCompanion && (!hasSyncedFromPhone || allowUnreachableProbe))
        let shouldQueueFallback = shouldAttemptLive && isCompanionAppInstalled
        return RefreshDecision(
            shouldAttemptLiveMessage: shouldAttemptLive,
            shouldQueueUserInfoFallbackOnFailure: shouldQueueFallback
        )
    }

    /// Resolves whether a freshly presented watchOS approval notification should allow a live
    /// `sendMessage` approval attempt against the paired iPhone.
    ///
    /// Long-look notifications often launch before `WCSession.activate()` completes or while watchOS
    /// lags `isReachable == false` for a locked iPhone in the user's pocket. Because watchOS
    /// `sendMessage` wakes the suspended iOS companion in the background, only an explicit reboot-lock
    /// (`needsUnlockAfterReboot`), a confirmed missing companion, or a confirmed delivery failure
    /// should pre-block the approval dock before attempting live delivery.
    public static func resolveNotificationPhoneReachable(
        isActivated: Bool,
        sessionReachable: Bool,
        isCompanionAppInstalled: Bool,
        needsUnlockAfterReboot: Bool,
        hasConfirmedDeliveryFailure: Bool = false
    ) -> Bool {
        if sessionReachable {
            return true
        }
        if needsUnlockAfterReboot || hasConfirmedDeliveryFailure {
            return false
        }
        if !isActivated {
            return true
        }
        return isCompanionAppInstalled
    }

    /// A clock that was set back must not stretch the wait, so a date in the future counts as passed.
    private static func remaining(of interval: TimeInterval, since date: Date, now: Date) -> TimeInterval {
        let elapsed = now.timeIntervalSince(date)
        return elapsed < 0 ? 0 : interval - elapsed
    }
}
