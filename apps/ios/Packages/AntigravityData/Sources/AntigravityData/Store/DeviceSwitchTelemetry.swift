import Foundation

public enum DeviceSwitchEntryPoint: String, Sendable, Equatable, Codable {
    case homeMenu = "home_menu"
    case settingsHosts = "settings_hosts"
    case automationsPicker = "automations_picker"
    case shareIntake = "share_intake"
    case sidebar = "sidebar"
    case watch = "watch"
    case deepLink = "deep_link"
    case foregroundRecovery = "foreground_recovery"
    case programmatic = "programmatic"
}

public enum DeviceSwitchCacheLayer: String, Sendable, Equatable, Codable {
    case none = "none"
    case memory = "memory"
    case diskProjection = "disk_projection"
}

public enum DeviceSwitchReuseMode: String, Sendable, Equatable, Codable {
    case reused = "reused"
    case new = "new"
    case coalesced = "coalesced"
    case skipped = "skipped"
    case cancelled = "cancelled"
}

/// Decoupled verification state for the currently selected host target.
///
/// Browsing cached content is always permitted locally; mutating RPCs targeting a host
/// require target binding to match so host B's actions can never cross-fire onto host A.
public enum HostTargetVerificationState: Sendable, Equatable {
    case verifiedReused(hostKey: String, evidenceAgeMs: Int64, selectionGeneration: Int64)
    case verifiedFresh(hostKey: String, verifiedAtMonotonicMs: Int64, selectionGeneration: Int64)
    case verifying(hostKey: String, selectionGeneration: Int64)
    case unverifiedOffline(hostKey: String, lastConfirmedOnlineAt: Date?, reason: String?, selectionGeneration: Int64)
    case authRequired(hostKey: String, selectionGeneration: Int64)

    public var hostKey: String {
        switch self {
        case .verifiedReused(let hostKey, _, _),
             .verifiedFresh(let hostKey, _, _),
             .verifying(let hostKey, _),
             .unverifiedOffline(let hostKey, _, _, _),
             .authRequired(let hostKey, _):
            return hostKey
        }
    }

    public var selectionGeneration: Int64 {
        switch self {
        case .verifiedReused(_, _, let gen),
             .verifiedFresh(_, _, let gen),
             .verifying(_, let gen),
             .unverifiedOffline(_, _, _, let gen),
             .authRequired(_, let gen):
            return gen
        }
    }

    public var isVerified: Bool {
        switch self {
        case .verifiedReused, .verifiedFresh:
            return true
        case .verifying, .unverifiedOffline, .authRequired:
            return false
        }
    }
}

public struct DeviceSwitchSpan: Sendable, Equatable {
    public let name: String
    public let startOffsetMs: Int64
    public let durationMs: Int64
    public let parallelGroup: String?
    public let reuseMode: DeviceSwitchReuseMode
    public let blocking: Bool
    public let cancelReason: String?
    public let outcome: String

    public init(
        name: String,
        startOffsetMs: Int64,
        durationMs: Int64,
        parallelGroup: String? = nil,
        reuseMode: DeviceSwitchReuseMode = .new,
        blocking: Bool = false,
        cancelReason: String? = nil,
        outcome: String = "ok"
    ) {
        self.name = name
        self.startOffsetMs = startOffsetMs
        self.durationMs = durationMs
        self.parallelGroup = parallelGroup
        self.reuseMode = reuseMode
        self.blocking = blocking
        self.cancelReason = cancelReason
        self.outcome = outcome
    }
}

public struct DeviceSwitchTraceRecord: Sendable, Equatable {
    public let switchId: String
    public let selectionGeneration: Int64
    public let connectionGeneration: Int64
    public let cacheVersion: Int64
    public let entryPoint: DeviceSwitchEntryPoint
    public let accountHash: String
    public let fromScopeKind: String
    public let fromTargetHash: String
    public let toScopeKind: String
    public let toTargetHash: String
    public let cacheLayer: DeviceSwitchCacheLayer
    public let cacheAgeMs: Int64?
    public let clickedAtMonotonicMs: Int64
    public var selectionVisibleMs: Int64?
    public var firstContentMs: Int64?
    public var interactiveReadyMs: Int64?
    public var remoteReadyMs: Int64?
    public var reusedEvidenceAgeMs: Int64?
    public var latestReadyMs: Int64?
    public var auxiliaryCompletedMs: Int64?
    public var spans: [DeviceSwitchSpan]
    public var physicalRpcCount: Int
    public var subscriptionReusedCount: Int
    public var subscriptionCreatedCount: Int
    public var coalescedHitCount: Int
    public var microCacheHitCount: Int
    public var staleDropsCount: Int
    public var wrongTargetBlockedCount: Int
    public var cancelledReason: String?

