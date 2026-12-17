import Foundation

/// Preset logical operation classes governed by `OperationDeadlineBudget` (1:1 parity with KMP).
///
/// UX soft hints, network deadlines, and connection recovery scheduling are intentionally decoupled:
/// exceeding a UX hint or exhausting an operation budget NEVER directly flips a host offline.
public enum OperationDeadlineKind: String, Sendable, Equatable, CaseIterable {
    /// Fast foreground reachability verification (3–5s total).
    case foregroundLightweightVerify = "foreground-lightweight-verify"
    /// Explicit user-initiated reconnect attempt (5–8s total).
    case userManualReconnect = "user-manual-reconnect"
    /// Bounded scroll-up history page load (single stage cap 5–8s, total 8–10s, UX retry hint 3–5s).
    case historyPageLoad = "history-page-load"
    /// Soft UX hint while waiting for latest remote delta over cached content (2s soft hint).
    case waitLatestDataHint = "wait-latest-data-hint"
    /// Uncached first-screen chat open (7.5s total deadline, 5.5s single-stage cap, 2s lightweight UX hint).
    case chatFirstOpen = "chat-first-open"
    /// Independent small background budget for post-first-screen non-critical wire repair.
    case backgroundWireRepair = "background-wire-repair"

    public var defaultTotalBudgetMs: Int64 {
        switch self {
        case .foregroundLightweightVerify: return 4_000
        case .userManualReconnect: return 6_500
        case .historyPageLoad: return 9_000
        case .waitLatestDataHint: return 9_000
        case .chatFirstOpen: return 7_500
        case .backgroundWireRepair: return 3_000
        }
    }

    public var defaultSingleStageCapMs: Int64 {
        switch self {
        case .foregroundLightweightVerify: return 4_000
        case .userManualReconnect: return 6_500
        case .historyPageLoad: return 6_000
        case .waitLatestDataHint: return 6_000
        case .chatFirstOpen: return 5_500
        case .backgroundWireRepair: return 2_500
        }
    }

    public var defaultUxHintAfterMs: Int64? {
        switch self {
        case .foregroundLightweightVerify: return nil
        case .userManualReconnect: return 3_000
        case .historyPageLoad: return 3_500
        case .waitLatestDataHint: return 2_000
        case .chatFirstOpen: return 2_000
        case .backgroundWireRepair: return nil
        }
    }
}

/// Deterministic reason why a shrink retry was skipped.
public enum ShrinkRetrySkipReason: String, Sendable, Equatable, CaseIterable {
    case maxShrinkRetriesReached = "max-shrink-retries-reached"
    case speculativePreload = "speculative-preload"
    case tunnelUnavailable = "tunnel-unavailable"
    case circuitOpen = "circuit-open"
    case targetUnhealthy = "target-unhealthy"
    case consecutiveLightTimeouts = "consecutive-light-timeouts"
    case windowNotMeaningfullyShrunk = "window-not-shrunk"
    case insufficientRemainingBudget = "insufficient-remaining-budget"
}

/// Result of evaluating whether a single shrink retry is permitted under the remaining budget.
public struct ShrinkRetryDecision: Sendable, Equatable {
    public let allowed: Bool
    public let skipReason: ShrinkRetrySkipReason?
    public let requestedStepCount: Int
    public let shrunkStepCount: Int
    public let remainingBudgetMs: Int64
    public let nextStageTimeoutMs: Int64

    public init(
        allowed: Bool,
        skipReason: ShrinkRetrySkipReason? = nil,
        requestedStepCount: Int,
        shrunkStepCount: Int,
        remainingBudgetMs: Int64,
        nextStageTimeoutMs: Int64
    ) {
        self.allowed = allowed
        self.skipReason = skipReason
        self.requestedStepCount = requestedStepCount
        self.shrunkStepCount = shrunkStepCount
        self.remainingBudgetMs = remainingBudgetMs
        self.nextStageTimeoutMs = nextStageTimeoutMs
    }
}

