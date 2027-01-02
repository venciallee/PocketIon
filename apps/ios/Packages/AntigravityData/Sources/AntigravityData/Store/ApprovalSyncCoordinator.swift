import Foundation

/// Semantic business purpose bound to outbound RPCs so scheduling, sync health,
/// and diagnostics distinguish critical interactive/approval work from background preloads.
public enum RequestPurpose: String, Sendable, Equatable {
    case interactiveWrite = "interactive-write"
    case approvalDiscovery = "approval-discovery"
    case approvalVerify = "approval-verify"
    case activeChatSync = "active-chat-sync"
    case summarySync = "summary-sync"
    case historyPage = "history-page"
    case preload = "preload"
    case metadata = "metadata"
    case connectivityControl = "connectivity-control"
}

/// Explicit target identity bound to every business request at creation time and validated
/// through scheduling, dispatch, response handling, and state commit.
public struct TargetContext: Sendable, Equatable {
    public let accountId: String
    public let hostId: String
    public let generation: Int64
    public let cascadeId: String?
    public let requestPurpose: RequestPurpose

    public init(
        accountId: String = "default",
        hostId: String,
        generation: Int64,
        cascadeId: String? = nil,
        requestPurpose: RequestPurpose
    ) {
        self.accountId = accountId
        self.hostId = hostId
        self.generation = generation
        self.cascadeId = cascadeId
        self.requestPurpose = requestPurpose
    }

    public func matchesTarget(currentHostId: String?, currentGeneration: Int64) -> Bool {
        let normHost = hostId.trimmingCharacters(in: .whitespacesAndNewlines)
        let current = currentHostId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !normHost.isEmpty, !current.isEmpty else { return false }
        return normHost == current && generation == currentGeneration
    }

    public func belongsToHost(_ candidateHostId: String?) -> Bool {
        let normHost = hostId.trimmingCharacters(in: .whitespacesAndNewlines)
        let candidate = candidateHostId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return !normHost.isEmpty && normHost == candidate
    }
}

public enum HostTransportState: String, Sendable, Equatable {
    case online = "online"
    case degraded = "degraded"
    case halfOpen = "half-open"
    case offline = "offline"
    case unavailable = "unavailable"
}

public enum HostBusinessSyncState: String, Sendable, Equatable, CaseIterable {
    case unknown = "unknown"
    case syncing = "syncing"
    case fresh = "fresh"
    case stale = "stale"
    case degraded = "degraded"
    /// The tunnel dropped and the shared engine is still checking the host.
    case reconnecting = "reconnecting"
    case unavailable = "unavailable"

    /// Nothing can be sent to the host right now.
    public var isConnectionLost: Bool { self == .reconnecting || self == .unavailable }
}

public struct HostSyncHealth: Sendable, Equatable {
    public var hostId: String
    public var connectionGeneration: Int64
    public var transportState: HostTransportState
    public var syncState: HostBusinessSyncState
    public var lastTargetRpcSuccessAt: Date?
    public var lastStreamFrameAt: Date?
    public var lastSummaryVerifiedAt: Date?
    public var lastApprovalVerifiedAt: Date?
    public var pendingCatchUpCount: Int
    public var staleConversationCount: Int
    public var consecutiveSyncFailures: Int
    public var authInvalidated: Bool
    public var streamHealthy: Bool
    public var lastFailureReason: String?

    public init(
        hostId: String,
        connectionGeneration: Int64 = 0,
        transportState: HostTransportState = .offline,
        syncState: HostBusinessSyncState = .unknown,
        lastTargetRpcSuccessAt: Date? = nil,
        lastStreamFrameAt: Date? = nil,
        lastSummaryVerifiedAt: Date? = nil,
        lastApprovalVerifiedAt: Date? = nil,
        pendingCatchUpCount: Int = 0,
        staleConversationCount: Int = 0,
        consecutiveSyncFailures: Int = 0,
        authInvalidated: Bool = false,
        streamHealthy: Bool = false,
        lastFailureReason: String? = nil
    ) {
        self.hostId = hostId
        self.connectionGeneration = connectionGeneration
        self.transportState = transportState
        self.syncState = syncState
        self.lastTargetRpcSuccessAt = lastTargetRpcSuccessAt
        self.lastStreamFrameAt = lastStreamFrameAt
        self.lastSummaryVerifiedAt = lastSummaryVerifiedAt
        self.lastApprovalVerifiedAt = lastApprovalVerifiedAt
        self.pendingCatchUpCount = pendingCatchUpCount
        self.staleConversationCount = staleConversationCount
        self.consecutiveSyncFailures = consecutiveSyncFailures
        self.authInvalidated = authInvalidated
        self.streamHealthy = streamHealthy
        self.lastFailureReason = lastFailureReason
    }

    /// When the computer last answered. nil when it hasn't since the app started.
    public var lastHeardAt: Date? {
        [lastTargetRpcSuccessAt, lastStreamFrameAt, lastSummaryVerifiedAt, lastApprovalVerifiedAt].compactMap { $0 }.max()
    }
}

/// Thread-safe per-host tracker strictly separating transport connectivity from verified
/// business-data freshness.
public final class HostSyncHealthTracker: @unchecked Sendable {
    public static let defaultRunningStaleThresholdSeconds: TimeInterval = 30
    public static let defaultStreamSilenceThresholdSeconds: TimeInterval = 45

    private let lock = NSLock()
    private let clock: @Sendable () -> Date
    private let runningStaleThresholdSeconds: TimeInterval
    private let streamSilenceThresholdSeconds: TimeInterval
    private var hostsById: [String: HostSyncHealth] = [:]

    public init(
        clock: @escaping @Sendable () -> Date = { Date() },
        runningStaleThresholdSeconds: TimeInterval = defaultRunningStaleThresholdSeconds,
        streamSilenceThresholdSeconds: TimeInterval = defaultStreamSilenceThresholdSeconds
    ) {
        self.clock = clock
        self.runningStaleThresholdSeconds = runningStaleThresholdSeconds
        self.streamSilenceThresholdSeconds = streamSilenceThresholdSeconds
    }

    public func snapshot(hostId: String) -> HostSyncHealth {
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        return hostsById[key] ?? HostSyncHealth(hostId: key)
    }

    public func allSnapshots() -> [String: HostSyncHealth] {
        lock.lock()
        defer { lock.unlock() }
        return hostsById
    }

    public func currentGeneration(hostId: String) -> Int64 {
        snapshot(hostId: hostId).connectionGeneration
    }

    @discardableResult
    public func advanceGeneration(hostId: String, markSyncing: Bool = true) -> Int64 {
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        current.connectionGeneration += 1
        current.streamHealthy = false
        current.lastStreamFrameAt = nil
        if current.authInvalidated {
            current.syncState = .unavailable
        } else {
            current.syncState = markSyncing ? .syncing : .unknown
        }
        hostsById[key] = current
        return current.connectionGeneration
    }