    public init(
        switchId: String,
        selectionGeneration: Int64,
        connectionGeneration: Int64,
        cacheVersion: Int64,
        entryPoint: DeviceSwitchEntryPoint,
        accountHash: String,
        fromScopeKind: String,
        fromTargetHash: String,
        toScopeKind: String,
        toTargetHash: String,
        cacheLayer: DeviceSwitchCacheLayer,
        cacheAgeMs: Int64?,
        clickedAtMonotonicMs: Int64
    ) {
        self.switchId = switchId
        self.selectionGeneration = selectionGeneration
        self.connectionGeneration = connectionGeneration
        self.cacheVersion = cacheVersion
        self.entryPoint = entryPoint
        self.accountHash = accountHash
        self.fromScopeKind = fromScopeKind
        self.fromTargetHash = fromTargetHash
        self.toScopeKind = toScopeKind
        self.toTargetHash = toTargetHash
        self.cacheLayer = cacheLayer
        self.cacheAgeMs = cacheAgeMs
        self.clickedAtMonotonicMs = clickedAtMonotonicMs
        self.spans = []
        self.physicalRpcCount = 0
        self.subscriptionReusedCount = 0
        self.subscriptionCreatedCount = 0
        self.coalescedHitCount = 0
        self.microCacheHitCount = 0
        self.staleDropsCount = 0
        self.wrongTargetBlockedCount = 0
    }
}

public struct DeviceSwitchPercentileSummary: Sendable, Equatable {
    public let sampleCount: Int
    public let p50Ms: Int64?
    public let p95Ms: Int64?
    public let worstMs: Int64?
    public let worstSwitchId: String?
}

public struct DeviceSwitchBenchmarkReport: Sendable, Equatable {
    public let sampleCount: Int
    public let selectionVisible: DeviceSwitchPercentileSummary
    public let firstContent: DeviceSwitchPercentileSummary
    public let interactiveReady: DeviceSwitchPercentileSummary
    public let remoteReady: DeviceSwitchPercentileSummary
    public let latestReady: DeviceSwitchPercentileSummary
    public let totalPhysicalRpcs: Int
    public let totalSubscriptionReused: Int
    public let totalSubscriptionCreated: Int
    public let totalStaleDrops: Int
    public let totalWrongTargetBlocked: Int
}

public enum DeviceSwitchMonotonicClock {
    private static let origin = ContinuousClock.now

    public static func nowMs() -> Int64 {
        let elapsed = origin.duration(to: ContinuousClock.now)
        let (seconds, attoseconds) = elapsed.components
        return seconds * 1_000 + attoseconds / 1_000_000_000_000_000
    }
}

/// Privacy-safe monotonic-clock tracer for iOS device switching.
/// Never stores cookies, secrets, raw device hostnames, or message bodies.
@MainActor
public final class DeviceSwitchTelemetryRecorder {
    public static let defaultMaxRecords: Int = 64

    public var monotonicClockMs: @Sendable () -> Int64
    private let maxRecords: Int
    private var nextSequence: Int64 = 0
    public private(set) var records: [DeviceSwitchTraceRecord] = []

    public init(
        monotonicClockMs: @escaping @Sendable () -> Int64 = DeviceSwitchMonotonicClock.nowMs,
        maxRecords: Int = defaultMaxRecords
    ) {
        self.monotonicClockMs = monotonicClockMs
        self.maxRecords = max(1, maxRecords)
    }

    public func nowMs() -> Int64 {
        monotonicClockMs()
    }