/// Decoupled disposition for UX hint timing, network deadline exhaustion, and recovery delegation.
///
/// Invariant: `shouldMarkHostOffline` is ALWAYS `false`. Exceeding UX hint or operation deadline
/// budget NEVER directly flips a host offline.
public struct DeadlineOutcomeDisposition: Sendable, Equatable {
    public let showUxHint: Bool
    public let budgetExhausted: Bool
    public let shouldDelegateRecoveryToScheduler: Bool
    public let shouldMarkHostOffline: Bool

    public init(
        showUxHint: Bool,
        budgetExhausted: Bool,
        shouldDelegateRecoveryToScheduler: Bool,
        shouldMarkHostOffline: Bool = false
    ) {
        self.showUxHint = showUxHint
        self.budgetExhausted = budgetExhausted
        self.shouldDelegateRecoveryToScheduler = shouldDelegateRecoveryToScheduler
        self.shouldMarkHostOffline = false
    }
}

/// Per-attempt timing breakdown recorded inside a single `OperationDeadlineBudget`.
public struct OperationDeadlineAttemptTelemetry: Sendable, Equatable {
    public let attemptIndex: Int
    public let queueMs: Int64
    public let attemptMs: Int64
    public let stageTimeoutMs: Int64
    public let remainingBudgetMs: Int64
    public let exhausted: Bool
    public let isShrinkRetry: Bool
    public let succeeded: Bool
    public let failureTag: String?

    public init(
        attemptIndex: Int,
        queueMs: Int64,
        attemptMs: Int64,
        stageTimeoutMs: Int64,
        remainingBudgetMs: Int64,
        exhausted: Bool,
        isShrinkRetry: Bool = false,
        succeeded: Bool = false,
        failureTag: String? = nil
    ) {
        self.attemptIndex = attemptIndex
        self.queueMs = queueMs
        self.attemptMs = attemptMs
        self.stageTimeoutMs = stageTimeoutMs
        self.remainingBudgetMs = remainingBudgetMs
        self.exhausted = exhausted
        self.isShrinkRetry = isShrinkRetry
        self.succeeded = succeeded
        self.failureTag = failureTag
    }
}

/// Structured, anonymized per-operation deadline telemetry snapshot.
public struct OperationDeadlineTelemetrySnapshot: Sendable, Equatable {
    public let kind: OperationDeadlineKind
    public let startedAtMs: Int64
    public let deadlineAtMs: Int64
    public let totalBudgetMs: Int64
    public let singleStageCapMs: Int64
    public let uxHintAfterMs: Int64?
    public let elapsedMs: Int64
    public let queueMs: Int64
    public let attemptMs: Int64
    public let remainingBudgetMs: Int64
    public let exhausted: Bool
    public let uxHintTriggered: Bool
    public let shrinkRetriesUsed: Int
    public let shrinkRetryAllowed: Bool?
    public let shrinkRetrySkippedReason: ShrinkRetrySkipReason?
    public let didMarkHostOffline: Bool
    public let attempts: [OperationDeadlineAttemptTelemetry]

    public init(
        kind: OperationDeadlineKind,
        startedAtMs: Int64,
        deadlineAtMs: Int64,
        totalBudgetMs: Int64,
        singleStageCapMs: Int64,
        uxHintAfterMs: Int64?,
        elapsedMs: Int64,
        queueMs: Int64,
        attemptMs: Int64,
        remainingBudgetMs: Int64,
        exhausted: Bool,
        uxHintTriggered: Bool,
        shrinkRetriesUsed: Int,
        shrinkRetryAllowed: Bool? = nil,
        shrinkRetrySkippedReason: ShrinkRetrySkipReason? = nil,
        didMarkHostOffline: Bool = false,
        attempts: [OperationDeadlineAttemptTelemetry] = []
    ) {
        self.kind = kind
        self.startedAtMs = startedAtMs
        self.deadlineAtMs = deadlineAtMs
        self.totalBudgetMs = totalBudgetMs
        self.singleStageCapMs = singleStageCapMs
        self.uxHintAfterMs = uxHintAfterMs
        self.elapsedMs = elapsedMs
        self.queueMs = queueMs
        self.attemptMs = attemptMs
        self.remainingBudgetMs = remainingBudgetMs
        self.exhausted = exhausted
        self.uxHintTriggered = uxHintTriggered
        self.shrinkRetriesUsed = shrinkRetriesUsed
        self.shrinkRetryAllowed = shrinkRetryAllowed
        self.shrinkRetrySkippedReason = shrinkRetrySkippedReason
        self.didMarkHostOffline = false
        self.attempts = attempts
    }

