import Foundation

/// Five-tier adaptive network quality classification mirrored identically from KMP
/// `AdaptiveNetworkPolicy.kt` to size initial windows, history pages, and smart-preload byte budgets.
public enum NetworkQualityTier: String, Sendable, Equatable {
    case excellentWiFi = "EXCELLENT_WIFI"
    case normalWiFi = "NORMAL_WIFI"
    case cellular5G = "CELLULAR_5G"
    case weak = "WEAK"
    case veryWeak = "VERY_WEAK"
}

public struct NetworkQualityBudget: Sendable, Equatable {
    public let tier: NetworkQualityTier
    public let initialWindowSteps: Int
    public let historyPageSteps: Int
    public let completedUnreadPreloadSteps: Int
    public let runningPreloadSteps: Int
    public let maxPreloadCandidates: Int
    public let relayPreloadConcurrency: Int
    public let runningMinRefreshIntervalSeconds: TimeInterval
    public let adjacentPagePrefetchDepth: Int
    public let perPreloadMaxBytes: Int64
    public let perMinutePreloadMaxBytes: Int64

    public var allowBackgroundPreload: Bool {
        maxPreloadCandidates > 0 && perPreloadMaxBytes > 0 && perMinutePreloadMaxBytes > 0
    }

    public static func forTier(_ tier: NetworkQualityTier) -> NetworkQualityBudget {
        switch tier {
        case .excellentWiFi:
            return NetworkQualityBudget(
                tier: tier,
                initialWindowSteps: 50,
                historyPageSteps: 50,
                completedUnreadPreloadSteps: 30,
                runningPreloadSteps: 20,
                maxPreloadCandidates: 8,
                relayPreloadConcurrency: 1,
                runningMinRefreshIntervalSeconds: 15.0,
                adjacentPagePrefetchDepth: 1,
                perPreloadMaxBytes: 1_048_576,
                perMinutePreloadMaxBytes: 8_388_608
            )
        case .normalWiFi:
            return NetworkQualityBudget(
                tier: tier,
                initialWindowSteps: 40,
                historyPageSteps: 30,
                completedUnreadPreloadSteps: 20,
                runningPreloadSteps: 15,
                maxPreloadCandidates: 5,
                relayPreloadConcurrency: 1,
                runningMinRefreshIntervalSeconds: 30.0,
                adjacentPagePrefetchDepth: 1,
                perPreloadMaxBytes: 524_288,
                perMinutePreloadMaxBytes: 3_145_728
            )
        case .cellular5G:
            return NetworkQualityBudget(
                tier: tier,
                initialWindowSteps: 30,
                historyPageSteps: 20,
                completedUnreadPreloadSteps: 12,
                runningPreloadSteps: 8,
                maxPreloadCandidates: 2,
                relayPreloadConcurrency: 1,
                runningMinRefreshIntervalSeconds: 60.0,
                adjacentPagePrefetchDepth: 0,
                perPreloadMaxBytes: 262_144,
                perMinutePreloadMaxBytes: 1_048_576
            )
        case .weak:
            return NetworkQualityBudget(
                tier: tier,
                initialWindowSteps: 15,
                historyPageSteps: 10,
                completedUnreadPreloadSteps: 0,
                runningPreloadSteps: 0,
                maxPreloadCandidates: 0,
                relayPreloadConcurrency: 0,
                runningMinRefreshIntervalSeconds: .infinity,
                adjacentPagePrefetchDepth: 0,
                perPreloadMaxBytes: 0,
                perMinutePreloadMaxBytes: 0
            )
        case .veryWeak:
            return NetworkQualityBudget(
                tier: tier,
                initialWindowSteps: 8,
                historyPageSteps: 5,
                completedUnreadPreloadSteps: 0,
                runningPreloadSteps: 0,
                maxPreloadCandidates: 0,
                relayPreloadConcurrency: 0,
                runningMinRefreshIntervalSeconds: .infinity,
                adjacentPagePrefetchDepth: 0,
                perPreloadMaxBytes: 0,
                perMinutePreloadMaxBytes: 0
            )
        }
    }
}

