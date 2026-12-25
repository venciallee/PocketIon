import Foundation

// MARK: - Initial Sync State (`v2-ds-watch-first-sync`)

/// Tracks whether an actual initial sync with iPhone is currently running before the first snapshot arrives.
/// Holds active state for at least `minimumHoldDuration` (600 ms) once started so fast failures do not flicker,
/// while ensuring a reachable-but-idle iPhone with no active sync/retry reports `Not synced` instead of `Syncing…`.
public struct WatchInitialSyncState: Sendable {
    public static let minimumHoldDuration: TimeInterval = 0.6

    private let clock: @Sendable () -> TimeInterval
    private var holdUntil: TimeInterval?
    private var wasActiveWork: Bool = false

    public init(
        clock: @escaping @Sendable () -> TimeInterval = { Date().timeIntervalSinceReferenceDate }
    ) {
        self.clock = clock
    }

    /// Evaluates whether the initial sync indicator (`Syncing…`) should be active right now.
    /// True ONLY when no snapshot has arrived yet (outside verification/override) AND either real sync work
    /// (activation in flight, active refresh, or pending cold-wake retry) is running or the 600 ms hold window
    /// has not yet elapsed.
    @discardableResult
    public mutating func evaluate(
        hasSyncedFromPhone: Bool,
        isVerificationMode: Bool,
        hasLinkOverride: Bool,
        isActivationInFlight: Bool,
        isRefreshingFromPhone: Bool,
        isColdWakeRetryPending: Bool
    ) -> Bool {
        if hasSyncedFromPhone || isVerificationMode || hasLinkOverride {
            holdUntil = nil
            wasActiveWork = false
            return false
        }

        let now = clock()
        let activeWork = isActivationInFlight || isRefreshingFromPhone || isColdWakeRetryPending
        if activeWork {
            if !wasActiveWork || holdUntil == nil {
                holdUntil = now + Self.minimumHoldDuration
            }
            wasActiveWork = true
            return true
        }

        wasActiveWork = false
        if let holdUntil, now < holdUntil {
            return true
        }
        holdUntil = nil
        return false
    }

    /// Remaining seconds in the anti-flicker hold window after active sync work ends, or `nil` if elapsed.
    public func remainingHoldDuration() -> TimeInterval? {
        guard !wasActiveWork, let holdUntil else { return nil }
        let remaining = holdUntil - clock()
        return remaining > 0 ? remaining : nil
    }
}

// MARK: - Morphing Home Control Row State (`v2-ds-watch-hosts`)

/// Visual shape of the morphing Watch Home control row.
public enum WatchHomeControlShape: String, Equatable, Sendable {
    /// Host icon + name pill (up to 148 pt) on the left; 32 pt mic circle on the right.
    case nameOut
    /// 32 pt host circle on the left; voice pill (`Speak`, up to 148 pt) on the right.
    case settled
}

/// Action returned when the user taps the left host control on Watch Home.
public enum WatchHomeLeftTapAction: Equatable, Sendable {
    /// Touch fell inside the 300 ms post-transition guard strip.
    case ignore
    /// Settled circle tapped -> expanded to `nameOut` for 3.0 s.
    case expand
    /// Single-host `nameOut` tapped -> folded back to `settled` (nothing to switch to).
    case fold
    /// Open the Devices picker (`W02_DEVICES`).
    case openDevices
}

/// Pure-Swift timing and interaction state machine for the morphing Watch Home control row.
/// Uses an injected monotonic clock so unit tests can verify every timing rule deterministically.
public struct WatchHomeHostControlState: Sendable {
    public static let nameOutDuration: TimeInterval = 3.0
    public static let touchGuardDuration: TimeInterval = 0.3

    private let clock: @Sendable () -> TimeInterval

    public private(set) var shape: WatchHomeControlShape
    public private(set) var settleAt: TimeInterval?
    public private(set) var lastTransitionAt: TimeInterval?
    public private(set) var isLinkBroken: Bool
    public private(set) var isPointerDown: Bool
    private var pendingSettleAfterPointerLift: Bool
    private var lastKnownHostKey: String?
    private var hadHealthyHost: Bool

    public init(
        initialShape: WatchHomeControlShape = .settled,
        initialHostKey: String? = nil,
        hadHealthyHost: Bool = false,
        isLinkBroken: Bool = false,
        clock: @escaping @Sendable () -> TimeInterval = { Date().timeIntervalSinceReferenceDate }
    ) {
        self.clock = clock
        self.shape = isLinkBroken ? .nameOut : initialShape
        self.settleAt = nil
        self.lastTransitionAt = nil
        self.isLinkBroken = isLinkBroken
        self.isPointerDown = false
        self.pendingSettleAfterPointerLift = false
        self.lastKnownHostKey = initialHostKey
        self.hadHealthyHost = hadHealthyHost
    }