    public func formatCompact() -> String {
        var parts = "\(kind.rawValue) elapsed=\(elapsedMs)ms/\(totalBudgetMs)ms q=\(queueMs)ms attempt=\(attemptMs)ms rem=\(remainingBudgetMs)ms exhausted=\(exhausted)"
        if let allowed = shrinkRetryAllowed {
            parts += " shrink=\(allowed)"
            if let reason = shrinkRetrySkippedReason {
                parts += "(\(reason.rawValue))"
            }
        }
        return parts
    }
}

/// Unified monotonic deadline budget created ONCE per logical operation (pure Swift 6, zero UIKit imports).
///
/// Guarantees:
/// - Absolute monotonic deadline (`deadlineAtMs = startedAtMs + totalBudgetMs`) immune to wall-clock jumps.
/// - Sub-stages always receive `min(stageCapMs, remainingMs)` and NEVER re-grant a fresh full timeout.
/// - Shrink retry is strictly bounded to at most 1 attempt, requires meaningful window reduction,
///   a healthy target (not tunnel-unavailable, not circuit-open, not consecutive lightweight timeouts),
///   non-speculative intent, and `remainingMs >= minShrinkRetryBudgetMs` (default `1_500ms`).
/// - UX soft hints, network deadline exhaustion, and host-offline recovery remain strictly separated:
///   exceeding a UX hint or exhausting the budget NEVER marks any host offline.
public final class OperationDeadlineBudget: @unchecked Sendable {
    public static let minShrinkRetryBudgetMs: Int64 = 1_500
    public static let maxShrinkRetries: Int = 1
    public static let defaultConsecutiveLightTimeoutThreshold: Int = 2

    public static func defaultMonotonicClockMs() -> Int64 {
        Int64(DispatchTime.now().uptimeNanoseconds / 1_000_000)
    }

    public let kind: OperationDeadlineKind
    public let totalBudgetMs: Int64
    public let singleStageCapMs: Int64
    public let uxHintAfterMs: Int64?
    public let minShrinkRetryBudgetMs: Int64
    public let maxShrinkRetries: Int
    public let maxConsecutiveLightTimeouts: Int
    public let startedAtMs: Int64
    public let deadlineAtMs: Int64

    private let clockMs: @Sendable () -> Int64
    private let lock = NSLock()

    private struct MutableState {
        var queueMs: Int64 = 0
        var totalAttemptMs: Int64 = 0
        var shrinkRetriesUsed: Int = 0
        var shrinkRetryAllowed: Bool? = nil
        var shrinkRetrySkippedReason: ShrinkRetrySkipReason? = nil
        var uxHintTriggered: Bool = false
        var attempts: [OperationDeadlineAttemptTelemetry] = []
    }

    private var state = MutableState()

    public init(
        kind: OperationDeadlineKind,
        totalBudgetMs: Int64? = nil,
        singleStageCapMs: Int64? = nil,
        uxHintAfterMs: Int64?? = nil,
        minShrinkRetryBudgetMs: Int64 = OperationDeadlineBudget.minShrinkRetryBudgetMs,
        maxShrinkRetries: Int = OperationDeadlineBudget.maxShrinkRetries,
        maxConsecutiveLightTimeouts: Int = OperationDeadlineBudget.defaultConsecutiveLightTimeoutThreshold,
        clockMs: @escaping @Sendable () -> Int64 = OperationDeadlineBudget.defaultMonotonicClockMs,
        startedAtMsOverride: Int64? = nil
    ) {
        self.kind = kind
        let resolvedTotal = max(0, totalBudgetMs ?? kind.defaultTotalBudgetMs)
        self.totalBudgetMs = resolvedTotal
        self.singleStageCapMs = max(0, singleStageCapMs ?? kind.defaultSingleStageCapMs)
        if let explicitHint = uxHintAfterMs {
            self.uxHintAfterMs = explicitHint
        } else {
            self.uxHintAfterMs = kind.defaultUxHintAfterMs
        }
        self.minShrinkRetryBudgetMs = max(0, minShrinkRetryBudgetMs)
        self.maxShrinkRetries = max(0, maxShrinkRetries)
        self.maxConsecutiveLightTimeouts = max(1, maxConsecutiveLightTimeouts)
        self.clockMs = clockMs
        let start = startedAtMsOverride ?? clockMs()
        self.startedAtMs = start
        self.deadlineAtMs = start + resolvedTotal
    }