/// Thread-safe tracker for isolated control-plane RTT, timeout rate, EWMA bytes-per-step,
/// and rolling 60-second preload byte consumption.
public final class AdaptiveNetworkQualityTracker: @unchecked Sendable {
    public static let defaultBytesPerStep: Int64 = 2_048
    private static let controlRttAlpha: Double = 0.30
    private static let bytesPerStepAlpha: Double = 0.25
    private static let outcomeWindowSize: Int = 20
    private static let tunnelDegradedWindowSeconds: TimeInterval = 25.0
    private static let minStepFloor: Int = 5

    private let lock = NSLock()
    private let clock: @Sendable () -> TimeInterval
    private var controlEwmaRttMs: Double = 0.0
    private var ewmaThroughputBytesPerSec: Double = 0.0
    private var ewmaBytesPerStep: Double = Double(defaultBytesPerStep)
    private var recentOutcomeTimedOut: [Bool] = []
    private var preloadByteHistory: [(timestamp: TimeInterval, bytes: Int64)] = []
    private var lastTunnelDegradedAt: TimeInterval = 0.0

    public init(clock: @escaping @Sendable () -> TimeInterval = { Date().timeIntervalSince1970 }) {
        self.clock = clock
    }

    public func recordControlRttSample(rttMs: Double) {
        guard rttMs > 0 else { return }
        let clamped = min(max(rttMs, 1.0), 30_000.0)
        lock.lock()
        defer { lock.unlock() }
        if controlEwmaRttMs <= 0 {
            controlEwmaRttMs = clamped
        } else {
            controlEwmaRttMs = Self.controlRttAlpha * clamped + (1.0 - Self.controlRttAlpha) * controlEwmaRttMs
        }
        appendOutcomeLocked(timedOut: false)
    }

    /// Records throughput (bytes/sec) from a bulk trajectory/attachment transfer WITHOUT
    /// feeding download duration into lightweight `controlEwmaRttMs`.
    public func recordBulkTransferSample(bytes: Int64, elapsedMs: Double) {
        guard bytes > 0, elapsedMs > 0 else { return }
        let bytesPerSec = min(max((Double(bytes) * 1_000.0) / elapsedMs, 1_024.0), 200_000_000.0)
        lock.lock()
        defer { lock.unlock() }
        if ewmaThroughputBytesPerSec <= 0 {
            ewmaThroughputBytesPerSec = bytesPerSec
        } else {
            ewmaThroughputBytesPerSec = Self.bytesPerStepAlpha * bytesPerSec + (1.0 - Self.bytesPerStepAlpha) * ewmaThroughputBytesPerSec
        }
        appendOutcomeLocked(timedOut: false)
    }

    public func recordRequestOutcome(timedOut: Bool) {
        lock.lock()
        defer { lock.unlock() }
        appendOutcomeLocked(timedOut: timedOut)
    }

    public func recordTunnelDegraded(now: TimeInterval? = nil) {
        let ts = now ?? clock()
        lock.lock()
        defer { lock.unlock() }
        lastTunnelDegradedAt = ts
    }

    public func recordPayloadBytesPerStep(payloadBytes: Int64, stepCount: Int) {
        guard payloadBytes > 0, stepCount > 0 else { return }
        let sample = min(max(Double(payloadBytes) / Double(stepCount), 256.0), 512_000.0)
        lock.lock()
        defer { lock.unlock() }
        ewmaBytesPerStep = Self.bytesPerStepAlpha * sample + (1.0 - Self.bytesPerStepAlpha) * ewmaBytesPerStep
    }

    public func recordPreloadBytes(_ bytes: Int64, now: TimeInterval? = nil) {
        guard bytes > 0 else { return }
        let ts = now ?? clock()
        lock.lock()
        defer { lock.unlock() }
        pruneExpiredPreloadBytesLocked(now: ts)
        preloadByteHistory.append((ts, bytes))
    }

    public func preloadBytesInLastMinute(now: TimeInterval? = nil) -> Int64 {
        let ts = now ?? clock()
        lock.lock()
        defer { lock.unlock() }
        pruneExpiredPreloadBytesLocked(now: ts)
        return preloadByteHistory.reduce(0) { $0 + $1.bytes }
    }