    public func recordTransportState(
        hostId: String,
        transportState: HostTransportState,
        generation: Int64? = nil
    ) {
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) { return }
        current.transportState = transportState
        if transportState != .online {
            current.streamHealthy = false
        }
        if current.authInvalidated {
            current.syncState = .unavailable
        } else if transportState == .offline || transportState == .unavailable {
            current.syncState = .unavailable
        } else if (transportState == .degraded || transportState == .halfOpen) && current.syncState == .fresh {
            current.syncState = .degraded
        }
        hostsById[key] = current
    }

    /// Weak `ListInstances` signal — NEVER marks `.fresh` or updates verification timestamps.
    public func recordHostListOnlineHint(hostId: String, generation: Int64? = nil) {
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) || current.authInvalidated { return }
        if current.transportState == .offline || current.transportState == .unavailable {
            current.transportState = .halfOpen
        }
        if current.syncState == .unavailable {
            current.syncState = .stale
        }
        hostsById[key] = current
    }

    /// Heartbeat/probe success — NEVER resets `lastSummaryVerifiedAt` or `lastApprovalVerifiedAt`.
    public func recordHeartbeatProbeSuccess(
        hostId: String,
        now: Date? = nil,
        generation: Int64? = nil
    ) {
        let ts = now ?? clock()
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) { return }
        current.transportState = .online
        if let prev = current.lastTargetRpcSuccessAt {
            current.lastTargetRpcSuccessAt = max(prev, ts)
        } else {
            current.lastTargetRpcSuccessAt = ts
        }
        if current.authInvalidated {
            current.syncState = .unavailable
        } else if current.syncState == .unavailable {
            current.syncState = .stale
        }
        hostsById[key] = current
    }

    public func recordTargetRpcSuccess(context: TargetContext, now: Date? = nil) {
        let ts = now ?? clock()
        let key = normalize(context.hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key, connectionGeneration: context.generation)
        if context.generation > 0 && current.connectionGeneration > 0 && context.generation < current.connectionGeneration {
            return
        }
        current.transportState = .online
        current.consecutiveSyncFailures = 0
        current.lastFailureReason = nil
        if let prev = current.lastTargetRpcSuccessAt {
            current.lastTargetRpcSuccessAt = max(prev, ts)
        } else {
            current.lastTargetRpcSuccessAt = ts
        }
        if current.authInvalidated {
            current.syncState = .unavailable
        } else if current.syncState == .unavailable {
            current.syncState = .syncing
        }
        hostsById[key] = current
    }

    /// Stream socket open alone NEVER marks catch-up complete or `.fresh`.
    public func recordStreamConnected(hostId: String, generation: Int64? = nil) {
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) { return }
        if current.authInvalidated {
            current.syncState = .unavailable
        } else if current.syncState != .fresh {
            current.syncState = .syncing
        }
        hostsById[key] = current
    }

    public func recordStreamFrame(
        hostId: String,
        hasBusinessPayload: Bool = true,
        now: Date? = nil,
        generation: Int64? = nil
    ) {
        let ts = now ?? clock()
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) { return }
        current.transportState = .online
        current.streamHealthy = true
        current.consecutiveSyncFailures = 0
        current.lastFailureReason = nil
        current.lastStreamFrameAt = current.lastStreamFrameAt.map { max($0, ts) } ?? ts
        if hasBusinessPayload {
            current.lastSummaryVerifiedAt = current.lastSummaryVerifiedAt.map { max($0, ts) } ?? ts
        }
        if current.authInvalidated {
            current.syncState = .unavailable
        } else if current.pendingCatchUpCount > 0 || current.staleConversationCount > 0 {
            current.syncState = .syncing
        } else if hasBusinessPayload {
            current.syncState = .fresh
        }
        hostsById[key] = current
    }

    public func recordStreamDisconnected(
        hostId: String,
        reason: String? = nil,
        generation: Int64? = nil
    ) {
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) { return }
        current.streamHealthy = false
        if let reason { current.lastFailureReason = reason }
        if current.authInvalidated || current.transportState == .offline || current.transportState == .unavailable {
            current.syncState = .unavailable
        } else {
            current.syncState = .degraded
        }
        hostsById[key] = current
    }

    public func recordSyncStarted(hostId: String, generation: Int64? = nil) {
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) || current.authInvalidated { return }
        current.syncState = .syncing
        hostsById[key] = current
    }

    /// Cache hits (`fromCache == true`) NEVER count as server verification.
    public func recordSummaryVerified(
        hostId: String,
        fromCache: Bool = false,
        now: Date? = nil,
        generation: Int64? = nil
    ) {
        guard !fromCache else { return }
        let ts = now ?? clock()
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) { return }
        current.transportState = .online
        current.lastTargetRpcSuccessAt = current.lastTargetRpcSuccessAt.map { max($0, ts) } ?? ts
        current.lastSummaryVerifiedAt = current.lastSummaryVerifiedAt.map { max($0, ts) } ?? ts
        current.consecutiveSyncFailures = 0
        current.authInvalidated = false
        current.lastFailureReason = nil
        current.syncState = computeSyncStateLocked(
            current,
            now: ts,
            hasRunningConversations: current.staleConversationCount > 0 || current.pendingCatchUpCount > 0
        )
        hostsById[key] = current
    }

    /// Cache hits (`fromCache == true`) NEVER count as approval verification.
    public func recordApprovalVerified(
        hostId: String,
        fromCache: Bool = false,
        pendingCatchUpCount: Int? = nil,
        staleConversationCount: Int? = nil,
        now: Date? = nil,
        generation: Int64? = nil
    ) {
        guard !fromCache else { return }
        let ts = now ?? clock()
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) { return }
        current.transportState = .online
        current.lastTargetRpcSuccessAt = current.lastTargetRpcSuccessAt.map { max($0, ts) } ?? ts
        current.lastApprovalVerifiedAt = current.lastApprovalVerifiedAt.map { max($0, ts) } ?? ts
        if let pendingCatchUpCount { current.pendingCatchUpCount = max(0, pendingCatchUpCount) }
        if let staleConversationCount { current.staleConversationCount = max(0, staleConversationCount) }
        current.consecutiveSyncFailures = 0
        current.authInvalidated = false
        current.lastFailureReason = nil
        current.syncState = computeSyncStateLocked(
            current,
            now: ts,
            hasRunningConversations: current.pendingCatchUpCount > 0 || current.staleConversationCount > 0
        )
        hostsById[key] = current
    }

    public func recordSyncFailure(
        hostId: String,
        reason: String,
        isTunnelUnavailable: Bool = false,
        isAuthInvalidated: Bool = false,
        now: Date? = nil,
        generation: Int64? = nil
    ) {
        let ts = now ?? clock()
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if isStaleGeneration(current, generation) { return }
        current.consecutiveSyncFailures += 1
        current.authInvalidated = current.authInvalidated || isAuthInvalidated
        current.lastFailureReason = reason
        if current.authInvalidated || isTunnelUnavailable {
            current.transportState = .unavailable
            current.syncState = .unavailable
            current.streamHealthy = false
        } else if current.consecutiveSyncFailures >= 2 {
            current.transportState = .degraded
            current.syncState = current.streamHealthy ? .stale : .degraded
        } else {
            current.syncState = syncStateAfterFirstFailure(current, now: ts)
        }
        hostsById[key] = current
    }

    public func clearAuthInvalidated(hostId: String) {
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        guard var current = hostsById[key], current.authInvalidated else { return }
        current.authInvalidated = false
        current.syncState = .unknown
        hostsById[key] = current
    }

    @discardableResult
    public func evaluateStaleness(
        hostId: String,
        hasRunningConversations: Bool,
        pendingCatchUpCount: Int? = nil,
        staleConversationCount: Int? = nil,
        now: Date? = nil
    ) -> HostSyncHealth {
        let ts = now ?? clock()
        let key = normalize(hostId)
        lock.lock()
        defer { lock.unlock() }
        var current = hostsById[key] ?? HostSyncHealth(hostId: key)
        if let pendingCatchUpCount { current.pendingCatchUpCount = max(0, pendingCatchUpCount) }
        if let staleConversationCount { current.staleConversationCount = max(0, staleConversationCount) }
        current.syncState = computeSyncStateLocked(current, now: ts, hasRunningConversations: hasRunningConversations)
        hostsById[key] = current
        return current
    }

    /// Read-only projection for rendering. Do not insert an offline host on a cache miss.
    internal func displayState(for snapshot: HostSyncHealth, hasRunning: Bool) -> HostBusinessSyncState {
        computeSyncStateLocked(snapshot, now: clock(), hasRunningConversations: hasRunning)
    }

    /// One failed background read says little about the host, so keep judging it by its other evidence.
    /// A second failure in a row marks it delayed.
    private func syncStateAfterFirstFailure(_ health: HostSyncHealth, now: Date) -> HostBusinessSyncState {
        if health.lastStreamFrameAt != nil && !health.streamHealthy { return .degraded }
        if health.lastSummaryVerifiedAt == nil && health.lastApprovalVerifiedAt == nil { return .unknown }
        // The sync attempt is over, so never report syncing from here.
        var settled = health
        settled.syncState = .stale
        return computeSyncStateLocked(settled, now: now, hasRunningConversations: true)
    }

    private func computeSyncStateLocked(
        _ health: HostSyncHealth,
        now: Date,
        hasRunningConversations: Bool
    ) -> HostBusinessSyncState {
        if health.authInvalidated { return .unavailable }
        if health.transportState == .offline || health.transportState == .unavailable {
            return .unavailable
        }
        if health.consecutiveSyncFailures >= 2 && !health.streamHealthy {
            return .degraded
        }
        let summaryAge = health.lastSummaryVerifiedAt.map { max(0, now.timeIntervalSince($0)) } ?? .infinity
        let approvalAge = health.lastApprovalVerifiedAt.map { max(0, now.timeIntervalSince($0)) } ?? .infinity
        let streamAge = health.lastStreamFrameAt.map { max(0, now.timeIntervalSince($0)) } ?? .infinity

        if !health.streamHealthy && (health.pendingCatchUpCount > 0 || health.staleConversationCount > 0) {
            return .degraded
        }
        if health.staleConversationCount > 0 || health.pendingCatchUpCount > 0 {
            return health.syncState == .syncing ? .syncing : .stale
        }
        if hasRunningConversations {
            let latestBusinessAge = min(approvalAge, summaryAge)
            if latestBusinessAge > runningStaleThresholdSeconds {
                return (!health.streamHealthy || streamAge > streamSilenceThresholdSeconds) ? .degraded : .stale
            }
        }
        if health.streamHealthy && streamAge > streamSilenceThresholdSeconds && summaryAge > streamSilenceThresholdSeconds {
            return .stale
        }
        if health.lastSummaryVerifiedAt == nil && health.lastApprovalVerifiedAt == nil {
            return health.syncState == .syncing ? .syncing : .unknown
        }
        if health.transportState == .halfOpen || health.transportState == .degraded {
            return .degraded
        }
        return .fresh
    }

    private func isStaleGeneration(_ current: HostSyncHealth, _ generation: Int64?) -> Bool {
        guard let generation, generation > 0, current.connectionGeneration > 0 else { return false }
        return generation < current.connectionGeneration
    }

    private func normalize(_ hostId: String) -> String {
        let trimmed = hostId.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "default-host" : trimmed
    }
}

public struct ApprovalIdentity: Sendable, Hashable {
    public let accountId: String
    public let hostId: String
    public let cascadeId: String
    public let stepIndex: Int
    public let interactionKey: String
    public let trajectoryRevision: String?
    public let isSubagent: Bool
    public let subagentCascadeId: String?

    public init(
        accountId: String = "default",
        hostId: String,
        cascadeId: String,
        stepIndex: Int,
        interactionKey: String,
        trajectoryRevision: String? = nil,
        isSubagent: Bool = false,
        subagentCascadeId: String? = nil
    ) {
        self.accountId = accountId
        self.hostId = hostId
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.interactionKey = interactionKey
        self.trajectoryRevision = trajectoryRevision
        self.isSubagent = isSubagent
        self.subagentCascadeId = subagentCascadeId
    }

    public var storageKey: String {
        let acc = accountId.trimmingCharacters(in: .whitespacesAndNewlines)
        let host = hostId.trimmingCharacters(in: .whitespacesAndNewlines)
        let cid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let key = interactionKey.trimmingCharacters(in: .whitespacesAndNewlines)
        return "\(acc.isEmpty ? "default" : acc)|\(host.isEmpty ? "default-host" : host)|\(cid)|\(key)"
    }
}

public enum ApprovalDiscoverySource: String, Sendable, Equatable {
    case summaryStream = "summary-stream"
    case stepStream = "step-stream"
    case summaryRpc = "summary-rpc"
    case boundedCatchUp = "bounded-catchup"
}

public enum ApprovalLifecycleState: String, Sendable, Equatable {
    case discovered = "discovered"
    case pending = "pending"
    case submitting = "submitting"
    case confirmed = "confirmed"
    case resultUnknown = "result-unknown"
    case reconciling = "reconciling"
    case resolved = "resolved"
    case cancelled = "cancelled"
    case expired = "expired"
    case superseded = "superseded"

    public var isActiveOnUi: Bool {
        switch self {
        case .discovered, .pending, .submitting, .resultUnknown, .reconciling:
            return true
        case .confirmed, .resolved, .cancelled, .expired, .superseded:
            return false
        }
    }

    public var isTerminal: Bool {
        !isActiveOnUi
    }
}

public struct ApprovalRecord: Sendable, Equatable {
    public var identity: ApprovalIdentity
    public var state: ApprovalLifecycleState
    public var step: CascadeStep
    public var title: String?
    public var commandPreview: String?
    public var discoveredAt: Date
    public var lastVerifiedAt: Date
    public var isStaleUnverified: Bool
    public var hostGeneration: Int64
    public var source: ApprovalDiscoverySource
    public var lastFailureReason: String?
    public var verifiedStepCount: Int

