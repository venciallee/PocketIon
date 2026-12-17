import Foundation

private final class SpeculativePreloadRollbackFlagBox: @unchecked Sendable {
    private let lock = NSLock()
    private var enabled: Bool = true

    func get() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return enabled
    }

    func set(_ newValue: Bool) {
        lock.lock()
        defer { lock.unlock() }
        enabled = newValue
    }
}

private let sharedSpeculativePreloadFlagBox = SpeculativePreloadRollbackFlagBox()

extension ConnectionPowerPolicy {
    /// Internal rollback flag controlling speculative background preloads (P3/P4/P5).
    /// Disabling this flag stops all speculative background work while keeping all interactive
    /// P0/P1/P2 user operations intact. Not exposed as a user Settings toggle.
    public static var enableSpeculativePreload: Bool {
        get { sharedSpeculativePreloadFlagBox.get() }
        set { sharedSpeculativePreloadFlagBox.set(newValue) }
    }
}

/// Five-tier adaptive network quality classification mirrored identically from KMP
/// `AdaptiveNetworkPolicy.kt` to size initial windows, history pages, ordinary read concurrency,
/// and smart-preload byte budgets.
public enum NetworkQualityTier: String, Sendable, Equatable {
    case excellentWiFi = "EXCELLENT_WIFI"
    case normalWiFi = "NORMAL_WIFI"
    case cellular5G = "CELLULAR_5G"
    case weak = "WEAK"
    case veryWeak = "VERY_WEAK"

    public var rank: Int {
        switch self {
        case .excellentWiFi: return 0
        case .normalWiFi: return 1
        case .cellular5G: return 2
        case .weak: return 3
        case .veryWeak: return 4
        }
    }

    /// Returns the next healthier tier (at most 1 step better) for gradual recovery.
    public func stepUpOneTier() -> NetworkQualityTier {
        switch self {
        case .excellentWiFi: return .excellentWiFi
        case .normalWiFi: return .excellentWiFi
        case .cellular5G: return .normalWiFi
        case .weak: return .cellular5G
        case .veryWeak: return .weak
        }
    }

    /// Returns the next degraded tier (1 step worse).
    public func stepDownOneTier() -> NetworkQualityTier {
        switch self {
        case .excellentWiFi: return .normalWiFi
        case .normalWiFi: return .cellular5G
        case .cellular5G: return .weak
        case .weak: return .veryWeak
        case .veryWeak: return .veryWeak
        }
    }

    public static func worseOf(_ a: NetworkQualityTier, _ b: NetworkQualityTier) -> NetworkQualityTier {
        a.rank >= b.rank ? a : b
    }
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
    public let ordinaryReadConcurrency: Int
    public let perDesktopBulkConcurrency: Int

    public init(
        tier: NetworkQualityTier,
        initialWindowSteps: Int,
        historyPageSteps: Int,
        completedUnreadPreloadSteps: Int,
        runningPreloadSteps: Int,
        maxPreloadCandidates: Int,
        relayPreloadConcurrency: Int,
        runningMinRefreshIntervalSeconds: TimeInterval,
        adjacentPagePrefetchDepth: Int,
        perPreloadMaxBytes: Int64,
        perMinutePreloadMaxBytes: Int64,
        ordinaryReadConcurrency: Int? = nil,
        perDesktopBulkConcurrency: Int = 1
    ) {
        self.tier = tier
        self.initialWindowSteps = initialWindowSteps
        self.historyPageSteps = historyPageSteps
        self.completedUnreadPreloadSteps = completedUnreadPreloadSteps
        self.runningPreloadSteps = runningPreloadSteps
        self.maxPreloadCandidates = maxPreloadCandidates
        self.relayPreloadConcurrency = relayPreloadConcurrency
        self.runningMinRefreshIntervalSeconds = runningMinRefreshIntervalSeconds
        self.adjacentPagePrefetchDepth = adjacentPagePrefetchDepth
        self.perPreloadMaxBytes = perPreloadMaxBytes
        self.perMinutePreloadMaxBytes = perMinutePreloadMaxBytes
        self.ordinaryReadConcurrency = ordinaryReadConcurrency ?? Self.defaultOrdinaryReadConcurrency(for: tier)
        self.perDesktopBulkConcurrency = perDesktopBulkConcurrency
    }