    public func currentControlEwmaRttMs() -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return Int64(controlEwmaRttMs.rounded())
    }

    public func currentThroughputBytesPerSec() -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return Int64(ewmaThroughputBytesPerSec.rounded())
    }

    public func currentEwmaBytesPerStep() -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return max(256, Int64(ewmaBytesPerStep.rounded()))
    }

    public func currentTimeoutRate() -> Double {
        lock.lock()
        defer { lock.unlock() }
        guard !recentOutcomeTimedOut.isEmpty else { return 0.0 }
        let count = recentOutcomeTimedOut.filter { $0 }.count
        return Double(count) / Double(recentOutcomeTimedOut.count)
    }

    public func classify(
        isReachable: Bool,
        isExpensiveOrCellular: Bool,
        isConstrainedLowData: Bool,
        isTunnelDegraded: Bool = false,
        now: TimeInterval? = nil
    ) -> NetworkQualityBudget {
        guard isReachable else {
            return NetworkQualityBudget.forTier(.veryWeak)
        }
        let ts = now ?? clock()
        lock.lock()
        let timeoutRate: Double = recentOutcomeTimedOut.isEmpty
            ? 0.0
            : Double(recentOutcomeTimedOut.filter { $0 }.count) / Double(recentOutcomeTimedOut.count)
        let rttMs = Int64(controlEwmaRttMs.rounded())
        let recentTunnelBad = lastTunnelDegradedAt > 0 && (ts - lastTunnelDegradedAt) >= 0 && (ts - lastTunnelDegradedAt) <= Self.tunnelDegradedWindowSeconds
        lock.unlock()

        let tier: NetworkQualityTier
        if timeoutRate >= 0.40 || rttMs >= 2_500 || isTunnelDegraded || recentTunnelBad {
            tier = .veryWeak
        } else if isConstrainedLowData || timeoutRate >= 0.20 || rttMs >= 1_200 {
            tier = .weak
        } else if isExpensiveOrCellular {
            tier = .cellular5G
        } else if rttMs <= 350 && timeoutRate < 0.05 {
            tier = .excellentWiFi
        } else {
            tier = .normalWiFi
        }
        return NetworkQualityBudget.forTier(tier)
    }

    public func effectiveStepWindow(
        requestedSteps: Int,
        budget: NetworkQualityBudget,
        isPreload: Bool
    ) -> Int {
        guard requestedSteps > 0 else { return 0 }
        let bytesPerStep = currentEwmaBytesPerStep()
        let maxBytes: Int64
        if isPreload {
            guard budget.allowBackgroundPreload else { return 0 }
            maxBytes = budget.perPreloadMaxBytes
        } else {
            switch budget.tier {
            case .excellentWiFi: maxBytes = 2_097_152
            case .normalWiFi: maxBytes = 1_048_576
            case .cellular5G: maxBytes = 524_288
            case .weak: maxBytes = 262_144
            case .veryWeak: maxBytes = 131_072
            }
        }
        guard maxBytes > 0 else { return 0 }
        let maxAffordable = Int(maxBytes / bytesPerStep)
        return max(Self.minStepFloor, min(requestedSteps, max(Self.minStepFloor, maxAffordable)))
    }

    public func canAffordPreload(
        stepCount: Int,
        budget: NetworkQualityBudget,
        now: TimeInterval? = nil
    ) -> Bool {
        guard budget.allowBackgroundPreload, stepCount > 0 else { return false }
        let estimatedBytes = Int64(stepCount) * currentEwmaBytesPerStep()
        guard estimatedBytes <= budget.perPreloadMaxBytes else { return false }
        return preloadBytesInLastMinute(now: now) + estimatedBytes <= budget.perMinutePreloadMaxBytes
    }

    public func reset() {
        lock.lock()
        defer { lock.unlock() }
        controlEwmaRttMs = 0.0
        ewmaThroughputBytesPerSec = 0.0
        ewmaBytesPerStep = Double(Self.defaultBytesPerStep)
        recentOutcomeTimedOut.removeAll()
        preloadByteHistory.removeAll()
        lastTunnelDegradedAt = 0.0
    }

    private func appendOutcomeLocked(timedOut: Bool) {
        if recentOutcomeTimedOut.count >= Self.outcomeWindowSize {
            recentOutcomeTimedOut.removeFirst()
        }
        recentOutcomeTimedOut.append(timedOut)
    }

    private func pruneExpiredPreloadBytesLocked(now: TimeInterval) {
        let cutoff = now - 60.0
        preloadByteHistory.removeAll { $0.timestamp < cutoff }
    }
}