    @discardableResult
    public func startSwitch(
        selectionGeneration: Int64,
        connectionGeneration: Int64,
        cacheVersion: Int64,
        entryPoint: DeviceSwitchEntryPoint,
        accountKey: String,
        fromScope: AgentsHostFilterScope,
        toScope: AgentsHostFilterScope,
        cacheLayer: DeviceSwitchCacheLayer,
        cacheAgeMs: Int64?,
        clickedAtMonotonicMs: Int64? = nil
    ) -> String {
        nextSequence &+= 1
        let switchId = "sw-\(nextSequence)"
        let record = DeviceSwitchTraceRecord(
            switchId: switchId,
            selectionGeneration: selectionGeneration,
            connectionGeneration: connectionGeneration,
            cacheVersion: cacheVersion,
            entryPoint: entryPoint,
            accountHash: Self.anonymizeIdentifier(prefix: "acct", raw: accountKey),
            fromScopeKind: Self.scopeKind(fromScope),
            fromTargetHash: Self.anonymizeScopeTarget(fromScope),
            toScopeKind: Self.scopeKind(toScope),
            toTargetHash: Self.anonymizeScopeTarget(toScope),
            cacheLayer: cacheLayer,
            cacheAgeMs: cacheAgeMs,
            clickedAtMonotonicMs: clickedAtMonotonicMs ?? monotonicClockMs()
        )
        records.append(record)
        if records.count > maxRecords {
            records.removeFirst(records.count - maxRecords)
        }
        return switchId
    }

    public func recordSelectionVisible(_ switchId: String, atMonotonicMs: Int64? = nil) {
        updateRecord(switchId) { rec in
            guard rec.selectionVisibleMs == nil else { return }
            rec.selectionVisibleMs = max(0, (atMonotonicMs ?? monotonicClockMs()) - rec.clickedAtMonotonicMs)
        }
    }

    public func recordFirstContent(_ switchId: String, atMonotonicMs: Int64? = nil) {
        updateRecord(switchId) { rec in
            guard rec.firstContentMs == nil else { return }
            rec.firstContentMs = max(0, (atMonotonicMs ?? monotonicClockMs()) - rec.clickedAtMonotonicMs)
        }
    }

    public func recordInteractiveReady(_ switchId: String, atMonotonicMs: Int64? = nil) {
        updateRecord(switchId) { rec in
            guard rec.interactiveReadyMs == nil else { return }
            rec.interactiveReadyMs = max(0, (atMonotonicMs ?? monotonicClockMs()) - rec.clickedAtMonotonicMs)
        }
    }

    public func recordRemoteReady(
        _ switchId: String,
        reusedEvidenceAgeMs: Int64? = nil,
        atMonotonicMs: Int64? = nil
    ) {
        updateRecord(switchId) { rec in
            guard rec.remoteReadyMs == nil else { return }
            rec.remoteReadyMs = max(0, (atMonotonicMs ?? monotonicClockMs()) - rec.clickedAtMonotonicMs)
            rec.reusedEvidenceAgeMs = reusedEvidenceAgeMs
        }
    }

    public func recordLatestReady(_ switchId: String, atMonotonicMs: Int64? = nil) {
        updateRecord(switchId) { rec in
            guard rec.latestReadyMs == nil else { return }
            rec.latestReadyMs = max(0, (atMonotonicMs ?? monotonicClockMs()) - rec.clickedAtMonotonicMs)
        }
    }

    public func recordAuxiliaryCompleted(_ switchId: String, atMonotonicMs: Int64? = nil) {
        updateRecord(switchId) { rec in
            rec.auxiliaryCompletedMs = max(0, (atMonotonicMs ?? monotonicClockMs()) - rec.clickedAtMonotonicMs)
        }
    }

    public func recordSpan(
        _ switchId: String,
        name: String,
        startedAtMonotonicMs: Int64,
        endedAtMonotonicMs: Int64? = nil,
        parallelGroup: String? = nil,
        reuseMode: DeviceSwitchReuseMode = .new,
        blocking: Bool = false,
        cancelReason: String? = nil,
        outcome: String = "ok"
    ) {
        let endMs = endedAtMonotonicMs ?? monotonicClockMs()
        updateRecord(switchId) { rec in
            let span = DeviceSwitchSpan(
                name: name,
                startOffsetMs: max(0, startedAtMonotonicMs - rec.clickedAtMonotonicMs),
                durationMs: max(0, endMs - startedAtMonotonicMs),
                parallelGroup: parallelGroup,
                reuseMode: reuseMode,
                blocking: blocking,
                cancelReason: cancelReason,
                outcome: outcome
            )
            rec.spans.append(span)
        }
    }

    public func incrementCounters(
        _ switchId: String,
        physicalRpcs: Int = 0,
        subscriptionReused: Int = 0,
        subscriptionCreated: Int = 0,
        coalescedHits: Int = 0,
        microCacheHits: Int = 0,
        staleDrops: Int = 0,
        wrongTargetBlocked: Int = 0
    ) {
        updateRecord(switchId) { rec in
            rec.physicalRpcCount += physicalRpcs
            rec.subscriptionReusedCount += subscriptionReused
            rec.subscriptionCreatedCount += subscriptionCreated
            rec.coalescedHitCount += coalescedHits
            rec.microCacheHitCount += microCacheHits
            rec.staleDropsCount += staleDrops
            rec.wrongTargetBlockedCount += wrongTargetBlocked
        }
    }