    public var allowBackgroundPreload: Bool {
        maxPreloadCandidates > 0 &&
            relayPreloadConcurrency > 0 &&
            perPreloadMaxBytes > 0 &&
            perMinutePreloadMaxBytes > 0
    }

    /// Returns a copy of this budget with all speculative background preload quotas disabled
    /// while preserving interactive read windows and concurrency.
    public func withoutSpeculativePreload(ordinaryReadConcurrencyCap: Int? = nil) -> NetworkQualityBudget {
        NetworkQualityBudget(
            tier: tier,
            initialWindowSteps: initialWindowSteps,
            historyPageSteps: historyPageSteps,
            completedUnreadPreloadSteps: 0,
            runningPreloadSteps: 0,
            maxPreloadCandidates: 0,
            relayPreloadConcurrency: 0,
            runningMinRefreshIntervalSeconds: .infinity,
            adjacentPagePrefetchDepth: 0,
            perPreloadMaxBytes: 0,
            perMinutePreloadMaxBytes: 0,
            ordinaryReadConcurrency: ordinaryReadConcurrencyCap ?? ordinaryReadConcurrency,
            perDesktopBulkConcurrency: perDesktopBulkConcurrency
        )
    }

    public static func defaultOrdinaryReadConcurrency(for tier: NetworkQualityTier) -> Int {
        switch tier {
        case .excellentWiFi: return 3
        case .normalWiFi: return 2
        case .cellular5G: return 2
        case .weak: return 1
        case .veryWeak: return 1
        }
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
                perMinutePreloadMaxBytes: 8_388_608,
                ordinaryReadConcurrency: 3,
                perDesktopBulkConcurrency: 1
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
                perMinutePreloadMaxBytes: 3_145_728,
                ordinaryReadConcurrency: 2,
                perDesktopBulkConcurrency: 1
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
                perMinutePreloadMaxBytes: 1_048_576,
                ordinaryReadConcurrency: 2,
                perDesktopBulkConcurrency: 1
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
                perMinutePreloadMaxBytes: 0,
                ordinaryReadConcurrency: 1,
                perDesktopBulkConcurrency: 1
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
                perMinutePreloadMaxBytes: 0,
                ordinaryReadConcurrency: 1,
                perDesktopBulkConcurrency: 1
            )
        }
    }
}

public enum CongestionLevel: String, Sendable, Equatable {
    case none = "NONE"
    case mild = "MILD"
    case moderate = "MODERATE"
    case severe = "SEVERE"
}

public struct CongestionSignals: Sendable, Equatable {
    public var isReachable: Bool
    public var isExpensiveOrCellular: Bool
    public var isConstrainedLowData: Bool
    public var isLowPowerMode: Bool
    public var isTunnelDegraded: Bool
    public var queueWaitMs: Int64
    public var inFlightBytes: Int64
    public var controlRttMs: Int64
    public var ttfbMs: Int64
    public var throughputBytesPerSec: Int64
    public var timeoutRate: Double
    public var decodeBacklog: Int
    public var frameDropCount: Int
    public var enableSpeculativePreload: Bool

    public init(
        isReachable: Bool = true,
        isExpensiveOrCellular: Bool = false,
        isConstrainedLowData: Bool = false,
        isLowPowerMode: Bool = false,
        isTunnelDegraded: Bool = false,
        queueWaitMs: Int64 = 0,
        inFlightBytes: Int64 = 0,
        controlRttMs: Int64 = 0,
        ttfbMs: Int64 = 0,
        throughputBytesPerSec: Int64 = 0,
        timeoutRate: Double = 0.0,
        decodeBacklog: Int = 0,
        frameDropCount: Int = 0,
        enableSpeculativePreload: Bool = ConnectionPowerPolicy.enableSpeculativePreload
    ) {
        self.isReachable = isReachable
        self.isExpensiveOrCellular = isExpensiveOrCellular
        self.isConstrainedLowData = isConstrainedLowData
        self.isLowPowerMode = isLowPowerMode
        self.isTunnelDegraded = isTunnelDegraded
        self.queueWaitMs = queueWaitMs
        self.inFlightBytes = inFlightBytes
        self.controlRttMs = controlRttMs
        self.ttfbMs = ttfbMs
        self.throughputBytesPerSec = throughputBytesPerSec
        self.timeoutRate = timeoutRate
        self.decodeBacklog = decodeBacklog
        self.frameDropCount = frameDropCount
        self.enableSpeculativePreload = enableSpeculativePreload
    }
}