    public init(
        identity: ApprovalIdentity,
        state: ApprovalLifecycleState,
        step: CascadeStep,
        title: String?,
        commandPreview: String?,
        discoveredAt: Date,
        lastVerifiedAt: Date,
        isStaleUnverified: Bool = false,
        hostGeneration: Int64 = 0,
        source: ApprovalDiscoverySource,
        lastFailureReason: String? = nil,
        verifiedStepCount: Int = 0
    ) {
        self.identity = identity
        self.state = state
        self.step = step
        self.title = title
        self.commandPreview = commandPreview
        self.discoveredAt = discoveredAt
        self.lastVerifiedAt = lastVerifiedAt
        self.isStaleUnverified = isStaleUnverified
        self.hostGeneration = hostGeneration
        self.source = source
        self.lastFailureReason = lastFailureReason
        self.verifiedStepCount = verifiedStepCount
    }
}

public enum ApprovalSubmissionGuardResult: Sendable, Equatable {
    case proceed(ApprovalRecord)
    case alreadySubmitting
    case alreadyResolved
    case hostMismatch(expectedHostId: String, actualHostId: String)
    case commandChanged(previousPreview: String, currentPreview: String)
    case unsupportedProtocol(reason: String)
}

public enum ConversationCatchUpState: String, Sendable, Equatable {
    case idle = "idle"
    case queued = "queued"
    case running = "running"
    case failed = "failed"
    case done = "done"
}

public enum CatchUpReason: String, Sendable, Equatable {
    case reconcileUnknownSubmission = "reconcile-unknown-submission"
    case knownApprovalReverify = "known-approval-reverify"
    case offTailApprovalVerify = "off-tail-approval-verify"
    case activeChat = "active-chat"
    case runningStepDelta = "running-step-delta"
    case runningStaleCheck = "running-stale-check"
    case streamReconnect = "stream-reconnect"
    case foregroundRecovery = "foreground-recovery"
    case unreadCompletedVerify = "unread-completed-verify"
}

public struct ApprovalCatchUpPlanItem: Sendable, Equatable {
    public let cascadeId: String
    public let hostId: String
    public let priority: Int
    public let fetchStartIndex: Int
    public let fetchCount: Int
    public let reason: CatchUpReason
    public let targetApprovalStepIndex: Int?
}

public struct ConversationSyncRecord: Sendable, Equatable {
    public var cascadeId: String
    public var hostId: String
    public var summaryStatus: CortexStepStatus
    public var summaryStepCount: Int
    public var latestLocalStepIndex: Int
    public var coveredRanges: [ClosedRange<Int>]
    public var pendingWaitingCount: Int
    public var lastStepVerifiedAt: Date?
    public var lastApprovalVerifiedAt: Date?
    public var catchUpState: ConversationCatchUpState
    public var lastQueueWaitMs: Int64
    public var lastFailure: String?
    public var nextRetryAt: Date?
    public var consecutiveFailures: Int
    public var homePresentation: String
    public var isBackgroundWorking: Bool

    public init(
        cascadeId: String,
        hostId: String,
        summaryStatus: CortexStepStatus = .unspecified,
        summaryStepCount: Int = 0,
        latestLocalStepIndex: Int = -1,
        coveredRanges: [ClosedRange<Int>] = [],
        pendingWaitingCount: Int = 0,
        lastStepVerifiedAt: Date? = nil,
        lastApprovalVerifiedAt: Date? = nil,
        catchUpState: ConversationCatchUpState = .idle,
        lastQueueWaitMs: Int64 = 0,
        lastFailure: String? = nil,
        nextRetryAt: Date? = nil,
        consecutiveFailures: Int = 0,
        homePresentation: String = "idle",
        isBackgroundWorking: Bool = false
    ) {
        self.cascadeId = cascadeId
        self.hostId = hostId
        self.summaryStatus = summaryStatus
        self.summaryStepCount = summaryStepCount
        self.latestLocalStepIndex = latestLocalStepIndex
        self.coveredRanges = coveredRanges
        self.pendingWaitingCount = pendingWaitingCount
        self.lastStepVerifiedAt = lastStepVerifiedAt
        self.lastApprovalVerifiedAt = lastApprovalVerifiedAt
        self.catchUpState = catchUpState
        self.lastQueueWaitMs = lastQueueWaitMs
        self.lastFailure = lastFailure
        self.nextRetryAt = nextRetryAt
        self.consecutiveFailures = consecutiveFailures
        self.homePresentation = homePresentation
        self.isBackgroundWorking = isBackgroundWorking
    }
}

public struct ApprovalLifecycleEvent: Sendable, Equatable {
    public let timestamp: Date
    public let stage: String
    public let hostTag: String
    public let cidTag: String
    public let stepIndex: Int?
    public let generation: Int64
    public let source: String
    public let outcome: String
    public let reason: String?
}

public enum SyncDiagnosticAnomaly: String, Sendable, Equatable {
    case targetMismatch = "TARGET_MISMATCH"
    case syncStale = "SYNC_STALE"
    case approvalCatchUpMissing = "APPROVAL_CATCHUP_MISSING"
    case approvalQueueStarvation = "APPROVAL_QUEUE_STARVATION"
    case waitingDecodeMissing = "WAITING_DECODE_MISSING"
    case waitingOverwritten = "WAITING_OVERWRITTEN"
    case approvalRenderMissing = "APPROVAL_RENDER_MISSING"
    case recoveryIncomplete = "RECOVERY_INCOMPLETE"
}

/// Pure-Swift mirror of KMP `ApprovalSyncCoordinator` providing single-source-of-truth
/// approval discovery, anti-overwrite protection, lifecycle control, bounded running-session
/// catch-up planning, and anonymized business-sync diagnostics.
public final class ApprovalSyncCoordinator: @unchecked Sendable {
    public static let defaultRunningQueueStaleSeconds: TimeInterval = 15
    public static let defaultRunningPriorityVerifyStaleSeconds: TimeInterval = 30
    public static let defaultMaxBoundedCatchUpSteps: Int = 24
    public static let defaultUnknownTotalTailSteps: Int = 12
    public static let deltaOverlapSteps: Int = 2
    public static let queueStarvationThresholdMs: Int64 = 3_000
    public static let maxLifecycleEvents: Int = 120

    private let lock = NSLock()
    private let clock: @Sendable () -> Date
    private let runningQueueStaleSeconds: TimeInterval
    private let runningPriorityVerifyStaleSeconds: TimeInterval
    private let maxBoundedCatchUpSteps: Int

    private var recordsByKey: [String: ApprovalRecord] = [:]
    private var conversationsByKey: [String: ConversationSyncRecord] = [:]
    private var pendingDebtHostIds: Set<String> = []
    private var lastHomeRenderedCascadeIdsByHost: [String: Set<String>] = [:]
    private var events: [ApprovalLifecycleEvent] = []

    public private(set) var discoveredTotal: Int64 = 0
    public private(set) var resolvedTotal: Int64 = 0
    public private(set) var suppressedDuplicates: Int64 = 0
    public private(set) var catchUpScheduled: Int64 = 0
    public private(set) var catchUpSucceeded: Int64 = 0
    public private(set) var catchUpFailed: Int64 = 0
    public private(set) var overwrittenGuardHits: Int64 = 0

    public init(
        clock: @escaping @Sendable () -> Date = { Date() },
        runningQueueStaleSeconds: TimeInterval = defaultRunningQueueStaleSeconds,
        runningPriorityVerifyStaleSeconds: TimeInterval = defaultRunningPriorityVerifyStaleSeconds,
        maxBoundedCatchUpSteps: Int = defaultMaxBoundedCatchUpSteps
    ) {
        self.clock = clock
        self.runningQueueStaleSeconds = runningQueueStaleSeconds
        self.runningPriorityVerifyStaleSeconds = runningPriorityVerifyStaleSeconds
        self.maxBoundedCatchUpSteps = maxBoundedCatchUpSteps
    }

    public func activePendingApprovals(hostId: String? = nil, cascadeId: String? = nil) -> [ApprovalRecord] {
        let normHost = hostId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let filterHost = (normHost?.isEmpty == false) ? normHost : nil
        let normCid = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let filterCid = (normCid?.isEmpty == false) ? normCid : nil
        lock.lock()
        defer { lock.unlock() }
        return recordsByKey.values
            .filter { rec in
                guard rec.state.isActiveOnUi else { return false }
                if let filterHost, rec.identity.hostId != filterHost { return false }
                if let filterCid, !matchesCascade(rec.identity.cascadeId, filterCid) { return false }
                return true
            }
            .sorted { a, b in
                if a.discoveredAt != b.discoveredAt { return a.discoveredAt < b.discoveredAt }
                return a.identity.stepIndex < b.identity.stepIndex
            }
    }

    public func hasPendingApproval(cascadeId: String, hostId: String? = nil) -> Bool {
        !activePendingApprovals(hostId: hostId, cascadeId: cascadeId).isEmpty
    }

    public func conversationSyncRecord(hostId: String, cascadeId: String) -> ConversationSyncRecord? {
        lock.lock()
        defer { lock.unlock() }
        return conversationsByKey[conversationKey(hostId, cascadeId)]
    }

    public func hasCatchUpDebt(hostId: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return pendingDebtHostIds.contains(normalizeHost(hostId))
    }

    public func lifecycleEventsSnapshot() -> [ApprovalLifecycleEvent] {
        lock.lock()
        defer { lock.unlock() }
        return events
    }

    public func markHostCatchUpDebt(hostId: String, reason: String, now: Date? = nil) {
        let ts = now ?? clock()
        let cleanHost = normalizeHost(hostId)
        lock.lock()
        for (key, var rec) in recordsByKey where rec.identity.hostId == cleanHost && rec.state.isActiveOnUi {
            rec.isStaleUnverified = true
            recordsByKey[key] = rec
        }
        pendingDebtHostIds.insert(cleanHost)
        recordLifecycleEventLocked(
            stage: "catchup-debt-marked",
            hostId: cleanHost,
            cascadeId: nil,
            stepIndex: nil,
            generation: 0,
            source: "lifecycle",
            outcome: "pending",
            reason: reason,
            now: ts
        )
        lock.unlock()
    }