    /// Reconciles host selection and link health against the latest snapshot.
    /// Expands `nameOut` for 3.0 s when:
    /// - A host connects for the first time (first healthy snapshot)
    /// - A host changes from iPhone
    /// - A broken link recovers
    /// Keeps `nameOut` indefinitely while `isLinkBroken == true`.
    /// Does NOT expand on wrist raise / foreground with the same healthy host.
    @discardableResult
    public mutating func syncHostState(
        hostKey: String,
        isLinkBroken: Bool
    ) -> WatchHomeControlShape {
        let now = clock()
        if isLinkBroken {
            let wasBroken = self.isLinkBroken
            self.isLinkBroken = true
            self.settleAt = nil
            self.pendingSettleAfterPointerLift = false
            self.lastKnownHostKey = hostKey
            if shape != .nameOut || !wasBroken {
                transition(to: .nameOut, now: now)
            }
            return shape
        }

        let wasBroken = self.isLinkBroken
        self.isLinkBroken = false

        let isFirstConnect = !hadHealthyHost
        let isHostChanged = (lastKnownHostKey != nil && lastKnownHostKey != hostKey)
        let isRecovery = wasBroken

        hadHealthyHost = true
        lastKnownHostKey = hostKey

        if isFirstConnect || isHostChanged || isRecovery {
            transition(to: .nameOut, now: now)
            settleAt = now + Self.nameOutDuration
            pendingSettleAfterPointerLift = false
        }
        return shape
    }

    /// Records a host pick made directly on Watch (expands `nameOut` for 3.0 s).
    @discardableResult
    public mutating func recordHostPickedOnWatch(hostKey: String) -> WatchHomeControlShape {
        let now = clock()
        isLinkBroken = false
        hadHealthyHost = true
        lastKnownHostKey = hostKey
        transition(to: .nameOut, now: now)
        settleAt = now + Self.nameOutDuration
        pendingSettleAfterPointerLift = false
        return shape
    }

    /// Evaluates a tap on the left host control.
    public mutating func handleLeftTap(
        hostCount: Int,
        isVoiceOverRunning: Bool,
        isInMiddleStrip: Bool = false
    ) -> WatchHomeLeftTapAction {
        let now = clock()
        if !isVoiceOverRunning && isInMiddleStrip && isMiddleStripTouchGuarded(at: now) {
            return .ignore
        }
        if isVoiceOverRunning || isLinkBroken {
            return .openDevices
        }
        switch shape {
        case .settled:
            transition(to: .nameOut, now: now)
            settleAt = now + Self.nameOutDuration
            pendingSettleAfterPointerLift = false
            return .expand
        case .nameOut:
            if hostCount <= 1 {
                transition(to: .settled, now: now)
                settleAt = nil
                pendingSettleAfterPointerLift = false
                return .fold
            }
            return .openDevices
        }
    }

    /// True for 300 ms after a shape transition, protecting the middle strip that changed owner.
    public func shouldIgnoreMiddleStripTouch() -> Bool {
        isMiddleStripTouchGuarded(at: clock())
    }

    private func isMiddleStripTouchGuarded(at now: TimeInterval) -> Bool {
        guard let lastTransitionAt else { return false }
        let elapsed = now - lastTransitionAt
        return elapsed >= 0 && elapsed < Self.touchGuardDuration
    }

    /// Tracks finger down / lift so settling is deferred until the finger lifts.
    @discardableResult
    public mutating func setPointerDown(_ down: Bool) -> Bool {
        let now = clock()
        isPointerDown = down
        if !down {
            let shouldSettleNow = pendingSettleAfterPointerLift
                || (shape == .nameOut && !isLinkBroken && settleAt != nil && now >= settleAt!)
            if shouldSettleNow {
                pendingSettleAfterPointerLift = false
                settleAt = nil
                transition(to: .settled, now: now)
                return true
            }
        }
        return false
    }

    /// Advances the 3.0 s settle timer. Returns true if the shape transitioned to `.settled`.
    @discardableResult
    public mutating func settleIfDue() -> Bool {
        let now = clock()
        guard shape == .nameOut, !isLinkBroken, let settleAt else {
            return false
        }
        guard now >= settleAt else {
            return false
        }
        if isPointerDown {
            pendingSettleAfterPointerLift = true
            return false
        }
        self.settleAt = nil
        pendingSettleAfterPointerLift = false
        transition(to: .settled, now: now)
        return true
    }

    /// Remaining seconds until `nameOut` should settle, or `nil` if not currently scheduled.
    public func remainingTimeUntilSettle() -> TimeInterval? {
        guard shape == .nameOut, !isLinkBroken, let settleAt else { return nil }
        return max(0, settleAt - clock())
    }

    private mutating func transition(to newShape: WatchHomeControlShape, now: TimeInterval) {
        if shape != newShape {
            shape = newShape
            lastTransitionAt = now
        }
    }
}