public struct CongestionDecision: Sendable, Equatable {
    public let rawTargetTier: NetworkQualityTier
    public let effectiveTier: NetworkQualityTier
    public let congestionLevel: CongestionLevel
    public let speculativePreloadPaused: Bool
    public let effectiveBudget: NetworkQualityBudget
    public let ordinaryReadConcurrencyCap: Int
    public let recoveryStepsRemaining: Int
}

/// Thread-safe tracker for isolated control-plane RTT, TTFB, throughput, timeout rate,
/// global + per-session EWMA bytes-per-step, and rolling 60-second preload byte consumption.
public final class AdaptiveNetworkQualityTracker: @unchecked Sendable {
    public static let defaultBytesPerStep: Int64 = 2_048
    private static let controlRttAlpha: Double = 0.30
    private static let ttfbAlpha: Double = 0.30
    private static let bytesPerStepAlpha: Double = 0.25
    private static let outcomeWindowSize: Int = 20
    private static let tunnelDegradedWindowSeconds: TimeInterval = 25.0
    private static let minStepFloor: Int = 5
    private static let maxTrackedSessions: Int = 64

    private let lock = NSLock()
    private let clock: @Sendable () -> TimeInterval
    private var controlEwmaRttMs: Double = 0.0
    private var ewmaTtfbMs: Double = 0.0
    private var ewmaThroughputBytesPerSec: Double = 0.0
    private var ewmaBytesPerStep: Double = Double(defaultBytesPerStep)
    private var ewmaBytesPerStepBySession: [String: Double] = [:]
    private var sessionAccessOrder: [String] = []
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

    public func recordTtfbSample(ttfbMs: Double) {
        guard ttfbMs > 0 else { return }
        let clamped = min(max(ttfbMs, 1.0), 30_000.0)
        lock.lock()
        defer { lock.unlock() }
        if ewmaTtfbMs <= 0 {
            ewmaTtfbMs = clamped
        } else {
            ewmaTtfbMs = Self.ttfbAlpha * clamped + (1.0 - Self.ttfbAlpha) * ewmaTtfbMs
        }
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

    public func recordPayloadBytesPerStep(payloadBytes: Int64, stepCount: Int, cascadeId: String? = nil) {
        guard payloadBytes > 0, stepCount > 0 else { return }
        let sample = min(max(Double(payloadBytes) / Double(stepCount), 256.0), 512_000.0)
        lock.lock()
        defer { lock.unlock() }
        ewmaBytesPerStep = Self.bytesPerStepAlpha * sample + (1.0 - Self.bytesPerStepAlpha) * ewmaBytesPerStep
        if let rawId = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines), !rawId.isEmpty {
            let updated: Double
            if let prev = ewmaBytesPerStepBySession[rawId] {
                updated = Self.bytesPerStepAlpha * sample + (1.0 - Self.bytesPerStepAlpha) * prev
            } else {
                updated = sample
            }
            ewmaBytesPerStepBySession[rawId] = updated
            sessionAccessOrder.removeAll { $0 == rawId }
            sessionAccessOrder.append(rawId)
            if sessionAccessOrder.count > Self.maxTrackedSessions {
                let evicted = sessionAccessOrder.removeFirst()
                ewmaBytesPerStepBySession.removeValue(forKey: evicted)
            }
        }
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

    public func currentTtfbEwmaMs() -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return Int64(ewmaTtfbMs.rounded())
    }

