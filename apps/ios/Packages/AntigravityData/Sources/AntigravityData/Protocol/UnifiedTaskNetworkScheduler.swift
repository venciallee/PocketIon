import Foundation

/// Six-lane priority hierarchy mirrored 1:1 from KMP `UnifiedTaskNetworkScheduler.kt` (P0 highest .. P5 lowest).
public enum SchedulerPriority: Int, Sendable, Equatable, Comparable, CaseIterable {
    case p0InteractiveCritical = 0
    case p1ActiveChat = 1
    case p2EssentialSync = 2
    case p3RunningPreload = 3
    case p4Metadata = 4
    case p5Maintenance = 5

    public static func < (lhs: SchedulerPriority, rhs: SchedulerPriority) -> Bool {
        lhs.rawValue < rhs.rawValue
    }
}

public enum SchedulerResourceClass: String, Sendable, Equatable, Hashable, CaseIterable {
    case interactiveWrite = "INTERACTIVE_WRITE"
    case ordinaryRead = "ORDINARY_READ"
    case bulkResponse = "BULK_RESPONSE"
    case longStream = "LONG_STREAM"
    case localMaintenance = "LOCAL_MAINTENANCE"
}

public enum SchedulerTaskIntent: String, Sendable, Equatable {
    case sendMessage = "SEND_MESSAGE"
    case approval = "APPROVAL"
    case cancelOperation = "CANCEL_OPERATION"
    case authRecovery = "AUTH_RECOVERY"
    case openChatFirstScreen = "OPEN_CHAT_FIRST_SCREEN"
    case liveStream = "LIVE_STREAM"
    case userPageHistory = "USER_PAGE_HISTORY"
    case essentialSummarySync = "ESSENTIAL_SUMMARY_SYNC"
    case waitingOrCompletedUnreadPrep = "WAITING_OR_COMPLETED_UNREAD_PREP"
    case runningIncrementalPreload = "RUNNING_INCREMENTAL_PRELOAD"
    case listOrProjectMetadata = "LIST_OR_PROJECT_METADATA"
    case cacheMaintenance = "CACHE_MAINTENANCE"

    public var defaultPriority: SchedulerPriority {
        switch self {
        case .sendMessage, .approval, .cancelOperation, .authRecovery:
            return .p0InteractiveCritical
        case .openChatFirstScreen, .liveStream, .userPageHistory:
            return .p1ActiveChat
        case .essentialSummarySync, .waitingOrCompletedUnreadPrep:
            return .p2EssentialSync
        case .runningIncrementalPreload:
            return .p3RunningPreload
        case .listOrProjectMetadata:
            return .p4Metadata
        case .cacheMaintenance:
            return .p5Maintenance
        }
    }

    public var defaultResourceClass: SchedulerResourceClass {
        switch self {
        case .sendMessage, .approval, .cancelOperation, .authRecovery:
            return .interactiveWrite
        case .openChatFirstScreen, .userPageHistory, .essentialSummarySync, .listOrProjectMetadata:
            return .ordinaryRead
        case .waitingOrCompletedUnreadPrep, .runningIncrementalPreload:
            return .bulkResponse
        case .liveStream:
            return .longStream
        case .cacheMaintenance:
            return .localMaintenance
        }
    }

    public var isSpeculative: Bool {
        switch self {
        case .waitingOrCompletedUnreadPrep, .runningIncrementalPreload, .cacheMaintenance:
            return true
        default:
            return false
        }
    }

    public var defaultCancelable: Bool {
        switch self {
        case .sendMessage, .approval, .cancelOperation, .authRecovery:
            return false
        default:
            return true
        }
    }

    public var defaultMergeable: Bool {
        switch self {
        case .sendMessage, .approval, .cancelOperation, .liveStream:
            return false
        default:
            return true
        }
    }
}

public struct ScheduledTaskDescriptor: Sendable, Equatable {
    public let intent: SchedulerTaskIntent
    public let rpcMethod: String
    public let accountKey: String
    public let hostKey: String
    public let cascadeId: String?
    public let consumer: String
    public let priority: SchedulerPriority
    public let deadlineMs: Int64?
    public let estimatedBytes: Int64
    public let cancelable: Bool
    public let mergeable: Bool
    public let resourceClass: SchedulerResourceClass
    public let idempotencyKey: String?
    public let generation: Int64
    public let isSpeculative: Bool