    public func elapsedMs(nowMs: Int64? = nil) -> Int64 {
        max(0, (nowMs ?? clockMs()) - startedAtMs)
    }

    public func remainingMs(nowMs: Int64? = nil) -> Int64 {
        max(0, deadlineAtMs - (nowMs ?? clockMs()))
    }

    public func isExhausted(nowMs: Int64? = nil) -> Bool {
        remainingMs(nowMs: nowMs) <= 0
    }

    public func nextStageTimeoutMs(
        stageCapMs: Int64? = nil,
        nowMs: Int64? = nil
    ) -> Int64 {
        let rem = remainingMs(nowMs: nowMs)
        guard rem > 0 else { return 0 }
        let cap = max(0, stageCapMs ?? singleStageCapMs)
        return min(cap, rem)
    }

    public func shouldShowUxHint(nowMs: Int64? = nil) -> Bool {
        guard let hintThreshold = uxHintAfterMs else { return false }
        let triggered = elapsedMs(nowMs: nowMs) >= hintThreshold
        if triggered {
            lock.withLock {
                if !state.uxHintTriggered {
                    state.uxHintTriggered = true
                }
            }
        }
        return triggered
    }

    public func evaluateOutcomeDisposition(nowMs: Int64? = nil) -> DeadlineOutcomeDisposition {
        let now = nowMs ?? clockMs()
        let exhausted = isExhausted(nowMs: now)
        let hint = shouldShowUxHint(nowMs: now)
        return DeadlineOutcomeDisposition(
            showUxHint: hint,
            budgetExhausted: exhausted,
            shouldDelegateRecoveryToScheduler: exhausted,
            shouldMarkHostOffline: false
        )
    }

    public func evaluateShrinkRetry(
        requestedStepCount: Int,
        shrunkStepCount: Int,
        isTargetHealthy: Bool,
        isTunnelUnavailable: Bool,
        isCircuitOpen: Bool,
        isSpeculativePreload: Bool,
        consecutiveLightTimeouts: Int,
        nowMs: Int64? = nil
    ) -> ShrinkRetryDecision {
        let now = nowMs ?? clockMs()
        let rem = remainingMs(nowMs: now)
        let used = lock.withLock { state.shrinkRetriesUsed }
        let skipReason = Self.resolveSkipReason(
            used: used,
            maxShrinkRetries: maxShrinkRetries,
            requestedStepCount: requestedStepCount,
            shrunkStepCount: shrunkStepCount,
            isTargetHealthy: isTargetHealthy,
            isTunnelUnavailable: isTunnelUnavailable,
            isCircuitOpen: isCircuitOpen,
            isSpeculativePreload: isSpeculativePreload,
            consecutiveLightTimeouts: consecutiveLightTimeouts,
            maxConsecutiveLightTimeouts: maxConsecutiveLightTimeouts,
            remainingMs: rem,
            minShrinkRetryBudgetMs: minShrinkRetryBudgetMs
        )
        let allowed = (skipReason == nil)
        return ShrinkRetryDecision(
            allowed: allowed,
            skipReason: skipReason,
            requestedStepCount: requestedStepCount,
            shrunkStepCount: shrunkStepCount,
            remainingBudgetMs: rem,
            nextStageTimeoutMs: allowed ? nextStageTimeoutMs(stageCapMs: singleStageCapMs, nowMs: now) : 0
        )
    }