    public func currentThroughputBytesPerSec() -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return Int64(ewmaThroughputBytesPerSec.rounded())
    }

    public func currentEwmaBytesPerStep(cascadeId: String? = nil) -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        let raw: Double
        if let key = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines), !key.isEmpty,
           let perSession = ewmaBytesPerStepBySession[key] {
            raw = perSession
        } else {
            raw = ewmaBytesPerStep
        }
        return max(256, Int64(raw.rounded()))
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
        now: TimeInterval? = nil,
        isLowPowerMode: Bool = false,
        enableSpeculativePreload: Bool = ConnectionPowerPolicy.enableSpeculativePreload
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
        let base = NetworkQualityBudget.forTier(tier)
        if isLowPowerMode || !enableSpeculativePreload {
            return base.withoutSpeculativePreload()
        }
        return base
    }

    public func effectiveStepWindow(
        requestedSteps: Int,
        budget: NetworkQualityBudget,
        isPreload: Bool,
        cascadeId: String? = nil
    ) -> Int {
        guard requestedSteps > 0 else { return 0 }
        let bytesPerStep = currentEwmaBytesPerStep(cascadeId: cascadeId)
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
        now: TimeInterval? = nil,
        cascadeId: String? = nil
    ) -> Bool {
        guard budget.allowBackgroundPreload, stepCount > 0 else { return false }
        let estimatedBytes = Int64(stepCount) * currentEwmaBytesPerStep(cascadeId: cascadeId)
        guard estimatedBytes <= budget.perPreloadMaxBytes else { return false }
        return preloadBytesInLastMinute(now: now) + estimatedBytes <= budget.perMinutePreloadMaxBytes
    }

    public func reset() {
        lock.lock()
        defer { lock.unlock() }
        controlEwmaRttMs = 0.0
        ewmaTtfbMs = 0.0
        ewmaThroughputBytesPerSec = 0.0
        ewmaBytesPerStep = Double(Self.defaultBytesPerStep)
        ewmaBytesPerStepBySession.removeAll()
        sessionAccessOrder.removeAll()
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

/// Stateful congestion controller mirrored 1:1 from KMP `AdaptiveCongestionController`:
/// fast downgrade on congestion (stop preloads -> shrink window -> lower concurrency) and
/// gradual 1-tier-at-a-time recovery after sustained healthy stability.
public final class AdaptiveCongestionController: @unchecked Sendable {
    public static let defaultRecoveryHoldMs: Int64 = 15_000
    public static let defaultMinHealthySamples: Int = 2

    public static let mildQueueWaitMs: Int64 = 250
    public static let moderateQueueWaitMs: Int64 = 600
    public static let severeQueueWaitMs: Int64 = 1_500

    public static let mildTtfbMs: Int64 = 1_000
    public static let moderateTtfbMs: Int64 = 1_800
    public static let severeTtfbMs: Int64 = 3_500

    public static let moderateLowThroughputBps: Int64 = 131_072
    public static let mildInFlightBytes: Int64 = 1_572_864
    public static let moderateInFlightBytes: Int64 = 3_145_728

    public static let mildDecodeBacklog: Int = 16
    public static let moderateDecodeBacklog: Int = 32
    public static let severeDecodeBacklog: Int = 64

    public static let mildFrameDrops: Int = 3
    public static let moderateFrameDrops: Int = 6
    public static let severeFrameDrops: Int = 12

    private let lock = NSLock()
    private let clockMs: @Sendable () -> Int64
    private let recoveryHoldDurationMs: Int64
    private let minHealthySamplesForStepUp: Int

    private var currentTier: NetworkQualityTier
    private var lastCongestionLevel: CongestionLevel = .none
    private var stableSinceMs: Int64?
    private var consecutiveHealthySamples: Int = 0

    public init(
        clockMs: @escaping @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1_000.0) },
        recoveryHoldDurationMs: Int64 = defaultRecoveryHoldMs,
        minHealthySamplesForStepUp: Int = defaultMinHealthySamples,
        initialTier: NetworkQualityTier = .normalWiFi
    ) {
        self.clockMs = clockMs
        self.recoveryHoldDurationMs = recoveryHoldDurationMs
        self.minHealthySamplesForStepUp = minHealthySamplesForStepUp
        self.currentTier = initialTier
    }

    public func currentEffectiveTier() -> NetworkQualityTier {
        lock.lock()
        defer { lock.unlock() }
        return currentTier
    }

    public func evaluate(signals: CongestionSignals, nowMs: Int64? = nil) -> CongestionDecision {
        let now = nowMs ?? clockMs()
        lock.lock()
        defer { lock.unlock() }

        let rawTier = classifyRawTier(signals)
        let congestionLevel = classifyCongestionLevel(signals)
        let congestionFloorTier: NetworkQualityTier
        switch congestionLevel {
        case .none, .mild:
            congestionFloorTier = rawTier
        case .moderate:
            congestionFloorTier = NetworkQualityTier.worseOf(rawTier, .weak)
        case .severe:
            congestionFloorTier = .veryWeak
        }

        if congestionFloorTier.rank > currentTier.rank {
            currentTier = congestionFloorTier
            stableSinceMs = nil
            consecutiveHealthySamples = 0
        } else if congestionFloorTier.rank < currentTier.rank {
            if congestionLevel == .none {
                if let anchor = stableSinceMs {
                    consecutiveHealthySamples += 1
                    let elapsed = max(0, now - anchor)
                    if elapsed >= recoveryHoldDurationMs && consecutiveHealthySamples >= minHealthySamplesForStepUp {
                        currentTier = currentTier.stepUpOneTier()
                        stableSinceMs = currentTier.rank > congestionFloorTier.rank ? now : nil
                        consecutiveHealthySamples = 0
                    }
                } else {
                    stableSinceMs = now
                    consecutiveHealthySamples = 1
                }
            } else {
                stableSinceMs = nil
                consecutiveHealthySamples = 0
            }
        } else if congestionLevel != .none {
            stableSinceMs = nil
            consecutiveHealthySamples = 0
        }

        lastCongestionLevel = congestionLevel

        let baseBudget = NetworkQualityBudget.forTier(currentTier)
        let speculativePaused = !signals.enableSpeculativePreload ||
            signals.isConstrainedLowData ||
            signals.isLowPowerMode ||
            congestionLevel != .none ||
            !baseBudget.allowBackgroundPreload

        let effectiveBudget: NetworkQualityBudget
        if speculativePaused && congestionLevel == .mild {
            effectiveBudget = baseBudget.withoutSpeculativePreload(
                ordinaryReadConcurrencyCap: min(baseBudget.ordinaryReadConcurrency, 2)
            )
        } else if speculativePaused {
            effectiveBudget = baseBudget.withoutSpeculativePreload()
        } else {
            effectiveBudget = baseBudget
        }

        return CongestionDecision(
            rawTargetTier: rawTier,
            effectiveTier: currentTier,
            congestionLevel: congestionLevel,
            speculativePreloadPaused: speculativePaused,
            effectiveBudget: effectiveBudget,
            ordinaryReadConcurrencyCap: effectiveBudget.ordinaryReadConcurrency,
            recoveryStepsRemaining: max(0, currentTier.rank - rawTier.rank)
        )
    }

    public func reset(tier: NetworkQualityTier = .normalWiFi) {
        lock.lock()
        defer { lock.unlock() }
        currentTier = tier
        lastCongestionLevel = .none
        stableSinceMs = nil
        consecutiveHealthySamples = 0
    }

    private func classifyRawTier(_ s: CongestionSignals) -> NetworkQualityTier {
        if !s.isReachable || s.isTunnelDegraded || s.timeoutRate >= 0.40 || s.controlRttMs >= 2_500 {
            return .veryWeak
        }
        if s.isConstrainedLowData || s.timeoutRate >= 0.20 || s.controlRttMs >= 1_200 {
            return .weak
        }
        if s.isExpensiveOrCellular {
            return .cellular5G
        }
        if s.controlRttMs >= 0 && s.controlRttMs <= 350 && s.timeoutRate < 0.05 {
            return .excellentWiFi
        }
        return .normalWiFi
    }

    private func classifyCongestionLevel(_ s: CongestionSignals) -> CongestionLevel {
        if !s.isReachable ||
            s.isTunnelDegraded ||
            s.timeoutRate >= 0.40 ||
            s.controlRttMs >= 2_500 ||
            s.queueWaitMs >= Self.severeQueueWaitMs ||
            s.ttfbMs >= Self.severeTtfbMs ||
            s.decodeBacklog >= Self.severeDecodeBacklog ||
            s.frameDropCount >= Self.severeFrameDrops {
            return .severe
        }
        if s.timeoutRate >= 0.20 ||
            s.controlRttMs >= 1_200 ||
            s.queueWaitMs >= Self.moderateQueueWaitMs ||
            s.ttfbMs >= Self.moderateTtfbMs ||
            (s.throughputBytesPerSec > 0 && s.throughputBytesPerSec <= Self.moderateLowThroughputBps) ||
            s.inFlightBytes >= Self.moderateInFlightBytes ||
            s.decodeBacklog >= Self.moderateDecodeBacklog ||
            s.frameDropCount >= Self.moderateFrameDrops {
            return .moderate
        }
        if s.queueWaitMs >= Self.mildQueueWaitMs ||
            s.ttfbMs >= Self.mildTtfbMs ||
            s.inFlightBytes >= Self.mildInFlightBytes ||
            s.decodeBacklog >= Self.mildDecodeBacklog ||
            s.frameDropCount >= Self.mildFrameDrops {
            return .mild
        }
        return .none
    }
}