    public func onSummaryBatchReceived(
        hostId: String,
        summaries: [CascadeSummary],
        generation: Int64 = 0,
        source: ApprovalDiscoverySource = .summaryRpc,
        accountId: String = "default",
        now: Date? = nil
    ) {
        let ts = now ?? clock()
        let cleanHost = normalizeHost(hostId)
        lock.lock()
        defer { lock.unlock() }

        for summary in summaries {
            let cid = summary.cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !cid.isEmpty else { continue }
            let effectiveHost: String = {
                if let origin = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !origin.isEmpty {
                    return origin
                }
                return summary.isCloud ? "cloud" : cleanHost
            }()
            let convKey = conversationKey(effectiveHost, cid)
            var conv = conversationsByKey[convKey] ?? ConversationSyncRecord(cascadeId: cid, hostId: effectiveHost)
            var incomingWaitingKeys = Set<String>()

            for ws in summary.pendingWaitingSteps where ws.isWaitingForUser {
                incomingWaitingKeys.insert(ws.waitingInteractionKey)
                let identity = buildIdentity(
                    accountId: accountId,
                    hostId: effectiveHost,
                    cascadeId: cid,
                    step: ws,
                    trajectoryRevision: summary.trajectoryId
                )
                if var existing = recordsByKey[identity.storageKey], existing.state.isActiveOnUi {
                    suppressedDuplicates += 1
                    existing.step = ws
                    existing.title = extractApprovalTitle(ws) ?? existing.title
                    existing.commandPreview = extractCommandPreview(ws) ?? existing.commandPreview
                    existing.lastVerifiedAt = ts
                    existing.isStaleUnverified = false
                    existing.hostGeneration = max(existing.hostGeneration, generation)
                    existing.verifiedStepCount = max(existing.verifiedStepCount, max(summary.stepCount, ws.stepIndex + 1))
                    recordsByKey[identity.storageKey] = existing
                } else if let existing = recordsByKey[identity.storageKey],
                          existing.state.isTerminal,
                          ts.timeIntervalSince(existing.lastVerifiedAt) >= 0,
                          ts.timeIntervalSince(existing.lastVerifiedAt) <= 15.0 {
                    suppressedDuplicates += 1
                } else {
                    discoveredTotal += 1
                    recordsByKey[identity.storageKey] = ApprovalRecord(
                        identity: identity,
                        state: .pending,
                        step: ws,
                        title: extractApprovalTitle(ws) ?? summary.pendingInteractionTitle,
                        commandPreview: extractCommandPreview(ws),
                        discoveredAt: ts,
                        lastVerifiedAt: ts,
                        isStaleUnverified: false,
                        hostGeneration: generation,
                        source: source,
                        verifiedStepCount: max(summary.stepCount, ws.stepIndex + 1)
                    )
                    recordLifecycleEventLocked(
                        stage: "approval-store-committed",
                        hostId: effectiveHost,
                        cascadeId: cid,
                        stepIndex: ws.stepIndex,
                        generation: generation,
                        source: source.rawValue,
                        outcome: "discovered",
                        reason: nil,
                        now: ts
                    )
                }
            }

            let isAuthoritativeTerminal = summary.status == .done || summary.status == .error || summary.status == .cancelled
            if isAuthoritativeTerminal && summary.pendingWaitingSteps.isEmpty {
                for (key, var rec) in recordsByKey {
                    guard rec.identity.hostId == effectiveHost,
                          matchesCascade(rec.identity.cascadeId, cid),
                          rec.state.isActiveOnUi,
                          rec.state != .submitting,
                          summary.stepCount > rec.identity.stepIndex else { continue }
                    let terminalState: ApprovalLifecycleState = summary.status == .cancelled ? .cancelled : .resolved
                    rec.state = terminalState
                    rec.lastVerifiedAt = ts
                    rec.isStaleUnverified = false
                    recordsByKey[key] = rec
                    resolvedTotal += 1
                    recordLifecycleEventLocked(
                        stage: "approval-resolved",
                        hostId: effectiveHost,
                        cascadeId: cid,
                        stepIndex: rec.identity.stepIndex,
                        generation: generation,
                        source: source.rawValue,
                        outcome: terminalState.rawValue,
                        reason: "authoritative-terminal-summary",
                        now: ts
                    )
                }
            } else {
                let leftWaitingOrIdle = summary.pendingWaitingSteps.isEmpty
                    && summary.status != .waiting
                    && summary.status != .blocked
                    && (conv.summaryStatus == .waiting || conv.summaryStatus == .blocked || summary.status == .unspecified)
                for (key, var rec) in recordsByKey {
                    guard rec.identity.hostId == effectiveHost,
                          matchesCascade(rec.identity.cascadeId, cid),
                          rec.state.isActiveOnUi,
                          rec.state != .submitting,
                          !incomingWaitingKeys.contains(rec.identity.interactionKey) else { continue }
                    let verifiedBaseline = max(rec.identity.stepIndex + 1, rec.verifiedStepCount)
                    let stepsAdvancedPastWaiting = summary.stepCount > verifiedBaseline
                    if stepsAdvancedPastWaiting || leftWaitingOrIdle {
                        if !rec.isStaleUnverified {
                            rec.isStaleUnverified = true
                            recordsByKey[key] = rec
                        }
                        conv.catchUpState = .queued
                    }
                }
            }

            let activeForCid = recordsByKey.values.filter {
                $0.identity.hostId == effectiveHost && matchesCascade($0.identity.cascadeId, cid) && $0.state.isActiveOnUi
            }.count
            let isRunning = summary.status == .inProgress || summary.status == .pending
            let hasGap = summary.stepCount > conv.latestLocalStepIndex + 1
            let presentation: String
            if activeForCid > 0 || summary.status == .waiting || summary.status == .blocked {
                presentation = "waiting"
            } else if isRunning, let lastStep = conv.lastStepVerifiedAt, ts.timeIntervalSince(lastStep) > runningPriorityVerifyStaleSeconds {
                presentation = "stale-running"
            } else if isRunning {
                presentation = "running"
            } else if summary.isBackgroundWorking {
                presentation = "background-running"
            } else {
                presentation = "idle"
            }
            let isCompletedWithoutApproval = isAuthoritativeTerminal && activeForCid == 0
            conv.summaryStatus = summary.status
            conv.summaryStepCount = max(conv.summaryStepCount, summary.stepCount)
            conv.pendingWaitingCount = activeForCid
            if isRunning && hasGap {
                conv.catchUpState = .queued
            } else if isCompletedWithoutApproval && (conv.catchUpState == .queued || conv.catchUpState == .failed) {
                conv.catchUpState = .done
                conv.lastFailure = nil
                conv.nextRetryAt = nil
                conv.consecutiveFailures = 0
            }
            conv.homePresentation = presentation
            conv.isBackgroundWorking = summary.isBackgroundWorking
            conversationsByKey[convKey] = conv
        }

        pendingDebtHostIds = pendingDebtHostIds.filter { debtHost in
            let hasQueuedOrFailed = conversationsByKey.values.contains {
                $0.hostId == debtHost && ($0.catchUpState == .queued || $0.catchUpState == .failed)
            }
            let hasStaleApproval = recordsByKey.values.contains {
                $0.identity.hostId == debtHost && $0.state.isActiveOnUi && $0.isStaleUnverified
            }
            return hasQueuedOrFailed || hasStaleApproval
        }

        recordLifecycleEventLocked(
            stage: "summary-received",
            hostId: cleanHost,
            cascadeId: summaries.first?.cascadeId,
            stepIndex: nil,
            generation: generation,
            source: source.rawValue,
            outcome: "count=\(summaries.count)",
            reason: nil,
            now: ts
        )
    }