    public func shouldAllowShrinkRetry(
        requestedStepCount: Int,
        shrunkStepCount: Int,
        isTargetHealthy: Bool,
        isTunnelUnavailable: Bool,
        isCircuitOpen: Bool,
        isSpeculativePreload: Bool,
        consecutiveLightTimeouts: Int,
        nowMs: Int64? = nil
    ) -> Bool {
        evaluateShrinkRetry(
            requestedStepCount: requestedStepCount,
            shrunkStepCount: shrunkStepCount,
            isTargetHealthy: isTargetHealthy,
            isTunnelUnavailable: isTunnelUnavailable,
            isCircuitOpen: isCircuitOpen,
            isSpeculativePreload: isSpeculativePreload,
            consecutiveLightTimeouts: consecutiveLightTimeouts,
            nowMs: nowMs
        ).allowed
    }

    public func consumeShrinkRetry(
        requestedStepCount: Int,
        shrunkStepCount: Int,
        isTargetHealthy: Bool,
        isTunnelUnavailable: Bool,
        isCircuitOpen: Bool,
        isSpeculativePreload: Bool,
        consecutiveLightTimeouts: Int,
        nowMs: Int64? = nil
    ) -> ShrinkRetryDecision {
        let now = nowMs ?? clockMs()
        let rem = remainingMs(nowMs: now)
        return lock.withLock {
            let skipReason = Self.resolveSkipReason(
                used: state.shrinkRetriesUsed,
                maxShrinkRetries: maxShrinkRetries,
                requestedStepCount: requestedStepCount,
                shrunkStepCount: shrunkStepCount,
                isTargetHealthy: isTargetHealthy,
                isTunnelUnavailable: isTunnelUnavailable,
                isCircuitOpen: isCircuitOpen,
                isSpeculativePreload: isSpeculativePreload,
                consecutiveLightTimeouts: consecutiveLightTimeouts,
                maxConsecutiveLightTimeouts: maxConsecutiveLightTimeouts,
                remainingMs: rem,
                minShrinkRetryBudgetMs: minShrinkRetryBudgetMs
            )
            let allowed = (skipReason == nil)
            if allowed {
                state.shrinkRetriesUsed += 1
            }
            state.shrinkRetryAllowed = allowed
            state.shrinkRetrySkippedReason = skipReason
            return ShrinkRetryDecision(
                allowed: allowed,
                skipReason: skipReason,
                requestedStepCount: requestedStepCount,
                shrunkStepCount: shrunkStepCount,
                remainingBudgetMs: rem,
                nextStageTimeoutMs: allowed ? min(singleStageCapMs, rem) : 0
            )
        }
    }

    public func recordQueueWait(queueMs: Int64) {
        let clamped = max(0, queueMs)
        lock.withLock {
            state.queueMs += clamped
        }
    }

    public func recordAttempt(
        attemptMs: Int64,
        stageTimeoutMs: Int64,
        queueMs: Int64 = 0,
        isShrinkRetry: Bool = false,
        succeeded: Bool = false,
        failureTag: String? = nil,
        nowMs: Int64? = nil
    ) {
        let now = nowMs ?? clockMs()
        let safeAttempt = max(0, attemptMs)
        let safeQueue = max(0, queueMs)
        let rem = remainingMs(nowMs: now)
        let exhausted = rem <= 0
        let hintTriggered = uxHintAfterMs.map { elapsedMs(nowMs: now) >= $0 } ?? false
        lock.withLock {
            let attempt = OperationDeadlineAttemptTelemetry(
                attemptIndex: state.attempts.count + 1,
                queueMs: safeQueue,
                attemptMs: safeAttempt,
                stageTimeoutMs: max(0, stageTimeoutMs),
                remainingBudgetMs: rem,
                exhausted: exhausted,
                isShrinkRetry: isShrinkRetry,
                succeeded: succeeded,
                failureTag: failureTag
            )
            state.queueMs += safeQueue
            state.totalAttemptMs += safeAttempt
            state.uxHintTriggered = state.uxHintTriggered || hintTriggered
            state.attempts.append(attempt)
        }
    }