    public init(
        intent: SchedulerTaskIntent,
        rpcMethod: String,
        accountKey: String = "default",
        hostKey: String = "default-host",
        cascadeId: String? = nil,
        consumer: String = "store",
        priority: SchedulerPriority? = nil,
        deadlineMs: Int64? = nil,
        estimatedBytes: Int64 = 0,
        cancelable: Bool? = nil,
        mergeable: Bool? = nil,
        resourceClass: SchedulerResourceClass? = nil,
        idempotencyKey: String? = nil,
        generation: Int64 = 0,
        isSpeculative: Bool? = nil
    ) {
        self.intent = intent
        self.rpcMethod = rpcMethod
        self.accountKey = accountKey
        self.hostKey = hostKey
        self.cascadeId = cascadeId
        self.consumer = consumer
        self.priority = priority ?? intent.defaultPriority
        self.deadlineMs = deadlineMs
        self.estimatedBytes = estimatedBytes
        self.cancelable = cancelable ?? intent.defaultCancelable
        self.mergeable = mergeable ?? intent.defaultMergeable
        self.resourceClass = resourceClass ?? intent.defaultResourceClass
        self.idempotencyKey = idempotencyKey
        self.generation = generation
        self.isSpeculative = isSpeculative ?? intent.isSpeculative
    }
}

public enum SchedulerRejectReason: String, Sendable, Equatable {
    case speculativeDisabled = "SPECULATIVE_DISABLED"
    case congestionShed = "CONGESTION_SHED"
    case deadlineExpired = "DEADLINE_EXPIRED"
    case preempted = "PREEMPTED"
}

public struct SchedulerRejectedError: Error, Sendable, Equatable {
    public let reason: SchedulerRejectReason
    public let message: String

    public init(reason: SchedulerRejectReason, message: String? = nil) {
        self.reason = reason
        self.message = message ?? "Task rejected by scheduler: \(reason.rawValue)"
    }
}

public struct SchedulerPermit: Sendable, Equatable {
    public let permitId: Int64
    public let hostKey: String
    public let resourceClass: SchedulerResourceClass
    public let effectivePriority: SchedulerPriority
    public let enqueuedAtMs: Int64
    public let grantedAtMs: Int64
    public let queueWaitMs: Int64
    public let reservedBytes: Int64
    public let wasAgePromoted: Bool
}

public struct SchedulerBudgetConfig: Sendable, Equatable {
    public var maxPerHostInteractive: Int
    public var globalInteractiveCap: Int
    public var maxPerHostBulk: Int
    public var globalBulkCap: Int
    public var globalOrdinaryReadCap: Int
    public var maxPerHostLongStreams: Int
    public var globalLongStreamCap: Int
    public var maxLocalMaintenance: Int
    public var perHostInFlightBytesCap: Int64
    public var globalInFlightBytesCap: Int64
    public var agePromotionIntervalMs: Int64
    public var decodePauseWatermark: Int
    public var decodeResumeWatermark: Int
    public var congestionRecoveryHoldMs: Int64
    public var congestionMinHealthySamples: Int

    public init(
        maxPerHostInteractive: Int = 2,
        globalInteractiveCap: Int = 4,
        maxPerHostBulk: Int = 1,
        globalBulkCap: Int = 2,
        globalOrdinaryReadCap: Int = 6,
        maxPerHostLongStreams: Int = 2,
        globalLongStreamCap: Int = 6,
        maxLocalMaintenance: Int = 2,
        perHostInFlightBytesCap: Int64 = 4 * 1024 * 1024,
        globalInFlightBytesCap: Int64 = 8 * 1024 * 1024,
        agePromotionIntervalMs: Int64 = 1_500,
        decodePauseWatermark: Int = 16,
        decodeResumeWatermark: Int = 8,
        congestionRecoveryHoldMs: Int64 = AdaptiveCongestionController.defaultRecoveryHoldMs,
        congestionMinHealthySamples: Int = AdaptiveCongestionController.defaultMinHealthySamples
    ) {
        self.maxPerHostInteractive = maxPerHostInteractive
        self.globalInteractiveCap = globalInteractiveCap
        self.maxPerHostBulk = maxPerHostBulk
        self.globalBulkCap = globalBulkCap
        self.globalOrdinaryReadCap = globalOrdinaryReadCap
        self.maxPerHostLongStreams = maxPerHostLongStreams
        self.globalLongStreamCap = globalLongStreamCap
        self.maxLocalMaintenance = maxLocalMaintenance
        self.perHostInFlightBytesCap = perHostInFlightBytesCap
        self.globalInFlightBytesCap = globalInFlightBytesCap
        self.agePromotionIntervalMs = agePromotionIntervalMs
        self.decodePauseWatermark = decodePauseWatermark
        self.decodeResumeWatermark = decodeResumeWatermark
        self.congestionRecoveryHoldMs = congestionRecoveryHoldMs
        self.congestionMinHealthySamples = congestionMinHealthySamples
    }
}