    public func onStepPageReceived(
        hostId: String,
        cascadeId: String,
        steps: [CascadeStep],
        coveredStartIndex: Int,
        coveredEndExclusive: Int,
        totalStepCount: Int? = nil,
        isSnapshotComplete: Bool = false,
        generation: Int64 = 0,
        source: ApprovalDiscoverySource = .boundedCatchUp,
        accountId: String = "default",
        trajectoryRevision: String? = nil,
        now: Date? = nil
    ) {
        let ts = now ?? clock()
        let cleanHost = normalizeHost(hostId)
        let cid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cid.isEmpty else { return }

        let stepsByIdx = Dictionary(steps.map { ($0.stepIndex, $0) }, uniquingKeysWith: { _, latest in latest })
        let activeMainWaitings = CascadeStep.activeMainWaitingSteps(in: steps)
        let effectiveStart = coveredStartIndex >= 0 ? coveredStartIndex : (steps.map(\.stepIndex).min() ?? 0)
        let effectiveEnd = max(coveredEndExclusive, CascadeStep.coveredStepExtent(in: steps))
        let sliceRange: ClosedRange<Int>? = effectiveEnd > effectiveStart ? effectiveStart...(effectiveEnd - 1) : nil
        let effectiveTotal = max(totalStepCount ?? 0, effectiveEnd)

        lock.lock()
        defer { lock.unlock() }

        for ws in activeMainWaitings {
            let identity = buildIdentity(
                accountId: accountId,
                hostId: cleanHost,
                cascadeId: cid,
                step: ws,
                trajectoryRevision: trajectoryRevision
            )
            if var existing = recordsByKey[identity.storageKey], existing.state.isActiveOnUi {
                suppressedDuplicates += 1
                if existing.state == .reconciling || existing.state == .resultUnknown {
                    existing.state = .pending
                }
                existing.step = ws
                existing.title = extractApprovalTitle(ws) ?? existing.title
                existing.commandPreview = extractCommandPreview(ws) ?? existing.commandPreview
                existing.lastVerifiedAt = ts
                existing.isStaleUnverified = false
                existing.hostGeneration = max(existing.hostGeneration, generation)
                existing.source = source
                existing.verifiedStepCount = max(existing.verifiedStepCount, max(effectiveTotal, ws.stepIndex + 1))
                recordsByKey[identity.storageKey] = existing
            } else {
                discoveredTotal += 1
                recordsByKey[identity.storageKey] = ApprovalRecord(
                    identity: identity,
                    state: .pending,
                    step: ws,
                    title: extractApprovalTitle(ws),
                    commandPreview: extractCommandPreview(ws),
                    discoveredAt: ts,
                    lastVerifiedAt: ts,
                    isStaleUnverified: false,
                    hostGeneration: generation,
                    source: source,
                    verifiedStepCount: max(effectiveTotal, ws.stepIndex + 1)
                )
                recordLifecycleEventLocked(
                    stage: "waiting-decoded",
                    hostId: cleanHost,
                    cascadeId: cid,
                    stepIndex: ws.stepIndex,
                    generation: generation,
                    source: source.rawValue,
                    outcome: "discovered",
                    reason: nil,
                    now: ts
                )
            }
        }

        let activeKeysInSlice = Set(activeMainWaitings.map(\.waitingInteractionKey))
        for (key, var rec) in recordsByKey {
            guard rec.identity.hostId == cleanHost,
                  matchesCascade(rec.identity.cascadeId, cid),
                  rec.state.isActiveOnUi,
                  !rec.identity.isSubagent,
                  !activeKeysInSlice.contains(rec.identity.interactionKey) else { continue }

            let stepAtIdx = stepsByIdx[rec.identity.stepIndex]
            let stepCovered = sliceRange?.contains(rec.identity.stepIndex) ?? false
            let superseded = CascadeStep.isSupersededWaitingStep(rec.step, in: steps)

            if let stepAtIdx, !stepAtIdx.isWaitingForUser {
                let terminalState: ApprovalLifecycleState = stepAtIdx.status == .cancelled ? .cancelled : .resolved
                rec.state = terminalState
                rec.step = stepAtIdx
                rec.lastVerifiedAt = ts
                rec.isStaleUnverified = false
                recordsByKey[key] = rec
                resolvedTotal += 1
                recordLifecycleEventLocked(
                    stage: "approval-resolved",
                    hostId: cleanHost,
                    cascadeId: cid,
                    stepIndex: rec.identity.stepIndex,
                    generation: generation,
                    source: source.rawValue,
                    outcome: terminalState.rawValue,
                    reason: "step-status-\(stepAtIdx.status.rawValue)",
                    now: ts
                )
            } else if superseded {
                rec.state = .superseded
                rec.lastVerifiedAt = ts
                rec.isStaleUnverified = false
                recordsByKey[key] = rec
                resolvedTotal += 1
                recordLifecycleEventLocked(
                    stage: "approval-resolved",
                    hostId: cleanHost,
                    cascadeId: cid,
                    stepIndex: rec.identity.stepIndex,
                    generation: generation,
                    source: source.rawValue,
                    outcome: "superseded",
                    reason: nil,
                    now: ts
                )
            } else if isSnapshotComplete && stepCovered {
                rec.state = .resolved
                rec.lastVerifiedAt = ts
                rec.isStaleUnverified = false
                recordsByKey[key] = rec
                resolvedTotal += 1
            } else if !stepCovered {
                overwrittenGuardHits += 1
                rec.isStaleUnverified = true
                recordsByKey[key] = rec
            }
        }

        let convKey = conversationKey(cleanHost, cid)
        var conv = conversationsByKey[convKey] ?? ConversationSyncRecord(cascadeId: cid, hostId: cleanHost)
        if let sliceRange {
            conv.coveredRanges = mergeRanges(conv.coveredRanges, incoming: sliceRange)
        }
        conv.summaryStepCount = max(conv.summaryStepCount, effectiveTotal)
        conv.latestLocalStepIndex = max(conv.latestLocalStepIndex, steps.map(\.stepIndex).max() ?? -1)
        let activeForCid = recordsByKey.values.filter {
            $0.identity.hostId == cleanHost && matchesCascade($0.identity.cascadeId, cid) && $0.state.isActiveOnUi
        }.count
        let stillUnverified = recordsByKey.values.contains {
            $0.identity.hostId == cleanHost && matchesCascade($0.identity.cascadeId, cid) && $0.state.isActiveOnUi && $0.isStaleUnverified
        }
        let verifiedTail = effectiveTotal == 0 || effectiveEnd >= effectiveTotal
        conv.pendingWaitingCount = activeForCid
        conv.lastStepVerifiedAt = ts
        if verifiedTail || !stillUnverified {
            conv.lastApprovalVerifiedAt = ts
        }
        conv.catchUpState = stillUnverified ? .queued : (verifiedTail ? .done : conv.catchUpState)
        conv.lastFailure = nil
        conv.nextRetryAt = nil
        conv.consecutiveFailures = 0
        if activeForCid > 0 {
            conv.homePresentation = "waiting"
        } else if conv.summaryStatus == .inProgress || conv.summaryStatus == .pending {
            conv.homePresentation = "running"
        } else {
            conv.homePresentation = "idle"
        }
        conversationsByKey[convKey] = conv

        let remainingHostWork = conversationsByKey.values.contains {
            $0.hostId == cleanHost && ($0.catchUpState == .queued || $0.catchUpState == .failed)
        } || recordsByKey.values.contains {
            $0.identity.hostId == cleanHost && $0.state.isActiveOnUi && $0.isStaleUnverified
        }
        if !remainingHostWork {
            pendingDebtHostIds.remove(cleanHost)
        }

        recordLifecycleEventLocked(
            stage: "step-received",
            hostId: cleanHost,
            cascadeId: cid,
            stepIndex: steps.last?.stepIndex,
            generation: generation,
            source: source.rawValue,
            outcome: "slice=\(effectiveStart)..\(effectiveEnd),waiting=\(activeMainWaitings.count)",
            reason: nil,
            now: ts
        )
    }