    public func telemetrySnapshot(nowMs: Int64? = nil) -> OperationDeadlineTelemetrySnapshot {
        let now = nowMs ?? clockMs()
        let elapsed = elapsedMs(nowMs: now)
        let rem = remainingMs(nowMs: now)
        let exhausted = rem <= 0
        return lock.withLock {
            let hintTriggered = state.uxHintTriggered || (uxHintAfterMs.map { elapsed >= $0 } ?? false)
            return OperationDeadlineTelemetrySnapshot(
                kind: kind,
                startedAtMs: startedAtMs,
                deadlineAtMs: deadlineAtMs,
                totalBudgetMs: totalBudgetMs,
                singleStageCapMs: singleStageCapMs,
                uxHintAfterMs: uxHintAfterMs,
                elapsedMs: elapsed,
                queueMs: state.queueMs,
                attemptMs: state.totalAttemptMs,
                remainingBudgetMs: rem,
                exhausted: exhausted,
                uxHintTriggered: hintTriggered,
                shrinkRetriesUsed: state.shrinkRetriesUsed,
                shrinkRetryAllowed: state.shrinkRetryAllowed,
                shrinkRetrySkippedReason: state.shrinkRetrySkippedReason,
                didMarkHostOffline: false,
                attempts: state.attempts
            )
        }
    }

    private static func resolveSkipReason(
        used: Int,
        maxShrinkRetries: Int,
        requestedStepCount: Int,
        shrunkStepCount: Int,
        isTargetHealthy: Bool,
        isTunnelUnavailable: Bool,
        isCircuitOpen: Bool,
        isSpeculativePreload: Bool,
        consecutiveLightTimeouts: Int,
        maxConsecutiveLightTimeouts: Int,
        remainingMs: Int64,
        minShrinkRetryBudgetMs: Int64
    ) -> ShrinkRetrySkipReason? {
        if used >= maxShrinkRetries { return .maxShrinkRetriesReached }
        if isSpeculativePreload { return .speculativePreload }
        if isTunnelUnavailable { return .tunnelUnavailable }
        if isCircuitOpen { return .circuitOpen }
        if !isTargetHealthy { return .targetUnhealthy }
        if consecutiveLightTimeouts >= maxConsecutiveLightTimeouts { return .consecutiveLightTimeouts }
        if shrunkStepCount <= 0 || shrunkStepCount >= requestedStepCount { return .windowNotMeaningfullyShrunk }
        if remainingMs < minShrinkRetryBudgetMs { return .insufficientRemainingBudget }
        return nil
    }

    public static func isTunnelUnavailableError(_ error: Error) -> Bool {
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            return true
        }
        let desc = error.localizedDescription.lowercased()
        if desc.contains("tunnel_unavailable")
            || desc.contains("tunnel not found")
            || desc.contains("tunnel session closed")
            || desc.contains("instance_not_registered") {
            return true
        }
        if case let AntigravityRPCError.httpError(code, body) = error {
            let lower = body.lowercased()
            if lower.contains("tunnel_unavailable")
                || lower.contains("tunnel not found")
                || lower.contains("tunnel session closed")
                || lower.contains("instance_not_registered") {
                return true
            }
            if code == 503 && (lower.contains("host is offline") || lower.contains("no reachable")) {
                return true
            }
        }
        return false
    }

    public static func isCircuitOpenError(_ error: Error) -> Bool {
        let desc = error.localizedDescription.lowercased()
        if desc.contains("circuit_open")
            || desc.contains("circuit open")
            || desc.contains("circuit-open")
            || desc.contains("circuit breaker") {
            return true
        }
        if case let AntigravityRPCError.httpError(_, body) = error {
            let lower = body.lowercased()
            return lower.contains("circuit_open")
                || lower.contains("circuit open")
                || lower.contains("circuit-open")
                || lower.contains("circuit breaker")
        }
        return false
    }

    public static func isTimeoutLikeError(_ error: Error) -> Bool {
        if isTunnelUnavailableError(error) || isCircuitOpenError(error) {
            return false
        }
        if let urlErr = error as? URLError, urlErr.code == .timedOut {
            return true
        }
        if case let AntigravityRPCError.httpError(code, _) = error, code == 504 || code == 408 {
            return true
        }
        let lower = error.localizedDescription.lowercased()
        return lower.contains("timed out") || lower.contains("timeout")
    }
}