    public func markCancelled(_ switchId: String, reason: String) {
        updateRecord(switchId) { rec in
            if rec.cancelledReason == nil {
                rec.cancelledReason = reason
            }
        }
    }

    public func latestRecord() -> DeviceSwitchTraceRecord? {
        records.last
    }

    public func record(for switchId: String) -> DeviceSwitchTraceRecord? {
        records.last { $0.switchId == switchId }
    }

    public func clear() {
        records.removeAll()
    }

    public func buildReport(subset: [DeviceSwitchTraceRecord]? = nil) -> DeviceSwitchBenchmarkReport {
        let items = subset ?? records
        return DeviceSwitchBenchmarkReport(
            sampleCount: items.count,
            selectionVisible: Self.percentileSummary(items) { $0.selectionVisibleMs },
            firstContent: Self.percentileSummary(items) { $0.firstContentMs },
            interactiveReady: Self.percentileSummary(items) { $0.interactiveReadyMs },
            remoteReady: Self.percentileSummary(items) { $0.remoteReadyMs },
            latestReady: Self.percentileSummary(items) { $0.latestReadyMs },
            totalPhysicalRpcs: items.reduce(0) { $0 + $1.physicalRpcCount },
            totalSubscriptionReused: items.reduce(0) { $0 + $1.subscriptionReusedCount },
            totalSubscriptionCreated: items.reduce(0) { $0 + $1.subscriptionCreatedCount },
            totalStaleDrops: items.reduce(0) { $0 + $1.staleDropsCount },
            totalWrongTargetBlocked: items.reduce(0) { $0 + $1.wrongTargetBlockedCount }
        )
    }

    private func updateRecord(_ switchId: String, mutate: (inout DeviceSwitchTraceRecord) -> Void) {
        guard let idx = records.lastIndex(where: { $0.switchId == switchId }) else { return }
        mutate(&records[idx])
    }

    public static func scopeKind(_ scope: AgentsHostFilterScope) -> String {
        switch scope {
        case .allHosts: return "all"
        case .antigravityCloud: return "cloud"
        case .localHost: return "local"
        }
    }

    public static func scopeHostKey(_ scope: AgentsHostFilterScope) -> String {
        switch scope {
        case .allHosts: return "all"
        case .antigravityCloud: return "cloud"
        case .localHost(let id, _): return "host:\(id)"
        }
    }

    public static func anonymizeScopeTarget(_ scope: AgentsHostFilterScope) -> String {
        switch scope {
        case .allHosts: return "scope#all"
        case .antigravityCloud: return "scope#cloud"
        case .localHost(let id, _): return anonymizeIdentifier(prefix: "host", raw: id)
        }
    }

    public static func anonymizeIdentifier(prefix: String, raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "\(prefix)#none" }
        var hash: UInt32 = 0x811c9dc5
        for scalar in trimmed.unicodeScalars {
            hash ^= scalar.value
            hash = hash &* 0x01000193
        }
        let hex = String(format: "%08x", hash)
        return "\(prefix)#\(hex)"
    }

    private static func percentileSummary(
        _ items: [DeviceSwitchTraceRecord],
        selector: (DeviceSwitchTraceRecord) -> Int64?
    ) -> DeviceSwitchPercentileSummary {
        let paired = items.compactMap { rec -> (Int64, String)? in
            guard let val = selector(rec) else { return nil }
            return (val, rec.switchId)
        }.sorted { $0.0 < $1.0 }
        guard !paired.isEmpty else {
            return DeviceSwitchPercentileSummary(sampleCount: 0, p50Ms: nil, p95Ms: nil, worstMs: nil, worstSwitchId: nil)
        }
        let p50Idx = min(paired.count - 1, max(0, Int(Double(paired.count - 1) * 0.50)))
        let p95Idx = min(paired.count - 1, max(0, Int(Double(paired.count - 1) * 0.95)))
        let worst = paired[paired.count - 1]
        return DeviceSwitchPercentileSummary(
            sampleCount: paired.count,
            p50Ms: paired[p50Idx].0,
            p95Ms: paired[p95Idx].0,
            worstMs: worst.0,
            worstSwitchId: worst.1
        )
    }
}