public struct HostSchedulerDiagnostics: Sendable, Equatable {
    public let hostTag: String
    public let effectiveTier: NetworkQualityTier
    public let congestionLevel: CongestionLevel
    public let speculativePreloadPaused: Bool
    public let activeInteractive: Int
    public let activeOrdinaryReads: Int
    public let activeBulkResponses: Int
    public let activeLongStreams: Int
    public let inFlightBytes: Int64
    public let ordinaryReadConcurrencyCap: Int
}

public struct SchedulerDiagnosticsSnapshot: Sendable, Equatable {
    public let totalExecuted: Int64
    public let totalRejected: Int64
    public let expiredSpeculativeDropped: Int64
    public let speculativeDisabledDrops: Int64
    public let congestionShedDrops: Int64
    public let decodeBackpressurePauses: Int64
    public let agePromotions: Int64
    public let lastQueueWaitMs: Int64
    public let maxQueueWaitMs: Int64
    public let avgQueueWaitMs: Int64
    public let globalInFlightBytes: Int64
    public let globalDecodeBacklog: Int
    public let decodeBackpressureActive: Bool
    public let queuedCount: Int
    public let activeByClass: [SchedulerResourceClass: Int]
    public let preloadHitCount: Int64
    public let preloadTotalCount: Int64
    public let wastedPreloadBytes: Int64
    public let hosts: [HostSchedulerDiagnostics]
}