    public func projectSummaryWithTrackedApprovals(
        _ summary: CascadeSummary,
        hostId: String? = nil
    ) -> CascadeSummary {
        let effectiveHost: String? = {
            if let origin = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !origin.isEmpty {
                return origin
            }
            if let hostId, !hostId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return hostId
            }
            return summary.isCloud ? "cloud" : nil
        }()
        let active = activePendingApprovals(hostId: effectiveHost, cascadeId: summary.cascadeId)
        guard !active.isEmpty else { return summary }
        var projected = summary
        var existingKeys = Set(projected.pendingWaitingSteps.map(\.waitingInteractionKey))
        for rec in active {
            if existingKeys.insert(rec.identity.interactionKey).inserted {
                projected.pendingWaitingSteps.append(rec.step)
            }
        }
        if projected.status != .waiting && projected.status != .blocked {
            projected.status = .waiting
        }
        if projected.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true {
            projected.pendingInteractionTitle = active.last?.title ?? active.last?.commandPreview
        }
        return projected
    }

    public func isSummaryWaitingForApproval(_ summary: CascadeSummary) -> Bool {
        if summary.status == .waiting || summary.status == .blocked { return true }
        if !(summary.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true) {
            return true
        }
        if summary.pendingWaitingSteps.contains(where: \.isWaitingForUser) { return true }
        let host = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveHost = (host?.isEmpty == false) ? host : (summary.isCloud ? "cloud" : nil)
        return hasPendingApproval(cascadeId: summary.cascadeId, hostId: effectiveHost)
    }

    public func beginSubmission(
        identity: ApprovalIdentity,
        activeHostId: String,
        currentGeneration: Int64,
        expectedCommandPreview: String? = nil,
        now: Date? = nil
    ) -> ApprovalSubmissionGuardResult {
        let ts = now ?? clock()
        let cleanActive = normalizeHost(activeHostId)
        if identity.hostId != cleanActive {
            return .hostMismatch(expectedHostId: identity.hostId, actualHostId: cleanActive)
        }
        lock.lock()
        defer { lock.unlock() }
        guard var current = recordsByKey[identity.storageKey], !current.state.isTerminal else {
            return .alreadyResolved
        }
        if current.state == .submitting {
            return .alreadySubmitting
        }
        if currentGeneration > 0 && current.hostGeneration > 0 && currentGeneration < current.hostGeneration {
            return .hostMismatch(
                expectedHostId: "\(current.identity.hostId)@gen\(current.hostGeneration)",
                actualHostId: "\(cleanActive)@gen\(currentGeneration)"
            )
        }
        let expectedTrim = expectedCommandPreview?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let liveTrim = current.commandPreview?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !expectedTrim.isEmpty && !liveTrim.isEmpty && expectedTrim != liveTrim {
            return .commandChanged(previousPreview: expectedTrim, currentPreview: liveTrim)
        }
        current.state = .submitting
        current.lastFailureReason = nil
        recordsByKey[identity.storageKey] = current
        recordLifecycleEventLocked(
            stage: "user-submitted",
            hostId: identity.hostId,
            cascadeId: identity.cascadeId,
            stepIndex: identity.stepIndex,
            generation: currentGeneration,
            source: "user",
            outcome: "proceed",
            reason: nil,
            now: ts
        )
        return .proceed(current)
    }

    public func markSubmissionConfirmed(identity: ApprovalIdentity, now: Date? = nil) {
        let ts = now ?? clock()
        let cleanHost = normalizeHost(identity.hostId)
        let cleanCid = identity.cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        lock.lock()
        defer { lock.unlock() }
        let matchedKey: String? = {
            if recordsByKey[identity.storageKey] != nil {
                return identity.storageKey
            }
            return recordsByKey.first(where: { _, rec in
                rec.state.isActiveOnUi
                    && rec.identity.hostId == cleanHost
                    && matchesCascade(rec.identity.cascadeId, cleanCid)
                    && (rec.identity.interactionKey == identity.interactionKey
                        || rec.identity.stepIndex == identity.stepIndex)
            })?.key
        }()
        guard let matchedKey, var current = recordsByKey[matchedKey] else { return }
        if !current.state.isTerminal {
            resolvedTotal += 1
        }
        current.state = .resolved
        current.lastVerifiedAt = ts
        current.isStaleUnverified = false
        current.lastFailureReason = nil
        recordsByKey[matchedKey] = current
        let convKey = conversationKey(cleanHost, cleanCid)
        if var conv = conversationsByKey[convKey] {
            let remainingActive = recordsByKey.values.filter {
                $0.identity.hostId == cleanHost
                    && matchesCascade($0.identity.cascadeId, cleanCid)
                    && $0.state.isActiveOnUi
            }.count
            conv.pendingWaitingCount = remainingActive
            conv.lastApprovalVerifiedAt = ts
            if remainingActive > 0 {
                conv.homePresentation = "waiting"
            } else if conv.summaryStatus == .cancelled || conv.summaryStatus == .done || conv.summaryStatus == .error {
                conv.homePresentation = "idle"
            } else {
                conv.homePresentation = "running"
            }
            conversationsByKey[convKey] = conv
        }
        recordLifecycleEventLocked(
            stage: "server-confirmed",
            hostId: identity.hostId,
            cascadeId: identity.cascadeId,
            stepIndex: identity.stepIndex,
            generation: 0,
            source: "rpc",
            outcome: "resolved",
            reason: nil,
            now: ts
        )
    }

    /// Reconciles Swift's local mirror records when the authoritative KMP engine has already verified
    /// and cleared waiting approvals for `(hostId, cascadeId)` (e.g. resolved on Desktop via KMP catch-up).
    public func reconcileAuthoritativeClearedSummary(
        hostId: String,
        cascadeId: String,
        now: Date? = nil
    ) {
        let ts = now ?? clock()
        let cleanHost = normalizeHost(hostId)
        let cleanCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanCid.isEmpty else { return }
        lock.lock()
        defer { lock.unlock() }
        var changed = false
        for (key, var rec) in recordsByKey {
            guard rec.identity.hostId == cleanHost,
                  matchesCascade(rec.identity.cascadeId, cleanCid),
                  rec.state.isActiveOnUi,
                  rec.state != .submitting else { continue }
            rec.state = .resolved
            rec.lastVerifiedAt = ts
            rec.isStaleUnverified = false
            rec.lastFailureReason = nil
            recordsByKey[key] = rec
            resolvedTotal += 1
            changed = true
        }
        guard changed else { return }
        let convKey = conversationKey(cleanHost, cleanCid)
        if var conv = conversationsByKey[convKey] {
            conv.pendingWaitingCount = 0
            conv.lastApprovalVerifiedAt = ts
            if conv.summaryStatus == .cancelled || conv.summaryStatus == .done || conv.summaryStatus == .error {
                conv.homePresentation = "idle"
            } else {
                conv.homePresentation = "running"
            }
            conversationsByKey[convKey] = conv
        }
    }

    public func markSubmissionResultUnknown(identity: ApprovalIdentity, reason: String, now: Date? = nil) {
        let ts = now ?? clock()
        lock.lock()
        defer { lock.unlock() }
        if var current = recordsByKey[identity.storageKey] {
            current.state = .reconciling
            current.isStaleUnverified = true
            current.lastFailureReason = reason
            recordsByKey[identity.storageKey] = current
        }
        let convKey = conversationKey(identity.hostId, identity.cascadeId)
        var conv = conversationsByKey[convKey] ?? ConversationSyncRecord(cascadeId: identity.cascadeId, hostId: identity.hostId)
        conv.catchUpState = .queued
        conv.lastFailure = reason
        conversationsByKey[convKey] = conv
        pendingDebtHostIds.insert(normalizeHost(identity.hostId))
        recordLifecycleEventLocked(
            stage: "submission-result-unknown",
            hostId: identity.hostId,
            cascadeId: identity.cascadeId,
            stepIndex: identity.stepIndex,
            generation: 0,
            source: "rpc",
            outcome: "reconciling",
            reason: reason,
            now: ts
        )
    }

    public func markSubmissionFailedPreExecution(identity: ApprovalIdentity, reason: String) {
        lock.lock()
        defer { lock.unlock() }
        guard var current = recordsByKey[identity.storageKey], !current.state.isTerminal else { return }
        current.state = .pending
        current.lastFailureReason = reason
        recordsByKey[identity.storageKey] = current
    }

    public func planBoundedCatchUp(
        hostId: String,
        activeCascadeId: String?,
        summaries: [CascadeSummary],
        reason: CatchUpReason = .runningStaleCheck,
        now: Date? = nil,
        maxItems: Int = 6
    ) -> [ApprovalCatchUpPlanItem] {
        let ts = now ?? clock()
        let cleanHost = normalizeHost(hostId)
        lock.lock()
        defer { lock.unlock() }

        var plan: [ApprovalCatchUpPlanItem] = []
        var seenCids = Set<String>()

        func addBoundedItem(
            cid: String,
            priority: Int,
            startIndex: Int,
            count: Int,
            itemReason: CatchUpReason,
            targetStep: Int? = nil
        ) {
            guard seenCids.insert(cid).inserted else { return }
            let safeCount = max(1, min(count, maxBoundedCatchUpSteps))
            let safeStart = max(0, startIndex)
            plan.append(
                ApprovalCatchUpPlanItem(
                    cascadeId: cid,
                    hostId: cleanHost,
                    priority: priority,
                    fetchStartIndex: safeStart,
                    fetchCount: safeCount,
                    reason: itemReason,
                    targetApprovalStepIndex: targetStep
                )
            )
        }

        // Priority 0/1: Reconciling unknown-result submissions & off-tail/stale/Desktop-progressed approvals.
        let hostApprovals = recordsByKey.values.filter { $0.identity.hostId == cleanHost && $0.state.isActiveOnUi }
        for rec in hostApprovals {
            let conv = conversationsByKey[conversationKey(cleanHost, rec.identity.cascadeId)]
            if let nextRetry = conv?.nextRetryAt, ts < nextRetry { continue }
            let isReconciling = rec.state == .reconciling || rec.state == .resultUnknown
            let verifiedBaseline = max(rec.identity.stepIndex + 1, rec.verifiedStepCount)
            let summaryProgressedPastWaiting = conv.map {
                $0.summaryStepCount > verifiedBaseline || $0.summaryStatus == .unspecified
            } ?? false
            let needsVerify = isReconciling || rec.isStaleUnverified || summaryProgressedPastWaiting
                || ts.timeIntervalSince(rec.lastVerifiedAt) >= runningPriorityVerifyStaleSeconds
            guard needsVerify else { continue }
            let targetStep = rec.identity.stepIndex
            let windowStart = max(0, targetStep - 2)
            let desiredCount: Int = {
                if let conv, conv.summaryStepCount > windowStart {
                    return min(maxBoundedCatchUpSteps, max(6, conv.summaryStepCount - windowStart))
                }
                return min(maxBoundedCatchUpSteps, 6)
            }()
            let itemReason: CatchUpReason
            if isReconciling {
                itemReason = .reconcileUnknownSubmission
            } else if let conv, conv.summaryStepCount > targetStep + maxBoundedCatchUpSteps {
                itemReason = .offTailApprovalVerify
            } else {
                itemReason = .knownApprovalReverify
            }
            addBoundedItem(
                cid: rec.identity.cascadeId,
                priority: isReconciling ? 0 : 1,
                startIndex: windowStart,
                count: desiredCount,
                itemReason: itemReason,
                targetStep: targetStep
            )
        }

        let hostSummaries = summaries.filter { !$0.isArchived && belongsToHost($0, cleanHost) }

        // Priority 2: Active open conversation.
        if let activeCid = activeCascadeId?.trimmingCharacters(in: .whitespacesAndNewlines), !activeCid.isEmpty,
           let activeSummary = hostSummaries.first(where: { matchesCascade($0.cascadeId, activeCid) }) {
            let conv = conversationsByKey[conversationKey(cleanHost, activeSummary.cascadeId)]
            let canRetry = conv?.nextRetryAt.map { ts >= $0 } ?? true
            let localExtent = (conv?.latestLocalStepIndex ?? -1) + 1
            let hasGap = activeSummary.stepCount > localExtent
            let isActiveStatus = activeSummary.status == .inProgress || activeSummary.status == .pending || activeSummary.status == .waiting || activeSummary.status == .blocked
            let forceOnRecovery = reason == .foregroundRecovery || reason == .streamReconnect
            let approvalDue = conv?.lastApprovalVerifiedAt.map {
                !(0..<runningQueueStaleSeconds).contains(ts.timeIntervalSince($0))
            } ?? true
            let hasTrackedApproval = recordsByKey.values.contains {
                $0.identity.hostId == cleanHost
                    && matchesCascade($0.identity.cascadeId, activeSummary.cascadeId)
                    && $0.state.isActiveOnUi
            }
            let urgent = (activeSummary.status == .waiting || activeSummary.status == .blocked) && !hasTrackedApproval
            if canRetry && (hasGap || urgent || (isActiveStatus && approvalDue) || forceOnRecovery) {
                let (start, count) = computeBoundedDeltaRange(localExtent: localExtent, serverStepCount: activeSummary.stepCount)
                addBoundedItem(
                    cid: activeSummary.cascadeId,
                    priority: 2,
                    startIndex: start,
                    count: count,
                    itemReason: .activeChat
                )
            }
        }

        // Priority 3/4: Non-open Running / Waiting conversations (stepCount advanced OR stale without verification).
        let runningSummaries = hostSummaries
            .filter { $0.status == .inProgress || $0.status == .pending || $0.status == .waiting || $0.status == .blocked }
            .sorted { $0.updatedAt > $1.updatedAt }

        for summary in runningSummaries {
            let conv = conversationsByKey[conversationKey(cleanHost, summary.cascadeId)]
            if let nextRetry = conv?.nextRetryAt, ts < nextRetry { continue }
            let localExtent = (conv?.latestLocalStepIndex ?? -1) + 1
            let hasGap = summary.stepCount > localExtent
            let ageSinceVerify = conv?.lastStepVerifiedAt.map { max(0, ts.timeIntervalSince($0)) } ?? .infinity
            // Host debt from a failed sibling does not invalidate this conversation's verified tail.
            let isRecoveryTrigger = reason == .foregroundRecovery || reason == .streamReconnect
                || (pendingDebtHostIds.contains(cleanHost) && conv?.catchUpState != .done)
            let isWaitingOrBlocked = summary.status == .waiting || summary.status == .blocked
            let hasTrackedApproval = isWaitingOrBlocked && recordsByKey.values.contains {
                $0.identity.hostId == cleanHost
                    && matchesCascade($0.identity.cascadeId, summary.cascadeId)
                    && $0.state.isActiveOnUi
            }
            let needsUnverifiedWaitingDiscovery = isWaitingOrBlocked && !hasTrackedApproval
            let shouldCheck = hasGap
                || needsUnverifiedWaitingDiscovery
                || isRecoveryTrigger
                || ageSinceVerify >= runningPriorityVerifyStaleSeconds
                || (ageSinceVerify >= runningQueueStaleSeconds && conv?.catchUpState == .queued)
            if shouldCheck {
                let (start, count) = computeBoundedDeltaRange(localExtent: localExtent, serverStepCount: summary.stepCount)
                let itemPriority = (hasGap || summary.status == .waiting) ? 3 : 4
                let itemReason: CatchUpReason = hasGap ? .runningStepDelta : (isRecoveryTrigger ? reason : .runningStaleCheck)
                addBoundedItem(
                    cid: summary.cascadeId,
                    priority: itemPriority,
                    startIndex: start,
                    count: count,
                    itemReason: itemReason
                )
            }
        }

        // Priority 5: Unread completed conversations on recovery (never completed + read).
        if reason == .foregroundRecovery || reason == .streamReconnect {
            let unreadDone = hostSummaries
                .filter { $0.isUnread && $0.status == .done }
                .sorted { $0.updatedAt > $1.updatedAt }
                .prefix(2)
            for summary in unreadDone {
                let conv = conversationsByKey[conversationKey(cleanHost, summary.cascadeId)]
                if let nextRetry = conv?.nextRetryAt, ts < nextRetry { continue }
                let localExtent = (conv?.latestLocalStepIndex ?? -1) + 1
                if summary.stepCount > localExtent {
                    let (start, count) = computeBoundedDeltaRange(localExtent: localExtent, serverStepCount: summary.stepCount)
                    addBoundedItem(
                        cid: summary.cascadeId,
                        priority: 5,
                        startIndex: start,
                        count: count,
                        itemReason: .unreadCompletedVerify
                    )
                }
            }
        }

        let limited = Array(
            plan.sorted { a, b in
                if a.priority != b.priority { return a.priority < b.priority }
                return a.cascadeId < b.cascadeId
            }.prefix(max(1, maxItems))
        )

        if !limited.isEmpty {
            catchUpScheduled += Int64(limited.count)
            for item in limited {
                let key = conversationKey(cleanHost, item.cascadeId)
                var conv = conversationsByKey[key] ?? ConversationSyncRecord(cascadeId: item.cascadeId, hostId: cleanHost)
                conv.catchUpState = .queued
                conversationsByKey[key] = conv
                recordLifecycleEventLocked(
                    stage: "catchup-scheduled",
                    hostId: cleanHost,
                    cascadeId: item.cascadeId,
                    stepIndex: item.targetApprovalStepIndex,
                    generation: 0,
                    source: item.reason.rawValue,
                    outcome: "range=\(item.fetchStartIndex)..\(item.fetchStartIndex + item.fetchCount)",
                    reason: nil,
                    now: ts
                )
            }
        }
        return limited
    }

    public func recordCatchUpOutcome(
        hostId: String,
        cascadeId: String,
        succeeded: Bool,
        queueWaitMs: Int64 = 0,
        failureReason: String? = nil,
        now: Date? = nil
    ) {
        let ts = now ?? clock()
        let cleanHost = normalizeHost(hostId)
        let cid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cid.isEmpty else { return }
        lock.lock()
        defer { lock.unlock() }
        let key = conversationKey(cleanHost, cid)
        var conv = conversationsByKey[key] ?? ConversationSyncRecord(cascadeId: cid, hostId: cleanHost)
        conv.lastQueueWaitMs = max(0, queueWaitMs)
        if succeeded {
            conv.catchUpState = .done
            conv.lastFailure = nil
            conv.nextRetryAt = nil
            conv.consecutiveFailures = 0
            catchUpSucceeded += 1
        } else {
            conv.consecutiveFailures += 1
            conv.catchUpState = .failed
            conv.lastFailure = failureReason ?? "unknown"
            conv.nextRetryAt = ts.addingTimeInterval(adaptiveBackoffSeconds(conv.consecutiveFailures, saltKey: cid))
            pendingDebtHostIds.insert(cleanHost)
            catchUpFailed += 1
        }
        conversationsByKey[key] = conv
    }

    public func recordHomeRenderedApprovals(hostId: String, renderedCascadeIds: Set<String>, now: Date? = nil) {
        let ts = now ?? clock()
        let cleanHost = normalizeHost(hostId)
        lock.lock()
        defer { lock.unlock() }
        lastHomeRenderedCascadeIdsByHost[cleanHost] = renderedCascadeIds
        if !renderedCascadeIds.isEmpty {
            recordLifecycleEventLocked(
                stage: "home-card-visible",
                hostId: cleanHost,
                cascadeId: renderedCascadeIds.sorted().first,
                stepIndex: nil,
                generation: 0,
                source: "ui",
                outcome: "count=\(renderedCascadeIds.count)",
                reason: nil,
                now: ts
            )
        }
    }

    public func detectAnomalies(
        selectedHostId: String?,
        activeHostId: String?,
        resolvedHostId: String?,
        streamHostId: String?,
        hostHealth: HostSyncHealth?,
        now: Date? = nil
    ) -> [SyncDiagnosticAnomaly] {
        var anomalies: [SyncDiagnosticAnomaly] = []
        func add(_ anomaly: SyncDiagnosticAnomaly) {
            if !anomalies.contains(anomaly) { anomalies.append(anomaly) }
        }

        let cleanSelected = selectedHostId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanResolved = resolvedHostId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanStream = streamHostId?.trimmingCharacters(in: .whitespacesAndNewlines)
        if let cleanSelected, !cleanSelected.isEmpty {
            if let cleanResolved, !cleanResolved.isEmpty, cleanResolved != cleanSelected {
                add(.targetMismatch)
            }
            if let cleanStream, !cleanStream.isEmpty, cleanStream != cleanSelected {
                add(.targetMismatch)
            }
        }

        let targetHost = (cleanSelected?.isEmpty == false ? cleanSelected : nil)
            ?? activeHostId?.trimmingCharacters(in: .whitespacesAndNewlines)

        lock.lock()
        defer { lock.unlock() }

        if let hostHealth {
            if hostHealth.transportState == .online && (hostHealth.syncState == .stale || hostHealth.syncState == .degraded) {
                add(.syncStale)
            }
            if hostHealth.transportState == .online, let targetHost, !targetHost.isEmpty,
               pendingDebtHostIds.contains(targetHost), hostHealth.pendingCatchUpCount > 0 {
                add(.recoveryIncomplete)
            }
        }

        if let targetHost, !targetHost.isEmpty {
            let hostConvs = conversationsByKey.values.filter { $0.hostId == targetHost }
            let hasUnscheduledGap = hostConvs.contains { conv in
                let isRunning = conv.summaryStatus == .inProgress || conv.summaryStatus == .pending
                let hasGap = conv.summaryStepCount > conv.latestLocalStepIndex + 1
                return isRunning && hasGap && conv.catchUpState == .idle
            }
            if hasUnscheduledGap { add(.approvalCatchUpMissing) }
            if hostConvs.contains(where: { $0.lastQueueWaitMs >= Self.queueStarvationThresholdMs }) {
                add(.approvalQueueStarvation)
            }
            let activeCids = Set(recordsByKey.values.filter { $0.identity.hostId == targetHost && $0.state.isActiveOnUi }.map(\.identity.cascadeId))
            if !activeCids.isEmpty, let rendered = lastHomeRenderedCascadeIdsByHost[targetHost],
               activeCids.contains(where: { !rendered.contains($0) }) {
                add(.approvalRenderMissing)
            }
        }
        return anomalies
    }

    public func formatDiagnosticsLines(
        hostHealthTracker: HostSyncHealthTracker,
        selectedHostId: String?,
        activeHostId: String?,
        resolvedHostId: String?,
        streamHostId: String?,
        now: Date? = nil
    ) -> [String] {
        let ts = now ?? clock()
        let targetHost: String = {
            if let s = selectedHostId?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let a = activeHostId?.trimmingCharacters(in: .whitespacesAndNewlines), !a.isEmpty { return a }
            return hostHealthTracker.allSnapshots().keys.sorted().first ?? "default-host"
        }()

        let health = hostHealthTracker.snapshot(hostId: targetHost)
        let hostTag = anonymizeTag(prefix: "h", raw: targetHost)
        let streamTag = streamHostId.flatMap { s -> String? in
            let t = s.trimmingCharacters(in: .whitespacesAndNewlines)
            return t.isEmpty ? nil : anonymizeTag(prefix: "h", raw: t)
        } ?? "none"

        lock.lock()
        let allConvs = Array(conversationsByKey.values)
        let hostConvs = allConvs.filter { $0.hostId == targetHost }
        let allActive = recordsByKey.values.filter { $0.state.isActiveOnUi }
        let hostActive = allActive.filter { $0.identity.hostId == targetHost }
        let recentEvents = Array(events.suffix(16))
        let discovered = discoveredTotal
        let resolved = resolvedTotal
        let dupes = suppressedDuplicates
        let guards = overwrittenGuardHits
        let sched = catchUpScheduled
        let succ = catchUpSucceeded
        let fail = catchUpFailed
        lock.unlock()

        let runningCount = hostConvs.filter { $0.summaryStatus == .inProgress || $0.summaryStatus == .pending }.count
        let bgRunningCount = hostConvs.filter(\.isBackgroundWorking).count
        let staleRunningCount = hostConvs.filter { conv in
            let isRunning = conv.summaryStatus == .inProgress || conv.summaryStatus == .pending
            let age = conv.lastStepVerifiedAt.map { max(0, ts.timeIntervalSince($0)) } ?? .infinity
            return isRunning && age > runningPriorityVerifyStaleSeconds
        }.count
        let pendingCatchUpCount = hostConvs.filter { $0.catchUpState == .queued || $0.catchUpState == .failed }.count

        var lines: [String] = []
        lines.append("Host Sync Health:")
        lines.append("  host=\(hostTag) gen=\(health.connectionGeneration) transport=\(health.transportState.rawValue) sync=\(health.syncState.rawValue)")
        lines.append("  selected=\(selectedHostId == targetHost) streamTarget=\(streamTag) streamHealthy=\(health.streamHealthy)")
        lines.append(
            "  lastRpcSuccess=\(formatAge(health.lastTargetRpcSuccessAt, now: ts)) "
                + "lastStreamFrame=\(formatAge(health.lastStreamFrameAt, now: ts)) "
                + "lastSummaryVerified=\(formatAge(health.lastSummaryVerifiedAt, now: ts)) "
                + "lastApprovalVerified=\(formatAge(health.lastApprovalVerifiedAt, now: ts))"
        )
        lines.append(
            "  running=\(runningCount) bg=\(bgRunningCount) waiting=\(hostActive.count) staleRunning=\(staleRunningCount) "
                + "pendingCatchUp=\(pendingCatchUpCount) failures=\(health.consecutiveSyncFailures) authInvalid=\(health.authInvalidated)"
        )
        if selectedHostId?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true {
            let peerHostIds = Array(
                Set(hostHealthTracker.allSnapshots().keys)
                    .union(allConvs.map(\.hostId))
                    .filter { !$0.isEmpty && $0 != targetHost && $0 != "cloud" && $0 != "default-host" }
            ).sorted().prefix(3)
            for peerHostId in peerHostIds {
                let peerHealth = hostHealthTracker.snapshot(hostId: peerHostId)
                let peerTag = anonymizeTag(prefix: "h", raw: peerHostId)
                let peerConvs = allConvs.filter { $0.hostId == peerHostId }
                let peerRunning = peerConvs.filter { $0.summaryStatus == .inProgress || $0.summaryStatus == .pending }.count
                let peerBg = peerConvs.filter(\.isBackgroundWorking).count
                let peerWaiting = allActive.filter { $0.identity.hostId == peerHostId }.count
                lines.append(
                    "  [peer] host=\(peerTag) transport=\(peerHealth.transportState.rawValue) sync=\(peerHealth.syncState.rawValue) "
                        + "streamHealthy=\(peerHealth.streamHealthy) lastStreamFrame=\(formatAge(peerHealth.lastStreamFrameAt, now: ts)) "
                        + "lastSummaryVerified=\(formatAge(peerHealth.lastSummaryVerifiedAt, now: ts)) "
                        + "running=\(peerRunning) bg=\(peerBg) waiting=\(peerWaiting)"
                )
            }
        }

        let staleApprovals = allActive.filter(\.isStaleUnverified).count
        let oldestUnverified = allActive.map(\.lastVerifiedAt).min()
        lines.append("Approval Sync:")
        lines.append(
            "  discovered=\(discovered) pending=\(allActive.count) resolved=\(resolved) "
                + "stale=\(staleApprovals) suppressedDuplicates=\(dupes) guardHits=\(guards)"
        )
        lines.append(
            "  catchUpScheduled=\(sched) catchUpSucceeded=\(succ) catchUpFailed=\(fail) "
                + "oldestUnverified=\(formatAge(oldestUnverified, now: ts))"
        )

        let interestingConvs = hostConvs.filter {
            $0.summaryStatus == .inProgress || $0.summaryStatus == .pending || $0.summaryStatus == .waiting
                || $0.summaryStatus == .blocked || $0.pendingWaitingCount > 0
                || $0.catchUpState == .queued || $0.catchUpState == .failed
        }.prefix(8)
        if !interestingConvs.isEmpty {
            lines.append("Conversation Sync (\(interestingConvs.count)):")
            for conv in interestingConvs {
                let cidTag = anonymizeTag(prefix: "c", raw: conv.cascadeId)
                let ranges = conv.coveredRanges.map { "\($0.lowerBound)..\($0.upperBound)" }.joined(separator: ",")
                let retryIn = conv.nextRetryAt.map { "\(Int(max(0, $0.timeIntervalSince(ts))))s" } ?? "none"
                lines.append(
                    "  cid=\(cidTag) host=\(hostTag) status=\(conv.summaryStatus.rawValue) "
                        + "steps=\(conv.summaryStepCount) localMax=\(conv.latestLocalStepIndex) ranges=[\(ranges.isEmpty ? "none" : ranges)] "
                        + "waiting=\(conv.pendingWaitingCount) stepVer=\(formatAge(conv.lastStepVerifiedAt, now: ts)) "
                        + "apprVer=\(formatAge(conv.lastApprovalVerifiedAt, now: ts)) "
                        + "catchUp=\(conv.catchUpState.rawValue) qWait=\(conv.lastQueueWaitMs)ms "
                        + "lastFail=\(conv.lastFailure ?? "none") nextRetry=\(retryIn) home=\(conv.homePresentation)"
                )
            }
        }

        if !recentEvents.isEmpty {
            lines.append("Approval Lifecycle (\(recentEvents.count)):")
            for ev in recentEvents {
                let ageSec = Int(max(0, ts.timeIntervalSince(ev.timestamp)))
                let stepPart = ev.stepIndex.map { " step=\($0)" } ?? ""
                let reasonPart = ev.reason.map { " reason=\($0)" } ?? ""
                lines.append("  [-\(ageSec)s] \(ev.stage) host=\(ev.hostTag) cid=\(ev.cidTag)\(stepPart) gen=\(ev.generation) src=\(ev.source) out=\(ev.outcome)\(reasonPart)")
            }
        }

        let anomalies = detectAnomalies(
            selectedHostId: selectedHostId,
            activeHostId: activeHostId,
            resolvedHostId: resolvedHostId,
            streamHostId: streamHostId,
            hostHealth: health,
            now: ts
        )
        let anomalyText = anomalies.isEmpty ? "none" : anomalies.map(\.rawValue).joined(separator: ",")
        lines.append("Detected Sync Anomalies: \(anomalyText)")
        return lines
    }

    public func computeBoundedDeltaRange(localExtent: Int, serverStepCount: Int) -> (startIndex: Int, count: Int) {
        let safeServer = max(0, serverStepCount)
        let safeLocal = max(0, localExtent)
        if safeServer == 0 {
            return (0, min(maxBoundedCatchUpSteps, Self.defaultUnknownTotalTailSteps))
        }
        let overlapStart = max(0, safeLocal - Self.deltaOverlapSteps)
        let missing = safeServer - overlapStart
        if safeLocal > 0 && missing >= 1 && missing <= maxBoundedCatchUpSteps {
            return (overlapStart, missing)
        }
        let count = min(maxBoundedCatchUpSteps, safeServer)
        let start = max(0, safeServer - count)
        return (start, count)
    }

    private func adaptiveBackoffSeconds(_ consecutiveFailures: Int, saltKey: String) -> TimeInterval {
        let base: TimeInterval
        switch consecutiveFailures {
        case 1: base = 15
        case 2: base = 30
        default: base = 60
        }
        let hash = saltKey.utf8.reduce(UInt32(2166136261)) { ($0 ^ UInt32($1)) &* 16777619 }
        let jitter = TimeInterval(hash % 3_000) / 1_000.0
        return base + jitter
    }

    private func recordLifecycleEventLocked(
        stage: String,
        hostId: String?,
        cascadeId: String?,
        stepIndex: Int?,
        generation: Int64,
        source: String,
        outcome: String,
        reason: String?,
        now: Date
    ) {
        let ev = ApprovalLifecycleEvent(
            timestamp: now,
            stage: stage,
            hostTag: anonymizeTag(prefix: "h", raw: hostId),
            cidTag: cascadeId.map { anonymizeTag(prefix: "c", raw: $0) } ?? "c#none",
            stepIndex: stepIndex,
            generation: generation,
            source: source,
            outcome: outcome,
            reason: reason.map { String($0.prefix(64)) }
        )
        events.append(ev)
        if events.count > Self.maxLifecycleEvents {
            events.removeFirst(events.count - Self.maxLifecycleEvents)
        }
    }

    private func buildIdentity(
        accountId: String,
        hostId: String,
        cascadeId: String,
        step: CascadeStep,
        trajectoryRevision: String?
    ) -> ApprovalIdentity {
        ApprovalIdentity(
            accountId: accountId,
            hostId: normalizeHost(hostId),
            cascadeId: cascadeId.trimmingCharacters(in: .whitespacesAndNewlines),
            stepIndex: step.stepIndex,
            interactionKey: step.waitingInteractionKey,
            trajectoryRevision: trajectoryRevision ?? step.sourceTrajectoryId,
            isSubagent: step.isSubagentWaitingStep,
            subagentCascadeId: step.sourceCascadeId.flatMap { $0.isEmpty || $0 == cascadeId ? nil : $0 }
        )
    }

    private func extractApprovalTitle(_ step: CascadeStep) -> String? {
        let req = step.effectiveRequestedInteraction
        if let cmd = req?.runCommand?.proposedCommandLine, !cmd.isEmpty { return cmd }
        if let q = req?.askQuestion?.question, !q.isEmpty { return q }
        if let perm = req?.permission {
            if let desc = perm.actionDescription, !desc.isEmpty { return desc }
            return "\(perm.action)(\(perm.target))"
        }
        if let fp = req?.filePermission?.absolutePathUri, !fp.isEmpty { return fp }
        if let mcp = req?.mcpToolName, !mcp.isEmpty { return mcp }
        if let raw = req?.rawSummary, !raw.isEmpty { return raw }
        if let cmdLine = step.runCommand?.commandLine, !cmdLine.isEmpty { return cmdLine }
        return nil
    }

    private func extractCommandPreview(_ step: CascadeStep) -> String? {
        if let cmd = step.effectiveRequestedInteraction?.runCommand?.proposedCommandLine, !cmd.isEmpty { return cmd }
        if let cmd = step.runCommand?.proposedCommandLine, !cmd.isEmpty { return cmd }
        if let cmd = step.runCommand?.commandLine, !cmd.isEmpty { return cmd }
        return nil
    }

    private func mergeRanges(_ existing: [ClosedRange<Int>], incoming: ClosedRange<Int>) -> [ClosedRange<Int>] {
        let sorted = (existing + [incoming]).sorted { $0.lowerBound < $1.lowerBound }
        guard var current = sorted.first else { return [] }
        var merged: [ClosedRange<Int>] = []
        for next in sorted.dropFirst() {
            if next.lowerBound <= current.upperBound + 1 {
                current = current.lowerBound...max(current.upperBound, next.upperBound)
            } else {
                merged.append(current)
                current = next
            }
        }
        merged.append(current)
        return Array(merged.suffix(8))
    }

    private func belongsToHost(_ summary: CascadeSummary, _ hostId: String) -> Bool {
        if hostId == "cloud" { return summary.isCloud }
        if summary.isCloud { return false }
        let origin = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return origin.isEmpty || origin == hostId
    }

    private func matchesCascade(_ a: String, _ b: String) -> Bool {
        a == b || AntigravityCloudDetector.matchesCascadeIdentifier(a, b)
    }

    private func normalizeHost(_ hostId: String) -> String {
        let trimmed = hostId.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "default-host" : trimmed
    }

    private func conversationKey(_ hostId: String, _ cascadeId: String) -> String {
        "\(normalizeHost(hostId))|\(cascadeId.trimmingCharacters(in: .whitespacesAndNewlines))"
    }

    private func anonymizeTag(prefix: String, raw: String?) -> String {
        let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !trimmed.isEmpty else { return "\(prefix)#00000000" }
        var hash: UInt32 = 2166136261
        for byte in trimmed.utf8 {
            hash ^= UInt32(byte)
            hash = hash &* 16777619
        }
        return String(format: "%@#%08x", prefix, hash)
    }

    private func formatAge(_ date: Date?, now: Date) -> String {
        guard let date else { return "never" }
        return "\(Int(max(0, now.timeIntervalSince(date))))s"
    }
}