/// Pure Swift 6 actor implementing the Unified Task & Network Scheduler with exact parity to KMP
/// `UnifiedTaskNetworkScheduler.kt` (zero UIKit dependencies).
public actor UnifiedTaskNetworkScheduler {
    private final class HostBudgetState {
        let hostKey: String
        let congestionController: AdaptiveCongestionController
        var lastDecision: CongestionDecision
        var activeInteractive: Int = 0
        var activeOrdinaryReads: Int = 0
        var activeBulkResponses: Int = 0
        var activeLongStreams: Int = 0
        var inFlightBytes: Int64 = 0
        var decodeBacklog: Int = 0
        var lastQueueWaitMs: Int64 = 0

        init(hostKey: String, congestionController: AdaptiveCongestionController, initialDecision: CongestionDecision) {
            self.hostKey = hostKey
            self.congestionController = congestionController
            self.lastDecision = initialDecision
        }
    }

    private struct PendingEntry {
        let seq: Int64
        let descriptor: ScheduledTaskDescriptor
        let enqueuedAtMs: Int64
        let continuation: CheckedContinuation<SchedulerPermit, Error>
    }

    private struct PreloadRecord {
        let bytes: Int64
        var wasHit: Bool
    }

    private let clockMs: @Sendable () -> Int64
    private let config: SchedulerBudgetConfig
    private let speculativeFlagProvider: @Sendable () -> Bool
    private let defaultInitialTier: NetworkQualityTier

    private var hosts: [String: HostBudgetState] = [:]
    private var hostOrder: [String] = []
    private var waitQueue: [PendingEntry] = []
    private var activePermits: [Int64: SchedulerPermit] = [:]
    private var preloadRecords: [String: PreloadRecord] = [:]
    private var preloadOrder: [String] = []

    private var nextSeq: Int64 = 1
    private var nextPermitId: Int64 = 1
    private var globalActiveInteractive: Int = 0
    private var globalActiveOrdinaryReads: Int = 0
    private var globalActiveBulkResponses: Int = 0
    private var globalActiveLongStreams: Int = 0
    private var globalActiveMaintenance: Int = 0
    private var globalInFlightBytes: Int64 = 0
    private var globalDecodeBacklog: Int = 0
    private var decodeBackpressureActive: Bool = false

    private var totalExecuted: Int64 = 0
    private var totalRejected: Int64 = 0
    private var expiredSpeculativeDropped: Int64 = 0
    private var speculativeDisabledDrops: Int64 = 0
    private var congestionShedDrops: Int64 = 0
    private var decodeBackpressurePauses: Int64 = 0
    private var agePromotions: Int64 = 0
    private var lastQueueWaitMs: Int64 = 0
    private var maxQueueWaitMs: Int64 = 0
    private var totalQueueWaitMs: Int64 = 0
    private var queueWaitSamples: Int64 = 0
    private var preloadHitCount: Int64 = 0
    private var preloadTotalCount: Int64 = 0
    private var wastedPreloadBytes: Int64 = 0

    public init(
        clockMs: @escaping @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1_000.0) },
        config: SchedulerBudgetConfig = SchedulerBudgetConfig(),
        speculativeFlagProvider: @escaping @Sendable () -> Bool = { ConnectionPowerPolicy.enableSpeculativePreload },
        initialTier: NetworkQualityTier = .excellentWiFi
    ) {
        self.clockMs = clockMs
        self.config = config
        self.speculativeFlagProvider = speculativeFlagProvider
        self.defaultInitialTier = initialTier
    }

    public func updateHostCongestionSignals(
        hostKey: String,
        signals: CongestionSignals,
        nowMs: Int64? = nil
    ) -> CongestionDecision {
        let now = nowMs ?? clockMs()
        let host = hostState(for: hostKey, nowMs: now)
        let liveHostQueueWaitMs = waitQueue
            .filter { $0.descriptor.hostKey == host.hostKey }
            .map { max(0, now - $0.enqueuedAtMs) }
            .max() ?? 0
        let observedQueueWaitMs = max(signals.queueWaitMs, max(host.lastQueueWaitMs, liveHostQueueWaitMs))
        // Consume historical lastQueueWaitMs so a past spike cannot trap the host in congestion forever.
        host.lastQueueWaitMs = 0
        var merged = signals
        merged.inFlightBytes = max(signals.inFlightBytes, host.inFlightBytes)
        merged.decodeBacklog = max(signals.decodeBacklog, max(host.decodeBacklog, globalDecodeBacklog))
        merged.queueWaitMs = observedQueueWaitMs
        merged.enableSpeculativePreload = signals.enableSpeculativePreload && speculativeFlagProvider()
        let decision = host.congestionController.evaluate(signals: merged, nowMs: now)
        host.lastDecision = decision
        if decision.speculativePreloadPaused {
            shedQueuedSpeculative(hostKey: host.hostKey, reason: .congestionShed)
        }
        dispatchEligible(nowMs: now)
        return decision
    }

    public func hostCongestionDecision(hostKey: String, nowMs: Int64? = nil) -> CongestionDecision {
        let now = nowMs ?? clockMs()
        return hostState(for: hostKey, nowMs: now).lastDecision
    }

    public func updateDecodeBacklog(pendingDecodeCount: Int, hostKey: String? = nil, nowMs: Int64? = nil) {
        let now = nowMs ?? clockMs()
        let clamped = max(0, pendingDecodeCount)
        if let hk = hostKey {
            hostState(for: hk, nowMs: now).decodeBacklog = clamped
        } else {
            // Global decode backlog update/clear clamps per-host decode backlogs so clearing
            // global pressure unblocks every previously pressured host cleanly.
            for h in hosts.values {
                h.decodeBacklog = min(h.decodeBacklog, clamped)
            }
        }
        globalDecodeBacklog = clamped
        if !decodeBackpressureActive && clamped >= config.decodePauseWatermark {
            decodeBackpressureActive = true
            decodeBackpressurePauses += 1
        } else if decodeBackpressureActive && clamped <= config.decodeResumeWatermark {
            decodeBackpressureActive = false
        }
        dispatchEligible(nowMs: now)
    }

    public func execute<T: Sendable>(
        descriptor: ScheduledTaskDescriptor,
        operation: @Sendable (SchedulerPermit) async throws -> T
    ) async throws -> T {
        let permit = try await acquirePermit(descriptor: descriptor)
        do {
            let result = try await operation(permit)
            releasePermit(permitId: permit.permitId)
            return result
        } catch {
            releasePermit(permitId: permit.permitId)
            throw error
        }
    }

    /// Executes with retries while strictly releasing the permit BEFORE sleeping in backoff.
    public func executeWithBackoff<T: Sendable>(
        descriptor: ScheduledTaskDescriptor,
        maxAttempts: Int = 2,
        backoffDelayMs: @Sendable (Int) -> Int64 = { _ in 250 },
        shouldRetry: @Sendable (Error) -> Bool = { !($0 is CancellationError) && !($0 is SchedulerRejectedError) },
        sleepFn: @Sendable (Int64) async throws -> Void = { ms in
            try await Task.sleep(nanoseconds: UInt64(max(0, ms)) * 1_000_000)
        },
        operation: @Sendable (Int, SchedulerPermit) async throws -> T
    ) async throws -> T {
        let attempts = max(1, maxAttempts)
        var lastError: Error?
        for attempt in 1...attempts {
            do {
                return try await execute(descriptor: descriptor) { permit in
                    try await operation(attempt, permit)
                }
            } catch {
                lastError = error
                if attempt >= attempts || !shouldRetry(error) {
                    throw error
                }
                let waitMs = max(0, backoffDelayMs(attempt))
                if waitMs > 0 {
                    try await sleepFn(waitMs)
                }
            }
        }
        throw lastError ?? SchedulerRejectedError(reason: .preempted)
    }

    public func acquirePermit(descriptor: ScheduledTaskDescriptor) async throws -> SchedulerPermit {
        let now = clockMs()
        pruneExpiredWaiters(nowMs: now)

        if let deadline = descriptor.deadlineMs, now >= deadline {
            totalRejected += 1
            if descriptor.isSpeculative {
                expiredSpeculativeDropped += 1
            }
            throw SchedulerRejectedError(reason: .deadlineExpired, message: "Task \(descriptor.rpcMethod) expired before enqueue")
        }

        if descriptor.isSpeculative && !speculativeFlagProvider() {
            totalRejected += 1
            speculativeDisabledDrops += 1
            throw SchedulerRejectedError(reason: .speculativeDisabled)
        }

        let host = hostState(for: descriptor.hostKey, nowMs: now)
        if descriptor.isSpeculative && host.lastDecision.speculativePreloadPaused {
            totalRejected += 1
            congestionShedDrops += 1
            throw SchedulerRejectedError(reason: .congestionShed)
        }

        if canAcquireNow(descriptor: descriptor, host: host) && waitQueue.isEmpty {
            return grantPermit(
                descriptor: descriptor,
                host: host,
                effectivePriority: descriptor.priority,
                wasAgePromoted: false,
                enqueuedAtMs: now,
                nowMs: now
            )
        }

        let entrySeq = nextSeq
        nextSeq += 1
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<SchedulerPermit, Error>) in
                let pending = PendingEntry(
                    seq: entrySeq,
                    descriptor: descriptor,
                    enqueuedAtMs: now,
                    continuation: continuation
                )
                waitQueue.append(pending)
                dispatchEligible(nowMs: now)
            }
        } onCancel: {
            Task { await self.cancelQueuedWaiter(seq: entrySeq) }
        }
    }

    public func releasePermit(permitId: Int64) {
        releasePermitInternal(permitId: permitId, nowMs: clockMs())
    }

    @discardableResult
    public func preemptQueuedSpeculative(hostKey: String? = nil, keepCascadeId: String? = nil) -> Int {
        var count = 0
        var remaining: [PendingEntry] = []
        for entry in waitQueue {
            let matchesHost = hostKey == nil || entry.descriptor.hostKey == hostKey
            let keep = keepCascadeId != nil && entry.descriptor.cascadeId == keepCascadeId
            if matchesHost && entry.descriptor.isSpeculative && !keep {
                totalRejected += 1
                count += 1
                entry.continuation.resume(throwing: SchedulerRejectedError(reason: .preempted))
            } else {
                remaining.append(entry)
            }
        }
        waitQueue = remaining
        return count
    }

    public func recordPreloadCompleted(cascadeId: String, estimatedBytes: Int64) {
        let key = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !key.isEmpty else { return }
        let bytes = max(0, estimatedBytes)
        if let prev = preloadRecords.removeValue(forKey: key), !prev.wasHit {
            wastedPreloadBytes += prev.bytes
        }
        preloadOrder.removeAll { $0 == key }
        preloadTotalCount += 1
        preloadRecords[key] = PreloadRecord(bytes: bytes, wasHit: false)
        preloadOrder.append(key)
        if preloadOrder.count > 64 {
            let eldest = preloadOrder.removeFirst()
            if let evicted = preloadRecords.removeValue(forKey: eldest), !evicted.wasHit {
                wastedPreloadBytes += evicted.bytes
            }
        }
    }

    @discardableResult
    public func recordPreloadConsumedByUser(cascadeId: String) -> Bool {
        let key = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !key.isEmpty, var rec = preloadRecords[key], !rec.wasHit else { return false }
        rec.wasHit = true
        preloadRecords[key] = rec
        preloadHitCount += 1
        return true
    }

    public func recordPreloadEvictedOrCancelled(cascadeId: String?, wastedBytes: Int64 = 0) {
        let key = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines)
        if let k = key, !k.isEmpty, let rec = preloadRecords.removeValue(forKey: k) {
            preloadOrder.removeAll { $0 == k }
            if !rec.wasHit {
                wastedPreloadBytes += max(rec.bytes, max(0, wastedBytes))
            }
        } else if wastedBytes > 0 {
            wastedPreloadBytes += wastedBytes
        }
    }

    public func diagnosticsSnapshot(nowMs: Int64? = nil) -> SchedulerDiagnosticsSnapshot {
        let now = nowMs ?? clockMs()
        pruneExpiredWaiters(nowMs: now)
        if !speculativeFlagProvider() {
            shedDisabledSpeculative()
        }
        let activeMap: [SchedulerResourceClass: Int] = [
            .interactiveWrite: globalActiveInteractive,
            .ordinaryRead: globalActiveOrdinaryReads,
            .bulkResponse: globalActiveBulkResponses,
            .longStream: globalActiveLongStreams,
            .localMaintenance: globalActiveMaintenance,
        ]
        let hostSnaps: [HostSchedulerDiagnostics] = hostOrder.compactMap { key in
            guard let h = hosts[key] else { return nil }
            return HostSchedulerDiagnostics(
                hostTag: Self.anonymizeTag(prefix: "h", raw: h.hostKey),
                effectiveTier: h.lastDecision.effectiveTier,
                congestionLevel: h.lastDecision.congestionLevel,
                speculativePreloadPaused: h.lastDecision.speculativePreloadPaused,
                activeInteractive: h.activeInteractive,
                activeOrdinaryReads: h.activeOrdinaryReads,
                activeBulkResponses: h.activeBulkResponses,
                activeLongStreams: h.activeLongStreams,
                inFlightBytes: h.inFlightBytes,
                ordinaryReadConcurrencyCap: h.lastDecision.ordinaryReadConcurrencyCap
            )
        }
        let avgWait = queueWaitSamples > 0 ? totalQueueWaitMs / queueWaitSamples : 0
        return SchedulerDiagnosticsSnapshot(
            totalExecuted: totalExecuted,
            totalRejected: totalRejected,
            expiredSpeculativeDropped: expiredSpeculativeDropped,
            speculativeDisabledDrops: speculativeDisabledDrops,
            congestionShedDrops: congestionShedDrops,
            decodeBackpressurePauses: decodeBackpressurePauses,
            agePromotions: agePromotions,
            lastQueueWaitMs: lastQueueWaitMs,
            maxQueueWaitMs: maxQueueWaitMs,
            avgQueueWaitMs: avgWait,
            globalInFlightBytes: globalInFlightBytes,
            globalDecodeBacklog: globalDecodeBacklog,
            decodeBackpressureActive: decodeBackpressureActive,
            queuedCount: waitQueue.count,
            activeByClass: activeMap,
            preloadHitCount: preloadHitCount,
            preloadTotalCount: preloadTotalCount,
            wastedPreloadBytes: wastedPreloadBytes,
            hosts: hostSnaps
        )
    }

    private func cancelQueuedWaiter(seq: Int64) {
        if let idx = waitQueue.firstIndex(where: { $0.seq == seq }) {
            let removed = waitQueue.remove(at: idx)
            removed.continuation.resume(throwing: CancellationError())
        }
    }

    private func hostState(for rawKey: String, nowMs: Int64) -> HostBudgetState {
        let key = rawKey.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalized = key.isEmpty ? "default-host" : key
        if let existing = hosts[normalized] {
            return existing
        }
        let controller = AdaptiveCongestionController(
            clockMs: clockMs,
            recoveryHoldDurationMs: config.congestionRecoveryHoldMs,
            minHealthySamplesForStepUp: config.congestionMinHealthySamples,
            initialTier: defaultInitialTier
        )
        let initialDecision = controller.evaluate(
            signals: CongestionSignals(enableSpeculativePreload: speculativeFlagProvider()),
            nowMs: nowMs
        )
        let state = HostBudgetState(hostKey: normalized, congestionController: controller, initialDecision: initialDecision)
        hosts[normalized] = state
        hostOrder.append(normalized)
        return state
    }

    private func effectivePriority(for entry: PendingEntry, nowMs: Int64) -> (SchedulerPriority, Bool) {
        let base = entry.descriptor.priority
        if base == .p0InteractiveCritical || entry.descriptor.isSpeculative {
            return (base, false)
        }
        let waitedMs = max(0, nowMs - entry.enqueuedAtMs)
        guard config.agePromotionIntervalMs > 0, waitedMs >= config.agePromotionIntervalMs else {
            return (base, false)
        }
        let boost = Int(waitedMs / config.agePromotionIntervalMs)
        let promotedRaw = max(SchedulerPriority.p1ActiveChat.rawValue, base.rawValue - boost)
        let promoted = SchedulerPriority(rawValue: promotedRaw) ?? base
        return (promoted, promoted.rawValue < base.rawValue)
    }

    private func pruneExpiredWaiters(nowMs: Int64) {
        var remaining: [PendingEntry] = []
        for entry in waitQueue {
            if let deadline = entry.descriptor.deadlineMs, nowMs >= deadline {
                totalRejected += 1
                if entry.descriptor.isSpeculative {
                    expiredSpeculativeDropped += 1
                }
                entry.continuation.resume(throwing: SchedulerRejectedError(reason: .deadlineExpired))
            } else {
                remaining.append(entry)
            }
        }
        waitQueue = remaining
    }

    private func shedDisabledSpeculative() {
        var remaining: [PendingEntry] = []
        for entry in waitQueue {
            if entry.descriptor.isSpeculative {
                totalRejected += 1
                speculativeDisabledDrops += 1
                entry.continuation.resume(
                    throwing: SchedulerRejectedError(
                        reason: .speculativeDisabled,
                        message: "Queued speculative task shed after enableSpeculativePreload flipped false"
                    )
                )
            } else {
                remaining.append(entry)
            }
        }
        waitQueue = remaining
    }

    private func shedQueuedSpeculative(hostKey: String, reason: SchedulerRejectReason) {
        var remaining: [PendingEntry] = []
        for entry in waitQueue {
            if entry.descriptor.hostKey == hostKey && entry.descriptor.isSpeculative {
                totalRejected += 1
                if reason == .congestionShed {
                    congestionShedDrops += 1
                }
                entry.continuation.resume(throwing: SchedulerRejectedError(reason: reason))
            } else {
                remaining.append(entry)
            }
        }
        waitQueue = remaining
    }

    private func canAcquireNow(descriptor: ScheduledTaskDescriptor, host: HostBudgetState) -> Bool {
        if descriptor.isSpeculative {
            if !speculativeFlagProvider() || host.lastDecision.speculativePreloadPaused {
                return false
            }
            if decodeBackpressureActive {
                return false
            }
        }

        let estimated = max(0, descriptor.estimatedBytes)
        let bytesOk = descriptor.priority == .p0InteractiveCritical ||
            estimated == 0 ||
            ((host.inFlightBytes == 0 || host.inFlightBytes + estimated <= config.perHostInFlightBytesCap) &&
                (globalInFlightBytes == 0 || globalInFlightBytes + estimated <= config.globalInFlightBytesCap))
        guard bytesOk else { return false }

        switch descriptor.resourceClass {
        case .interactiveWrite:
            return host.activeInteractive < config.maxPerHostInteractive &&
                globalActiveInteractive < config.globalInteractiveCap
        case .bulkResponse:
            let hostBackpressured = decodeBackpressureActive || host.decodeBacklog >= config.decodePauseWatermark
            guard !hostBackpressured else { return false }
            return host.activeBulkResponses < config.maxPerHostBulk &&
                globalActiveBulkResponses < config.globalBulkCap
        case .ordinaryRead:
            let perHostCap = max(1, host.lastDecision.ordinaryReadConcurrencyCap)
            return host.activeOrdinaryReads < perHostCap &&
                globalActiveOrdinaryReads < config.globalOrdinaryReadCap
        case .longStream:
            return host.activeLongStreams < config.maxPerHostLongStreams &&
                globalActiveLongStreams < config.globalLongStreamCap
        case .localMaintenance:
            return !decodeBackpressureActive && globalActiveMaintenance < config.maxLocalMaintenance
        }
    }

    private func grantPermit(
        descriptor: ScheduledTaskDescriptor,
        host: HostBudgetState,
        effectivePriority: SchedulerPriority,
        wasAgePromoted: Bool,
        enqueuedAtMs: Int64,
        nowMs: Int64
    ) -> SchedulerPermit {
        let reservedBytes = max(0, descriptor.estimatedBytes)
        switch descriptor.resourceClass {
        case .interactiveWrite:
            host.activeInteractive += 1
            globalActiveInteractive += 1
        case .ordinaryRead:
            host.activeOrdinaryReads += 1
            globalActiveOrdinaryReads += 1
        case .bulkResponse:
            host.activeBulkResponses += 1
            globalActiveBulkResponses += 1
        case .longStream:
            host.activeLongStreams += 1
            globalActiveLongStreams += 1
        case .localMaintenance:
            globalActiveMaintenance += 1
        }
        host.inFlightBytes += reservedBytes
        globalInFlightBytes += reservedBytes

        let waitMs = max(0, nowMs - enqueuedAtMs)
        host.lastQueueWaitMs = waitMs
        lastQueueWaitMs = waitMs
        if waitMs > maxQueueWaitMs { maxQueueWaitMs = waitMs }
        totalQueueWaitMs += waitMs
        queueWaitSamples += 1
        totalExecuted += 1
        if wasAgePromoted {
            agePromotions += 1
        }

        let permit = SchedulerPermit(
            permitId: nextPermitId,
            hostKey: host.hostKey,
            resourceClass: descriptor.resourceClass,
            effectivePriority: effectivePriority,
            enqueuedAtMs: enqueuedAtMs,
            grantedAtMs: nowMs,
            queueWaitMs: waitMs,
            reservedBytes: reservedBytes,
            wasAgePromoted: wasAgePromoted
        )
        nextPermitId += 1
        activePermits[permit.permitId] = permit
        return permit
    }

    private func dispatchEligible(nowMs: Int64) {
        pruneExpiredWaiters(nowMs: nowMs)
        if !speculativeFlagProvider() {
            shedDisabledSpeculative()
        }
        var progress = true
        while progress && !waitQueue.isEmpty {
            progress = false
            var bestIndex = -1
            var bestRank = Int.max
            var bestSeq = Int64.max
            var bestPriority: SchedulerPriority = .p5Maintenance
            var bestPromoted = false

            for i in waitQueue.indices {
                let candidate = waitQueue[i]
                let host = hostState(for: candidate.descriptor.hostKey, nowMs: nowMs)
                guard canAcquireNow(descriptor: candidate.descriptor, host: host) else { continue }
                let (effPrio, promoted) = effectivePriority(for: candidate, nowMs: nowMs)
                if effPrio.rawValue < bestRank || (effPrio.rawValue == bestRank && candidate.seq < bestSeq) {
                    bestIndex = i
                    bestRank = effPrio.rawValue
                    bestSeq = candidate.seq
                    bestPriority = effPrio
                    bestPromoted = promoted
                }
            }

            if bestIndex >= 0 {
                let chosen = waitQueue.remove(at: bestIndex)
                let host = hostState(for: chosen.descriptor.hostKey, nowMs: nowMs)
                let permit = grantPermit(
                    descriptor: chosen.descriptor,
                    host: host,
                    effectivePriority: bestPriority,
                    wasAgePromoted: bestPromoted,
                    enqueuedAtMs: chosen.enqueuedAtMs,
                    nowMs: nowMs
                )
                chosen.continuation.resume(returning: permit)
                progress = true
            }
        }
    }

    private func releasePermitInternal(permitId: Int64, nowMs: Int64) {
        guard let permit = activePermits.removeValue(forKey: permitId) else { return }
        let host = hosts[permit.hostKey]
        switch permit.resourceClass {
        case .interactiveWrite:
            if let h = host { h.activeInteractive = max(0, h.activeInteractive - 1) }
            globalActiveInteractive = max(0, globalActiveInteractive - 1)
        case .ordinaryRead:
            if let h = host { h.activeOrdinaryReads = max(0, h.activeOrdinaryReads - 1) }
            globalActiveOrdinaryReads = max(0, globalActiveOrdinaryReads - 1)
        case .bulkResponse:
            if let h = host { h.activeBulkResponses = max(0, h.activeBulkResponses - 1) }
            globalActiveBulkResponses = max(0, globalActiveBulkResponses - 1)
        case .longStream:
            if let h = host { h.activeLongStreams = max(0, h.activeLongStreams - 1) }
            globalActiveLongStreams = max(0, globalActiveLongStreams - 1)
        case .localMaintenance:
            globalActiveMaintenance = max(0, globalActiveMaintenance - 1)
        }
        if let h = host {
            h.inFlightBytes = max(0, h.inFlightBytes - permit.reservedBytes)
        }
        globalInFlightBytes = max(0, globalInFlightBytes - permit.reservedBytes)
        dispatchEligible(nowMs: nowMs)
    }

    private static func anonymizeTag(prefix: String, raw: String) -> String {
        var hash: UInt32 = 0x811c9dc5
        for scalar in raw.unicodeScalars {
            hash ^= scalar.value
            hash = hash &* 0x01000193
        }
        let hex = String(hash, radix: 16)
        let padded = String(repeating: "0", count: max(0, 8 - hex.count)) + hex
        return "\(prefix)#\(padded)"
    }
}
