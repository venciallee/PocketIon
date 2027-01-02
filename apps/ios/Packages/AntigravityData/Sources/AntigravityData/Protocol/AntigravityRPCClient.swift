import Foundation
#if canImport(os)
import os
#endif

/// Explicit knowledge state for a conversation's remote total step count.
/// Distinguishes unknown/missing summary (`.unknown`) from an authoritatively empty
/// conversation (`.explicitlyEmpty`) and a known positive total (`.known`).
public enum StepTotalKnowledge: String, Sendable, Equatable {
    case unknown = "unknown"
    case explicitlyEmpty = "explicitly-empty"
    case known = "known"
}

/// Explicit caller read intent attached to trajectory/stream reads so diagnostics never
/// misclassify open, refresh, preload, or live-stream requests from step offset sign.
public enum DiagnosticReadIntent: String, Sendable, Equatable {
    case open = "open"
    case pageEarlier = "page-earlier"
    case refresh = "refresh"
    case liveStream = "live-stream"
    case preload = "preload"
    case fullHistory = "full-history"
}

/// Anonymized target-selection decision record proving strict session/host ownership.
public struct TargetSelectionTraceRecord: Sendable, Equatable {
    public let timestampEpochMs: Int64
    public let originalTarget: String
    public let pinnedTarget: String
    public let finalTarget: String
    public let selectionReason: String
    public let isWrite: Bool
    public let conversationTag: String?

    public init(
        timestampEpochMs: Int64,
        originalTarget: String,
        pinnedTarget: String,
        finalTarget: String,
        selectionReason: String,
        isWrite: Bool = false,
        conversationTag: String? = nil
    ) {
        self.timestampEpochMs = timestampEpochMs
        self.originalTarget = originalTarget
        self.pinnedTarget = pinnedTarget
        self.finalTarget = finalTarget
        self.selectionReason = selectionReason
        self.isWrite = isWrite
        self.conversationTag = conversationTag
    }
}

/// Immutable read-path accounting snapshot matching KMP `OperationDiagnosticCounters`.
public struct RPCOperationReadCounters: Sendable, Equatable {
    public var unboundedAttemptCount: Int = 0
    public var fullResponseCount: Int = 0
    public var boundedReadCount: Int = 0
    public var rejectedCount: Int = 0
    public var cancelledCount: Int = 0

    public init(
        unboundedAttemptCount: Int = 0,
        fullResponseCount: Int = 0,
        boundedReadCount: Int = 0,
        rejectedCount: Int = 0,
        cancelledCount: Int = 0
    ) {
        self.unboundedAttemptCount = unboundedAttemptCount
        self.fullResponseCount = fullResponseCount
        self.boundedReadCount = boundedReadCount
        self.rejectedCount = rejectedCount
        self.cancelledCount = cancelledCount
    }
}

/// Strict cascade-to-host ownership pin preserving `(account, channel, stableHostIdentity, cascadeOwnership)`.
internal struct CascadeHostPin: Sendable, Equatable {
    let cascadeId: String
    let accountContext: String
    let channel: RemoteConnectionChannel
    let instanceUuid: String
    let stableHostIdentity: String?
    let ownershipVerifiedAt: Date
}

/// Pure Swift 6 Connect-RPC & Google Cloud Relay client for `exa.language_server_pb.LanguageServerService`.
///
/// Connects either to:
/// 1. Official Antigravity Remote Control Relay (`https://antigravity.google.com/r/<instance-id>` via `devtools_jetski_boq_api_proto.ApiService`)
/// 2. Direct LAN / Tailscale `language_server` or Mac Companion Bridge (`https://<host>:<port>`) with `x-codeium-csrf-token`
public actor AntigravityRPCClient {
    public static let servicePrefix = "/exa.language_server_pb.LanguageServerService"
    public static let clientAppVersion = "2.33.0"

    #if canImport(os)
    private static let stepSyncLogger = Logger(
        subsystem: "com.thousandtimes.pocketion",
        category: "CloudRelay"
    )
    #endif

    private final class ProtocolDiagnosticTraceBuffer: @unchecked Sendable {
        private let lock = NSLock()
        private var entries: [(Date, String)] = []
        private let capacity = 40

        func append(_ message: String) {
            let clean = String(
                message
                    .replacingOccurrences(of: "\n", with: " ")
                    .replacingOccurrences(of: "\r", with: " ")
                    .prefix(180)
            )
            let now = Date()
            lock.lock()
            entries.append((now, clean))
            if entries.count > capacity {
                entries.removeFirst(entries.count - capacity)
            }
            lock.unlock()
        }

        func snapshot(now: Date = Date()) -> [String] {
            lock.lock()
            let copy = entries
            lock.unlock()
            return copy.reversed().map { (ts, msg) in
                let ageSec = max(0, Int(now.timeIntervalSince(ts)))
                return "[-\(ageSec)s] \(msg)"
            }
        }
    }

    nonisolated private static let recentDiagnosticsBuffer = ProtocolDiagnosticTraceBuffer()

    nonisolated public static func recentProtocolDiagnosticsSnapshot(now: Date = Date()) -> [String] {
        recentDiagnosticsBuffer.snapshot(now: now)
    }

    nonisolated internal static func logStepSyncDiagnostic(_ message: String) {
        recentDiagnosticsBuffer.append(message)
        #if canImport(os)
        stepSyncLogger.notice("\(message, privacy: .public)")
        #endif
        print("[CloudRelay] \(message)")
    }

    internal static let explicitUserInteractiveWriteMethods: Set<String> = [
        "HandleCascadeUserInteraction",
        "SendUserCascadeMessage",
        "StartCascade",
        "CancelCascadeInvocation",
    ]

    internal let channel: RemoteConnectionChannel
    internal let initialHostName: String
    internal let endpointURL: URL
    internal let relayOriginURL: URL
    internal let csrfToken: String?
    internal var sessionCookie: String?
    internal let onSetCookieReceived: (@Sendable (String, [String]) async -> Void)?
    internal let onSilentSessionRenew: (@Sendable (String, String) async -> CloudRelaySilentRenewalOutcome?)?
    internal var inFlightSilentRenewalTask: Task<Bool, Never>? = nil
    internal var lastSilentRenewalAttemptAt: Date = .distantPast
    internal var lastCookieFreshAt: Date = Date()
    internal var earliestCookieExpiryAt: Date? = nil
    internal var silentRenewalCooldownSeconds: TimeInterval = 60.0
    internal let explicitAuthUser: String?
    internal var authUser: String
    internal var targetInstanceIdentifier: String
    internal var resolvedInstanceUuid: String?
    internal var relayApiKey: String?
    internal var discoveredRelayApiKeyCandidates: [String] = []
    internal var rejectedRelayApiKeys: Set<String> = []
    internal var hasAttemptedApiKeyDiscovery: Bool = false
    internal var didRunOriginApiKeyDiscovery: Bool = false
    internal var didForceRefreshInvalidApiKey: Bool = false
    internal var inFlightApiKeyDiscoveryTask: Task<[String], Never>? = nil
    internal var inFlightApiKeyDiscoveryWaiters: Set<UUID> = []
    internal var inFlightSilentRenewalWaiters: Set<UUID> = []
    internal var apiKeyDiscoveryTimeoutSeconds: TimeInterval = 14.0
    internal var handshakeBudgetSeconds: TimeInterval = 24.0
    internal var activeHandshakeDeadline: Date? = nil
    internal var suppressSilentRenewalForHandshake: Bool = false
    internal var preferredCloudInstanceUuid: String? = nil
    internal static let endToEndFreshnessWindowSeconds: TimeInterval = 120.0
    internal var endToEndFreshnessWindowOverrideSeconds: TimeInterval = AntigravityRPCClient.endToEndFreshnessWindowSeconds
    internal static let livenessProbeTimeoutSeconds: TimeInterval = 10.0
    internal static let transientProbeOfflineThreshold: Int = 2
    internal static let explicitVerifyRetryDelayNanoseconds: UInt64 = 1_000_000_000
    internal static let deadInstanceCooldownScheduleSeconds: [TimeInterval] = [4.0, 10.0, 25.0]
    internal static let deadInstanceCooldownSeconds: TimeInterval = 4.0
    internal static let deadStrikeCoalesceWindowSeconds: TimeInterval = 3.0
    internal static let timedOutInstanceCooldownSeconds: TimeInterval = 10.0
    internal var transientTunnelRetryDelayNanoseconds: UInt64 = 1_600_000_000
    internal var postWakeSettleDelayNanoseconds: UInt64 = 250_000_000
    internal var cachedRelayInstances: [RelayInstanceInfo] = []
    internal var lastEndToEndVerifiedAtByUuid: [String: Date] = [:]
    internal var lastDirectCloudVerifiedAt: Date? = nil
    internal struct ReadDirWorkspaceFileCacheEntry: Sendable {
        let items: [WorkspaceFileSearchItem]
        let fetchedAt: Date
    }
    internal var readDirWorkspaceFileCache: [String: ReadDirWorkspaceFileCacheEntry] = [:]
    internal var readDirDirectoryCache: [String: ReadDirWorkspaceFileCacheEntry] = [:]
    internal var searchFilesTimeoutCooldownByWorkspaceKey: [String: Date] = [:]
    internal var consecutiveTransientProbeFailuresByUuid: [String: Int] = [:]
    internal var deadInstanceUntilByUuid: [String: Date] = [:]
    internal var deadInstanceStrikesByUuid: [String: Int] = [:]
    internal var lastDeadStrikeAtByUuid: [String: Date] = [:]
    internal var deadInstanceObservedUpdatedAtByUuid: [String: Date] = [:]
    internal var timedOutInstanceUntilByUuid: [String: Date] = [:]
    internal var targetHostName: String = ""
    internal var cachedCloudProjectsById: [String: ProjectWorkspace] = [:]
    internal var cachedLocalProjectNameById: [String: String] = [:]
    internal var cachedLocalProjectIdByName: [String: String] = [:]
    internal var cachedLocalProjectIdByHostAndUri: [String: String] = [:]
    internal var cachedLocalProjectIdByHostAndName: [String: String] = [:]
    internal var observedLocalProjectUpdatedAtByHostAndUri: [String: Date] = [:]
    internal var lastLocalProjectFetchAtByHost: [String: Date] = [:]
    internal var lastLocalProjectBudgetAttemptAtByHost: [String: Date] = [:]
    internal var lastLocalProjectFetchAt: Date? = nil
    internal var wokenInstanceCascadeKeys: Set<String> = []
    internal var pinnedInstanceByCascadeId: [String: CascadeHostPin] = [:]
    internal var operationReadCounters: RPCOperationReadCounters = RPCOperationReadCounters()
    internal var targetSelectionTraceRecords: [TargetSelectionTraceRecord] = []
    internal var monotonicClockMs: @Sendable () -> Int64 = {
        Int64(ProcessInfo.processInfo.systemUptime * 1000.0)
    }
    internal var lightweightProbeBudgetSeconds: TimeInterval = 5.0
    internal var explicitProbeBudgetSeconds: TimeInterval = 8.0
    internal var probePeerFastJoinCapSeconds: TimeInterval = 0.25
    internal var boundedPageTotalBudgetSeconds: TimeInterval = 10.0
    internal var boundedPageSingleAttemptCapSeconds: TimeInterval = 6.0
    internal var minBoundedPageShrinkBudgetSeconds: TimeInterval = 1.5
    internal var minShrunkBoundedPageSteps: Int = 8
    internal var onProbeActiveHostResolved: (@Sendable (HostReachabilityProbeResult) async -> Void)? = nil
    internal var cachedValidUpstreamModels: Set<String>?
    internal var cachedDefaultUpstreamModel: String?
    internal var cachedDesktopModelsById: [String: CascadeModelConfig] = [:]
    internal var cachedCloudValidUpstreamModels: Set<String> = []
    internal var cachedCloudDefaultUpstreamModel: String? = nil
    internal var cachedCloudGroupedModels: [CascadeModelConfig] = []
    internal var cachedCloudModelsFetchedAt: Date? = nil
    internal var capabilityProfilesByHost: [String: HostCapabilityProfile] = [:]
    internal var repairedStepCache: [String: CascadeStep] = [:]
    internal var repairedStepCacheOrder: [String] = []
    internal var attemptedRepairStepKeys: Set<String> = []
    internal var learnedWireStepTypeByHost: [String: CortexStepType] = [:]
    internal var learnedHousekeepingWireKeys: Set<String> = []
    internal var stepOffsetIgnoredHosts: Set<String> = []

    internal func markDirectCloudVerified(now: Date = Date()) {
        lastDirectCloudVerifiedAt = now
        observedDirectCloudAccountUnavailable = false
    }

    internal func invalidateDirectCloudVerification() {
        lastDirectCloudVerifiedAt = nil
    }

    internal func isDirectCloudRecentlyVerified(now: Date = Date()) -> Bool {
        guard let last = lastDirectCloudVerifiedAt else { return false }
        let age = now.timeIntervalSince(last)
        return age >= 0 && age <= Self.endToEndFreshnessWindowSeconds
    }

    public func currentSessionCookieHeader() -> String? {
        sessionCookie
    }

    public func lastCookieFreshDate() -> Date {
        lastCookieFreshAt
    }

    public func earliestCookieExpiryDate() -> Date? {
        earliestCookieExpiryAt
    }

    @discardableResult
    public func applyRenewedSession(
        cookieHeader: String,
        relayApiKey: String? = nil,
        authUser: String? = nil,
        earliestCookieExpiresAtEpochMs: Int64? = nil
    ) -> Bool {
        guard channel == .cloudRelay else { return false }
        let sanitized = SAPISIDHashGenerator.sanitizeGoogleRelayCookieHeader(cookieHeader)
        guard SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(sanitized) else { return false }
        let now = Date()
        sessionCookie = sanitized
        lastCookieFreshAt = now
        if let expMs = earliestCookieExpiresAtEpochMs {
            let expDate = Date(timeIntervalSince1970: Double(expMs) / 1000.0)
            if expDate > now {
                earliestCookieExpiryAt = expDate
            }
        } else if let existing = earliestCookieExpiryAt, existing <= now.addingTimeInterval(3600) {
            earliestCookieExpiryAt = nil
        }
        handshakeDiagBox.updateCookieSummary(sanitized)
        if let key = relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines),
           !key.isEmpty,
           !rejectedRelayApiKeys.contains(key) {
            self.relayApiKey = key
            handshakeDiagBox.setKeySource("renewed(len=\(key.count))")
        }
        if explicitAuthUser == nil,
           let user = authUser?.trimmingCharacters(in: .whitespacesAndNewlines),
           !user.isEmpty {
            self.authUser = user
        }
        directOnePlatformCloudUnsupported = false
        return true
    }

    public func setSuppressSilentRenewalDuringHandshake(_ suppress: Bool) {
        suppressSilentRenewalForHandshake = suppress
    }

    internal func setHandshakeBudgetSeconds(_ seconds: TimeInterval) {
        handshakeBudgetSeconds = max(0.5, seconds)
    }

    internal func hasHandshakeBudgetAtLeast(_ minSeconds: TimeInterval) -> Bool {
        guard let deadline = activeHandshakeDeadline else { return true }
        return deadline.timeIntervalSinceNow >= minSeconds
    }

    internal func remainingHandshakeBudget(min minSeconds: TimeInterval, max maxSeconds: TimeInterval) -> TimeInterval {
        let safeMax = Swift.max(0.05, maxSeconds)
        let safeMin = Swift.min(Swift.max(0.05, minSeconds), safeMax)
        guard let deadline = activeHandshakeDeadline else { return safeMax }
        let remaining = deadline.timeIntervalSinceNow
        return Swift.min(safeMax, Swift.max(safeMin, remaining))
    }

    private func cancelSilentRenewalWaiter(_ waiterId: UUID, task: Task<Bool, Never>) {
        inFlightSilentRenewalWaiters.remove(waiterId)
        if inFlightSilentRenewalWaiters.isEmpty && inFlightSilentRenewalTask == task {
            task.cancel()
        }
    }

    private func cancelApiKeyDiscoveryWaiter(_ waiterId: UUID, task: Task<[String], Never>) {
        inFlightApiKeyDiscoveryWaiters.remove(waiterId)
        if inFlightApiKeyDiscoveryWaiters.isEmpty && inFlightApiKeyDiscoveryTask == task {
            task.cancel()
        }
    }

    internal func attemptSilentSessionRenewal(
        reason: String,
        force: Bool = false,
        allowDuringFreshHandshake: Bool = false
    ) async -> Bool {
        guard channel == .cloudRelay, let renewer = onSilentSessionRenew else { return false }
        if !force && !allowDuringFreshHandshake && suppressSilentRenewalForHandshake {
            handshakeDiagBox.record("silentRenew:skipFresh")
            return false
        }
        if !force && activeHandshakeDeadline != nil && !hasHandshakeBudgetAtLeast(4.0) {
            handshakeDiagBox.record("silentRenew:skipBudget")
            return false
        }
        if let existing = inFlightSilentRenewalTask {
            let waiterId = UUID()
            inFlightSilentRenewalWaiters.insert(waiterId)
            let ok = await withTaskCancellationHandler {
                await existing.value
            } onCancel: {
                Task { [weak self] in
                    await self?.cancelSilentRenewalWaiter(waiterId, task: existing)
                }
            }
            inFlightSilentRenewalWaiters.remove(waiterId)
            return ok
        }
        let now = Date()
        if !force && now.timeIntervalSince(lastSilentRenewalAttemptAt) < silentRenewalCooldownSeconds {
            return false
        }
        lastSilentRenewalAttemptAt = now
        let originString = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
        handshakeDiagBox.record("silentRenew:\(reason)")
        let task = Task<Bool, Never> {
            guard !Task.isCancelled else { return false }
            guard let outcome = await renewer(originString, reason) else {
                return false
            }
            guard !Task.isCancelled else { return false }
            guard !outcome.requiresInteractiveSignIn,
                  let freshCookie = outcome.cookieHeader,
                  !freshCookie.isEmpty else {
                return false
            }
            return self.applyRenewedSession(
                cookieHeader: freshCookie,
                relayApiKey: outcome.relayApiKey,
                authUser: outcome.authUser,
                earliestCookieExpiresAtEpochMs: outcome.earliestCookieExpiresAtEpochMs
            )
        }
        inFlightSilentRenewalTask = task
        let waiterId = UUID()
        inFlightSilentRenewalWaiters.insert(waiterId)
        let ok = await withTaskCancellationHandler {
            await task.value
        } onCancel: {
            Task { [weak self] in
                await self?.cancelSilentRenewalWaiter(waiterId, task: task)
            }
        }
        inFlightSilentRenewalWaiters.remove(waiterId)
        if inFlightSilentRenewalTask == task {
            inFlightSilentRenewalTask = nil
        }
        handshakeDiagBox.record("silentRenew:\(ok ? "ok" : "fail")")
        return ok
    }

    internal func recordResponseSetCookies(from http: HTTPURLResponse, originURL: URL) async {
        guard channel == .cloudRelay else { return }
        let setCookies = SAPISIDHashGenerator.extractSetCookieHeaders(from: http, for: originURL)
        guard !setCookies.isEmpty else { return }
        let now = Date()
        let nowMs = Int64(now.timeIntervalSince1970 * 1000)
        let observedExpiryMs = SAPISIDHashGenerator.earliestAuthCookieExpiryEpochMs(from: setCookies, nowEpochMs: nowMs)
        let previous = sessionCookie ?? ""
        let updated = SAPISIDHashGenerator.applySetCookieHeaders(
            currentCookieHeader: previous,
            setCookieHeaders: setCookies
        )
        if !updated.isEmpty {
            sessionCookie = updated
            handshakeDiagBox.updateCookieSummary(updated)
            let rotatedPsidts = setCookies.contains { raw in
                let name = raw.split(separator: "=", maxSplits: 1).first
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
                return name == "__Secure-1PSIDTS" || name == "__Secure-3PSIDTS"
            }
            if rotatedPsidts && updated != previous {
                lastCookieFreshAt = now
            }
        }
        if let observedExpiryMs {
            let expDate = Date(timeIntervalSince1970: Double(observedExpiryMs) / 1000.0)
            if let existing = earliestCookieExpiryAt, existing > now {
                earliestCookieExpiryAt = min(existing, expDate)
            } else {
                earliestCookieExpiryAt = expDate
            }
        }
        await onSetCookieReceived?(originURL.absoluteString, setCookies)
    }

    internal func deadCooldownDurationSeconds(forStrike strikeCount: Int) -> TimeInterval {
        let idx = max(0, min(strikeCount - 1, Self.deadInstanceCooldownScheduleSeconds.count - 1))
        return Self.deadInstanceCooldownScheduleSeconds[idx]
    }

    internal func markRelayInstanceDead(_ uuid: String, reasonIsUnregistered: Bool) {
        let clean = uuid.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        let now = Date()
        if reasonIsUnregistered {
            lastEndToEndVerifiedAtByUuid.removeValue(forKey: clean)
            consecutiveTransientProbeFailuresByUuid.removeValue(forKey: clean)
            let withinBurstWindow: Bool = {
                guard let prevAt = lastDeadStrikeAtByUuid[clean] else { return false }
                let elapsed = now.timeIntervalSince(prevAt)
                return elapsed >= 0 && elapsed < Self.deadStrikeCoalesceWindowSeconds
            }()
            if !withinBurstWindow || deadInstanceStrikesByUuid[clean] == nil {
                let nextStrike = (deadInstanceStrikesByUuid[clean] ?? 0) + 1
                deadInstanceStrikesByUuid[clean] = nextStrike
                lastDeadStrikeAtByUuid[clean] = now
                deadInstanceUntilByUuid[clean] = now.addingTimeInterval(deadCooldownDurationSeconds(forStrike: nextStrike))
            }
            if let ts = cachedRelayInstances.first(where: { $0.uuid == clean })?.updatedAt {
                deadInstanceObservedUpdatedAtByUuid[clean] = ts
            }
            timedOutInstanceUntilByUuid.removeValue(forKey: clean)
            cachedRelayInstances = cachedRelayInstances.map { inst in
                inst.uuid == clean ? inst.withStatus(.disconnected) : inst
            }
        } else {
            let failures = (consecutiveTransientProbeFailuresByUuid[clean] ?? 0) + 1
            consecutiveTransientProbeFailuresByUuid[clean] = failures
            if failures >= Self.transientProbeOfflineThreshold {
                lastEndToEndVerifiedAtByUuid.removeValue(forKey: clean)
                timedOutInstanceUntilByUuid[clean] = now.addingTimeInterval(Self.timedOutInstanceCooldownSeconds)
            }
        }
        Self.logStepSyncDiagnostic("RelayHealth markDead target=\(String(clean.prefix(8))) unregistered=\(reasonIsUnregistered)")
    }

    internal func invalidateRelayInstanceVerification(_ uuid: String) {
        let clean = uuid.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        lastEndToEndVerifiedAtByUuid.removeValue(forKey: clean)
    }

    internal func clearRelayInstanceHealthCooldown(_ uuid: String) {
        let clean = uuid.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        deadInstanceUntilByUuid.removeValue(forKey: clean)
        deadInstanceStrikesByUuid.removeValue(forKey: clean)
        lastDeadStrikeAtByUuid.removeValue(forKey: clean)
        deadInstanceObservedUpdatedAtByUuid.removeValue(forKey: clean)
        timedOutInstanceUntilByUuid.removeValue(forKey: clean)
        consecutiveTransientProbeFailuresByUuid.removeValue(forKey: clean)
        lastEndToEndVerifiedAtByUuid[clean] = Date()
        if cachedRelayInstances.contains(where: { $0.uuid == clean && !$0.status.isReachable }) {
            cachedRelayInstances = cachedRelayInstances.map { inst in
                inst.uuid == clean ? inst.withStatus(.connected) : inst
            }
        }
    }

    internal func isRelayInstanceInDeadCooldown(_ uuid: String, now: Date = Date()) -> Bool {
        guard let until = deadInstanceUntilByUuid[uuid] else { return false }
        if now < until { return true }
        deadInstanceUntilByUuid.removeValue(forKey: uuid)
        return false
    }

    internal func isRelayInstanceInTimeoutCooldown(_ uuid: String, now: Date = Date()) -> Bool {
        guard let until = timedOutInstanceUntilByUuid[uuid] else { return false }
        if now < until { return true }
        timedOutInstanceUntilByUuid.removeValue(forKey: uuid)
        return false
    }

    internal func applyHealthCooldowns(
        to instances: [RelayInstanceInfo],
        respectDeadCooldown: Bool = true
    ) -> [RelayInstanceInfo] {
        guard respectDeadCooldown else { return instances }
        let now = Date()
        return instances.map { inst in
            if isRelayInstanceInDeadCooldown(inst.uuid, now: now) {
                if inst.status.isReachable,
                   let observed = deadInstanceObservedUpdatedAtByUuid[inst.uuid],
                   let incoming = inst.updatedAt,
                   incoming > observed {
                    deadInstanceUntilByUuid.removeValue(forKey: inst.uuid)
                    deadInstanceStrikesByUuid.removeValue(forKey: inst.uuid)
                    lastDeadStrikeAtByUuid.removeValue(forKey: inst.uuid)
                    deadInstanceObservedUpdatedAtByUuid.removeValue(forKey: inst.uuid)
                    return inst
                }
                return inst.withStatus(.disconnected)
            }
            return inst
        }
    }

    internal enum RelayLivenessOutcome: Sendable, Equatable {
        case alive
        case definitelyOffline
        case transientFailure
    }

    internal enum CloudTrajectoryBackendField: String, Sendable {
        case backend = "backend"
        case backendType = "backendType"
        case none = ""

        var jsonKey: String? {
            rawValue.isEmpty ? nil : rawValue
        }
    }

    /// Controls whether Antigravity Cloud conversations and Cloud sync are allowed to fall back to a
    /// Desktop `ProxyCommand` Relay host. Disabled (`false`) by default: Cloud conversations stay strictly
    /// on 1-hop Direct OnePlatform (`aicode.clients6.google.com`) with 3x exponential-backoff retries unless
    /// a user explicitly selects Desktop Relay in the future (or when running against a `127.0.0.1` loopback mock).
    public var allowCloudDesktopRelayFallback: Bool = false
    internal var directCloudRetryBaseDelayMs: UInt64 = 500
    internal var directCloudEnsureEnvPollIntervalMs: UInt64 = 1_000
    internal var directCloudEnsureEnvMaxWaitMs: UInt64 = 120_000
    internal var hasCustomURLSessionOverride: Bool = false

    public func setAllowCloudDesktopRelayFallback(_ allow: Bool) {
        self.allowCloudDesktopRelayFallback = allow
    }

    internal func setDirectCloudRetryBaseDelayMs(_ ms: UInt64) {
        self.directCloudRetryBaseDelayMs = ms
    }

    internal func setDirectCloudEnsureEnvTiming(pollIntervalMs: UInt64, maxWaitMs: UInt64) {
        self.directCloudEnsureEnvPollIntervalMs = pollIntervalMs
        self.directCloudEnsureEnvMaxWaitMs = maxWaitMs
    }

    internal func setApiKeyDiscoveryTimeoutSeconds(_ seconds: TimeInterval) {
        self.apiKeyDiscoveryTimeoutSeconds = max(0.1, seconds)
    }

    /// Executes `URLSession.data(for:)` under a hard wall-clock deadline so slow/trickling
    /// HTTP/2 responses (such as a multi-MB JS bundle over VPN) never hang until `timeoutIntervalForResource`.
    nonisolated internal static func fetchDataWithWallClockTimeout(
        session: URLSession,
        request: URLRequest,
        timeoutSeconds: TimeInterval
    ) async throws -> (Data, URLResponse) {
        let boundedSeconds = max(0.05, timeoutSeconds)
        return try await withThrowingTaskGroup(of: (Data, URLResponse).self) { group in
            group.addTask {
                try await session.data(for: request)
            }
            group.addTask {
                try await Task.sleep(nanoseconds: UInt64(boundedSeconds * 1_000_000_000))
                throw URLError(.timedOut)
            }
            guard let first = try await group.next() else {
                throw URLError(.timedOut)
            }
            group.cancelAll()
            return first
        }
    }

    public func shouldFallbackCloudToDesktopRelay() -> Bool {
        if channel != .cloudRelay { return true }
        if allowCloudDesktopRelayFallback { return true }
        let relayOrigin = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
        return SAPISIDHashGenerator.isLoopbackOrigin(relayOrigin)
    }

    internal static func isRetryableDirectOnePlatformStatusCode(_ statusCode: Int) -> Bool {
        statusCode == 408 || statusCode == 429 || (500...504).contains(statusCode)
    }

    internal static func isRetryableDirectOnePlatformReason(_ reason: String) -> Bool {
        reason == "timeout"
            || reason == "non-http"
            || reason.hasPrefix("transport:")
            || reason.hasPrefix("http-408")
            || reason.hasPrefix("http-429")
            || reason.hasPrefix("http-500")
            || reason.hasPrefix("http-502")
            || reason.hasPrefix("http-503")
            || reason.hasPrefix("http-504")
    }

    internal static func isDirectCloudTimeoutError(_ error: Error) -> Bool {
        if let urlErr = error as? URLError, urlErr.code == .timedOut {
            return true
        }
        let nsErr = error as NSError
        if nsErr.domain == NSURLErrorDomain && nsErr.code == NSURLErrorTimedOut {
            return true
        }
        let lower = error.localizedDescription.lowercased()
        return lower.contains("timed out") || lower.contains("-1001")
    }

    internal func delayDirectCloudRetryBackoff(retryAttempt: Int) async throws {
        let base = directCloudRetryBaseDelayMs
        guard base > 0 else { return }
        let shift = UInt64(min(4, max(0, retryAttempt - 1)))
        let expMs = base * (UInt64(1) << shift)
        let jitterMs: UInt64 = hasCustomURLSessionOverride ? 0 : UInt64.random(in: 0...max(1, base / 4))
        try await Task.sleep(nanoseconds: (expMs + jitterMs) * 1_000_000)
    }

    internal static func isExplicitSessionAuthExpired403Reason(_ reason: String) -> Bool {
        let lower = reason.lowercased()
        return lower.contains("unauthenticated")
            || lower.contains("not signed in")
            || lower.contains("sign in")
            || lower.contains("session expired")
            || lower.contains("login required")
            || lower.contains("invalid credentials")
            || lower.contains("authuser")
    }

    internal static func formatDirectCloud403ConversationError(
        operation: String,
        reason: String
    ) -> String {
        let detail: String = {
            if let colonIdx = reason.firstIndex(of: ":") {
                return String(reason[reason.index(after: colonIdx)...]).trimmingCharacters(in: .whitespacesAndNewlines)
            }
            return ""
        }()
        let lower = detail.lowercased()
        let isGenericPermissionDenied = detail.isEmpty
            || lower == "permission_denied"
            || lower == "permission denied"
            || lower == "the caller does not have permission"
            || lower == "the caller does not have permission."
        if !isGenericPermissionDenied {
            return "Antigravity Cloud denied access (403) while \(operation): \(detail)"
        }
        return "This Cloud conversation is no longer accessible or may have been deleted (403). Pull to refresh conversations."
    }

    internal func makeDirectCloudRPCError(
        operation: String,
        reason: String,
        timedOut: Bool = false
    ) -> AntigravityRPCError {
        Self.toDirectCloudRPCError(
            operation: operation,
            reason: reason,
            timedOut: timedOut,
            isSessionVerified: lastDirectCloudVerifiedAt != nil
        )
    }

    internal static func toDirectCloudRPCError(
        operation: String,
        reason: String,
        timedOut: Bool = false,
        isSessionVerified: Bool = false
    ) -> AntigravityRPCError {
        if reason == "no-cookie" || reason.hasPrefix("auth-401") {
            return .unauthorized(
                "Google Sign-In session expired while trying to \(operation) on Antigravity Cloud. Please sign in again."
            )
        }
        if reason.hasPrefix("auth-403") {
            // Once the Google Cloud session has been verified (e.g. ListConversations/ListProjects succeeded),
            // a 403 PERMISSION_DENIED on a single conversation/resource is resource-level (e.g. deleted trigger
            // or inaccessible conversation) and must NEVER kick the user out globally.
            if isSessionVerified && !isExplicitSessionAuthExpired403Reason(reason) {
                return .httpError(
                    statusCode: 403,
                    body: formatDirectCloud403ConversationError(operation: operation, reason: reason)
                )
            }
            return .unauthorized(
                "Google Cloud permission denied (403) while trying to \(operation) (\(reason)). Please sign in again."
            )
        }
        if timedOut || reason == "timeout" {
            return .httpError(
                statusCode: 504,
                body: "Antigravity Cloud timed out while trying to \(operation). Tap Retry."
            )
        }
        if reason.hasPrefix("http-404") || reason == "not-found" {
            return .httpError(
                statusCode: 404,
                body: "This Cloud conversation could not be found on Antigravity Cloud (\(reason))."
            )
        }
        if reason.hasPrefix("http-400") {
            return .httpError(
                statusCode: 400,
                body: "Antigravity Cloud rejected the request (\(reason)). Tap Retry."
            )
        }
        return .httpError(
            statusCode: 502,
            body: "Antigravity Cloud failed to \(operation) (\(reason)). Tap Retry."
        )
    }

    internal var preferredCloudBackendFieldByHostAndMethod: [String: CloudTrajectoryBackendField] = [:]
    internal var directOnePlatformCloudUnsupported: Bool = false
    internal var observedDirectCloudAccountUnavailable: Bool = false
    internal var unsupportedDirectOnePlatformMethods: Set<String> = []

    internal static func isExplicitRemoteAgentUnavailableError(statusCode: Int, statusMessage: String) -> Bool {
        guard statusCode == 403 else { return false }
        let lower = statusMessage.lowercased()
        return lower.contains("remote_agent_not_available")
            || lower.contains("remote agents are not available")
    }

    public func hasObservedDirectCloudAccountUnavailable() -> Bool {
        observedDirectCloudAccountUnavailable
    }

    public func seedDirectCloudAccountUnavailable(_ unavailable: Bool) {
        directOnePlatformCloudUnsupported = unavailable
        observedDirectCloudAccountUnavailable = unavailable
    }

    public func clearDirectCloudAccountUnavailable() {
        directOnePlatformCloudUnsupported = false
        observedDirectCloudAccountUnavailable = false
        unsupportedDirectOnePlatformMethods.remove("ListAvailableModels")
        cachedCloudValidUpstreamModels = []
        cachedCloudDefaultUpstreamModel = nil
        cachedCloudGroupedModels = []
        cachedCloudModelsFetchedAt = nil
    }
    internal var preferredCloudConversationPrefix: String? = nil
    internal var qualifiedCloudIdByBareId: [String: String] = [:]
    internal var authoritativeCloudIds: Set<String> = []
    internal var directCloudMissingCascadeIds: Set<String> = []
    internal var knownCloudHintIds: Set<String> = []
    internal var pendingCloudNextPageToken: String? = nil
    internal var knownViewTimeTrackedBuckets: Set<String> = []
    internal var lastCloudListHadMorePages: Bool = false
    internal var lastTrajectorySucceededInstanceUuids: Set<String> = []
    internal var cachedDirectCloudTriggerIds: Set<String> = []

    internal static let trajectoryReadMethods: Set<String> = [
        "GetCascadeTrajectorySteps",
        "GetCascadeTrajectory",
        "LoadTrajectory",
    ]

    internal static func anonymizeDiagnosticTag(_ prefix: String, raw: String?) -> String? {
        guard let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        var hash: UInt32 = 0x811c9dc5
        for scalar in trimmed.unicodeScalars {
            hash ^= scalar.value
            hash = hash &* 0x01000193
        }
        return "\(prefix)#\(String(format: "%08x", hash))"
    }

    internal static func extractStableHostIdentity(from rawName: String?) -> String? {
        guard let trimmed = rawName?.trimmingCharacters(in: .whitespacesAndNewlines),
              !trimmed.isEmpty,
              RelayInstanceInfo.hasRelayMachineSlug(trimmed) else {
            return nil
        }
        let parts = trimmed.lowercased().split(separator: "-").map(String.init).filter { !$0.isEmpty }
        guard parts.count >= 3 else { return nil }
        return parts.dropLast(2).joined(separator: "-")
    }

    internal static func hasVerifiedSameHostIdentity(
        candidate: RelayInstanceInfo,
        reference: RelayInstanceInfo
    ) -> Bool {
        if candidate.uuid == reference.uuid { return true }
        guard let refId = extractStableHostIdentity(from: reference.name),
              let candId = extractStableHostIdentity(from: candidate.name) else {
            return false
        }
        return refId == candId && candidate.matchesRotatedFamily(as: reference.name)
    }

    public func operationReadCountersSnapshot() -> RPCOperationReadCounters {
        operationReadCounters
    }

    public func targetSelectionTraceSnapshot() -> [TargetSelectionTraceRecord] {
        targetSelectionTraceRecords
    }

    internal func resetOperationReadDiagnosticsForTesting() {
        operationReadCounters = RPCOperationReadCounters()
        targetSelectionTraceRecords = []
    }

    internal func configureTestMonotonicClock(_ clock: @escaping @Sendable () -> Int64) {
        monotonicClockMs = clock
    }

    internal func configureTestProbeBudgets(
        lightweightSeconds: TimeInterval? = nil,
        explicitSeconds: TimeInterval? = nil,
        peerFastJoinCapSeconds: TimeInterval? = nil
    ) {
        if let lightweightSeconds { lightweightProbeBudgetSeconds = lightweightSeconds }
        if let explicitSeconds { explicitProbeBudgetSeconds = explicitSeconds }
        if let peerFastJoinCapSeconds { probePeerFastJoinCapSeconds = peerFastJoinCapSeconds }
    }

    internal func configureTestBoundedPageBudgets(
        totalSeconds: TimeInterval? = nil,
        singleAttemptCapSeconds: TimeInterval? = nil,
        minShrinkBudgetSeconds: TimeInterval? = nil
    ) {
        if let totalSeconds { boundedPageTotalBudgetSeconds = totalSeconds }
        if let singleAttemptCapSeconds { boundedPageSingleAttemptCapSeconds = singleAttemptCapSeconds }
        if let minShrinkBudgetSeconds { minBoundedPageShrinkBudgetSeconds = minShrinkBudgetSeconds }
    }

    internal func recordTargetSelectionTrace(
        originalTargetRaw: String?,
        pinnedTargetRaw: String?,
        finalTargetRaw: String?,
        selectionReason: String,
        isWrite: Bool = false,
        cascadeId: String? = nil
    ) {
        let rec = TargetSelectionTraceRecord(
            timestampEpochMs: Int64(Date().timeIntervalSince1970 * 1000.0),
            originalTarget: Self.anonymizeDiagnosticTag("h", raw: originalTargetRaw) ?? "none",
            pinnedTarget: Self.anonymizeDiagnosticTag("h", raw: pinnedTargetRaw) ?? "none",
            finalTarget: Self.anonymizeDiagnosticTag("h", raw: finalTargetRaw) ?? "none",
            selectionReason: selectionReason,
            isWrite: isWrite,
            conversationTag: Self.anonymizeDiagnosticTag("c", raw: cascadeId)
        )
        targetSelectionTraceRecords.append(rec)
        if targetSelectionTraceRecords.count > 64 {
            targetSelectionTraceRecords.removeFirst(targetSelectionTraceRecords.count - 64)
        }
    }

    internal func isTargetDegradedForShrinkRetry(targetUuid: String?) -> Bool {
        let effectiveUuid = (targetUuid?.isEmpty == false ? targetUuid : nil) ?? resolvedInstanceUuid
        if let uuid = effectiveUuid, !uuid.isEmpty {
            if isRelayInstanceInDeadCooldown(uuid) { return true }
            if isRelayInstanceInTimeoutCooldown(uuid) { return true }
            if (consecutiveTransientProbeFailuresByUuid[uuid] ?? 0) >= Self.transientProbeOfflineThreshold {
                return true
            }
        }
        return false
    }

    internal func recordPinnedInstance(for cascadeId: String, instanceUuid: String?) {
        let cid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let uuid = instanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !cid.isEmpty, !uuid.isEmpty else { return }
        let matchedInst = cachedRelayInstances.first(where: { $0.uuid == uuid })
        let stableId = Self.extractStableHostIdentity(from: matchedInst?.name)
        pinnedInstanceByCascadeId[cid] = CascadeHostPin(
            cascadeId: cid,
            accountContext: authUser,
            channel: channel,
            instanceUuid: uuid,
            stableHostIdentity: stableId,
            ownershipVerifiedAt: Date()
        )
        if pinnedInstanceByCascadeId.count > 256, let oldestKey = pinnedInstanceByCascadeId.keys.first {
            pinnedInstanceByCascadeId.removeValue(forKey: oldestKey)
        }
    }

    internal func pinnedInstance(for cascadeId: String) -> String? {
        let cid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cid.isEmpty,
              let pin = pinnedInstanceByCascadeId[cid],
              !pin.instanceUuid.isEmpty else {
            return nil
        }
        // Preserve strict (account, channel, stableHostIdentity, cascadeOwnership).
        // Never drop ownership solely because the host is currently in cooldown or offline.
        guard pin.accountContext == authUser && pin.channel == channel else {
            return nil
        }
        return pin.instanceUuid
    }

    internal static func extractServerCascadeId(from response: [String: JSONValue]) -> String? {
        let directKeys = ["cascadeId", "conversationId", "trajectoryId"]
        for key in directKeys {
            if let val = nonEmptyString(response[key]?.stringValue) {
                return val
            }
        }
        for nestedKey in ["cascade", "conversation", "trajectory"] {
            guard let nested = response[nestedKey]?.objectValue else { continue }
            for key in directKeys {
                if let val = nonEmptyString(nested[key]?.stringValue) {
                    return val
                }
            }
        }
        return nil
    }
    internal let pinnedFingerprintSHA256: String?
    internal let allowLocalSelfSignedTOFU: Bool
    internal var urlSession: URLSession
    internal var streamingURLSession: URLSession
    internal var interactiveStreamURLSession: URLSession
    internal var lastTransportPoolResetAt: Date = .distantPast
    internal var lastPhoneToGoogleHttpResponseAt: Date = .distantPast
    internal var negativeSliceUnsupportedHosts: Set<String> = []
    private var activeCloudRelayReadCount: Int = 0
    private var cloudRelayReadWaiters: [CheckedContinuation<Void, Never>] = []
    private static let maxConcurrentCloudRelayReads: Int = 2
    private static let phoneToGoogleSocketHealthWindowSeconds: TimeInterval = 15.0
    public private(set) var transportPoolResetCount: Int = 0

    internal func recordPhoneToGoogleHttpResponse() {
        lastPhoneToGoogleHttpResponseAt = Date()
    }

    internal func isPhoneToGoogleHttpSocketRecentlyHealthy(now: Date = Date()) -> Bool {
        lastPhoneToGoogleHttpResponseAt != .distantPast
            && now.timeIntervalSince(lastPhoneToGoogleHttpResponseAt) < Self.phoneToGoogleSocketHealthWindowSeconds
    }

    internal static func isP0PriorityRelayMethod(_ method: String) -> Bool {
        switch method {
        case "SendUserCascadeMessage", "StartCascade", "HandleCascadeUserInteraction",
             "CancelCascadeInvocation", "RequestAgentStatePageUpdate",
             "DeleteCascadeTrajectory", "RenameCascade", "UpdateConversationAnnotations",
             "LoadTrajectory",
             "ManageSidecar", "CreateTrigger", "UpdateTrigger", "RunTrigger", "DeleteTrigger":
            return true
        default:
            return false
        }
    }

    private func acquireCloudRelayReadPermit() async {
        if activeCloudRelayReadCount < Self.maxConcurrentCloudRelayReads {
            activeCloudRelayReadCount += 1
            return
        }
        await withCheckedContinuation { continuation in
            cloudRelayReadWaiters.append(continuation)
        }
    }

    private func releaseCloudRelayReadPermit() {
        if !cloudRelayReadWaiters.isEmpty {
            let next = cloudRelayReadWaiters.removeFirst()
            next.resume()
        } else {
            activeCloudRelayReadCount = max(0, activeCloudRelayReadCount - 1)
        }
    }
    public private(set) var unaryPoolResetCount: Int = 0
    public private(set) var streamingPoolResetCount: Int = 0
    internal static let singleFlightCoalescedProxyMethods: Set<String> = [
        "GetWorkspaceInfos",
        "GetAllCascadeTrajectories",
    ]
    internal let relayDiscoveryReads = ReadRequestCoordinator()
    internal var inFlightCoalescedProxyTasks: [String: (id: UUID, task: Task<(payload: Data, headers: [String: String], targetUuid: String), Error>)] = [:]
    internal var consecutiveCoreRelayTransportFailures: Int = 0
    internal var metadataSheddingUntil: Date? = nil
    internal var metadataSheddingCooldownSeconds: TimeInterval = ConnectionPowerPolicy.metadataSheddingCooldownSeconds
    internal var coalescedReadHitCount: Int = 0
    internal var shedMetadataRpcCount: Int = 0
    internal var ewmaRttSeconds: TimeInterval? = nil
    internal var consecutiveFastCoreSuccesses: Int = 0
    private struct TargetFastRecoveryState {
        var fastSuccessSeq: Int = 0
        var consecutiveFastSuccesses: Int = 0
        var lastFastSuccessAt: Date = .distantPast
        var lastStreamFailureAt: Date = .distantPast
        var lastConsumedSeq: Int = 0
    }
    private var fastRecoveryByTarget: [String: TargetFastRecoveryState] = [:]
    private var lastUnaryPoolResetAt: Date = .distantPast
    private var lastStreamingPoolResetAt: Date = .distantPast
    private var lastInteractiveStreamPoolResetAt: Date = .distantPast
    internal var autoPoolResetMinIntervalSeconds: TimeInterval = 60.0
    internal var suppressedPoolResetCount: Int = 0
    internal var lastObservedRetryAfterSeconds: TimeInterval? = nil
    internal var enablePostResetPreWarm: Bool = false
    internal var postResetPreWarmWaitCapSeconds: TimeInterval = ConnectionPowerPolicy.postResetPreWarmWaitCapSeconds
    private var needsPostResetPreWarm: Bool = false
    private var isPreWarmInFlight: Bool = false
    private var preWarmWaiters: [(id: UUID, continuation: CheckedContinuation<Void, Never>)] = []
    internal var preWarmWaitedRequestCount: Int = 0

    internal struct ReadMicroCacheEntry: Sendable {
        let payload: Data
        let headers: [String: String]
        let targetUuid: String
        let storedAt: Date
    }

    internal var enableReadMicroCache: Bool = false
    private var readMicroCache: [String: ReadMicroCacheEntry] = [:]
    internal var readMicroCacheHitCount: Int = 0

    private static func microCacheTtlSeconds(for method: String) -> TimeInterval? {
        switch method {
        case "GetWorkspaceInfos":
            return ConnectionPowerPolicy.workspaceInfosMicroCacheTtlSeconds
        case "GetPermissionSettings", "GetUserStatus":
            return ConnectionPowerPolicy.lowVolatilityMetadataMicroCacheTtlSeconds
        default:
            return nil
        }
    }

    public func invalidateReadMicroCache(targetUuid: String? = nil) {
        if let targetUuid {
            readMicroCache = readMicroCache.filter { $0.value.targetUuid != targetUuid }
        } else {
            readMicroCache.removeAll(keepingCapacity: true)
        }
    }

    internal func setReadMicroCacheEnabledForTesting(_ enabled: Bool) {
        enableReadMicroCache = enabled
    }

    internal func setPostResetPreWarmEnabledForTesting(_ enabled: Bool, waitCapSeconds: TimeInterval? = nil) {
        enablePostResetPreWarm = enabled
        if let waitCapSeconds {
            postResetPreWarmWaitCapSeconds = waitCapSeconds
        }
    }

    internal func recordCoreRelayTransportSuccess(elapsedSeconds: TimeInterval? = nil, targetUuid: String? = nil) {
        consecutiveCoreRelayTransportFailures = 0
        metadataSheddingUntil = nil
        let targetKey = targetUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
            ? targetUuid!.trimmingCharacters(in: .whitespacesAndNewlines)
            : (resolvedInstanceUuid ?? targetInstanceIdentifier ?? endpointURL.absoluteString)
        let now = Date()
        if let elapsedSeconds, elapsedSeconds >= 0 {
            ewmaRttSeconds = ConnectionPowerPolicy.updateEwmaRttSeconds(
                previousEwmaSeconds: ewmaRttSeconds,
                sampleRttSeconds: elapsedSeconds
            )
            var state = fastRecoveryByTarget[targetKey] ?? TargetFastRecoveryState()
            if elapsedSeconds < ConnectionPowerPolicy.streamFastRecoveryMaxRttSeconds {
                consecutiveFastCoreSuccesses += 1
                state.fastSuccessSeq += 1
                state.consecutiveFastSuccesses += 1
                state.lastFastSuccessAt = now
            } else {
                consecutiveFastCoreSuccesses = 0
                state.consecutiveFastSuccesses = 0
            }
            fastRecoveryByTarget[targetKey] = state
        }
    }

    internal func recordSummaryStreamFailure(targetUuid: String? = nil, at date: Date = Date()) {
        let targetKey = targetUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
            ? targetUuid!.trimmingCharacters(in: .whitespacesAndNewlines)
            : (resolvedInstanceUuid ?? targetInstanceIdentifier ?? endpointURL.absoluteString)
        var state = fastRecoveryByTarget[targetKey] ?? TargetFastRecoveryState()
        state.consecutiveFastSuccesses = 0
        state.lastStreamFailureAt = max(state.lastStreamFailureAt, date)
        fastRecoveryByTarget[targetKey] = state
    }

    internal func tryConsumeFastRecoveryEvidence(targetUuid: String? = nil, now: Date = Date()) -> Bool {
        guard !isMetadataSheddingActive(now: now) else { return false }
        let targetKey = targetUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
            ? targetUuid!.trimmingCharacters(in: .whitespacesAndNewlines)
            : (resolvedInstanceUuid ?? targetInstanceIdentifier ?? endpointURL.absoluteString)
        guard var state = fastRecoveryByTarget[targetKey] else { return false }
        let qualified = state.consecutiveFastSuccesses >= ConnectionPowerPolicy.streamFastRecoverySuccessThreshold
            && state.lastFastSuccessAt > state.lastStreamFailureAt
            && state.fastSuccessSeq > state.lastConsumedSeq
        guard qualified else { return false }
        state.lastConsumedSeq = state.fastSuccessSeq
        state.consecutiveFastSuccesses = 0
        fastRecoveryByTarget[targetKey] = state
        return true
    }

    internal func recordCoreRelayTransportFailure(now: Date = Date()) {
        consecutiveFastCoreSuccesses = 0
        consecutiveCoreRelayTransportFailures += 1
        if consecutiveCoreRelayTransportFailures >= ConnectionPowerPolicy.metadataSheddingFailureThreshold {
            let nextUntil = now.addingTimeInterval(metadataSheddingCooldownSeconds)
            if let existing = metadataSheddingUntil {
                metadataSheddingUntil = max(existing, nextUntil)
            } else {
                metadataSheddingUntil = nextUntil
            }
        }
    }

    internal func recordRateLimitOrOverloadHint(retryAfterSeconds: TimeInterval, now: Date = Date()) {
        consecutiveFastCoreSuccesses = 0
        lastObservedRetryAfterSeconds = retryAfterSeconds
        let cooldown = max(retryAfterSeconds, metadataSheddingCooldownSeconds)
        let nextUntil = now.addingTimeInterval(cooldown)
        if let existing = metadataSheddingUntil {
            metadataSheddingUntil = max(existing, nextUntil)
        } else {
            metadataSheddingUntil = nextUntil
        }
    }

    internal func currentEwmaRttSeconds() -> TimeInterval? {
        ewmaRttSeconds
    }

    internal func adaptiveDefaultProxyTimeoutSeconds() -> TimeInterval {
        ConnectionPowerPolicy.adaptiveUnaryTimeoutSeconds(
            ewmaRttSeconds: ewmaRttSeconds,
            defaultTimeoutSeconds: 12.0
        )
    }

    public func isWeakNetworkLink(now: Date = Date()) -> Bool {
        if isMetadataSheddingActive(now: now) {
            return true
        }
        if let ewma = ewmaRttSeconds, ewma >= ConnectionPowerPolicy.ewmaWeakNetworkRttSeconds {
            return true
        }
        return false
    }

    internal func hasFastHealthyLinkForStreamRecovery(targetUuid: String? = nil, now: Date = Date()) -> Bool {
        guard !isMetadataSheddingActive(now: now) else { return false }
        let targetKey = targetUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
            ? targetUuid!.trimmingCharacters(in: .whitespacesAndNewlines)
            : (resolvedInstanceUuid ?? targetInstanceIdentifier ?? endpointURL.absoluteString)
        guard let state = fastRecoveryByTarget[targetKey] else { return false }
        return state.consecutiveFastSuccesses >= ConnectionPowerPolicy.streamFastRecoverySuccessThreshold
            && state.lastFastSuccessAt > state.lastStreamFailureAt
            && state.fastSuccessSeq > state.lastConsumedSeq
    }

    internal func recordTestEwmaSampleSeconds(_ seconds: TimeInterval, targetUuid: String? = nil) {
        recordCoreRelayTransportSuccess(elapsedSeconds: seconds, targetUuid: targetUuid)
    }

    internal func acquirePostResetPreWarmLeader() async -> Bool {
        guard enablePostResetPreWarm else { return false }
        if isPreWarmInFlight {
            preWarmWaitedRequestCount += 1
            let waiterId = UUID()
            let capNs = UInt64(max(0.01, postResetPreWarmWaitCapSeconds) * 1_000_000_000)
            await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
                preWarmWaiters.append((id: waiterId, continuation: continuation))
                Task { [weak self] in
                    try? await Task.sleep(nanoseconds: capNs)
                    await self?.resumePreWarmWaiterIfPending(id: waiterId)
                }
            }
            return false
        }
        if needsPostResetPreWarm {
            needsPostResetPreWarm = false
            isPreWarmInFlight = true
            return true
        }
        return false
    }

    private func resumePreWarmWaiterIfPending(id: UUID) {
        guard let idx = preWarmWaiters.firstIndex(where: { $0.id == id }) else { return }
        let entry = preWarmWaiters.remove(at: idx)
        entry.continuation.resume()
    }

    internal func releasePostResetPreWarmLeader(_ isLeader: Bool) {
        guard isLeader else { return }
        isPreWarmInFlight = false
        let waiters = preWarmWaiters
        preWarmWaiters.removeAll(keepingCapacity: true)
        for waiter in waiters {
            waiter.continuation.resume()
        }
    }

    internal static func extractRetryAfterDelaySeconds(from response: HTTPURLResponse) -> TimeInterval? {
        let raw = response.value(forHTTPHeaderField: "Retry-After")
        return ConnectionPowerPolicy.parseRetryAfterDelaySeconds(raw)
    }

    /// Returns `true` ONLY when `error` failed strictly BEFORE a TCP connection was established
    /// (DNS failure or TCP connect refusal — 0 bytes of the request body ever left the device).
    /// Strictly returns `false` for post-send / ambiguous failures (`.networkConnectionLost`,
    /// `.timedOut`, HTTP 5xx) where the server may already have processed a non-idempotent write.
    internal static func isPreConnectTransportError(_ error: Error) -> Bool {
        guard let urlErr = error as? URLError else { return false }
        switch urlErr.code {
        case .cannotFindHost, .dnsLookupFailed, .cannotConnectToHost:
            return true
        default:
            return false
        }
    }

    internal func isMetadataSheddingActive(now: Date = Date()) -> Bool {
        guard let until = metadataSheddingUntil else { return false }
        return now < until
    }

    internal func setMetadataSheddingCooldownForTesting(_ seconds: TimeInterval) {
        metadataSheddingCooldownSeconds = seconds
    }

    internal func clearInFlightCoalescedProxyTask(key: String, id: UUID) {
        if inFlightCoalescedProxyTasks[key]?.id == id {
            inFlightCoalescedProxyTasks.removeValue(forKey: key)
        }
    }
    internal let handshakeDiagBox: HandshakeDiagnosticBox

    internal final class HandshakeDiagnosticBox: @unchecked Sendable {
        private let lock = NSLock()
        private var startTime: Date = Date()
        private var keySource: String
        private var events: [String] = []
        private let originHost: String
        private var cookieSummary: String

        init(originHost: String, cookieHeader: String, initialApiKey: String?) {
            self.originHost = originHost
            self.cookieSummary = SAPISIDHashGenerator.summarizeCookieNames(cookieHeader)
            if let key = initialApiKey?.trimmingCharacters(in: .whitespacesAndNewlines), !key.isEmpty {
                self.keySource = "provided(\(key.count))"
            } else {
                self.keySource = "none"
            }
        }

        func reset() {
            lock.lock()
            startTime = Date()
            events.removeAll(keepingCapacity: true)
            lock.unlock()
        }

        func setKeySource(_ source: String) {
            lock.lock()
            keySource = source
            lock.unlock()
        }

        func updateCookieSummary(_ cookieHeader: String) {
            let summary = SAPISIDHashGenerator.summarizeCookieNames(cookieHeader)
            lock.lock()
            cookieSummary = summary
            lock.unlock()
        }

        func record(_ event: String) {
            lock.lock()
            let elapsedMs = max(0, Int(Date().timeIntervalSince(startTime) * 1000.0))
            if events.count >= 16 {
                events.removeFirst()
            }
            events.append("\(event)@\(elapsedMs)ms")
            lock.unlock()
        }

        func snapshot() -> String {
            lock.lock()
            let trace = events.isEmpty ? "init" : events.joined(separator: "->")
            let ks = keySource
            let ck = cookieSummary
            lock.unlock()
            return "engine=Swift-URLSession origin=\(originHost) key=\(ks) ck=\(ck) trace=\(trace)"
        }
    }

    /// Zero-secret stage-by-stage handshake diagnostic breadcrumb (safe to read synchronously from any thread).
    nonisolated public func currentHandshakeDiagnostic() -> String {
        handshakeDiagBox.snapshot()
    }

    public struct LiveModelCatalogResult: Codable, Sendable, Equatable {
        public let models: [CascadeModelConfig]
        public let defaultModelId: String?
        public let agents: [String]
        public let usageQuota: ModelUsageQuota?
        public let isFromLiveServer: Bool
        public let accountPlanDisplayName: String?
        public let isStarterOrFreeTier: Bool
        public let upgradeSubscriptionUri: String?
        /// Why the computer's own list isn't in it. Only without `isFromLiveServer`, and not stored.
        public let failure: SheetListFailure?

        public init(
            models: [CascadeModelConfig],
            defaultModelId: String? = nil,
            agents: [String] = ["Default"],
            usageQuota: ModelUsageQuota? = nil,
            isFromLiveServer: Bool = true,
            accountPlanDisplayName: String? = nil,
            isStarterOrFreeTier: Bool = false,
            upgradeSubscriptionUri: String? = nil,
            failure: SheetListFailure? = nil
        ) {
            self.models = models
            self.defaultModelId = defaultModelId
            self.agents = agents
            self.usageQuota = usageQuota
            self.isFromLiveServer = isFromLiveServer
            self.accountPlanDisplayName = accountPlanDisplayName
            self.isStarterOrFreeTier = isStarterOrFreeTier
            self.upgradeSubscriptionUri = upgradeSubscriptionUri
            self.failure = failure
        }

        private enum CodingKeys: String, CodingKey {
            case models, defaultModelId, agents, usageQuota
            case isFromLiveServer, accountPlanDisplayName, isStarterOrFreeTier, upgradeSubscriptionUri
        }

        public init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            self.models = try c.decode([CascadeModelConfig].self, forKey: .models)
            self.defaultModelId = try c.decodeIfPresent(String.self, forKey: .defaultModelId)
            self.agents = try c.decodeIfPresent([String].self, forKey: .agents) ?? ["Default"]
            self.usageQuota = try c.decodeIfPresent(ModelUsageQuota.self, forKey: .usageQuota)
            self.isFromLiveServer = try c.decodeIfPresent(Bool.self, forKey: .isFromLiveServer) ?? true
            self.accountPlanDisplayName = try c.decodeIfPresent(String.self, forKey: .accountPlanDisplayName)
            self.isStarterOrFreeTier = try c.decodeIfPresent(Bool.self, forKey: .isStarterOrFreeTier) ?? false
            self.upgradeSubscriptionUri = try c.decodeIfPresent(String.self, forKey: .upgradeSubscriptionUri)
            self.failure = nil
        }
    }

    /// Only true local-OS-only desktop commands (like revealing a local folder in macOS Finder
    /// or Companion Bridge's sandboxed `ReadArtifactFile`) are local-only; all upstream data & review RPCs forward over Cloud Relay.
    internal static let localDesktopOnlyMethods: Set<String> = [
        "OpenWorkspaceInFinder",
        "ReadArtifactFile"
    ]

    /// Background cosmetic/metadata RPCs whose transient transport timeouts (`-1001` / `504`)
    /// must never poison an online host into `.disconnected` cooldown (explicit `instance not registered`
    /// errors from Google Relay still mark the instance dead immediately).
    internal static let nonCriticalMetadataRpcMethods: Set<String> = [
        "GetUserStatus",
        "GetCascadeModelConfigs",
        "GetCascadeModelConfigData",
        "GetAvailableModels",
        "GetAllCustomAgentConfigs",
        "GetCommandModelConfigs",
        "GetUnleashData",
        "JetboxReadUserConfig",
        "GetPermissionSettings",
        "ListProjects",
        "ReadProject",
        "GetRepoInfos",
        "GetSlashCommands",
        "GetAllSkills",
        "GetAllWorkflows",
        "ListMcpPrompts",
        "GetSidecars",
        "ListTriggers",
        "GetTriggerOptions"
    ]

    /// Minimum timeout floor for explicit user-initiated interactive write RPCs over overseas VPNs.
    internal static let interactiveWriteMinTimeoutSeconds: TimeInterval = 20.0

    /// Best-effort workspace file/folder search RPCs that walk disk on Desktop (`RipgrepSearchFiles` /
    /// `LocalSearchFiles`): a slow search timeout must never poison an online host or reset the unary pool,
    /// yet must not be shed with 503 during weak-network recovery like background metadata probes.
    internal static let bestEffortSearchProxyMethods: Set<String> = [
        "SearchFiles",
        "SearchWorkspaceFiles",
        "ReadDir"
    ]

    /// Closed allow-list of Cloud Relay `ProxyCommand` RPC methods whose transient transport
    /// failures may count against Desktop host liveness.
    ///
    /// A transient failure may count against host liveness only when the request exists to
    /// establish liveness (end-to-end reachability probes and heartbeats use `GetWorkspaceInfos`).
    /// Business RPCs such as `GetAllCascadeTrajectories`, trajectory/step reads, `GetTurnDiff`,
    /// `ListBackgroundTasks`, and `UpdateConversationAnnotations` are intentionally excluded so
    /// Language Server load never poisons a healthy tunnel.
    internal static let hostHealthVoterProxyMethods: Set<String> = [
        "GetWorkspaceInfos"
    ]

    public init(
        host: RemoteHostInstance,
        csrfToken: String? = nil,
        sessionCookie: String? = nil,
        authUser: String? = nil,
        resolvedInstanceUuid: String? = nil,
        relayApiKey: String? = nil,
        pinnedFingerprintSHA256: String? = nil,
        urlSession: URLSession? = nil,
        onSetCookieReceived: (@Sendable (String, [String]) async -> Void)? = nil,
        onSilentSessionRenew: (@Sendable (String, String) async -> CloudRelaySilentRenewalOutcome?)? = nil
    ) {
        self.channel = host.channel
        self.initialHostName = host.hostname
        self.endpointURL = host.endpointURL
        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(host.endpointURL.absoluteString)
        let originURL = URL(string: parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin)
            ?? host.endpointURL
        self.relayOriginURL = originURL
        let extractedId = parsedTarget?.instanceId.isEmpty == false ? parsedTarget!.instanceId : host.instanceId
        self.targetInstanceIdentifier = extractedId
        self.resolvedInstanceUuid = resolvedInstanceUuid
        let trimmedRelayKey = relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveInitialKey = (trimmedRelayKey?.isEmpty == false ? trimmedRelayKey : nil)
            ?? SAPISIDHashGenerator.configuredRelayWebApiKeyOverride()
        self.relayApiKey = effectiveInitialKey
        let effectiveAuthUser = authUser ?? parsedTarget?.authUser
        self.explicitAuthUser = effectiveAuthUser
        self.authUser = effectiveAuthUser ?? "0"
        self.csrfToken = csrfToken
        let normalizedInitialCookie: String? = {
            guard host.channel == .cloudRelay else { return sessionCookie }
            let sanitized = SAPISIDHashGenerator.sanitizeGoogleRelayCookieHeader(sessionCookie ?? "")
            return sanitized.isEmpty ? nil : sanitized
        }()
        self.sessionCookie = normalizedInitialCookie
        self.onSetCookieReceived = onSetCookieReceived
        self.onSilentSessionRenew = onSilentSessionRenew
        self.pinnedFingerprintSHA256 = pinnedFingerprintSHA256
        self.allowLocalSelfSignedTOFU = (host.channel == .directHost)
        self.handshakeDiagBox = HandshakeDiagnosticBox(
            originHost: originURL.host ?? originURL.absoluteString,
            cookieHeader: normalizedInitialCookie ?? "",
            initialApiKey: effectiveInitialKey
        )
        if let urlSession {
            self.hasCustomURLSessionOverride = true
            self.directCloudRetryBaseDelayMs = 10
            self.directCloudEnsureEnvPollIntervalMs = 15
            self.directCloudEnsureEnvMaxWaitMs = 3_000
            self.transientTunnelRetryDelayNanoseconds = 25_000_000
            self.urlSession = urlSession
            self.streamingURLSession = urlSession
            self.interactiveStreamURLSession = urlSession
        } else {
            self.urlSession = Self.makeDefaultURLSession(
                for: host.endpointURL,
                pinnedFingerprintSHA256: pinnedFingerprintSHA256,
                allowLocalSelfSignedTOFU: host.channel == .directHost,
                requestTimeout: 95,
                resourceTimeout: 300,
                maxConnectionsPerHost: 16
            )
            self.streamingURLSession = Self.makeDefaultURLSession(
                for: host.endpointURL,
                pinnedFingerprintSHA256: pinnedFingerprintSHA256,
                allowLocalSelfSignedTOFU: host.channel == .directHost,
                requestTimeout: 300,
                resourceTimeout: 3600,
                maxConnectionsPerHost: 12
            )
            // Route interactive chat streams (`StreamAgentStateUpdates`) onto `streamingURLSession`
            // (300s/3600s timeouts) so active turns never self-abort at 95s/300s and are never torn
            // down when a unary RPC timeout resets `urlSession` (`includeStreaming: false`).
            self.interactiveStreamURLSession = self.streamingURLSession
        }
    }

    public init(
        baseURL: URL,
        csrfToken: String? = nil,
        sessionCookie: String? = nil,
        authUser: String? = nil,
        resolvedInstanceUuid: String? = nil,
        relayApiKey: String? = nil,
        pinnedFingerprintSHA256: String? = nil,
        urlSession: URLSession? = nil,
        onSetCookieReceived: (@Sendable (String, [String]) async -> Void)? = nil,
        onSilentSessionRenew: (@Sendable (String, String) async -> CloudRelaySilentRenewalOutcome?)? = nil
    ) {
        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(baseURL.absoluteString)
        let isRelay = parsedTarget != nil && (csrfToken == nil || csrfToken?.isEmpty == true) && (sessionCookie?.isEmpty == false)
        self.channel = isRelay ? .cloudRelay : .directHost
        self.initialHostName = parsedTarget?.instanceId ?? baseURL.host ?? ""
        self.endpointURL = baseURL
        let originURL = URL(string: parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin) ?? baseURL
        self.relayOriginURL = originURL
        self.targetInstanceIdentifier = parsedTarget?.instanceId ?? ""
        self.resolvedInstanceUuid = resolvedInstanceUuid
        let trimmedRelayKey = relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveInitialKey = (trimmedRelayKey?.isEmpty == false ? trimmedRelayKey : nil)
            ?? SAPISIDHashGenerator.configuredRelayWebApiKeyOverride()
        self.relayApiKey = effectiveInitialKey
        let effectiveAuthUser = authUser ?? parsedTarget?.authUser
        self.explicitAuthUser = effectiveAuthUser
        self.authUser = effectiveAuthUser ?? "0"
        self.csrfToken = csrfToken
        let normalizedInitialCookie: String? = {
            guard isRelay else { return sessionCookie }
            let sanitized = SAPISIDHashGenerator.sanitizeGoogleRelayCookieHeader(sessionCookie ?? "")
            return sanitized.isEmpty ? nil : sanitized
        }()
        self.sessionCookie = normalizedInitialCookie
        self.onSetCookieReceived = onSetCookieReceived
        self.onSilentSessionRenew = onSilentSessionRenew
        self.pinnedFingerprintSHA256 = pinnedFingerprintSHA256
        self.allowLocalSelfSignedTOFU = true
        self.handshakeDiagBox = HandshakeDiagnosticBox(
            originHost: originURL.host ?? originURL.absoluteString,
            cookieHeader: normalizedInitialCookie ?? "",
            initialApiKey: effectiveInitialKey
        )
        if let urlSession {
            self.hasCustomURLSessionOverride = true
            self.enablePostResetPreWarm = false
            self.enableReadMicroCache = false
            self.directCloudRetryBaseDelayMs = 10
            self.urlSession = urlSession
            self.streamingURLSession = urlSession
            self.interactiveStreamURLSession = urlSession
        } else {
            self.enablePostResetPreWarm = true
            self.enableReadMicroCache = true
            self.urlSession = Self.makeDefaultURLSession(
                for: baseURL,
                pinnedFingerprintSHA256: pinnedFingerprintSHA256,
                allowLocalSelfSignedTOFU: true,
                requestTimeout: 95,
                resourceTimeout: 300,
                maxConnectionsPerHost: 16
            )
            self.streamingURLSession = Self.makeDefaultURLSession(
                for: baseURL,
                pinnedFingerprintSHA256: pinnedFingerprintSHA256,
                allowLocalSelfSignedTOFU: true,
                requestTimeout: 180,
                resourceTimeout: 3600,
                maxConnectionsPerHost: 12
            )
            self.interactiveStreamURLSession = self.streamingURLSession
        }
    }

    nonisolated private static func makeDefaultURLSession(
        for endpointURL: URL,
        pinnedFingerprintSHA256: String?,
        allowLocalSelfSignedTOFU: Bool,
        requestTimeout: TimeInterval = 15,
        resourceTimeout: TimeInterval = 120,
        maxConnectionsPerHost: Int = 12
    ) -> URLSession {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = requestTimeout
        config.timeoutIntervalForResource = resourceTimeout
        config.httpMaximumConnectionsPerHost = maxConnectionsPerHost
        config.httpShouldSetCookies = false
        config.httpCookieStorage = nil
        config.urlCache = nil
        // Fail fast on dead VPN routes instead of silently waiting for OS connectivity callbacks.
        config.waitsForConnectivity = false
        let host = (endpointURL.host ?? "").lowercased()
        let isLocalOrPrivateHost =
            host == "localhost" ||
            host == "127.0.0.1" ||
            host == "::1" ||
            host.hasSuffix(".local") ||
            host.hasSuffix(".ts.net") ||
            host.hasPrefix("192.168.") ||
            host.hasPrefix("10.") ||
            host.hasPrefix("100.") ||
            host.hasPrefix("172.")
        if isLocalOrPrivateHost {
            config.connectionProxyDictionary = [:]
        }
        let delegate = PinnedTLSURLSessionDelegate(
            pinnedFingerprintSHA256: pinnedFingerprintSHA256,
            allowLocalSelfSignedTOFU: allowLocalSelfSignedTOFU
        )
        return URLSession(configuration: config, delegate: delegate, delegateQueue: nil)
    }

    /// Gracefully retires stale HTTP/2 + TLS 1.3 connection pools after iOS background suspension,
    /// explicit `Reconnect Now`, or core RPC `-1001` transport timeouts so follow-up probes never
    /// stall on half-open zombie TCP sockets.
    ///
    /// Pass `includeStreaming: false` on unary RPC timeouts/retries so draining a stalled unary
    /// socket never tears down an active long-lived `JetboxSubscribeToSummaries` stream.
    private static func isExplicitLifecyclePoolResetReason(_ reason: String) -> Bool {
        let lower = reason.lowercased()
        return lower == "user_reconnect" || lower == "reconnect" || lower == "network_handoff" ||
            lower == "foreground" || lower == "live-activity-action" || lower.hasPrefix("explicit_")
    }

    private static func isProvenTransportSocketError(_ error: Error) -> Bool {
        if error is CancellationError { return false }
        if case AntigravityRPCError.unauthorized = error { return false }
        if case AntigravityRPCError.httpError = error { return false }
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) { return false }
        let nsErr = error as NSError
        if nsErr.domain == NSURLErrorDomain {
            return nsErr.code == NSURLErrorNetworkConnectionLost ||
                nsErr.code == NSURLErrorCannotConnectToHost ||
                nsErr.code == NSURLErrorCannotFindHost ||
                nsErr.code == NSURLErrorDNSLookupFailed ||
                nsErr.code == NSURLErrorSecureConnectionFailed
        }
        let msg = error.localizedDescription.lowercased()
        return msg.contains("connection reset") || msg.contains("broken pipe") || msg.contains("socket")
    }

    public func resetTransportConnectionPool(
        reason: String = "reconnect",
        force: Bool = false,
        includeStreaming: Bool = true,
        includeUnary: Bool = true,
        triggeringError: Error? = nil,
        includeInteractiveStreaming: Bool = false
    ) {
        guard includeUnary || includeStreaming || includeInteractiveStreaming else { return }
        let isExplicitLifecycle = Self.isExplicitLifecyclePoolResetReason(reason)
        let effectiveIncludeInteractive = includeInteractiveStreaming || (includeUnary && includeStreaming && isExplicitLifecycle)
        if !force && !isExplicitLifecycle, let triggeringError, !Self.isProvenTransportSocketError(triggeringError) {
            suppressedPoolResetCount += 1
            return
        }
        let now = Date()
        if !force && !isExplicitLifecycle {
            let unaryBlocked = includeUnary && now.timeIntervalSince(lastUnaryPoolResetAt) < autoPoolResetMinIntervalSeconds
            let streamBlocked = includeStreaming && now.timeIntervalSince(lastStreamingPoolResetAt) < autoPoolResetMinIntervalSeconds
            let interactiveBlocked = effectiveIncludeInteractive && now.timeIntervalSince(lastInteractiveStreamPoolResetAt) < autoPoolResetMinIntervalSeconds
            if (!includeUnary || unaryBlocked) && (!includeStreaming || streamBlocked) && (!effectiveIncludeInteractive || interactiveBlocked) {
                suppressedPoolResetCount += 1
                return
            }
        }
        lastTransportPoolResetAt = now
        transportPoolResetCount += 1
        if includeUnary {
            lastUnaryPoolResetAt = now
            unaryPoolResetCount += 1
        }
        if includeStreaming {
            lastStreamingPoolResetAt = now
            streamingPoolResetCount += 1
        }
        if effectiveIncludeInteractive {
            lastInteractiveStreamPoolResetAt = now
        }
        if includeUnary && includeStreaming {
            consecutiveCoreRelayTransportFailures = 0
            consecutiveFastCoreSuccesses = 0
            for key in fastRecoveryByTarget.keys {
                fastRecoveryByTarget[key]?.consecutiveFastSuccesses = 0
            }
            metadataSheddingUntil = nil
            readMicroCache.removeAll(keepingCapacity: true)
            if enablePostResetPreWarm {
                needsPostResetPreWarm = true
            }
            if isPreWarmInFlight {
                releasePostResetPreWarmLeader(true)
            }
        }
        Self.logStepSyncDiagnostic(
            "Transport pool reset reason=\(reason) includeUnary=\(includeUnary) includeStreaming=\(includeStreaming) interactive=\(effectiveIncludeInteractive) custom=\(hasCustomURLSessionOverride) count=\(transportPoolResetCount)"
        )
        guard !hasCustomURLSessionOverride else { return }

        let oldUnary = urlSession
        let oldStreaming = streamingURLSession
        let oldInteractive = interactiveStreamURLSession
        if includeUnary {
            let freshUnary = Self.makeDefaultURLSession(
                for: endpointURL,
                pinnedFingerprintSHA256: pinnedFingerprintSHA256,
                allowLocalSelfSignedTOFU: allowLocalSelfSignedTOFU,
                requestTimeout: 95,
                resourceTimeout: 300,
                maxConnectionsPerHost: 16
            )
            self.urlSession = freshUnary
            oldUnary.finishTasksAndInvalidate()
        }

        if includeStreaming {
            let freshStreaming = Self.makeDefaultURLSession(
                for: endpointURL,
                pinnedFingerprintSHA256: pinnedFingerprintSHA256,
                allowLocalSelfSignedTOFU: allowLocalSelfSignedTOFU,
                requestTimeout: 180,
                resourceTimeout: 3600,
                maxConnectionsPerHost: 12
            )
            self.streamingURLSession = freshStreaming
            if oldStreaming !== oldUnary && oldStreaming !== oldInteractive {
                oldStreaming.finishTasksAndInvalidate()
            }
        }

        if effectiveIncludeInteractive {
            let freshInteractive = Self.makeDefaultURLSession(
                for: endpointURL,
                pinnedFingerprintSHA256: pinnedFingerprintSHA256,
                allowLocalSelfSignedTOFU: allowLocalSelfSignedTOFU,
                requestTimeout: 180,
                resourceTimeout: 3600,
                maxConnectionsPerHost: 12
            )
            self.interactiveStreamURLSession = freshInteractive
            if oldInteractive !== oldUnary && oldInteractive !== oldStreaming {
                oldInteractive.finishTasksAndInvalidate()
            }
        }
    }

    // MARK: - Cloud Relay Public Web API Key Runtime Discovery

    /// Returns the currently active Cloud Relay public web API key (captured via Sign-In WebView,
    /// discovered dynamically from the relay web frontend, or supplied via environment/Info.plist).
    public func currentRelayApiKey() -> String? {
        relayApiKey
    }

    /// Returns `true` when 1-hop Direct OnePlatform (`aicode.clients6.google.com`) is active for Antigravity Cloud.
    public func canUseDirectOnePlatformCloud() -> Bool {
        channel == .cloudRelay
            && !(sessionCookie?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            && !directOnePlatformCloudUnsupported
    }

    /// Seeds resolved Cloud Relay metadata (instance UUID, `X-Goog-AuthUser`, API key, cached instance roster,
    /// and authoritative Cloud conversation IDs) obtained from the KMP engine handshake so follow-up Swift-only RPCs
    /// reuse the warm state without re-running `ListInstances`, API key discovery, or prefix probes.
    public func seedRelayState(
        resolvedInstanceUuid: String?,
        authUser: String?,
        relayApiKey: String?,
        relayInstances: [RelayInstanceInfo],
        cloudConversationIds: [String] = []
    ) {
        if let uuid = resolvedInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
           !uuid.isEmpty,
           !Self.isWildcardRelayIdentifier(uuid) {
            self.resolvedInstanceUuid = uuid
        }
        if let user = authUser?.trimmingCharacters(in: .whitespacesAndNewlines), !user.isEmpty {
            self.authUser = user
        }
        if let key = relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines), !key.isEmpty {
            self.relayApiKey = key
        }
        if !relayInstances.isEmpty {
            self.cachedRelayInstances = relayInstances
        }
        for cid in cloudConversationIds {
            recordQualifiedCloudConversationId(cid, fromDirectCloud: false)
        }
    }

    /// Resolves the public browser `X-Goog-Api-Key` required by Google Boq `ApiService`
    /// without hardcoding any API key literal in source code.
    public func resolveRelayApiKey(forceRefresh: Bool = false, rejectedKey: String? = nil) async -> String? {
        let originStr = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
        let isLoopback = SAPISIDHashGenerator.isLoopbackOrigin(originStr)

        if let rej = rejectedKey?.trimmingCharacters(in: .whitespacesAndNewlines), !rej.isEmpty {
            rejectedRelayApiKeys.insert(rej)
            if relayApiKey == rej {
                relayApiKey = nil
                if !isLoopback {
                    await KeychainStore.shared.clearRelayWebApiKey(forOrigin: originStr)
                }
            }
        }

        if forceRefresh {
            if let existing = relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines), !existing.isEmpty {
                rejectedRelayApiKeys.insert(existing)
            }
            relayApiKey = nil
            if !isLoopback {
                await KeychainStore.shared.clearRelayWebApiKey(forOrigin: originStr)
            }
            if let nextCached = discoveredRelayApiKeyCandidates.first(where: { !$0.isEmpty && !rejectedRelayApiKeys.contains($0) }) {
                relayApiKey = nextCached
                if !isLoopback {
                    await KeychainStore.shared.saveRelayWebApiKey(nextCached, forOrigin: originStr)
                }
                return nextCached
            }
        } else if let existing = relayApiKey, !existing.isEmpty, !rejectedRelayApiKeys.contains(existing) {
            return existing
        } else if let nextCached = discoveredRelayApiKeyCandidates.first(where: { !$0.isEmpty && !rejectedRelayApiKeys.contains($0) }) {
            relayApiKey = nextCached
            return nextCached
        } else if !isLoopback,
                  let cached = await KeychainStore.shared.loadRelayWebApiKey(forOrigin: originStr),
                  !rejectedRelayApiKeys.contains(cached) {
            relayApiKey = cached
            return cached
        }

        if !forceRefresh && (hasAttemptedApiKeyDiscovery || didRunOriginApiKeyDiscovery) {
            return relayApiKey
        }
        hasAttemptedApiKeyDiscovery = true

        // Coalesce with any in-flight origin discovery instead of launching duplicate HTML/JS crawls.
        let candidates = await discoverRelayWebApiKeysFromOrigin(originStr: originStr, forceRefresh: false)
        if let chosen = candidates.first(where: { !$0.isEmpty && !rejectedRelayApiKeys.contains($0) }) {
            relayApiKey = chosen
            if !isLoopback {
                await KeychainStore.shared.saveRelayWebApiKey(chosen, forOrigin: originStr)
            }
            return chosen
        }
        return relayApiKey
    }

    internal func makeBootstrapGetRequest(
        for url: URL,
        originStr: String,
        includeSessionCookie: Bool
    ) -> URLRequest {
        var req = URLRequest(url: url)
        req.httpMethod = "GET"
        req.cachePolicy = .reloadIgnoringLocalCacheData
        req.timeoutInterval = 8
        #if os(iOS) || os(macOS)
        req.assumesHTTP3Capable = false
        #endif
        req.setValue("text/html,application/xhtml+xml,application/javascript,*/*;q=0.8", forHTTPHeaderField: "Accept")
        req.setValue(SAPISIDHashGenerator.mobileRemoteUserAgent, forHTTPHeaderField: "User-Agent")
        req.setValue("\(originStr)/", forHTTPHeaderField: "Referer")
        if includeSessionCookie,
           var cleanedCookie = sessionCookie?.trimmingCharacters(in: .whitespacesAndNewlines),
           !cleanedCookie.isEmpty {
            if cleanedCookie.lowercased().hasPrefix("cookie:") {
                cleanedCookie = String(cleanedCookie.dropFirst("cookie:".count))
                    .trimmingCharacters(in: .whitespacesAndNewlines)
            }
            if !cleanedCookie.isEmpty
                && !cleanedCookie.lowercased().hasPrefix("bearer ")
                && !cleanedCookie.hasPrefix("ya29.") {
                req.setValue(cleanedCookie, forHTTPHeaderField: "Cookie")
            }
        }
        return req
    }

    internal func discoverRelayWebApiKeyFromOrigin(originStr: String) async -> String? {
        await discoverRelayWebApiKeysFromOrigin(originStr: originStr)
            .first(where: { !$0.isEmpty && !rejectedRelayApiKeys.contains($0) })
    }

    internal func discoverRelayWebApiKeysFromOrigin(
        originStr: String,
        forceRefresh: Bool = false
    ) async -> [String] {
        // Single-flight coalescing across Swift actor re-entrancy: never run two overlapping crawls.
        if let existingTask = inFlightApiKeyDiscoveryTask {
            let waiterId = UUID()
            inFlightApiKeyDiscoveryWaiters.insert(waiterId)
            let result = await withTaskCancellationHandler {
                await existingTask.value
            } onCancel: {
                Task { [weak self] in
                    await self?.cancelApiKeyDiscoveryWaiter(waiterId, task: existingTask)
                }
            }
            inFlightApiKeyDiscoveryWaiters.remove(waiterId)
            return result
        }
        if !forceRefresh && didRunOriginApiKeyDiscovery {
            return discoveredRelayApiKeyCandidates
        }

        let configuredBudgetSeconds = max(0.2, apiKeyDiscoveryTimeoutSeconds)
        let totalBudgetSeconds: TimeInterval
        if activeHandshakeDeadline != nil {
            if !hasHandshakeBudgetAtLeast(0.5) {
                handshakeDiagBox.record("discoverKey:skipBudget")
                return []
            }
            totalBudgetSeconds = remainingHandshakeBudget(min: 0.2, max: min(configuredBudgetSeconds, 14.0))
        } else {
            totalBudgetSeconds = configuredBudgetSeconds
        }

        let originHost = relayOriginURL.host?.lowercased()
        var candidatePages: [URL] = []
        if endpointURL.host?.lowercased() == originHost {
            candidatePages.append(endpointURL)
        }
        if let rootURL = URL(string: "\(originStr)/"),
           !candidatePages.contains(where: { $0.absoluteString == rootURL.absoluteString }) {
            candidatePages.append(rootURL)
        }

        let session = urlSession
        let diagBox = handshakeDiagBox
        let originURLForCookies = relayOriginURL
        let page0BudgetSeconds = min(5.0, max(0.15, totalBudgetSeconds * 0.40))
        let page1BudgetSeconds = min(3.0, max(0.15, totalBudgetSeconds * 0.25))
        let page1CutoffSeconds = min(5.5, totalBudgetSeconds * 0.45)
        let scriptCutoffSeconds = max(0.1, totalBudgetSeconds - 0.5)
        let scriptCapSeconds = min(10.5, max(0.15, totalBudgetSeconds * 0.75))
        let prebuiltPageRequests: [(URL, URLRequest)] = candidatePages.enumerated().map { idx, pageURL in
            var req = makeBootstrapGetRequest(
                for: pageURL,
                originStr: originStr,
                includeSessionCookie: pageURL.host?.lowercased() == originHost
            )
            req.timeoutInterval = idx == 0 ? page0BudgetSeconds : page1BudgetSeconds
            return (pageURL, req)
        }
        let capturedCookieHeader = sessionCookie

        let knownRejectedSnapshot = rejectedRelayApiKeys
        let discoveryTask = Task<[String], Never> { [self] in
            var seenHighKeys = Set<String>()
            var highConfidenceKeys: [String] = []
            var seenFallbackKeys = Set<String>()
            var fallbackKeys: [String] = []
            var seenScripts = Set<String>()
            var scriptURLsToInspect: [URL] = []

            func appendHighKey(_ raw: String) {
                let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty && seenHighKeys.insert(trimmed).inserted {
                    highConfidenceKeys.append(trimmed)
                }
            }

            func appendFallbackKey(_ raw: String) {
                let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty && !seenHighKeys.contains(trimmed) && seenFallbackKeys.insert(trimmed).inserted {
                    fallbackKeys.append(trimmed)
                }
            }

            func hasUsableHighConfidenceKey() -> Bool {
                highConfidenceKeys.contains { !knownRejectedSnapshot.contains($0) }
            }

            let discoveryStart = Date()
            diagBox.record("discoverKey:start")

            for (pageIdx, entry) in prebuiltPageRequests.enumerated() {
                if Task.isCancelled {
                    break
                }
                let elapsed = Date().timeIntervalSince(discoveryStart)
                if elapsed >= totalBudgetSeconds {
                    break
                }
                if pageIdx > 0 && (hasUsableHighConfidenceKey() || !scriptURLsToInspect.isEmpty || elapsed >= page1CutoffSeconds) {
                    break
                }
                let pageURL = entry.0
                let pageReq = entry.1
                let remaining = max(0.05, totalBudgetSeconds - elapsed)
                let reqTimeout = min(pageIdx == 0 ? page0BudgetSeconds : page1BudgetSeconds, remaining)
                guard let (data, response) = try? await Self.fetchDataWithWallClockTimeout(
                    session: session,
                    request: pageReq,
                    timeoutSeconds: reqTimeout
                ),
                      let http = response as? HTTPURLResponse,
                      (200..<400).contains(http.statusCode) else {
                    diagBox.record("discoverKey:p\(pageIdx):miss")
                    continue
                }
                if pageURL.host?.lowercased() == originHost {
                    await self.recordResponseSetCookies(from: http, originURL: originURLForCookies)
                }

                if let finalHost = http.url?.host?.lowercased(),
                   let expectedHost = originHost,
                   finalHost != expectedHost,
                   !RemoteHostInstance.isAntigravityRelayHost(finalHost) {
                    diagBox.record("discoverKey:p\(pageIdx):redir")
                    continue
                }

                if let headerKey = http.value(forHTTPHeaderField: "X-Goog-Api-Key") {
                    appendHighKey(headerKey)
                }

                let html = String(data: data, encoding: .utf8)
                    ?? String(data: data, encoding: .isoLatin1)
                    ?? ""
                diagBox.record("discoverKey:p\(pageIdx):http\(http.statusCode)(\(html.count))")
                for key in SAPISIDHashGenerator.extractHighConfidenceWebApiKeys(from: html) {
                    appendHighKey(key)
                }
                for key in SAPISIDHashGenerator.extractAllWebApiKeys(from: html) {
                    appendFallbackKey(key)
                }

                let effectiveBaseURL = http.url ?? pageURL
                for scriptURL in SAPISIDHashGenerator.extractBootstrapScriptURLs(
                    fromHTML: html,
                    baseURL: effectiveBaseURL,
                    limit: 2
                ) {
                    if seenScripts.insert(scriptURL.absoluteString).inserted {
                        scriptURLsToInspect.append(scriptURL)
                    }
                }
                if hasUsableHighConfidenceKey() {
                    break
                }
            }

            diagBox.record("discoverKey:html(s=\(scriptURLsToInspect.count),hi=\(highConfidenceKeys.count),lo=\(fallbackKeys.count))")

            let elapsedBeforeScripts = Date().timeIntervalSince(discoveryStart)
            if !Task.isCancelled && !hasUsableHighConfidenceKey() && !scriptURLsToInspect.isEmpty && elapsedBeforeScripts < scriptCutoffSeconds {
                let remainingScriptTimeout = min(
                    scriptCapSeconds,
                    max(0.1, (totalBudgetSeconds - 0.2) - elapsedBeforeScripts)
                )
                let indexedRequests: [(Int, URLRequest)] = scriptURLsToInspect.prefix(2).enumerated().map { idx, scriptURL in
                    var scriptReq = URLRequest(url: scriptURL)
                    scriptReq.httpMethod = "GET"
                    scriptReq.cachePolicy = .reloadIgnoringLocalCacheData
                    scriptReq.timeoutInterval = remainingScriptTimeout
                    #if os(iOS) || os(macOS)
                    scriptReq.assumesHTTP3Capable = false
                    #endif
                    scriptReq.setValue("application/javascript,*/*;q=0.8", forHTTPHeaderField: "Accept")
                    scriptReq.setValue(SAPISIDHashGenerator.mobileRemoteUserAgent, forHTTPHeaderField: "User-Agent")
                    scriptReq.setValue("\(originStr)/", forHTTPHeaderField: "Referer")
                    if scriptURL.host?.lowercased() == originHost,
                       var cleaned = capturedCookieHeader?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !cleaned.isEmpty {
                        if cleaned.lowercased().hasPrefix("cookie:") {
                            cleaned = String(cleaned.dropFirst("cookie:".count)).trimmingCharacters(in: .whitespacesAndNewlines)
                        }
                        if !cleaned.isEmpty && !cleaned.lowercased().hasPrefix("bearer ") && !cleaned.hasPrefix("ya29.") {
                            scriptReq.setValue(cleaned, forHTTPHeaderField: "Cookie")
                        }
                    }
                    return (idx, scriptReq)
                }
                var orderedResults: [(Int, [String], [String])] = []
                await withTaskGroup(of: (Int, [String], [String]).self) { group in
                    for (idx, req) in indexedRequests {
                        group.addTask {
                            guard let (scriptData, scriptResp) = try? await Self.fetchDataWithWallClockTimeout(
                                session: session,
                                request: req,
                                timeoutSeconds: remainingScriptTimeout
                            ),
                                  let scriptHTTP = scriptResp as? HTTPURLResponse,
                                  (200..<300).contains(scriptHTTP.statusCode) else {
                                return (idx, [], [])
                            }
                            let scriptText = String(data: scriptData, encoding: .utf8)
                                ?? String(data: scriptData, encoding: .isoLatin1)
                                ?? ""
                            return (
                                idx,
                                SAPISIDHashGenerator.extractHighConfidenceWebApiKeys(from: scriptText),
                                SAPISIDHashGenerator.extractAllWebApiKeys(from: scriptText)
                            )
                        }
                    }
                    for await tuple in group {
                        orderedResults.append(tuple)
                    }
                }
                for (_, hiKeys, allKeys) in orderedResults.sorted(by: { $0.0 < $1.0 }) {
                    for key in hiKeys {
                        appendHighKey(key)
                    }
                    for key in allKeys {
                        appendFallbackKey(key)
                    }
                    if highConfidenceKeys.count + fallbackKeys.count >= 6 {
                        break
                    }
                }
                diagBox.record("discoverKey:js(hi=\(highConfidenceKeys.count),lo=\(fallbackKeys.count))")
            }

            var collectedKeys: [String] = []
            var finalSeen = Set<String>()
            for key in highConfidenceKeys where finalSeen.insert(key).inserted {
                collectedKeys.append(key)
            }
            for key in fallbackKeys where finalSeen.insert(key).inserted {
                collectedKeys.append(key)
            }
            diagBox.record("discoverKey:n=\(collectedKeys.count)")
            return collectedKeys
        }

        inFlightApiKeyDiscoveryTask = discoveryTask
        let waiterId = UUID()
        inFlightApiKeyDiscoveryWaiters.insert(waiterId)
        let collectedKeys = await withTaskCancellationHandler {
            await discoveryTask.value
        } onCancel: {
            Task { [weak self] in
                await self?.cancelApiKeyDiscoveryWaiter(waiterId, task: discoveryTask)
            }
        }
        inFlightApiKeyDiscoveryWaiters.remove(waiterId)
        if inFlightApiKeyDiscoveryTask == discoveryTask {
            inFlightApiKeyDiscoveryTask = nil
        }

        if !Task.isCancelled || !collectedKeys.isEmpty {
            didRunOriginApiKeyDiscovery = true
        }
        if !collectedKeys.isEmpty {
            discoveredRelayApiKeyCandidates = collectedKeys
            if relayApiKey == nil {
                handshakeDiagBox.setKeySource("discovered(n=\(collectedKeys.count),len=\(collectedKeys[0].count))")
            }
        }
        return collectedKeys
    }


    // MARK: - Per-Host Capability Profile & Zero-Upstream Feature Discovery

    internal func capabilityHostKey(for instanceUuidOverride: String? = nil) -> String {
        if channel == .cloudRelay {
            let candidate = (instanceUuidOverride?.isEmpty == false)
                ? instanceUuidOverride!
                : ((resolvedInstanceUuid?.isEmpty == false) ? resolvedInstanceUuid! : targetInstanceIdentifier)
            let trimmed = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? "relay:default" : trimmed
        }
        let hostPart = endpointURL.host ?? endpointURL.absoluteString
        if let port = endpointURL.port {
            return "direct:\(hostPart):\(port)"
        }
        return "direct:\(hostPart)"
    }

    /// Returns the runtime-discovered `HostCapabilityProfile` for `key` (or the active host when `nil`).
    public func capabilityProfile(forHostKey key: String? = nil) -> HostCapabilityProfile {
        let resolvedKey = (key?.isEmpty == false) ? key! : capabilityHostKey(for: nil)
        return capabilityProfilesByHost[resolvedKey] ?? HostCapabilityProfile(hostKey: resolvedKey)
    }

    /// Returns all per-host `HostCapabilityProfile` snapshots observed during this client's lifetime.
    public func allCapabilityProfiles() -> [String: HostCapabilityProfile] {
        capabilityProfilesByHost
    }

    internal func mutateCapabilityProfile(
        for instanceUuidOverride: String? = nil,
        _ mutate: (inout HostCapabilityProfile) -> Void
    ) {
        let key = capabilityHostKey(for: instanceUuidOverride)
        var profile = capabilityProfilesByHost[key] ?? HostCapabilityProfile(hostKey: key)
        mutate(&profile)
        capabilityProfilesByHost[key] = profile
    }

    /// Returns the runtime-learned JSON step ceiling for the active or specified host (`nil` if no truncation observed).
    public func learnedJsonTrajectoryStepCeiling(forHostKey key: String? = nil) -> Int? {
        capabilityProfile(forHostKey: key).learnedJsonStepCeiling
    }

    internal func learnedJsonStepCeiling(for instanceUuidOverride: String? = nil) -> Int? {
        capabilityProfile(forHostKey: capabilityHostKey(for: instanceUuidOverride)).learnedJsonStepCeiling
    }

    internal func recordLearnedJsonStepCeiling(_ ceiling: Int, for instanceUuidOverride: String? = nil) {
        guard ceiling > 0 else { return }
        mutateCapabilityProfile(for: instanceUuidOverride) { profile in
            profile.recordJsonStepCeiling(ceiling)
        }
    }

    internal func isBinaryProtobufStepsUnsupported(for instanceUuidOverride: String? = nil) -> Bool {
        capabilityProfile(forHostKey: capabilityHostKey(for: instanceUuidOverride)).binaryProtobufStepsUnsupported
    }

    internal func recordBinaryProtobufStepsUnsupported(for instanceUuidOverride: String? = nil) {
        mutateCapabilityProfile(for: instanceUuidOverride) { profile in
            profile.recordBinaryProtobufStepsUnsupported()
        }
    }

    internal func observeResponseMetadata(
        headers: [AnyHashable: Any],
        body: [String: JSONValue]?,
        method: String,
        instanceUuidOverride: String?
    ) {
        let bridgeCaps = ProtocolCompatibilityEngine.extractBridgeCapabilities(from: headers)
        let detectedVersion = ProtocolCompatibilityEngine.extractVersionFromHeadersOrBody(
            headers: headers,
            body: body
        )
        mutateCapabilityProfile(for: instanceUuidOverride) { profile in
            profile.recordMethodSupported(method)
            if !bridgeCaps.isEmpty {
                profile.recordBridgeCapabilities(bridgeCaps)
            }
            if let detectedVersion {
                profile.updateReportedVersion(detectedVersion)
            }
        }
    }

    /// Applies one self-healing compatibility mutation (`unknown field` recursive strip or `invalid enum` downgrade)
    /// when a Desktop host returns HTTP 400 / invalid_argument, caching the rule for future requests.
    internal func attemptSelfHealingDowngrade(
        for errorMessage: String,
        method: String,
        body: inout [String: JSONValue],
        instanceUuidOverride: String?
    ) -> Bool {
        let isWhenIdleSend = method == "SendUserCascadeMessage" && (
            body["deliveryStrategy"]?.stringValue == MessageDeliveryStrategy.whenIdle.protoWireName
                || body["delivery_strategy"]?.stringValue == MessageDeliveryStrategy.whenIdle.protoWireName
        )
        if let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: errorMessage) {
            let isDeliveryStrategyKey = unknownField.caseInsensitiveCompare("deliveryStrategy") == .orderedSame
                || unknownField.caseInsensitiveCompare("delivery_strategy") == .orderedSame
            if isWhenIdleSend && isDeliveryStrategyKey {
                mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                    profile.recordStrippedField(unknownField, forMethod: method)
                }
                return false
            }
            let (updated, removed) = ProtocolCompatibilityEngine.recursivelyRemoveField(unknownField, from: body)
            if removed {
                body = updated
                mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                    profile.recordStrippedField(unknownField, forMethod: method)
                }
                return true
            }
        }
        if let invalidEnum = ProtocolCompatibilityEngine.extractInvalidEnumValue(from: errorMessage) {
            if isWhenIdleSend && invalidEnum.caseInsensitiveCompare(MessageDeliveryStrategy.whenIdle.protoWireName) == .orderedSame {
                mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                    profile.recordStrippedField("deliveryStrategy", forMethod: method)
                }
                return false
            }
            if let replacement = ProtocolCompatibilityEngine.downgradedEnumReplacement(for: invalidEnum) {
                let (updated, replaced) = ProtocolCompatibilityEngine.recursivelyReplaceEnumValue(
                    invalidEnum,
                    with: replacement,
                    in: body
                )
                if replaced {
                    body = updated
                    mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                        profile.recordDowngradedEnum(from: invalidEnum, to: replacement, forMethod: method)
                    }
                    return true
                }
            }
            // Secondary fallback for unrecognized future enum values not in the explicit downgrade table:
            // strip the holding JSON key(s) so older Desktop hosts fall back to protobuf default values.
            let (strippedBody, removedKeys) = ProtocolCompatibilityEngine.recursivelyRemoveKeysWithValue(
                invalidEnum,
                from: body
            )
            if !removedKeys.isEmpty {
                let strippedDeliveryStrategy = isWhenIdleSend && removedKeys.contains {
                    $0.caseInsensitiveCompare("deliveryStrategy") == .orderedSame
                        || $0.caseInsensitiveCompare("delivery_strategy") == .orderedSame
                }
                mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                    for key in removedKeys {
                        profile.recordStrippedField(key, forMethod: method)
                    }
                }
                if strippedDeliveryStrategy { return false }
                body = strippedBody
                return true
            }
        }
        return false
    }

    // MARK: - Core Unary RPC (`Sendable` JSONValue & Binary Protobuf)

    public func callUnaryJSON(
        method: String,
        body: [String: JSONValue] = [:],
        instanceUuidOverride: String? = nil,
        allowCrossHostFailover: Bool = false,
        timeoutInterval: TimeInterval? = nil,
        respectNegativeCache: Bool = true,
        allowStripUnknownFields: Bool = true,
        bypassMetadataShedding: Bool = false
    ) async throws -> [String: JSONValue] {
        try await callUnaryJSONInternal(
            method: method,
            body: body,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: allowCrossHostFailover,
            timeoutInterval: timeoutInterval,
            respectNegativeCache: respectNegativeCache,
            allowStripUnknownFields: allowStripUnknownFields,
            allowTimeoutPoolResetRetry: true,
            bypassMetadataShedding: bypassMetadataShedding
        )
    }

    internal func callUnaryJSONInternal(
        method: String,
        body: [String: JSONValue] = [:],
        instanceUuidOverride: String? = nil,
        allowCrossHostFailover: Bool = false,
        timeoutInterval: TimeInterval? = nil,
        respectNegativeCache: Bool = true,
        allowStripUnknownFields: Bool = true,
        allowTimeoutPoolResetRetry: Bool = true,
        bypassMetadataShedding: Bool = false
    ) async throws -> [String: JSONValue] {
        // Inverse-allowlist negative cache: fast-fail any non-core RPC previously rejected as
        // unimplemented by this host (even future optional RPCs not yet assigned a HostCapability).
        if respectNegativeCache,
           HostCapability.shouldNegativeCacheOnUnimplemented(method) {
            let profile = capabilityProfile(forHostKey: capabilityHostKey(for: instanceUuidOverride))
            if profile.isMethodKnownUnsupported(method) {
                throw AntigravityRPCError.httpError(
                    statusCode: 501,
                    body: "unimplemented (cached): \(method)"
                )
            }
        }

        if channel == .cloudRelay {
            let relayTimeout = timeoutInterval.map { max($0, 10.0) }
            return try await callCloudRelayUnaryJSON(
                method: method,
                body: body,
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: allowCrossHostFailover,
                timeoutInterval: relayTimeout,
                allowStripUnknownFields: allowStripUnknownFields,
                allowTimeoutPoolResetRetry: allowTimeoutPoolResetRetry,
                bypassMetadataShedding: bypassMetadataShedding
            )
        }

        let url = endpointURL.appendingPathComponent("\(Self.servicePrefix)/\(method)")
        let profile = capabilityProfile(forHostKey: capabilityHostKey(for: instanceUuidOverride))
        var workingBody = allowStripUnknownFields
            ? ProtocolCompatibilityEngine.applyKnownDowngrades(
                to: body,
                method: method,
                profile: profile
            )
            : body

        for attempt in 1...8 {
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue("1", forHTTPHeaderField: "Connect-Protocol-Version")
            if let timeoutInterval {
                request.timeoutInterval = timeoutInterval
            }
            applyAuthHeaders(to: &request)
            request.httpBody = try JSONEncoder().encode(workingBody)

            let (data, response) = try await urlSession.data(for: request)
            guard let http = response as? HTTPURLResponse else {
                throw AntigravityRPCError.invalidEndpoint
            }
            // Capture Bridge version / capability headers even on non-2xx responses
            let bridgeCaps = ProtocolCompatibilityEngine.extractBridgeCapabilities(from: http.allHeaderFields)
            let headerVer = ProtocolCompatibilityEngine.extractVersionFromHeadersOrBody(headers: http.allHeaderFields)
            if !bridgeCaps.isEmpty || headerVer != nil {
                mutateCapabilityProfile(for: instanceUuidOverride) { p in
                    if !bridgeCaps.isEmpty { p.recordBridgeCapabilities(bridgeCaps) }
                    if let headerVer { p.updateReportedVersion(headerVer) }
                }
            }

            if http.statusCode == 401 || http.statusCode == 403 {
                let text = String(data: data, encoding: .utf8) ?? "Unauthorized"
                throw AntigravityRPCError.unauthorized(text)
            }
            guard (200..<300).contains(http.statusCode) else {
                let text = String(data: data, encoding: .utf8) ?? ""
                if allowStripUnknownFields, http.statusCode == 400, attempt < 8,
                   attemptSelfHealingDowngrade(
                       for: text,
                       method: method,
                       body: &workingBody,
                       instanceUuidOverride: instanceUuidOverride
                   ) {
                    continue
                }
                if ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: http.statusCode, body: text),
                   HostCapability.shouldNegativeCacheOnUnimplemented(method) {
                    mutateCapabilityProfile(for: instanceUuidOverride) { p in
                        p.recordMethodUnsupported(method)
                    }
                }
                throw AntigravityRPCError.httpError(statusCode: http.statusCode, body: text)
            }
            if data.isEmpty {
                observeResponseMetadata(
                    headers: http.allHeaderFields,
                    body: nil,
                    method: method,
                    instanceUuidOverride: instanceUuidOverride
                )
                return [:]
            }
            guard let decoded = try? JSONDecoder().decode([String: JSONValue].self, from: data) else {
                throw AntigravityRPCError.decodingError("Expected JSON object from \(method)")
            }
            observeResponseMetadata(
                headers: http.allHeaderFields,
                body: decoded,
                method: method,
                instanceUuidOverride: instanceUuidOverride
            )
            return decoded
        }
        return [:]
    }

    internal func callCloudRelayUnaryJSON(
        method: String,
        body: [String: JSONValue],
        instanceUuidOverride: String? = nil,
        allowCrossHostFailover: Bool = false,
        timeoutInterval: TimeInterval? = nil,
        allowStripUnknownFields: Bool = true,
        allowTimeoutPoolResetRetry: Bool = true,
        bypassMetadataShedding: Bool = false
    ) async throws -> [String: JSONValue] {
        if Self.localDesktopOnlyMethods.contains(method) {
            mutateCapabilityProfile(for: instanceUuidOverride) { p in
                p.recordMethodUnsupported(method)
            }
            throw AntigravityRPCError.httpError(
                statusCode: 501,
                body: "\(method) is only available when connected directly to a local desktop workspace."
            )
        }

        let isCloudBackendRequest = body["backend"]?.stringValue == "BACKEND_TYPE_REMOTE_AICODE"
            || body["backendType"]?.stringValue == "BACKEND_TYPE_REMOTE_AICODE"
        let effectiveCrossHostFailover = allowCrossHostFailover || isCloudBackendRequest

        let sanitized = try await sanitizeCloudRelayPayload(method: method, body: body)
        let profile = capabilityProfile(forHostKey: capabilityHostKey(for: instanceUuidOverride))
        var workingBody = ProtocolCompatibilityEngine.applyKnownDowngrades(
            to: sanitized,
            method: method,
            profile: profile
        )
        if !allowStripUnknownFields {
            if let probedBackend = sanitized["backend"] {
                workingBody["backend"] = probedBackend
            }
            if let probedBackendType = sanitized["backendType"] {
                workingBody["backendType"] = probedBackendType
            }
        }
        let directCascadeId = body["cascadeId"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let requestCascadeId = directCascadeId.isEmpty
            ? (body["interaction"]?.objectValue?["trajectoryId"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
            : directCascadeId

        for attempt in 1...8 {
            let encodedPayload = workingBody.isEmpty ? Data("{}".utf8) : try JSONEncoder().encode(workingBody)
            let rawRespData: Data
            let respHeaders: [String: String]
            let actualTargetUuid: String
            do {
                let res = try await callCloudRelayProxyCommandWithTarget(
                    method: method,
                    payload: encodedPayload,
                    contentType: "application/json",
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: effectiveCrossHostFailover,
                    timeoutInterval: timeoutInterval,
                    allowTimeoutPoolResetRetry: allowTimeoutPoolResetRetry,
                    bypassMetadataShedding: bypassMetadataShedding
                )
                rawRespData = res.payload
                respHeaders = res.headers
                actualTargetUuid = res.targetUuid
            } catch let err {
                if case let AntigravityRPCError.httpError(statusCode, errBody) = err,
                   allowStripUnknownFields, attempt < 8,
                   (statusCode == 400
                       || ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: errBody) != nil
                       || ProtocolCompatibilityEngine.extractInvalidEnumValue(from: errBody) != nil),
                   attemptSelfHealingDowngrade(
                       for: errBody,
                       method: method,
                       body: &workingBody,
                       instanceUuidOverride: instanceUuidOverride
                   ) {
                    continue
                }
                if ProtocolCompatibilityEngine.isMethodMissingOnHost(method, error: err),
                   HostCapability.shouldNegativeCacheOnUnimplemented(method) {
                    mutateCapabilityProfile(for: instanceUuidOverride) { p in
                        p.recordMethodUnsupported(method)
                    }
                }
                throw err
            }
            let respData = Self.unwrapConnectFramedPayloadIfNeeded(rawRespData)
            if respData.isEmpty {
                observeResponseMetadata(
                    headers: respHeaders,
                    body: nil,
                    method: method,
                    instanceUuidOverride: actualTargetUuid
                )
                if !requestCascadeId.isEmpty
                    && method != "StartCascade"
                    && !Self.trajectoryReadMethods.contains(method) {
                    recordPinnedInstance(for: requestCascadeId, instanceUuid: actualTargetUuid)
                }
                return [:]
            }
            if let decoded = try? JSONDecoder().decode([String: JSONValue].self, from: respData) {
                if let code = decoded["code"]?.stringValue,
                   let message = decoded["message"]?.stringValue,
                   decoded.count <= 3 {
                    let combinedError = "\(code): \(message)"
                    if allowStripUnknownFields, attempt < 8,
                       attemptSelfHealingDowngrade(
                           for: combinedError,
                           method: method,
                           body: &workingBody,
                           instanceUuidOverride: actualTargetUuid
                       ) {
                        continue
                    }
                    let statusCode: Int
                    if ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: 400, body: combinedError) {
                        statusCode = 501
                    } else if code.caseInsensitiveCompare("not_found") == .orderedSame {
                        statusCode = 404
                    } else {
                        statusCode = 400
                    }
                    if statusCode == 501,
                       HostCapability.shouldNegativeCacheOnUnimplemented(method) {
                        mutateCapabilityProfile(for: actualTargetUuid) { p in
                            p.recordMethodUnsupported(method)
                        }
                    }
                    throw AntigravityRPCError.httpError(statusCode: statusCode, body: combinedError)
                }
                observeResponseMetadata(
                    headers: respHeaders,
                    body: decoded,
                    method: method,
                    instanceUuidOverride: actualTargetUuid
                )
                let pinCascadeId = (method == "StartCascade")
                    ? (Self.extractServerCascadeId(from: decoded) ?? "")
                    : requestCascadeId
                if !pinCascadeId.isEmpty && !Self.trajectoryReadMethods.contains(method) {
                    recordPinnedInstance(for: pinCascadeId, instanceUuid: actualTargetUuid)
                }
                return decoded
            }
            let rawText = String(data: respData, encoding: .utf8) ?? ""
            if allowStripUnknownFields, attempt < 8,
               attemptSelfHealingDowngrade(
                   for: rawText,
                   method: method,
                   body: &workingBody,
                   instanceUuidOverride: actualTargetUuid
               ) {
                continue
            }
            if ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: 400, body: rawText) {
                if HostCapability.shouldNegativeCacheOnUnimplemented(method) {
                    mutateCapabilityProfile(for: actualTargetUuid) { p in
                        p.recordMethodUnsupported(method)
                    }
                }
                throw AntigravityRPCError.httpError(statusCode: 501, body: rawText)
            }
            throw AntigravityRPCError.decodingError("Expected JSON object from Cloud Relay \(method)")
        }
        return [:]
    }

    internal static func unwrapConnectFramedPayloadIfNeeded(_ data: Data) -> Data {
        guard data.count >= 5 else { return data }
        let firstByte = data[data.startIndex]
        guard firstByte == 0x00 || firstByte == 0x01 else { return data }
        var parser = ConnectStreamParser()
        let frames = parser.feed(data)
        let nonTrailerFrames = frames.filter { !$0.isEndStream }
        guard !nonTrailerFrames.isEmpty else { return data }
        var out = Data()
        for frame in nonTrailerFrames {
            let decoded = frame.isCompressed
                ? CloudRelayJSPBCodec.decompressPayloadIfNeeded(frame.payload)
                : frame.payload
            out.append(decoded)
        }
        return out.isEmpty ? data : out
    }

    internal func selectReachableRelayUuid(
        preferred: String?,
        allowCrossHostFailover: Bool = false,
        isWrite: Bool = false,
        cascadeId: String? = nil,
        pinnedTarget: String? = nil
    ) -> String? {
        let explicitOverride = (preferred?.isEmpty == false) ? preferred : nil
        let effectivePinned = (pinnedTarget?.isEmpty == false) ? pinnedTarget : nil
        let candidate = effectivePinned ?? explicitOverride ?? resolvedInstanceUuid

        func finish(_ chosen: String?, reason: String) -> String? {
            recordTargetSelectionTrace(
                originalTargetRaw: preferred,
                pinnedTargetRaw: pinnedTarget,
                finalTargetRaw: chosen,
                selectionReason: reason,
                isWrite: isWrite,
                cascadeId: cascadeId
            )
            return chosen
        }

        guard !cachedRelayInstances.isEmpty else {
            return finish(candidate, reason: effectivePinned != nil ? "pinned_no_cache" : "unverified_no_cache")
        }
        if let candidate {
            if let exact = cachedRelayInstances.first(where: { $0.uuid == candidate }),
               exact.status.isReachable,
               !isRelayInstanceInDeadCooldown(candidate) {
                let reason: String
                if effectivePinned != nil && candidate == effectivePinned {
                    reason = "pinned_exact_online"
                } else if explicitOverride != nil && candidate == explicitOverride {
                    reason = "explicit_exact_online"
                } else {
                    reason = "resolved_exact_online"
                }
                return finish(candidate, reason: reason)
            }
            if isRelayInstanceInDeadCooldown(candidate) {
                return finish(nil, reason: isWrite ? "blocked_write_cooldown_no_drift" : "blocked_cooldown_no_drift")
            }
        }

        // Writes MUST NEVER speculatively switch hosts.
        if isWrite {
            if allowCrossHostFailover && effectivePinned == nil && explicitOverride == nil,
               let anyOnline = cachedRelayInstances.first(where: { $0.status.isReachable && !isRelayInstanceInDeadCooldown($0.uuid) }) {
                return finish(anyOnline.uuid, reason: "cloud_write_unpinned_online")
            }
            return finish(nil, reason: "blocked_write_no_host_switch")
        }

        // When a cascade is pinned or explicit target is provided for a local session,
        // NEVER migrate solely because target is offline, in cooldown, plain display name collides,
        // or another host is online.
        if (effectivePinned != nil || explicitOverride != nil) && !allowCrossHostFailover {
            return finish(nil, reason: effectivePinned != nil ? "blocked_pinned_offline_no_drift" : "blocked_explicit_offline_no_drift")
        }

        if explicitOverride == nil && effectivePinned == nil,
           let candidate,
           let seedInst = cachedRelayInstances.first(where: { $0.uuid == candidate }),
           let familyOnline = cachedRelayInstances.first(where: {
               $0.status.isReachable
                   && !isRelayInstanceInDeadCooldown($0.uuid)
                   && Self.hasVerifiedSameHostIdentity(candidate: $0, reference: seedInst)
           }) {
            self.resolvedInstanceUuid = familyOnline.uuid
            return finish(familyOnline.uuid, reason: "rotated_verified_same_host")
        }

        // Cross-host failover is ONLY allowed for Cloud / host-agnostic RPCs (`allowCrossHostFailover == true`).
        if allowCrossHostFailover {
            let preferredResolved = resolvedInstanceUuid.flatMap { resUuid in
                cachedRelayInstances.contains(where: {
                    $0.uuid == resUuid && $0.status.isReachable && !isRelayInstanceInDeadCooldown(resUuid)
                }) ? resUuid : nil
            }
            let anyOnline = cachedRelayInstances.first(where: {
                $0.status.isReachable && !isRelayInstanceInDeadCooldown($0.uuid)
            })
            if let liveBest = preferredResolved ?? anyOnline?.uuid {
                return finish(liveBest, reason: "cloud_cross_host_failover")
            }
        }

        if let candidate,
           cachedRelayInstances.contains(where: { $0.uuid == candidate && !$0.status.isReachable }) {
            return finish(nil, reason: "blocked_target_offline")
        }
        return finish(candidate, reason: "fallback_candidate")
    }

    internal func callCloudRelayProxyCommand(
        method: String,
        payload: Data,
        contentType: String,
        instanceUuidOverride: String? = nil,
        allowCrossHostFailover: Bool = false,
        timeoutInterval: TimeInterval? = nil,
        ignoreCachedOfflineStatus: Bool = false
    ) async throws -> (payload: Data, headers: [String: String]) {
        let res = try await callCloudRelayProxyCommandWithTarget(
            method: method,
            payload: payload,
            contentType: contentType,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: allowCrossHostFailover,
            timeoutInterval: timeoutInterval,
            ignoreCachedOfflineStatus: ignoreCachedOfflineStatus
        )
        return (res.payload, res.headers)
    }

    internal func callCloudRelayProxyCommandWithTarget(
        method: String,
        payload: Data,
        contentType: String,
        instanceUuidOverride: String? = nil,
        allowCrossHostFailover: Bool = false,
        timeoutInterval: TimeInterval? = nil,
        ignoreCachedOfflineStatus: Bool = false,
        allowTimeoutPoolResetRetry: Bool = true,
        bypassMetadataShedding: Bool = false
    ) async throws -> (payload: Data, headers: [String: String], targetUuid: String) {
        if !bypassMetadataShedding && Self.nonCriticalMetadataRpcMethods.contains(method) && isMetadataSheddingActive() {
            shedMetadataRpcCount += 1
            throw AntigravityRPCError.httpError(
                statusCode: 503,
                body: "Deferred non-critical metadata RPC (\(method)) during weak-network recovery"
            )
        }
        if !ignoreCachedOfflineStatus && instanceUuidOverride == nil && resolvedInstanceUuid == nil {
            _ = try await resolveCloudRelayInstance(
                preferredIdentifier: targetInstanceIdentifier,
                allowCrossHostFallback: allowCrossHostFailover,
                timeoutInterval: timeoutInterval
            )
        } else if !ignoreCachedOfflineStatus && cachedRelayInstances.isEmpty {
            if let refreshed = try? await listRelayInstances(timeoutInterval: min(timeoutInterval ?? 6.0, 6.0)),
               !refreshed.isEmpty {
                self.cachedRelayInstances = refreshed
            }
        }

        let isMutatingWrite = !Self.nonCriticalMetadataRpcMethods.contains(method)
            && ![
                "GetWorkspaceInfos", "GetAllCascadeTrajectories", "GetWorkingDirectories",
                "GetCascadeTrajectorySteps", "GetCascadeTrajectory", "GetUserStatus",
                "RetrieveUserQuotaSummary", "GetPermissionSettings", "GetCascadeModelConfigs",
                "GetAvailableModels", "GetAllCustomAgentConfigs",
                "ListProjects", "ReadProject", "GetRepoInfos",
                "SearchFiles", "SearchWorkspaceFiles", "ReadDir",
            ].contains(method)

        let resolvedTargetUuid: String? = {
            if ignoreCachedOfflineStatus, let explicit = instanceUuidOverride, !explicit.isEmpty {
                return explicit
            }
            if let reachable = selectReachableRelayUuid(
                preferred: instanceUuidOverride,
                allowCrossHostFailover: isMutatingWrite ? false : allowCrossHostFailover,
                isWrite: isMutatingWrite
            ), !reachable.isEmpty {
                return reachable
            }
            if Self.explicitUserInteractiveWriteMethods.contains(method) {
                // Never locally block explicit user actions (Submit approval / Send / Start / Cancel)
                // with a fake client-side 503 when cachedRelayInstances holds a stale DISCONNECTED stamp:
                // attempt the EXACT target UUID live against Google Cloud Relay (NEVER switching hosts!).
                let directTarget = (instanceUuidOverride?.isEmpty == false ? instanceUuidOverride : nil)
                    ?? (resolvedInstanceUuid?.isEmpty == false ? resolvedInstanceUuid : nil)
                if let directTarget {
                    recordTargetSelectionTrace(
                        originalTargetRaw: instanceUuidOverride,
                        pinnedTargetRaw: instanceUuidOverride,
                        finalTargetRaw: directTarget,
                        selectionReason: "interactive_write_exact_target_bypass",
                        isWrite: true
                    )
                    Self.logStepSyncDiagnostic("ProxyCommand interactive-write bypass local-offline method=\(method) target=\(String(directTarget.prefix(8)))")
                    return directTarget
                }
            }
            return nil
        }()
        guard let initialTargetUuid = resolvedTargetUuid, !initialTargetUuid.isEmpty else {
            throw AntigravityRPCError.httpError(
                statusCode: 503,
                body: "Selected Antigravity Desktop host is offline"
            )
        }

        if method == "HandleCascadeUserInteraction", let owner = instanceUuidOverride,
           !owner.isEmpty, owner != initialTargetUuid {
            throw AntigravityRPCError.httpError(statusCode: 409, body: "Approval host changed")
        }
        if isMutatingWrite {
            invalidateReadMicroCache(targetUuid: initialTargetUuid)
            let result = try await executeCloudRelayProxyCommandWithTargetUncoalesced(
                method: method,
                payload: payload,
                contentType: contentType,
                initialTargetUuid: initialTargetUuid,
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: allowCrossHostFailover,
                timeoutInterval: timeoutInterval,
                ignoreCachedOfflineStatus: ignoreCachedOfflineStatus,
                allowTimeoutPoolResetRetry: allowTimeoutPoolResetRetry
            )
            invalidateReadMicroCache(targetUuid: result.targetUuid)
            if result.targetUuid != initialTargetUuid {
                invalidateReadMicroCache(targetUuid: initialTargetUuid)
            }
            return result
        }

        if enableReadMicroCache,
           !ignoreCachedOfflineStatus,
           timeoutInterval == nil,
           let cacheTtl = Self.microCacheTtlSeconds(for: method) {
            let cacheKey = "mc|\(method)|\(initialTargetUuid)|\(contentType)|\(payload.base64EncodedString())"
            let now = Date()
            if let entry = readMicroCache[cacheKey] {
                let age = now.timeIntervalSince(entry.storedAt)
                if age >= 0 && age <= cacheTtl {
                    readMicroCacheHitCount += 1
                    return (entry.payload, entry.headers, entry.targetUuid)
                } else {
                    readMicroCache.removeValue(forKey: cacheKey)
                }
            }
        }

        if Self.singleFlightCoalescedProxyMethods.contains(method) {
            let coalescingKey = "proxy|\(method)|\(initialTargetUuid)|\(contentType)|\(ignoreCachedOfflineStatus)|\(payload.base64EncodedString())"
            if let existing = inFlightCoalescedProxyTasks[coalescingKey] {
                coalescedReadHitCount += 1
                return try await existing.task.value
            }
            let taskId = UUID()
            let sharedTask = Task<(payload: Data, headers: [String: String], targetUuid: String), Error> {
                do {
                    let result = try await self.executeCloudRelayProxyCommandWithTargetUncoalesced(
                        method: method,
                        payload: payload,
                        contentType: contentType,
                        initialTargetUuid: initialTargetUuid,
                        instanceUuidOverride: instanceUuidOverride,
                        allowCrossHostFailover: allowCrossHostFailover,
                        timeoutInterval: timeoutInterval,
                        ignoreCachedOfflineStatus: ignoreCachedOfflineStatus,
                        allowTimeoutPoolResetRetry: allowTimeoutPoolResetRetry
                    )
                    self.clearInFlightCoalescedProxyTask(key: coalescingKey, id: taskId)
                    return result
                } catch {
                    self.clearInFlightCoalescedProxyTask(key: coalescingKey, id: taskId)
                    throw error
                }
            }
            inFlightCoalescedProxyTasks[coalescingKey] = (id: taskId, task: sharedTask)
            return try await sharedTask.value
        }

        return try await executeCloudRelayProxyCommandWithTargetUncoalesced(
            method: method,
            payload: payload,
            contentType: contentType,
            initialTargetUuid: initialTargetUuid,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: allowCrossHostFailover,
            timeoutInterval: timeoutInterval,
            ignoreCachedOfflineStatus: ignoreCachedOfflineStatus,
            allowTimeoutPoolResetRetry: allowTimeoutPoolResetRetry
        )
    }

    private func executeCloudRelayProxyCommandWithTargetUncoalesced(
        method: String,
        payload: Data,
        contentType: String,
        initialTargetUuid: String,
        instanceUuidOverride: String?,
        allowCrossHostFailover: Bool,
        timeoutInterval: TimeInterval?,
        ignoreCachedOfflineStatus: Bool,
        allowTimeoutPoolResetRetry: Bool = true
    ) async throws -> (payload: Data, headers: [String: String], targetUuid: String) {
        let isPreWarmLeader = await acquirePostResetPreWarmLeader()
        defer { releasePostResetPreWarmLeader(isPreWarmLeader) }
        let originStr = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
        let defaultTimeout = adaptiveDefaultProxyTimeoutSeconds()
        let effectiveRequestTimeout = timeoutInterval ?? (
            Self.explicitUserInteractiveWriteMethods.contains(method)
                ? max(defaultTimeout, Self.interactiveWriteMinTimeoutSeconds)
                : defaultTimeout
        )
        let callStartedAt = Date()
        guard var comps = URLComponents(string: "\(originStr)\(SAPISIDHashGenerator.apiServicePrefix)/ProxyCommand") else {
            throw AntigravityRPCError.invalidEndpoint
        }
        comps.queryItems = [URLQueryItem(name: "$unique", value: method)]
        guard let url = comps.url else {
            throw AntigravityRPCError.invalidEndpoint
        }

        let currentAuthUser = authUser
        let isIdempotentReadMethod: Bool = {
            switch method {
            case "GetWorkspaceInfos", "GetAllCascadeTrajectories", "GetWorkingDirectories",
                 "GetCascadeTrajectorySteps", "GetCascadeTrajectory", "GetUserStatus",
                 "RetrieveUserQuotaSummary", "GetPermissionSettings", "GetCascadeModelConfigs",
                 "GetAvailableModels", "GetAllCustomAgentConfigs",
                 "SearchFiles", "SearchWorkspaceFiles", "ReadDir":
                return true
            default:
                return false
            }
        }()
        // Only lightweight core liveness/sync probe RPCs self-heal client-side `.timedOut` via a
        // 1-shot unary pool reset + retry. Heavy trajectory reads short-circuit timeouts and
        // non-critical metadata RPCs avoid double-firing.
        let isTimeoutRetryableMethod: Bool = {
            switch method {
            case "GetWorkspaceInfos", "GetAllCascadeTrajectories", "GetWorkingDirectories":
                return true
            default:
                return false
            }
        }()

        func sendOnce(
            to targetUuid: String,
            authUserOverride: String? = nil,
            didRetryInvalidApiKey: Bool = false,
            didRetrySilentRenewal: Bool = false,
            didRetryTransportReset: Bool = false
        ) async throws -> (payload: Data, headers: [String: String], targetUuid: String) {
            let activeApiKey = await resolveRelayApiKey()
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.cachePolicy = .reloadIgnoringLocalCacheData
            request.timeoutInterval = effectiveRequestTimeout
            #if os(iOS) || os(macOS)
            request.assumesHTTP3Capable = false
            #endif
            SAPISIDHashGenerator.applyApiServiceHeaders(
                to: &request,
                cookieHeader: self.sessionCookie ?? "",
                origin: originStr,
                authUser: authUserOverride ?? currentAuthUser,
                apiKey: activeApiKey,
                isStreaming: false
            )
            request.httpBody = try CloudRelayJSPBCodec.encodeProxyCommandRequest(
                targetInstanceUuid: targetUuid,
                rpcPath: "\(Self.servicePrefix)/\(method)",
                payload: payload,
                contentType: contentType,
                isStreaming: false
            )

            let isP0 = Self.isP0PriorityRelayMethod(method)
            if !isP0 {
                await self.acquireCloudRelayReadPermit()
            }
            defer {
                if !isP0 {
                    self.releaseCloudRelayReadPermit()
                }
            }
            let (data, response): (Data, URLResponse)
            do {
                (data, response) = try await self.urlSession.data(for: request)
            } catch let urlErr as URLError
                where !didRetryTransportReset
                    && ((allowTimeoutPoolResetRetry && isTimeoutRetryableMethod && urlErr.code == .timedOut)
                        || (isIdempotentReadMethod && urlErr.code == .networkConnectionLost)
                        || Self.isPreConnectTransportError(urlErr)) {
                let isDnsGlitch = urlErr.code == .cannotFindHost || urlErr.code == .dnsLookupFailed
                let isPreConnectWriteRetry = !isIdempotentReadMethod && Self.isPreConnectTransportError(urlErr)
                let isTimeoutRetry = urlErr.code == .timedOut
                if !isTimeoutRetry || !self.isPhoneToGoogleHttpSocketRecentlyHealthy() {
                    self.resetTransportConnectionPool(
                        reason: isTimeoutRetry
                            ? "proxy_timeout_retry_\(method)"
                            : (isPreConnectWriteRetry
                                ? "proxy_preconnect_write_retry_\(method)"
                                : (isDnsGlitch ? "proxy_dns_retry_\(method)" : "proxy_transport_retry_\(method)")),
                        force: !isTimeoutRetry,
                        includeStreaming: false
                    )
                }
                if isDnsGlitch && !self.hasCustomURLSessionOverride {
                    try await Task.sleep(nanoseconds: 250_000_000)
                }
                return try await sendOnce(
                    to: targetUuid,
                    authUserOverride: authUserOverride,
                    didRetryInvalidApiKey: didRetryInvalidApiKey,
                    didRetrySilentRenewal: didRetrySilentRenewal,
                    didRetryTransportReset: true
                )
            }
            guard let http = response as? HTTPURLResponse else {
                throw AntigravityRPCError.invalidEndpoint
            }
            self.recordPhoneToGoogleHttpResponse()
            await self.recordResponseSetCookies(from: http, originURL: self.relayOriginURL)
            if http.statusCode == 429 || http.statusCode == 503 {
                if let retryAfter = Self.extractRetryAfterDelaySeconds(from: http) {
                    self.recordRateLimitOrOverloadHint(retryAfterSeconds: retryAfter)
                    if !didRetryTransportReset && isIdempotentReadMethod && hasHandshakeBudgetAtLeast(2.5) {
                        if !self.hasCustomURLSessionOverride {
                            let bounded = remainingHandshakeBudget(min: 0.25, max: retryAfter)
                            try await Task.sleep(nanoseconds: UInt64(bounded * 1_000_000_000))
                        }
                        return try await sendOnce(
                            to: targetUuid,
                            authUserOverride: authUserOverride,
                            didRetryInvalidApiKey: didRetryInvalidApiKey,
                            didRetrySilentRenewal: didRetrySilentRenewal,
                            didRetryTransportReset: true
                        )
                    }
                }
            }
            if !didRetryInvalidApiKey && (http.statusCode == 400 || http.statusCode == 403) {
                let text = String(data: data, encoding: .utf8) ?? ""
                if SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: http.statusCode, responseBody: text),
                   let refreshedKey = await resolveRelayApiKey(forceRefresh: true, rejectedKey: activeApiKey),
                   refreshedKey != activeApiKey {
                    return try await sendOnce(
                        to: targetUuid,
                        authUserOverride: authUserOverride,
                        didRetryInvalidApiKey: true
                    )
                }
            }
            if !didRetrySilentRenewal && (http.statusCode == 401 || http.statusCode == 403),
               await self.attemptSilentSessionRenewal(reason: "http-\(http.statusCode)-ProxyCommand/\(method)") {
                return try await sendOnce(
                    to: targetUuid,
                    authUserOverride: authUserOverride,
                    didRetryInvalidApiKey: didRetryInvalidApiKey,
                    didRetrySilentRenewal: true
                )
            }
            if http.statusCode == 401 || http.statusCode == 403 {
                let text = String(data: data, encoding: .utf8) ?? "Unauthorized"
                throw AntigravityRPCError.unauthorized(text)
            }
            guard (200..<300).contains(http.statusCode) else {
                let text = String(data: data, encoding: .utf8) ?? ""
                throw AntigravityRPCError.httpError(statusCode: http.statusCode, body: text)
            }
            let decoded = try CloudRelayJSPBCodec.decodeProxyCommandResponse(
                data,
                responseHeaders: http.allHeaderFields
            )
            self.clearRelayInstanceHealthCooldown(targetUuid)
            if !Self.nonCriticalMetadataRpcMethods.contains(method) {
                self.recordCoreRelayTransportSuccess(elapsedSeconds: max(0, Date().timeIntervalSince(callStartedAt)))
            }
            if enableReadMicroCache,
               !ignoreCachedOfflineStatus,
               timeoutInterval == nil,
               Self.microCacheTtlSeconds(for: method) != nil {
                let cacheKey = "mc|\(method)|\(targetUuid)|\(contentType)|\(payload.base64EncodedString())"
                if readMicroCache.count >= 32 && readMicroCache[cacheKey] == nil,
                   let firstKey = readMicroCache.keys.first {
                    readMicroCache.removeValue(forKey: firstKey)
                }
                readMicroCache[cacheKey] = ReadMicroCacheEntry(
                    payload: decoded.payload,
                    headers: decoded.headers,
                    targetUuid: targetUuid,
                    storedAt: Date()
                )
            }
            return (decoded.payload, decoded.headers, targetUuid)
        }

        do {
            return try await sendOnce(to: initialTargetUuid)
        } catch let AntigravityRPCError.unauthorized(msg) {
            if ignoreCachedOfflineStatus {
                throw AntigravityRPCError.unauthorized(msg)
            }
            let preferredRetryTarget: String = {
                if let override = instanceUuidOverride, !override.isEmpty {
                    return override
                }
                if let resolved = resolvedInstanceUuid,
                   !resolved.isEmpty,
                   !Self.isWildcardRelayIdentifier(resolved) {
                    return resolved
                }
                return targetInstanceIdentifier
            }()
            if let resolved = try? await resolveCloudRelayInstance(
                preferredIdentifier: preferredRetryTarget,
                allowCrossHostFallback: allowCrossHostFailover,
                timeoutInterval: 6.0
            ), resolved.selected.status.isReachable,
               (resolved.matchedAuthUser != currentAuthUser || resolved.selected.uuid != initialTargetUuid) {
                return try await sendOnce(to: resolved.selected.uuid, authUserOverride: resolved.matchedAuthUser)
            }
            throw AntigravityRPCError.unauthorized(msg)
        } catch let firstErr {
            if firstErr is CancellationError {
                throw firstErr
            }
            let isHeavyInteractiveWrite = Self.explicitUserInteractiveWriteMethods.contains(method)
            let firstIsUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(firstErr)
            let firstIsRelay502Or503: Bool = {
                if case let AntigravityRPCError.httpError(code, _) = firstErr {
                    return code == 502 || code == 503
                }
                return false
            }()
            let error: Error
            if !ignoreCachedOfflineStatus,
               self.isRelayInstanceKnownLive(initialTargetUuid),
               method != "HandleCascadeUserInteraction",
               (firstIsUnregistered || (!isHeavyInteractiveWrite && firstIsRelay502Or503)) {
                // Ride out Desktop's ~1.2-3.4s WebChannel drain/reconnect window transparently without
                // poisoning a live host into dead-instance cooldown or flapping UI to Offline.
                // `INSTANCE_NOT_REGISTERED` is rejected by Google Cloud Relay before reaching Desktop,
                // so a 2-step retry is 100% idempotent even for `StartCascade`/`SendUserCascadeMessage`.
                var latestErr: Error = firstErr
                let graceDelays = self.transientTunnelGraceRetryDelaysNanoseconds(allowSecondRetry: firstIsUnregistered)
                for retryDelayNs in graceDelays {
                    try await Task.sleep(nanoseconds: retryDelayNs)
                    do {
                        return try await sendOnce(to: initialTargetUuid)
                    } catch let retryErr {
                        if retryErr is CancellationError {
                            throw retryErr
                        }
                        latestErr = retryErr
                        if !ProtocolCompatibilityEngine.isInstanceNotRegisteredError(retryErr) {
                            break
                        }
                    }
                }
                error = latestErr
            } else {
                error = firstErr
            }
            let isInstanceUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)
            let isTransportTimeout: Bool = {
                if let urlErr = error as? URLError, urlErr.code == .timedOut {
                    return true
                }
                if case let AntigravityRPCError.httpError(code, _) = error, code == 504 {
                    return true
                }
                return false
            }()
            let isCancelledError: Bool = {
                if error is CancellationError { return true }
                if let urlErr = error as? URLError, urlErr.code == .cancelled { return true }
                return false
            }()
            let isTransientRelayTransportError: Bool = {
                if isCancelledError { return false }
                if isTransportTimeout || error is URLError {
                    return true
                }
                if case let AntigravityRPCError.httpError(code, _) = error {
                    return code == 502 || code == 503 || code == 504
                }
                return false
            }()
            let isTightBudgetTimeout = isTransportTimeout && (timeoutInterval ?? 0) > 0 && (timeoutInterval ?? 0) < 5.0
            let isNonCriticalMetadataRpc = Self.nonCriticalMetadataRpcMethods.contains(method)
            let isBestEffortSearchRpc = Self.bestEffortSearchProxyMethods.contains(method)
            let isBackgroundFallbackRpc = method == "UpdateConversationAnnotations"
                || method == "GetArtifactSnapshots"
                || method == "GetRevisionArtifact"
                || method == "ListBackgroundTasks"
            let isHostHealthVoter = Self.hostHealthVoterProxyMethods.contains(method)
            if isTransientRelayTransportError && !isNonCriticalMetadataRpc && !isBestEffortSearchRpc && !isBackgroundFallbackRpc && !isTightBudgetTimeout {
                self.recordCoreRelayTransportFailure()
            }
            if isInstanceUnregistered && !ignoreCachedOfflineStatus {
                self.markRelayInstanceDead(initialTargetUuid, reasonIsUnregistered: true)
            } else if isHostHealthVoter
                && isTransientRelayTransportError
                && !ignoreCachedOfflineStatus
                && !isTightBudgetTimeout {
                // Only opt-in liveness voter RPCs may count transient failures against host
                // liveness; 2-strike tracking prevents a single edge blip from poisoning a host.
                self.markRelayInstanceDead(initialTargetUuid, reasonIsUnregistered: false)
            }
            if !isNonCriticalMetadataRpc {
                let errTag: String
                if case let AntigravityRPCError.httpError(code, _) = error {
                    errTag = "HTTP \(code)"
                } else {
                    errTag = String(error.localizedDescription.prefix(60))
                }
                let elapsedMs = Int(Date().timeIntervalSince(callStartedAt) * 1000)
                Self.logStepSyncDiagnostic("ProxyCommand fail method=\(method) target=\(String(initialTargetUuid.prefix(8))) err=\(errTag) t=\(elapsedMs)ms")
            }
            let isServerReturnedHttp504: Bool = {
                if case let AntigravityRPCError.httpError(code, body) = error, code == 504 {
                    return !body.lowercased().contains("timed out")
                }
                return false
            }()
            if allowTimeoutPoolResetRetry
                && isTransportTimeout
                && !isCancelledError
                && !isServerReturnedHttp504
                && !self.isPhoneToGoogleHttpSocketRecentlyHealthy()
                && !isHeavyInteractiveWrite
                && !isNonCriticalMetadataRpc
                && !isBestEffortSearchRpc
                && !isBackgroundFallbackRpc
                && !isTightBudgetTimeout
                && !Self.trajectoryReadMethods.contains(method) {
                self.resetTransportConnectionPool(
                    reason: "proxy_timeout_\(method)",
                    force: false,
                    includeStreaming: false
                )
            }
            if ignoreCachedOfflineStatus {
                throw error
            }
            if isNonCriticalMetadataRpc && isTransportTimeout {
                throw error
            }
            let isShortBoundedProbe = (timeoutInterval ?? 0) > 0 && (timeoutInterval ?? 0) <= 10.0
            if isShortBoundedProbe && !isInstanceUnregistered && !allowCrossHostFailover {
                throw error
            }
            let isHttp404: Bool = {
                if case let AntigravityRPCError.httpError(code, _) = error {
                    return code == 404
                }
                return false
            }()
            let isTrajectoryNotFound = ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error)
            let isNonIdempotentWrite = isHeavyInteractiveWrite || method == "HandleCascadeUserInteraction"
            let shouldFailover: Bool = {
                if isTrajectoryNotFound || method == "HandleCascadeUserInteraction" { return false }
                if isInstanceUnregistered { return true }
                // Never silently fail over non-idempotent write RPCs (`SendUserCascadeMessage`, `StartCascade`,
                // `HandleCascadeUserInteraction`) to a sibling Desktop window on ambiguous 502/503/504/URLError drops —
                // the original window may already have accepted the write, and retrying elsewhere risks duplicates.
                if isNonIdempotentWrite { return false }
                if error is URLError { return true }
                if case let AntigravityRPCError.httpError(code, _) = error {
                    return code == 404 || code == 502 || code == 503 || code == 504
                }
                return false
            }()
            if shouldFailover {
                let prevNameForTarget = self.cachedRelayInstances.first(where: { $0.uuid == initialTargetUuid })?.name
                if let refreshedRaw = try? await listRelayInstances(timeoutInterval: min(timeoutInterval ?? 6.0, 6.0)),
                   !refreshedRaw.isEmpty {
                    let refreshed = self.applyHealthCooldowns(to: refreshedRaw, respectDeadCooldown: true)
                    self.cachedRelayInstances = refreshed
                    // An HTTP 404 from a still-online instance means the RPC method itself is unimplemented
                    // (e.g. GetWorkspaceInfos) — NEVER fail over to another host on an application-level 404!
                    if isHttp404 && !isInstanceUnregistered && refreshed.contains(where: { $0.uuid == initialTargetUuid && $0.status.isReachable }) {
                        throw error
                    }
                    let fallbackHostSeed: String = {
                        let trimmed = initialHostName.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty,
                              trimmed.caseInsensitiveCompare("Antigravity Desktop") != .orderedSame,
                              trimmed.caseInsensitiveCompare("MacBook Pro") != .orderedSame,
                              trimmed.caseInsensitiveCompare("Desktop") != .orderedSame,
                              !Self.isWildcardRelayIdentifier(trimmed) else {
                            return ""
                        }
                        return trimmed
                    }()
                    let familySeed = refreshed.first(where: { $0.uuid == initialTargetUuid })?.name
                        ?? prevNameForTarget
                        ?? (instanceUuidOverride == nil && !Self.isWildcardRelayIdentifier(targetInstanceIdentifier) ? targetInstanceIdentifier : fallbackHostSeed)
                    let sameFamilyAlt: RelayInstanceInfo? = !familySeed.isEmpty
                        ? refreshed.first(where: {
                            $0.uuid != initialTargetUuid
                                && $0.status.isReachable
                                && !self.isRelayInstanceInTimeoutCooldown($0.uuid)
                                && $0.sameHostFamily(as: familySeed)
                        })
                        : nil
                    let crossHostAlt: RelayInstanceInfo? = allowCrossHostFailover
                        ? refreshed.first(where: {
                            $0.uuid != initialTargetUuid
                                && $0.status.isReachable
                                && !self.isRelayInstanceInTimeoutCooldown($0.uuid)
                        })
                        : nil
                    if let altInst = sameFamilyAlt ?? crossHostAlt {
                        if instanceUuidOverride == nil || self.resolvedInstanceUuid == initialTargetUuid {
                            self.resolvedInstanceUuid = altInst.uuid
                        }
                        return try await sendOnce(to: altInst.uuid)
                    }
                }
            }
            throw error
        }
    }

    internal func sanitizeCloudRelayPayload(
        method: String,
        body: [String: JSONValue]
    ) async throws -> [String: JSONValue] {
        let desktopMetadata: JSONValue = .object([
            "ideName": .string("antigravity"),
            "extensionName": .string("antigravity"),
            "locale": .string("en")
        ])

        switch method {
        case "StartCascade":
            var clean: [String: JSONValue] = [
                "metadata": desktopMetadata,
                "source": .string("CORTEX_TRAJECTORY_SOURCE_CASCADE_CLIENT")
            ]
            if let backend = body["backend"]?.stringValue, !backend.isEmpty {
                clean["backend"] = .string(backend)
            }
            if let backendType = body["backendType"]?.stringValue, !backendType.isEmpty {
                clean["backendType"] = .string(backendType)
            }
            if let projEnv = body["projectEnvConfig"] {
                clean["projectEnvConfig"] = projEnv
            } else if let uris = body["workspaceUris"], uris.arrayValue?.isEmpty == false {
                clean["workspaceUris"] = uris
            }
            return clean

        case "SendUserCascadeMessage":
            var cleanItems: [JSONValue] = []
            if let rawItems = body["items"]?.arrayValue {
                for entry in rawItems {
                    guard let obj = entry.objectValue else { continue }
                    if let text = obj["text"]?.stringValue {
                        cleanItems.append(.object(["text": .string(text)]))
                    } else {
                        let itemObj = obj["item"]?.objectValue ?? obj
                        if let fileObj = itemObj["file"]?.objectValue,
                           let absUri = fileObj["absoluteUri"]?.stringValue ?? fileObj["absolutePathUri"]?.stringValue,
                           !absUri.isEmpty {
                            cleanItems.append(.object(["item": .object(["file": .object(["absoluteUri": .string(absUri)])])]))
                        } else if let dirObj = itemObj["directory"]?.objectValue,
                                  let absUri = dirObj["absoluteUri"]?.stringValue ?? dirObj["absolutePathUri"]?.stringValue,
                                  !absUri.isEmpty {
                            cleanItems.append(.object(["item": .object(["directory": .object(["absoluteUri": .string(absUri)])])]))
                        } else {
                            let passthroughKeys = [
                                "rule", "conversation", "plugin", "slashCommand",
                                "terminal", "fileLineRange", "textBlock", "googleDrive",
                                "media", "codeQuote", "mention"
                            ]
                            for key in passthroughKeys {
                                if let subObj = itemObj[key]?.objectValue {
                                    cleanItems.append(.object(["item": .object([key: .object(subObj)])]))
                                    break
                                }
                            }
                        }
                    }
                }
            }
            if cleanItems.isEmpty, let fallbackText = body["userResponse"]?.stringValue, !fallbackText.isEmpty {
                cleanItems.append(.object(["text": .string(fallbackText)]))
            }

            var clean: [String: JSONValue] = [
                "cascadeId": body["cascadeId"] ?? .string(""),
                "items": .array(cleanItems),
                "metadata": desktopMetadata
            ]
            if let backend = body["backend"]?.stringValue, !backend.isEmpty {
                clean["backend"] = .string(backend)
            }
            if let backendType = body["backendType"]?.stringValue, !backendType.isEmpty {
                clean["backendType"] = .string(backendType)
            }
            if let deliveryStrategy = body["deliveryStrategy"]?.stringValue,
               !deliveryStrategy.isEmpty,
               deliveryStrategy != "MESSAGE_DELIVERY_STRATEGY_UNSPECIFIED" {
                clean["deliveryStrategy"] = .string(deliveryStrategy)
            }
            if let clientMessageId = body["clientMessageId"]?.stringValue,
               !clientMessageId.isEmpty {
                clean["clientMessageId"] = .string(clientMessageId)
            }

            if let rawMedia = body["media"]?.arrayValue, !rawMedia.isEmpty {
                var cleanMedia: [JSONValue] = []
                for entry in rawMedia {
                    guard let m = entry.objectValue else { continue }
                    let inlineData = m["inlineData"]?.stringValue ?? m["inlineBase64Data"]?.stringValue
                    let uri = m["uri"]?.stringValue
                    if (inlineData ?? "").isEmpty && (uri ?? "").isEmpty { continue }
                    var cleanEntry: [String: JSONValue] = [
                        "mimeType": .string(m["mimeType"]?.stringValue ?? "image/jpeg")
                    ]
                    if let inlineData, !inlineData.isEmpty {
                        cleanEntry["inlineData"] = .string(inlineData)
                    }
                    if let desc = m["description"]?.stringValue, !desc.isEmpty {
                        cleanEntry["description"] = .string(desc)
                    }
                    if let uri, uri.hasPrefix("https://") || uri.hasPrefix("http://") {
                        cleanEntry["uri"] = .string(uri)
                    }
                    if let thumb = m["thumbnail"]?.stringValue, !thumb.isEmpty {
                        cleanEntry["thumbnail"] = .string(thumb)
                    }
                    if let duration = m["durationSeconds"] {
                        cleanEntry["durationSeconds"] = duration
                    }
                    cleanMedia.append(.object(cleanEntry))
                }
                if !cleanMedia.isEmpty {
                    clean["media"] = .array(cleanMedia)
                }
            }

            if var cascadeCfg = body["cascadeConfig"]?.objectValue,
               var plannerCfg = cascadeCfg["plannerConfig"]?.objectValue {
                // Ensure conversational.plannerMode is ALWAYS valid upstream enum (`CONVERSATIONAL_PLANNER_MODE_DEFAULT`)
                if var convObj = plannerCfg["conversational"]?.objectValue {
                    let rawMode = convObj["plannerMode"]?.stringValue ?? ""
                    if rawMode != "CONVERSATIONAL_PLANNER_MODE_DEFAULT" && rawMode != "CONVERSATIONAL_PLANNER_MODE_READ_ONLY" {
                        convObj["plannerMode"] = .string("CONVERSATIONAL_PLANNER_MODE_DEFAULT")
                    }
                    plannerCfg["conversational"] = .object(convObj)
                }

                // Preserve thinkingEffort, agentPersona, and permissionPreset on Cloud Relay
                if let modelCfgObj = body["modelConfig"]?.objectValue {
                    if let effort = modelCfgObj["thinkingEffort"]?.stringValue, !effort.isEmpty {
                        plannerCfg["thinkingEffort"] = .string(effort)
                    }
                    if let persona = modelCfgObj["agentPersona"]?.stringValue,
                       !persona.isEmpty, persona != "Default" {
                        plannerCfg["agentPersona"] = .string(persona)
                    }
                    if let permPreset = modelCfgObj["permissionPreset"]?.stringValue, !permPreset.isEmpty {
                        plannerCfg["permissionPreset"] = .string(permPreset)
                    }
                }

                let reqModelObj = plannerCfg["requestedModel"]?.objectValue
                let requestedModel = reqModelObj?["model"]?.stringValue ?? reqModelObj?["alias"]?.stringValue ?? ""
                let isAlias = (reqModelObj?["alias"]?.stringValue != nil)
                let (defaultModel, validModels) = await ensureUpstreamModelCatalog()

                if !validModels.isEmpty && !validModels.contains(requestedModel) {
                    if let defaultModel, !defaultModel.isEmpty {
                        plannerCfg["requestedModel"] = .object(["model": .string(defaultModel)])
                        if plannerCfg["planModel"] != nil && defaultModel.hasPrefix("MODEL_") {
                            plannerCfg["planModel"] = .string(defaultModel)
                        }
                    } else {
                        plannerCfg.removeValue(forKey: "requestedModel")
                        plannerCfg.removeValue(forKey: "planModel")
                    }
                } else if validModels.isEmpty && !isAlias && (!requestedModel.hasPrefix("MODEL_") || requestedModel.contains(" ")) {
                    if let defaultModel, !defaultModel.isEmpty {
                        plannerCfg["requestedModel"] = .object(["model": .string(defaultModel)])
                    } else {
                        plannerCfg.removeValue(forKey: "requestedModel")
                        plannerCfg.removeValue(forKey: "planModel")
                    }
                }
                cascadeCfg["plannerConfig"] = .object(plannerCfg)
                clean["cascadeConfig"] = .object(cascadeCfg)
            }
            return clean

        case "HandleCascadeUserInteraction":
            guard var interaction = body["interaction"]?.objectValue else {
                return body
            }
            if var rc = interaction["runCommand"]?.objectValue, rc["faceIdVerified"] != nil {
                rc.removeValue(forKey: "faceIdVerified")
                interaction["runCommand"] = .object(rc)
                var clean = body
                clean["interaction"] = .object(interaction)
                return clean
            }
            return body

        default:
            return body
        }
    }

    internal func ensureUpstreamModelCatalog() async -> (defaultModel: String?, validModels: Set<String>) {
        if let cachedValidUpstreamModels {
            return (cachedDefaultUpstreamModel, cachedValidUpstreamModels)
        }
        let result = await fetchModelCatalog()
        if let cachedValidUpstreamModels {
            return (cachedDefaultUpstreamModel, cachedValidUpstreamModels)
        }
        let ids = Set(result.models.map(\.modelId).filter { $0.hasPrefix("MODEL_") })
        return (result.defaultModelId, ids)
    }

    /// Queries the connected `language_server` / `agy` daemon for its live model, custom agent catalog,
    /// and dual-pool usage quota via `GetCascadeModelConfigs`, `GetCascadeModelConfigData`, `GetAvailableModels`,
    /// and `GetAllCustomAgentConfigs`.
    internal struct UserAccountTierInfo: Sendable, Equatable {
        let tierId: String?
        let teamsTier: String?
        let planDisplayName: String?
        let isStarterOrFreeTier: Bool
        let upgradeSubscriptionUri: String?

        func isTierAllowed(_ allowedTiers: [String]) -> Bool {
            let normalizedAllowed = allowedTiers
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
                .filter { !$0.isEmpty }
            guard !normalizedAllowed.isEmpty else { return true }
            let myTokens = [tierId, teamsTier, planDisplayName]
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
                .filter { !$0.isEmpty }
            guard !myTokens.isEmpty else { return true }

            if myTokens.contains(where: { normalizedAllowed.contains($0) }) { return true }

            let allowsFree = normalizedAllowed.contains {
                $0.contains("free") || $0.contains("starter") || $0.contains("basic") || $0.contains("unspecified")
            }
            if isStarterOrFreeTier {
                return allowsFree
            }
            let isUltra = myTokens.contains { $0.contains("ultra") || $0.contains("ultimate") }
            let isPro = myTokens.contains { $0.contains("pro") }
            let isEnterprise = myTokens.contains { $0.contains("enterprise") || $0.contains("teams") }
            if isUltra {
                return normalizedAllowed.contains {
                    $0.contains("ultra") || $0.contains("ultimate") || $0.contains("pro") || allowsFree
                }
            }
            if isPro {
                return normalizedAllowed.contains {
                    ($0.contains("pro") && !$0.contains("ultimate") && !$0.contains("ultra"))
                        || $0 == "teams_tier_pro"
                        || allowsFree
                }
            }
            if isEnterprise {
                return normalizedAllowed.contains {
                    $0.contains("enterprise") || $0.contains("teams") || $0.contains("pro") || allowsFree
                }
            }
            return true
        }
    }

    internal struct DecodedModelCatalogSlice: Sendable {
        let models: [CascadeModelConfig]
        let validIds: Set<String>
        let defaultModelId: String?
        let usageQuota: ModelUsageQuota?
        let inlineAgents: [String]
        let accountTier: UserAccountTierInfo?
    }

    internal static func parseUserAccountTierInfo(_ resp: [String: JSONValue]) -> UserAccountTierInfo? {
        let statusObj = resp["userStatus"]?.objectValue ?? resp["user_status"]?.objectValue
        let tierObj = statusObj?["userTier"]?.objectValue
            ?? statusObj?["user_tier"]?.objectValue
            ?? resp["userTier"]?.objectValue
            ?? resp["user_tier"]?.objectValue
        let planStatusObj = statusObj?["planStatus"]?.objectValue
            ?? statusObj?["plan_status"]?.objectValue
            ?? resp["planStatus"]?.objectValue
            ?? resp["plan_status"]?.objectValue
        let planInfoObj = planStatusObj?["planInfo"]?.objectValue ?? planStatusObj?["plan_info"]?.objectValue

        let tierId = Self.nonEmptyString(tierObj?["id"]?.stringValue)
        let teamsTier = Self.nonEmptyString(planInfoObj?["teamsTier"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["teams_tier"]?.stringValue)
        let planName = Self.nonEmptyString(tierObj?["name"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["planDisplayName"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["plan_display_name"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["planName"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["plan_name"]?.stringValue)
        let upgradeUri = Self.nonEmptyString(tierObj?["upgradeSubscriptionUri"]?.stringValue)
            ?? Self.nonEmptyString(tierObj?["upgrade_subscription_uri"]?.stringValue)
            ?? Self.nonEmptyString(tierObj?["upgradeUri"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["upgradeUri"]?.stringValue)

        guard tierId != nil || teamsTier != nil || planName != nil || upgradeUri != nil else {
            return nil
        }

        let combined = [tierId, teamsTier, planName].compactMap { $0 }.joined(separator: " ").lowercased()
        let isTrial = combined.contains("trial")
        let isPaid = !isTrial && (
            combined.contains("pro")
                || combined.contains("ultra")
                || combined.contains("ultimate")
                || combined.contains("enterprise")
                || combined.contains("teams_tier_teams")
        )
        let isStarterOrFree = !isPaid && (
            isTrial
                || combined.contains("free")
                || combined.contains("starter")
                || combined.contains("basic")
                || combined.contains("plus")
        )

        return UserAccountTierInfo(
            tierId: tierId,
            teamsTier: teamsTier,
            planDisplayName: planName,
            isStarterOrFreeTier: isStarterOrFree,
            upgradeSubscriptionUri: upgradeUri
        )
    }

    private static func mergeAccountTier(
        primary: UserAccountTierInfo?,
        fallback: UserAccountTierInfo?
    ) -> UserAccountTierInfo? {
        guard let primary else { return fallback }
        guard let fallback else { return primary }
        return UserAccountTierInfo(
            tierId: primary.tierId ?? fallback.tierId,
            teamsTier: primary.teamsTier ?? fallback.teamsTier,
            planDisplayName: primary.planDisplayName ?? fallback.planDisplayName,
            isStarterOrFreeTier: primary.isStarterOrFreeTier || (primary.tierId == nil && primary.teamsTier == nil && fallback.isStarterOrFreeTier),
            upgradeSubscriptionUri: primary.upgradeSubscriptionUri ?? fallback.upgradeSubscriptionUri
        )
    }

    private static func inferPaidTierBadge(allowedTiers: [String], hintLower: String) -> String {
        let allowsPro = allowedTiers.contains { t in
            let l = t.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            return l == "teams_tier_pro" || l == "g1-pro-tier" || (l.contains("pro") && !l.contains("ultra") && !l.contains("ultimate"))
        }
        let mentionsUltra = allowedTiers.contains { t in
            let l = t.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            return l.contains("ultra") || l.contains("ultimate")
        } || hintLower.contains("ultra")
        let onlyUltra = mentionsUltra && !allowsPro && !hintLower.contains("pro")
        return onlyUltra ? "Paid Ultra" : "Paid Pro"
    }

    private static func orderClientModelConfigsBySorts(
        _ configs: [JSONValue],
        sorts: [JSONValue]?
    ) -> [[String: JSONValue]] {
        let objects = configs.compactMap(\.objectValue)
        guard let sorts, !sorts.isEmpty else { return objects }
        var rankByLabel: [String: Int] = [:]
        var nextRank = 0
        for sort in sorts {
            for grp in sort.objectValue?["groups"]?.arrayValue ?? [] {
                let labels = grp.objectValue?["modelLabels"]?.arrayValue
                    ?? grp.objectValue?["model_labels"]?.arrayValue
                    ?? []
                for lblVal in labels {
                    if let lbl = Self.nonEmptyString(lblVal.stringValue)?.lowercased(),
                       rankByLabel[lbl] == nil {
                        rankByLabel[lbl] = nextRank
                        nextRank += 1
                    }
                }
            }
        }
        guard !rankByLabel.isEmpty else { return objects }
        return objects.enumerated().sorted { lhs, rhs in
            let lName = (Self.nonEmptyString(lhs.element["label"]?.stringValue)
                ?? Self.nonEmptyString(lhs.element["displayName"]?.stringValue) ?? "").lowercased()
            let rName = (Self.nonEmptyString(rhs.element["label"]?.stringValue)
                ?? Self.nonEmptyString(rhs.element["displayName"]?.stringValue) ?? "").lowercased()
            let lRank = rankByLabel[lName] ?? Int.max
            let rRank = rankByLabel[rName] ?? Int.max
            if lRank != rRank { return lRank < rRank }
            return lhs.offset < rhs.offset
        }.map(\.element)
    }

    internal static func parseExplicitSupportedEfforts(_ rawArray: [JSONValue]?) -> [ThinkingEffortLevel]? {
        guard let rawArray, !rawArray.isEmpty else { return nil }
        let mapped = Set(rawArray.compactMap { val -> ThinkingEffortLevel? in
            guard let raw = val.stringValue else { return nil }
            return CascadeModelConfig.parseEffortToken(raw)
        })
        guard !mapped.isEmpty else { return nil }
        let order: [ThinkingEffortLevel] = [.low, .medium, .high, .extra]
        return order.filter { mapped.contains($0) }
    }

    private static func inferDefaultEffort(for label: String) -> ThinkingEffortLevel {
        if let parsed = CascadeModelConfig.stripEffortSuffix(from: label) {
            return parsed.effort
        }
        let lowerLabel = label.lowercased()
        if lowerLabel.contains("(xhigh)") || lowerLabel.contains("(x-high)")
            || lowerLabel.contains("(extra") || lowerLabel.contains("(max)") {
            return .extra
        }
        if lowerLabel.contains("(low)") || lowerLabel.contains("(minimal)") {
            return .low
        }
        if lowerLabel.contains("(medium)") || lowerLabel.contains("(med)") || lowerLabel.contains("flash") {
            return .medium
        }
        return .high
    }

    private static func synthesizeQuotaFromModels(
        geminiFractions: [Double],
        partnerFractions: [Double],
        hasAnyPartnerModel: Bool,
        accountTier: UserAccountTierInfo?
    ) -> ModelUsageQuota? {
        guard !geminiFractions.isEmpty || !partnerFractions.isEmpty || accountTier?.planDisplayName != nil else {
            return nil
        }
        let geminiRem = geminiFractions.min().map { min(1.0, max(0.0, $0)) } ?? 1.0
        let partnerRem: Double = {
            if let minP = partnerFractions.min() { return min(1.0, max(0.0, minP)) }
            return hasAnyPartnerModel ? 0.0 : geminiRem
        }()
        let planName = accountTier?.planDisplayName
            ?? ((accountTier?.isStarterOrFreeTier == true) ? "Antigravity Starter" : "Google AI Pro")
        return ModelUsageQuota(
            geminiWeeklyRemaining: geminiRem,
            geminiFiveHourRemaining: geminiRem,
            partnerWeeklyRemaining: partnerRem,
            partnerFiveHourRemaining: partnerRem,
            aiCreditOveragesEnabled: false,
            planDisplayName: planName
        )
    }

    internal static func parseClientModelConfigsResponse(
        _ obj: [String: JSONValue],
        accountTier: UserAccountTierInfo? = nil
    ) -> DecodedModelCatalogSlice? {
        let statusObj = obj["userStatus"]?.objectValue ?? obj["user_status"]?.objectValue
        let configRoot = statusObj?["cascadeModelConfigData"]?.objectValue
            ?? statusObj?["cascade_model_config_data"]?.objectValue
            ?? obj["cascadeModelConfigData"]?.objectValue
            ?? obj["cascade_model_config_data"]?.objectValue
            ?? obj

        guard let configs = configRoot["clientModelConfigs"]?.arrayValue
            ?? configRoot["client_model_configs"]?.arrayValue,
              !configs.isEmpty else {
            return nil
        }

        let embeddedTier = Self.parseUserAccountTierInfo(obj)
        let effectiveTier = Self.mergeAccountTier(primary: accountTier, fallback: embeddedTier)

        let explicitQuotaObj = configRoot["usageQuota"]?.objectValue
            ?? configRoot["quotaSummary"]?.objectValue
            ?? obj["usageQuota"]?.objectValue
            ?? obj["quotaSummary"]?.objectValue
        let explicitQuota = explicitQuotaObj.map {
            Self.parseUsageQuota($0, fallbackPlanName: effectiveTier?.planDisplayName)
        }
        let inlineAgents: [String] = (configRoot["agents"]?.arrayValue ?? obj["agents"]?.arrayValue ?? [])
            .compactMap { Self.nonEmptyString($0.stringValue) }

        let orderedConfigs = Self.orderClientModelConfigsBySorts(
            configs,
            sorts: configRoot["clientModelSorts"]?.arrayValue ?? configRoot["client_model_sorts"]?.arrayValue
        )

        var rawEntries: [CascadeModelConfig.RawModelVariantEntry] = []
        var seenIds = Set<String>()
        var validIds = Set<String>()
        var defaultModelId: String? = (Self.nonEmptyString(configRoot["defaultModel"]?.stringValue)
            ?? Self.nonEmptyString(obj["defaultModel"]?.stringValue))
            .flatMap { $0 == "MODEL_UNSPECIFIED" ? nil : $0 }

        var enabledGeminiFractions: [Double] = []
        var enabledPartnerFractions: [Double] = []
        var hasAnyPartnerModel = false

        for cfg in orderedConfigs {
            if cfg["isInternal"]?.boolValue == true
                || cfg["is_internal"]?.boolValue == true
                || cfg["hidden"]?.boolValue == true {
                continue
            }
            let label = (cfg["label"]?.stringValue ?? cfg["displayName"]?.stringValue ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard !label.isEmpty else { continue }
            let moa = cfg["modelOrAlias"]?.objectValue ?? cfg["model_or_alias"]?.objectValue
            let rawModel = (moa?["model"]?.stringValue ?? cfg["model"]?.stringValue)?
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let rawAlias = (moa?["alias"]?.stringValue ?? cfg["alias"]?.stringValue)?
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let isAlias = (rawModel == nil || rawModel == "MODEL_UNSPECIFIED" || rawModel?.isEmpty == true) && (rawAlias?.isEmpty == false)
            guard let modelId = isAlias ? rawAlias : rawModel,
                  !modelId.isEmpty,
                  modelId != "MODEL_UNSPECIFIED",
                  seenIds.insert(modelId).inserted else {
                continue
            }

            let lowerLabel = label.lowercased()
            let isOrchestrator = (cfg["isOrchestrator"]?.boolValue ?? cfg["is_orchestrator"]?.boolValue ?? false)
                || lowerLabel.contains("orchestrator")
            let supportsThinking = (cfg["supportsThoughtCirculation"]?.boolValue ?? false)
                || (cfg["supportsThinking"]?.boolValue ?? cfg["supports_thinking"]?.boolValue ?? false)
                || lowerLabel.contains("thinking")
                || lowerLabel.contains("neon")
                || lowerLabel.contains("carbon")
                || lowerLabel.contains("argon")
                || lowerLabel.contains("hydrogen")
                || lowerLabel.contains("pro")
                || lowerLabel.contains("opus")

            let rawTag = Self.nonEmptyString(cfg["tagTitle"]?.stringValue)
                ?? Self.nonEmptyString(cfg["tag_title"]?.stringValue)
                ?? Self.nonEmptyString(cfg["badge"]?.stringValue)
                ?? Self.nonEmptyString(cfg["tierBadge"]?.stringValue)
                ?? Self.nonEmptyString(cfg["planBadge"]?.stringValue)
            let rawDesc = Self.nonEmptyString(cfg["description"]?.stringValue)
            let cleanDesc: String? = {
                guard let rawDesc, !CascadeModelConfig.isGenericBadgeLabel(rawDesc) else { return nil }
                return rawDesc
            }()
            let badgeTitle = rawTag ?? (rawDesc != nil && cleanDesc == nil ? rawDesc : nil)

            let allowedTiers: [String] = (cfg["allowedTiers"]?.arrayValue ?? cfg["allowed_tiers"]?.arrayValue ?? [])
                .compactMap { Self.nonEmptyString($0.stringValue) }
            let tierBlocked = !allowedTiers.isEmpty && (effectiveTier.map { !$0.isTierAllowed(allowedTiers) } ?? false)

            let rawStatusStr = (Self.nonEmptyString(cfg["modelStatus"]?.stringValue)
                ?? Self.nonEmptyString(cfg["accessStatus"]?.stringValue)
                ?? Self.nonEmptyString(cfg["availability"]?.stringValue)
                ?? "").uppercased()
            let statusDisabled = rawStatusStr.contains("DISABLED")
                || rawStatusStr.contains("LOCKED")
                || rawStatusStr.contains("UNAVAILABLE")
                || rawStatusStr.contains("UPGRADE")
                || rawStatusStr.contains("PAID_ONLY")
                || rawStatusStr.contains("NOT_INCLUDED")
                || rawStatusStr.contains("TIER_RESTRICTED")

            let explicitDisabled = (cfg["disabled"]?.boolValue == true)
                || (cfg["isDisabled"]?.boolValue == true)
                || (cfg["is_disabled"]?.boolValue == true)
                || (cfg["locked"]?.boolValue == true)
                || (cfg["isLocked"]?.boolValue == true)
                || (cfg["unavailable"]?.boolValue == true)
                || (cfg["requiresUpgrade"]?.boolValue == true)
                || (cfg["requires_upgrade"]?.boolValue == true)
                || (cfg["requiresPaidPlan"]?.boolValue == true)
                || (cfg["requires_paid_plan"]?.boolValue == true)
                || modelId.lowercased().hasSuffix("-disabled")
                || modelId.lowercased().hasSuffix("_disabled")

            let paidTagLocked = CascadeModelConfig.isPaidOrLockedBadgeLabel(badgeTitle)
            let isDisabled = explicitDisabled || tierBlocked || statusDisabled || paidTagLocked

            let rawUpgradeNote = Self.nonEmptyString(cfg["upgradeNote"]?.stringValue)
                ?? Self.nonEmptyString(cfg["upgrade_note"]?.stringValue)
                ?? Self.nonEmptyString(cfg["tagDescription"]?.stringValue)
                ?? Self.nonEmptyString(cfg["tag_description"]?.stringValue)
            let rawDisabledReason = Self.nonEmptyString(cfg["disabledReason"]?.stringValue)
                ?? Self.nonEmptyString(cfg["disabled_reason"]?.stringValue)
                ?? Self.nonEmptyString(cfg["unavailableReason"]?.stringValue)
                ?? Self.nonEmptyString(cfg["lockReason"]?.stringValue)
                ?? rawUpgradeNote

            let paidHintCombined = [badgeTitle, rawUpgradeNote, rawDisabledReason, rawStatusStr]
                .compactMap { $0 }
                .joined(separator: " ")
                .lowercased()
            let requiresPaidPlan = isDisabled && (
                tierBlocked
                    || cfg["requiresUpgrade"]?.boolValue == true
                    || cfg["requires_upgrade"]?.boolValue == true
                    || cfg["requiresPaidPlan"]?.boolValue == true
                    || cfg["requires_paid_plan"]?.boolValue == true
                    || paidHintCombined.contains("paid")
                    || paidHintCombined.contains("pro")
                    || paidHintCombined.contains("ultra")
                    || paidHintCombined.contains("upgrade")
                    || paidHintCombined.contains("plan")
                    || paidHintCombined.contains("subscription")
                    || (effectiveTier?.isStarterOrFreeTier == true)
            )

            let resolvedBadgeTitle: String? = {
                if isDisabled {
                    if let badgeTitle, badgeTitle.caseInsensitiveCompare("New") != .orderedSame {
                        return badgeTitle
                    }
                    return requiresPaidPlan
                        ? Self.inferPaidTierBadge(allowedTiers: allowedTiers, hintLower: paidHintCombined)
                        : "Unavailable"
                }
                return badgeTitle
            }()
            let resolvedDisabledReason: String? = isDisabled
                ? (rawDisabledReason ?? (requiresPaidPlan
                    ? "Available on paid Google AI Pro and Ultra plans. Not included with your current plan."
                    : "Unavailable on your current account."))
                : nil

            if !isDisabled {
                validIds.insert(modelId)
            }

            let explicitEfforts = Self.parseExplicitSupportedEfforts(cfg["supportedEfforts"]?.arrayValue)
            let supportedEfforts: [ThinkingEffortLevel] = {
                if isDisabled || isOrchestrator { return [] }
                if let explicitEfforts, !explicitEfforts.isEmpty { return explicitEfforts }
                if lowerLabel.contains("neon") || lowerLabel.contains("hydrogen") {
                    return [.low, .medium, .high, .extra]
                }
                return [.low, .medium, .high]
            }()
            let effort = Self.inferDefaultEffort(for: label)
            let baseSubtitle = cleanDesc ?? CascadeModelConfig.descriptiveSubtitle(forModelLabel: label)
            let quotaObj = cfg["quotaInfo"]?.objectValue ?? cfg["quota_info"]?.objectValue
            let remFrac = quotaObj?["remainingFraction"]?.doubleValue ?? quotaObj?["remaining_fraction"]?.doubleValue

            let isPartnerModel = lowerLabel.contains("claude") || lowerLabel.contains("gpt")
                || lowerLabel.contains("openai") || lowerLabel.contains("anthropic")
            if isPartnerModel { hasAnyPartnerModel = true }
            if !isDisabled, let remFrac {
                let clamped = min(1.0, max(0.0, remFrac))
                if isPartnerModel {
                    enabledPartnerFractions.append(clamped)
                } else {
                    enabledGeminiFractions.append(clamped)
                }
            }

            let quotaSuffix: String? = {
                if !isDisabled, let rem = remFrac, rem < 0.99 {
                    let pct = max(0, min(100, Int((rem * 100.0).rounded())))
                    return pct == 0 ? "Quota exhausted" : "\(pct)% quota left"
                }
                return nil
            }()
            let desc = quotaSuffix.map { "\(baseSubtitle) · \($0)" } ?? baseSubtitle
            let hasNonNewTag = resolvedBadgeTitle != nil && resolvedBadgeTitle?.caseInsensitiveCompare("New") != .orderedSame
            let isNew = !isDisabled && !hasNonNewTag && (
                (cfg["isNew"]?.boolValue ?? cfg["is_new"]?.boolValue ?? false)
                    || (resolvedBadgeTitle?.caseInsensitiveCompare("New") == .orderedSame)
            )
            let isRecommended = !isDisabled && (cfg["isRecommended"]?.boolValue == true || cfg["is_recommended"]?.boolValue == true)
            if isRecommended && defaultModelId == nil {
                defaultModelId = modelId
            }

            let config = CascadeModelConfig(
                modelId: modelId,
                displayName: label,
                subtitle: desc,
                hasThinkingBadge: supportsThinking,
                requiresUpgradeNote: rawUpgradeNote ?? (requiresPaidPlan ? "Google AI Pro or Ultra" : nil),
                mode: .planning,
                agentPersona: "Default",
                effort: effort,
                isModelAlias: isAlias,
                badgeTitle: resolvedBadgeTitle ?? (isNew ? "New" : nil),
                isOrchestrator: isOrchestrator,
                plannerModelName: Self.nonEmptyString(cfg["plannerModelName"]?.stringValue),
                executorModelName: Self.nonEmptyString(cfg["executorModelName"]?.stringValue),
                supportedEfforts: supportedEfforts,
                isNewBadge: isNew,
                isDisabled: isDisabled,
                disabledReason: resolvedDisabledReason,
                requiresPaidPlan: requiresPaidPlan
            )
            rawEntries.append(
                CascadeModelConfig.RawModelVariantEntry(
                    config: config,
                    explicitSupportedEfforts: explicitEfforts,
                    isRecommended: isRecommended,
                    rawDescription: cleanDesc,
                    quotaSuffix: quotaSuffix
                )
            )
        }

        let overrideObj = configRoot["defaultOverrideModelConfig"]?.objectValue
            ?? configRoot["default_override_model_config"]?.objectValue
            ?? obj["defaultOverrideModelConfig"]?.objectValue
        let overrideMoa = overrideObj?["modelOrAlias"]?.objectValue ?? overrideObj?["model_or_alias"]?.objectValue
        let overrideCandidate = Self.nonEmptyString(overrideMoa?["model"]?.stringValue)
            .flatMap { $0 == "MODEL_UNSPECIFIED" ? nil : $0 }
            ?? Self.nonEmptyString(overrideMoa?["alias"]?.stringValue)
        if let overrideCandidate, validIds.contains(overrideCandidate) {
            defaultModelId = overrideCandidate
        } else if let curDef = defaultModelId, !validIds.contains(curDef) {
            defaultModelId = nil
        }

        let groupedModels = CascadeModelConfig.groupEffortVariants(rawEntries, defaultModelId: defaultModelId)
        if defaultModelId == nil {
            defaultModelId = groupedModels.first(where: { !$0.isDisabled })?.modelId
        }
        let resolvedQuota: ModelUsageQuota? = {
            if let explicitQuota { return explicitQuota }
            let detailed = Self.synthesizeUsageQuota(fromClientModelConfigs: configs)
            let base = Self.synthesizeQuotaFromModels(
                geminiFractions: enabledGeminiFractions,
                partnerFractions: enabledPartnerFractions,
                hasAnyPartnerModel: hasAnyPartnerModel,
                accountTier: effectiveTier
            )
            if var detailed {
                if let base {
                    if !base.planDisplayName.isEmpty { detailed.planDisplayName = base.planDisplayName }
                    if detailed.geminiWeeklyResetLabel.isEmpty { detailed.geminiWeeklyResetLabel = base.geminiWeeklyResetLabel }
                    if detailed.geminiFiveHourResetLabel.isEmpty { detailed.geminiFiveHourResetLabel = base.geminiFiveHourResetLabel }
                    if detailed.partnerWeeklyResetLabel.isEmpty { detailed.partnerWeeklyResetLabel = base.partnerWeeklyResetLabel }
                    if detailed.partnerFiveHourResetLabel.isEmpty { detailed.partnerFiveHourResetLabel = base.partnerFiveHourResetLabel }
                }
                return detailed
            }
            return base
        }()
        return DecodedModelCatalogSlice(
            models: groupedModels,
            validIds: validIds,
            defaultModelId: defaultModelId,
            usageQuota: resolvedQuota,
            inlineAgents: inlineAgents,
            accountTier: effectiveTier
        )
    }

    internal static func parseAvailableModelsResponse(
        _ availWrapper: [String: JSONValue],
        accountTier: UserAccountTierInfo? = nil
    ) -> DecodedModelCatalogSlice {
        let resp = availWrapper["response"]?.objectValue ?? availWrapper
        let embeddedTier = Self.parseUserAccountTierInfo(resp) ?? Self.parseUserAccountTierInfo(availWrapper)
        let effectiveTier = Self.mergeAccountTier(primary: accountTier, fallback: embeddedTier)
        let parsedQuota = resp["usageQuota"]?.objectValue.map {
            Self.parseUsageQuota($0, fallbackPlanName: effectiveTier?.planDisplayName)
        }
        guard let modelsMap = resp["models"]?.objectValue, !modelsMap.isEmpty else {
            return DecodedModelCatalogSlice(
                models: [],
                validIds: [],
                defaultModelId: nil,
                usageQuota: parsedQuota,
                inlineAgents: [],
                accountTier: effectiveTier
            )
        }

        var orderedKeys: [String] = []
        let sorts = resp["agentModelSorts"]?.arrayValue ?? resp["battleModeModelSorts"]?.arrayValue ?? []
        for sort in sorts {
            for grp in sort.objectValue?["groups"]?.arrayValue ?? [] {
                for midVal in grp.objectValue?["modelIds"]?.arrayValue ?? [] {
                    if let mid = Self.nonEmptyString(midVal.stringValue), !orderedKeys.contains(mid) {
                        orderedKeys.append(mid)
                    }
                }
            }
        }
        if orderedKeys.isEmpty {
            orderedKeys = modelsMap.keys.sorted()
        }

        var rawEntries: [CascadeModelConfig.RawModelVariantEntry] = []
        var seenIds = Set<String>()
        var validIds = Set<String>()
        for key in orderedKeys {
            guard let details = modelsMap[key]?.objectValue else { continue }
            if details["isInternal"]?.boolValue == true
                || details["is_internal"]?.boolValue == true
                || details["hidden"]?.boolValue == true {
                continue
            }
            let displayName = Self.nonEmptyString(details["displayName"]?.stringValue) ?? key
            let protoEnum = Self.nonEmptyString(details["model"]?.stringValue)
            let modelId = (protoEnum != nil && protoEnum != "MODEL_UNSPECIFIED") ? protoEnum! : key
            guard seenIds.insert(modelId).inserted else { continue }

            let rawTag = Self.nonEmptyString(details["tagTitle"]?.stringValue)
                ?? Self.nonEmptyString(details["badge"]?.stringValue)
            let rawDesc = Self.nonEmptyString(details["description"]?.stringValue)
            let cleanDesc: String? = {
                guard let rawDesc, !CascadeModelConfig.isGenericBadgeLabel(rawDesc) else { return nil }
                return rawDesc
            }()
            let badgeTitle = rawTag ?? (rawDesc != nil && cleanDesc == nil ? rawDesc : nil)
            let allowedTiers = (details["allowedTiers"]?.arrayValue ?? details["allowed_tiers"]?.arrayValue ?? [])
                .compactMap { Self.nonEmptyString($0.stringValue) }
            let tierBlocked = !allowedTiers.isEmpty && (effectiveTier.map { !$0.isTierAllowed(allowedTiers) } ?? false)
            let isDisabled = (details["disabled"]?.boolValue == true)
                || (details["isDisabled"]?.boolValue == true)
                || (details["locked"]?.boolValue == true)
                || (details["unavailable"]?.boolValue == true)
                || (details["requiresUpgrade"]?.boolValue == true)
                || (details["requiresPaidPlan"]?.boolValue == true)
                || modelId.lowercased().hasSuffix("-disabled")
                || tierBlocked
                || CascadeModelConfig.isPaidOrLockedBadgeLabel(badgeTitle)

            let rawUpgradeNote = Self.nonEmptyString(details["upgradeNote"]?.stringValue)
                ?? Self.nonEmptyString(details["tagDescription"]?.stringValue)
            let rawDisabledReason = Self.nonEmptyString(details["disabledReason"]?.stringValue) ?? rawUpgradeNote
            let paidHint = [badgeTitle, rawUpgradeNote, rawDisabledReason].compactMap { $0 }.joined(separator: " ").lowercased()
            let requiresPaidPlan = isDisabled && (
                tierBlocked
                    || paidHint.contains("paid")
                    || paidHint.contains("pro")
                    || paidHint.contains("ultra")
                    || paidHint.contains("upgrade")
                    || (effectiveTier?.isStarterOrFreeTier == true)
            )
            let resolvedBadgeTitle: String? = {
                if isDisabled {
                    if let badgeTitle, badgeTitle.caseInsensitiveCompare("New") != .orderedSame {
                        return badgeTitle
                    }
                    return requiresPaidPlan
                        ? Self.inferPaidTierBadge(allowedTiers: allowedTiers, hintLower: paidHint)
                        : "Unavailable"
                }
                return badgeTitle
            }()
            if !isDisabled {
                validIds.insert(modelId)
            }

            let lowerLabel = displayName.lowercased()
            let isOrchestrator = (details["isOrchestrator"]?.boolValue ?? false) || lowerLabel.contains("orchestrator")
            let supportsThinking = (details["supportsThinking"]?.boolValue ?? false)
                || lowerLabel.contains("thinking")
                || lowerLabel.contains("neon")
                || lowerLabel.contains("carbon")
                || lowerLabel.contains("argon")
                || lowerLabel.contains("hydrogen")
                || lowerLabel.contains("opus")
            let explicitEfforts = Self.parseExplicitSupportedEfforts(details["supportedEfforts"]?.arrayValue)
            let supportedEfforts: [ThinkingEffortLevel] = {
                if isDisabled || isOrchestrator { return [] }
                if let explicitEfforts, !explicitEfforts.isEmpty { return explicitEfforts }
                return (lowerLabel.contains("neon") || lowerLabel.contains("hydrogen"))
                    ? [.low, .medium, .high, .extra] : [.low, .medium, .high]
            }()
            let effort = Self.inferDefaultEffort(for: displayName)
            let subtitle = cleanDesc ?? CascadeModelConfig.descriptiveSubtitle(forModelLabel: displayName)
            let hasNonNewTag = resolvedBadgeTitle != nil && resolvedBadgeTitle?.caseInsensitiveCompare("New") != .orderedSame
            let isNew = !isDisabled && !hasNonNewTag && (
                (details["isNew"]?.boolValue == true)
                    || (resolvedBadgeTitle?.caseInsensitiveCompare("New") == .orderedSame)
            )

            let config = CascadeModelConfig(
                modelId: modelId,
                displayName: displayName,
                subtitle: subtitle,
                hasThinkingBadge: supportsThinking,
                requiresUpgradeNote: rawUpgradeNote ?? (requiresPaidPlan ? "Google AI Pro or Ultra" : nil),
                mode: .planning,
                agentPersona: "Default",
                effort: effort,
                isModelAlias: !modelId.hasPrefix("MODEL_"),
                badgeTitle: resolvedBadgeTitle ?? (isNew ? "New" : nil),
                isOrchestrator: isOrchestrator,
                supportedEfforts: supportedEfforts,
                isNewBadge: isNew,
                isDisabled: isDisabled,
                disabledReason: isDisabled
                    ? (rawDisabledReason ?? (requiresPaidPlan
                        ? "Available on paid Google AI Pro and Ultra plans. Not included with your current plan."
                        : "Unavailable on your current account."))
                    : nil,
                requiresPaidPlan: requiresPaidPlan
            )
            rawEntries.append(
                CascadeModelConfig.RawModelVariantEntry(
                    config: config,
                    explicitSupportedEfforts: explicitEfforts,
                    isRecommended: !isDisabled && validIds.count == 1,
                    rawDescription: cleanDesc
                )
            )
        }

        let groupedModels = CascadeModelConfig.groupEffortVariants(rawEntries, defaultModelId: nil)
        return DecodedModelCatalogSlice(
            models: groupedModels,
            validIds: validIds,
            defaultModelId: groupedModels.first(where: { !$0.isDisabled })?.modelId,
            usageQuota: parsedQuota,
            inlineAgents: [],
            accountTier: effectiveTier
        )
    }

    private static let directCloudModelCatalogTTLSeconds: TimeInterval = 300.0

    /// Fetches the live Antigravity Cloud model catalog via 1-hop Direct OnePlatform
    /// `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/ListAvailableModels`.
    public func fetchDirectCloudModelCatalog(forceRefresh: Bool = false) async -> LiveModelCatalogResult? {
        guard channel == .cloudRelay else { return nil }
        if !forceRefresh,
           !cachedCloudGroupedModels.isEmpty,
           let fetchedAt = cachedCloudModelsFetchedAt,
           Date().timeIntervalSince(fetchedAt) >= 0,
           Date().timeIntervalSince(fetchedAt) <= Self.directCloudModelCatalogTTLSeconds {
            return LiveModelCatalogResult(
                models: cachedCloudGroupedModels,
                defaultModelId: cachedCloudDefaultUpstreamModel ?? cachedCloudGroupedModels.first(where: { !$0.isDisabled })?.modelId,
                agents: ["Default"],
                usageQuota: nil,
                isFromLiveServer: true
            )
        }
        if directOnePlatformCloudUnsupported || (!forceRefresh && unsupportedDirectOnePlatformMethods.contains("ListAvailableModels")) {
            return nil
        }
        let reqData = DirectOnePlatformCodec.encodeListAvailableModelsRequest()
        let res: DirectOnePlatformUnaryResult
        do {
            res = try await callDirectOnePlatformUnary(
                rpcMethod: "ListAvailableModels",
                requestBody: reqData,
                timeoutInterval: 7.0
            )
        } catch {
            return nil
        }
        switch res {
        case .ok(let payload):
            let decoded = DirectOnePlatformCodec.decodeListAvailableModelsResponse(payload)
            guard !decoded.groupedModels.isEmpty, !decoded.validModelIds.isEmpty else {
                return nil
            }
            cachedCloudValidUpstreamModels = decoded.validModelIds
            cachedCloudDefaultUpstreamModel = decoded.defaultModelId
            cachedCloudGroupedModels = decoded.groupedModels
            cachedCloudModelsFetchedAt = Date()
            return LiveModelCatalogResult(
                models: decoded.groupedModels,
                defaultModelId: decoded.defaultModelId ?? decoded.groupedModels.first?.modelId,
                agents: ["Default"],
                usageQuota: nil,
                isFromLiveServer: true
            )
        case .notFound:
            unsupportedDirectOnePlatformMethods.insert("ListAvailableModels")
            return nil
        case .unavailable:
            return nil
        }
    }

    /// Resolves a client-selected model ID to a model enum accepted by Antigravity Cloud
    /// (`JetskiRemoteAgentProxyService/ListAvailableModels`), preventing immediate
    /// `agent executor error: generic::not_found: model not found` failures when a Desktop-only
    /// or synthetic fallback model ID is active in the composer.
    internal func resolveDirectCloudModelId(
        requestedModelId: String,
        isModelAlias: Bool = false,
        fetchCatalogIfMissing: Bool = true
    ) async -> String? {
        guard !isModelAlias else { return nil }
        let trimmed = requestedModelId.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalized = trimmed.isEmpty ? "" : Self.normalizeProtoModelEnum(trimmed)
        if fetchCatalogIfMissing,
           channel == .cloudRelay,
           cachedCloudValidUpstreamModels.isEmpty,
           !directOnePlatformCloudUnsupported,
           !unsupportedDirectOnePlatformMethods.contains("ListAvailableModels") {
            _ = await fetchDirectCloudModelCatalog(forceRefresh: false)
        }
        if cachedCloudValidUpstreamModels.isEmpty {
            return normalized.isEmpty ? nil : normalized
        }
        if !normalized.isEmpty && cachedCloudValidUpstreamModels.contains(normalized) {
            return normalized
        }
        let desktopInfo = cachedDesktopModelsById[trimmed] ?? cachedDesktopModelsById[normalized]
        let targetCanonicalName = desktopInfo?.canonicalDisplayName
            ?? Self.inferCanonicalNameFromModelId(normalized)
        let targetEffort = desktopInfo?.effort(forVariantModelId: trimmed)
            ?? desktopInfo?.effort(forVariantModelId: normalized)
            ?? desktopInfo?.effort
        if let targetCanonicalName, !targetCanonicalName.isEmpty {
            let targetLower = targetCanonicalName.lowercased()
            if let familyMatch = cachedCloudGroupedModels.first(where: { cloudModel in
                let cloudLower = cloudModel.canonicalDisplayName.lowercased()
                return cloudLower == targetLower
                    || cloudLower.contains(targetLower)
                    || targetLower.contains(cloudLower)
            }) {
                let matchedId = targetEffort.map { familyMatch.resolvedModelId(for: $0) } ?? familyMatch.modelId
                if cachedCloudValidUpstreamModels.contains(matchedId) {
                    return matchedId
                }
            }
        }
        if let cloudDefault = cachedCloudDefaultUpstreamModel,
           cachedCloudValidUpstreamModels.contains(cloudDefault) {
            return cloudDefault
        }
        return nil
    }

    internal static func inferCanonicalNameFromModelId(_ protoName: String) -> String? {
        let upper = protoName.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard !upper.isEmpty else { return nil }
        if upper.contains("GEMINI_4_NEON") { return "Gemini 4 Neon" }
        if upper.contains("GEMINI_4_CARBON") { return "Gemini 4 Carbon" }
        if upper.contains("GEMINI_4_ARGON") { return "Gemini 4 Argon" }
        if upper.contains("GEMINI_4_HYDROGEN") { return "Gemini 4 Hydrogen" }
        if upper.contains("GEMINI_HELIUM") || upper.contains("GEMINI_4_HELIUM") { return "Gemini Helium" }
        if upper.contains("GEMINI_2_5_PRO") { return "Gemini 2.5 Pro" }
        if upper.contains("GEMINI_2_5_FLASH") { return "Gemini 2.5 Flash" }
        // Server-driven generic formatter so unknown future MODEL_* enums render cleanly with zero code changes.
        guard upper.hasPrefix("MODEL_"), !upper.contains("PLACEHOLDER") else { return nil }
        var body = upper
        for prefix in ["MODEL_GOOGLE_", "MODEL_ANTHROPIC_", "MODEL_OPENAI_", "MODEL_"] {
            if body.hasPrefix(prefix) {
                body = String(body.dropFirst(prefix.count))
                break
            }
        }
        let rawTokens = body.split(separator: "_").map(String.init).filter { !$0.isEmpty }
        guard !rawTokens.isEmpty else { return nil }
        var formatted: [String] = []
        var idx = 0
        while idx < rawTokens.count {
            let tok = rawTokens[idx]
            if idx + 1 < rawTokens.count,
               tok.allSatisfy(\.isNumber),
               rawTokens[idx + 1].allSatisfy(\.isNumber) {
                formatted.append("\(tok).\(rawTokens[idx + 1])")
                idx += 2
                continue
            }
            if tok == "GPT" {
                formatted.append("GPT")
            } else if tok == "THINKING" {
                formatted.append("(Thinking)")
            } else if tok.allSatisfy(\.isNumber) {
                formatted.append(tok)
            } else {
                formatted.append(tok.prefix(1).uppercased() + tok.dropFirst().lowercased())
            }
            idx += 1
        }
        return formatted.joined(separator: " ")
    }

    /// One of the methods that may have the list of models.
    private func askForModels(
        _ method: String,
        _ body: [String: JSONValue],
        bypassMetadataShedding: Bool = false
    ) async -> Result<[String: JSONValue], any Error> {
        do {
            return .success(
                try await callUnaryJSON(
                    method: method,
                    body: body,
                    allowCrossHostFailover: true,
                    timeoutInterval: 7.0,
                    respectNegativeCache: false,
                    bypassMetadataShedding: bypassMetadataShedding
                )
            )
        } catch {
            return .failure(error)
        }
    }

    /// A rejected sign-in explains the others. A method the computer is too old for is no reason.
    private func whyNoModels(_ errors: [any Error]) -> SheetListFailure? {
        let failures = errors
            .filter { !SheetListFailure.isCancellation($0) }
            .compactMap { SheetListFailure.from($0, channel: channel) }
        return failures.first { $0.kind == .signIn } ?? failures.first
    }

    public func fetchModelCatalog(
        forceRefresh: Bool = false,
        preferCloud: Bool = false,
        userInitiated: Bool = false
    ) async -> LiveModelCatalogResult {
        let isInteractive = forceRefresh || userInitiated
        if forceRefresh {
            self.cachedValidUpstreamModels = nil
            self.cachedDefaultUpstreamModel = nil
            self.cachedCloudModelsFetchedAt = nil
        }
        let quotaSummaryReq: [String: JSONValue] = [
            "request": .object([:]),
            "forceRefresh": .bool(forceRefresh)
        ]

        if preferCloud && channel == .cloudRelay {
            async let cloudCatalogTask = fetchDirectCloudModelCatalog(forceRefresh: isInteractive)
            async let quotaSummaryTask: [String: JSONValue]? = try? callUnaryJSON(
                method: "RetrieveUserQuotaSummary",
                body: quotaSummaryReq,
                allowCrossHostFailover: true,
                timeoutInterval: 7.0,
                respectNegativeCache: !isInteractive,
                bypassMetadataShedding: isInteractive
            )
            let (cloudCatalog, quotaResp) = await (cloudCatalogTask, quotaSummaryTask)
            if let cloudCatalog {
                let parsedSummaryQuota = quotaResp.flatMap {
                    Self.parseRetrieveUserQuotaSummaryResponse($0, fallbackPlanName: cloudCatalog.accountPlanDisplayName)
                }
                if let parsedSummaryQuota {
                    return LiveModelCatalogResult(
                        models: cloudCatalog.models,
                        defaultModelId: cloudCatalog.defaultModelId,
                        agents: cloudCatalog.agents,
                        usageQuota: parsedSummaryQuota,
                        isFromLiveServer: cloudCatalog.isFromLiveServer,
                        accountPlanDisplayName: cloudCatalog.accountPlanDisplayName,
                        isStarterOrFreeTier: cloudCatalog.isStarterOrFreeTier,
                        upgradeSubscriptionUri: cloudCatalog.upgradeSubscriptionUri
                    )
                }
                return cloudCatalog
            }
        }
        var parsedModels: [CascadeModelConfig] = []
        var validIds = Set<String>()
        var defaultModelId: String? = nil
        var parsedQuota: ModelUsageQuota? = nil
        var accountTier: UserAccountTierInfo? = nil
        var agents: [String] = ["Default"]

        let metadataObj: JSONValue = .object([
            "ideName": .string("antigravity"),
            "extensionName": .string("antigravity"),
            "locale": .string("en")
        ])
        let cleanMetaReq: [String: JSONValue] = [
            "metadata": metadataObj
        ]
        let refreshMetaReq: [String: JSONValue] = [
            "forceRefresh": .bool(forceRefresh),
            "metadata": metadataObj
        ]

        func adoptSlice(_ slice: DecodedModelCatalogSlice) {
            parsedModels = slice.models
            validIds = slice.validIds
            defaultModelId = slice.defaultModelId
            if let q = slice.usageQuota {
                parsedQuota = q
            }
            if let tier = slice.accountTier {
                accountTier = tier
            }
            for name in slice.inlineAgents where !agents.contains(name) {
                agents.append(name)
            }
        }

        // 1. Query `GetUserStatus`, `RetrieveUserQuotaSummary`, and `GetAllCustomAgentConfigs` in parallel
        // for interactive refreshes / Direct LAN; on background Cloud Relay refreshes, run `GetUserStatus`
        // first and pace secondary calls sequentially so a slow Desktop tunnel isn't hit with a burst.
        var errors: [any Error] = []
        func answer(_ result: Result<[String: JSONValue], any Error>) -> [String: JSONValue]? {
            switch result {
            case .success(let answer):
                return answer
            case .failure(let error):
                errors.append(error)
                return nil
            }
        }
        let paceBackgroundRelay = !isInteractive && channel == .cloudRelay
        let status: Result<[String: JSONValue], any Error>
        let quotaSummaryResp: [String: JSONValue]?
        let agentResp: [String: JSONValue]?
        var statusTimedOutOrShedOnRelay = false
        if paceBackgroundRelay {
            status = await askForModels("GetUserStatus", cleanMetaReq, bypassMetadataShedding: false)
            if case .failure(let err) = status {
                let is503: Bool
                if case let AntigravityRPCError.httpError(code, _) = err {
                    is503 = (code == 503)
                } else {
                    is503 = false
                }
                statusTimedOutOrShedOnRelay = OperationDeadlineBudget.isTimeoutLikeError(err) || is503
            }
            if statusTimedOutOrShedOnRelay {
                quotaSummaryResp = nil
                agentResp = nil
            } else {
                quotaSummaryResp = try? await callUnaryJSON(
                    method: "RetrieveUserQuotaSummary",
                    body: quotaSummaryReq,
                    allowCrossHostFailover: true,
                    timeoutInterval: 7.0,
                    respectNegativeCache: true,
                    bypassMetadataShedding: false
                )
                agentResp = try? await callUnaryJSON(
                    method: "GetAllCustomAgentConfigs",
                    body: [:],
                    allowCrossHostFailover: true,
                    timeoutInterval: 5.0,
                    bypassMetadataShedding: false
                )
            }
        } else {
            async let statusTask = askForModels("GetUserStatus", cleanMetaReq, bypassMetadataShedding: isInteractive)
            async let quotaSummaryTask: [String: JSONValue]? = try? callUnaryJSON(
                method: "RetrieveUserQuotaSummary",
                body: quotaSummaryReq,
                allowCrossHostFailover: true,
                timeoutInterval: 7.0,
                respectNegativeCache: !isInteractive,
                bypassMetadataShedding: isInteractive
            )
            async let agentsTask: [String: JSONValue]? = try? callUnaryJSON(
                method: "GetAllCustomAgentConfigs",
                body: [:],
                allowCrossHostFailover: true,
                timeoutInterval: 5.0,
                bypassMetadataShedding: isInteractive
            )
            let (s, q, a) = await (statusTask, quotaSummaryTask, agentsTask)
            status = s
            quotaSummaryResp = q
            agentResp = a
        }
        let statusResp = answer(status)

        var userStatusSlice: DecodedModelCatalogSlice? = nil
        if let statusResp {
            accountTier = Self.parseUserAccountTierInfo(statusResp)
            userStatusSlice = Self.parseClientModelConfigsResponse(statusResp, accountTier: accountTier)
        }

        // 2. Only fall back to `GetCascadeModelConfigData` / `GetCascadeModelConfigs` / `GetAvailableModels`
        // when `GetUserStatus` did not embed `cascadeModelConfigData`.
        if !statusTimedOutOrShedOnRelay && (userStatusSlice == nil || userStatusSlice?.models.isEmpty == true) {
            var fetchedSlice: DecodedModelCatalogSlice? = nil

            if let obj = answer(await askForModels("GetCascadeModelConfigData", cleanMetaReq, bypassMetadataShedding: isInteractive)),
               let slice = Self.parseClientModelConfigsResponse(obj, accountTier: accountTier), !slice.models.isEmpty {
                fetchedSlice = slice
            }

            if fetchedSlice == nil,
               let obj = answer(await askForModels("GetCascadeModelConfigs", refreshMetaReq, bypassMetadataShedding: isInteractive)),
               let slice = Self.parseClientModelConfigsResponse(obj, accountTier: accountTier), !slice.models.isEmpty {
                fetchedSlice = slice
            }

            if fetchedSlice == nil && (userStatusSlice?.models.isEmpty != false),
               let availWrapper = answer(
                   await askForModels(
                       "GetAvailableModels",
                       ["forceRefresh": .bool(forceRefresh)],
                       bypassMetadataShedding: isInteractive
                   )
               ) {
                let slice = Self.parseAvailableModelsResponse(availWrapper, accountTier: accountTier)
                if !slice.models.isEmpty {
                    fetchedSlice = slice
                } else if parsedQuota == nil {
                    parsedQuota = slice.usageQuota
                }
            }

            if let chosen = fetchedSlice ?? userStatusSlice, !chosen.models.isEmpty {
                adoptSlice(chosen)
            }
        } else if let userStatusSlice {
            adoptSlice(userStatusSlice)
        }

        // Prefer authoritative `RetrieveUserQuotaSummary` over synthesized 5h-only per-model fallback.
        if let quotaSummaryResp,
           let authoritativeQuota = Self.parseRetrieveUserQuotaSummaryResponse(
               quotaSummaryResp,
               fallbackPlanName: accountTier?.planDisplayName ?? parsedQuota?.planDisplayName
           ) {
            parsedQuota = authoritativeQuota
        }

        let isFromLiveServer = !parsedModels.isEmpty

        if !validIds.isEmpty {
            self.cachedValidUpstreamModels = validIds
            self.cachedDefaultUpstreamModel = defaultModelId ?? parsedModels.first(where: { !$0.isDisabled })?.modelId
            self.cachedDesktopModelsById.removeAll()
            for model in parsedModels {
                self.cachedDesktopModelsById[model.modelId] = model
                for (_, variantId) in model.effortVariantModelIds {
                    self.cachedDesktopModelsById[variantId] = model
                }
            }
        } else {
            self.cachedValidUpstreamModels = []
            self.cachedDefaultUpstreamModel = nil
        }

        if !isFromLiveServer && !preferCloud && channel == .cloudRelay,
           let cloudCatalog = await fetchDirectCloudModelCatalog(forceRefresh: forceRefresh) {
            if let parsedQuota {
                return LiveModelCatalogResult(
                    models: cloudCatalog.models,
                    defaultModelId: cloudCatalog.defaultModelId,
                    agents: cloudCatalog.agents,
                    usageQuota: parsedQuota,
                    isFromLiveServer: cloudCatalog.isFromLiveServer,
                    accountPlanDisplayName: cloudCatalog.accountPlanDisplayName,
                    isStarterOrFreeTier: cloudCatalog.isStarterOrFreeTier,
                    upgradeSubscriptionUri: cloudCatalog.upgradeSubscriptionUri
                )
            }
            return cloudCatalog
        }

        if let agentResp {
            let rawAgents = agentResp["customAgentConfigs"]?.arrayValue
                ?? agentResp["agents"]?.arrayValue
                ?? agentResp["configs"]?.arrayValue
                ?? []
            for item in rawAgents {
                if let name = Self.nonEmptyString(item.objectValue?["name"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["displayName"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["id"]?.stringValue),
                   !agents.contains(name) {
                    agents.append(name)
                }
            }
        }

        if isFromLiveServer {
            let enabledModels = parsedModels.filter { !$0.isDisabled }
            let hasOrchestrator = enabledModels.contains(where: \.isOrchestrator)
            let hasExtraEffort = enabledModels.contains(where: { $0.supportedEfforts.contains(.extra) })
            let hasQuota = (parsedQuota != nil)
            mutateCapabilityProfile(for: nil) { profile in
                profile.recordPassiveSignal(.orchestratorModels, state: hasOrchestrator ? .supported : .unsupported)
                profile.recordPassiveSignal(.thinkingEffortExtra, state: hasExtraEffort ? .supported : .unsupported)
                profile.recordPassiveSignal(.usageQuota, state: hasQuota ? .supported : .unsupported)
            }
        }

        let finalModels = parsedModels.isEmpty ? CascadeModelConfig.liveDefaultCatalog : parsedModels
        let resolvedDefaultId = defaultModelId
            ?? finalModels.first(where: { !$0.isDisabled })?.modelId
            ?? finalModels.first?.modelId
        return LiveModelCatalogResult(
            models: finalModels,
            defaultModelId: resolvedDefaultId,
            agents: agents,
            usageQuota: parsedQuota,
            isFromLiveServer: isFromLiveServer,
            accountPlanDisplayName: accountTier?.planDisplayName ?? parsedQuota?.planDisplayName,
            isStarterOrFreeTier: accountTier?.isStarterOrFreeTier ?? false,
            upgradeSubscriptionUri: accountTier?.upgradeSubscriptionUri,
            failure: isFromLiveServer ? nil : whyNoModels(errors)
        )
    }

    internal static func parseUsageQuota(
        _ obj: [String: JSONValue],
        fallbackPlanName: String? = nil,
        now: Date = Date()
    ) -> ModelUsageQuota {
        let geminiObj = obj["gemini"]?.objectValue ?? obj["geminiModels"]?.objectValue
        let partnerObj = obj["partner"]?.objectValue ?? obj["claudeAndGpt"]?.objectValue ?? obj["claudeGpt"]?.objectValue
        let geminiWeekly = obj["geminiWeeklyRemaining"]?.doubleValue
            ?? geminiObj?["weekly"]?.objectValue?["remainingFraction"]?.doubleValue
            ?? 0.85
        let geminiFiveHour = obj["geminiFiveHourRemaining"]?.doubleValue
            ?? geminiObj?["fiveHour"]?.objectValue?["remainingFraction"]?.doubleValue
            ?? 0.92
        let partnerWeekly = obj["partnerWeeklyRemaining"]?.doubleValue
            ?? obj["claudeWeeklyRemaining"]?.doubleValue
            ?? partnerObj?["weekly"]?.objectValue?["remainingFraction"]?.doubleValue
            ?? 0.70
        let partnerFiveHour = obj["partnerFiveHourRemaining"]?.doubleValue
            ?? obj["claudeFiveHourRemaining"]?.doubleValue
            ?? partnerObj?["fiveHour"]?.objectValue?["remainingFraction"]?.doubleValue
            ?? 0.80
        let refreshLabel = Self.nonEmptyString(obj["refreshCountdownLabel"]?.stringValue) ?? ""

        let geminiWeeklyReset = Self.parseResetLabelField(
            directLabel: Self.nonEmptyString(obj["geminiWeeklyResetLabel"]?.stringValue)
                ?? Self.nonEmptyString(obj["geminiWeeklyResetIn"]?.stringValue)
                ?? Self.nonEmptyString(geminiObj?["weekly"]?.objectValue?["resetLabel"]?.stringValue),
            timestampValue: obj["geminiWeeklyResetTime"]
                ?? obj["geminiWeeklyResetAt"]
                ?? geminiObj?["weekly"]?.objectValue?["resetTime"],
            now: now
        )
        let geminiFiveHourReset = {
            let parsed = Self.parseResetLabelField(
                directLabel: Self.nonEmptyString(obj["geminiFiveHourResetLabel"]?.stringValue)
                    ?? Self.nonEmptyString(obj["geminiFiveHourResetIn"]?.stringValue)
                    ?? Self.nonEmptyString(geminiObj?["fiveHour"]?.objectValue?["resetLabel"]?.stringValue),
                timestampValue: obj["geminiFiveHourResetTime"]
                    ?? obj["geminiFiveHourResetAt"]
                    ?? geminiObj?["fiveHour"]?.objectValue?["resetTime"],
                now: now
            )
            return parsed.isEmpty ? refreshLabel : parsed
        }()
        let partnerWeeklyReset = Self.parseResetLabelField(
            directLabel: Self.nonEmptyString(obj["partnerWeeklyResetLabel"]?.stringValue)
                ?? Self.nonEmptyString(obj["partnerWeeklyResetIn"]?.stringValue)
                ?? Self.nonEmptyString(obj["claudeWeeklyResetLabel"]?.stringValue)
                ?? Self.nonEmptyString(partnerObj?["weekly"]?.objectValue?["resetLabel"]?.stringValue),
            timestampValue: obj["partnerWeeklyResetTime"]
                ?? obj["partnerWeeklyResetAt"]
                ?? obj["claudeWeeklyResetTime"]
                ?? partnerObj?["weekly"]?.objectValue?["resetTime"],
            now: now
        )
        let partnerFiveHourReset = Self.parseResetLabelField(
            directLabel: Self.nonEmptyString(obj["partnerFiveHourResetLabel"]?.stringValue)
                ?? Self.nonEmptyString(obj["partnerFiveHourResetIn"]?.stringValue)
                ?? Self.nonEmptyString(obj["claudeFiveHourResetLabel"]?.stringValue)
                ?? Self.nonEmptyString(partnerObj?["fiveHour"]?.objectValue?["resetLabel"]?.stringValue),
            timestampValue: obj["partnerFiveHourResetTime"]
                ?? obj["partnerFiveHourResetAt"]
                ?? obj["claudeFiveHourResetTime"]
                ?? partnerObj?["fiveHour"]?.objectValue?["resetTime"],
            now: now
        )

        return ModelUsageQuota(
            geminiWeeklyRemaining: geminiWeekly,
            geminiFiveHourRemaining: geminiFiveHour,
            partnerWeeklyRemaining: partnerWeekly,
            partnerFiveHourRemaining: partnerFiveHour,
            aiCreditOveragesEnabled: obj["aiCreditOveragesEnabled"]?.boolValue ?? obj["hasExtraCredits"]?.boolValue ?? false,
            planDisplayName: obj["planDisplayName"]?.stringValue ?? obj["planTier"]?.stringValue ?? fallbackPlanName ?? "Google AI Ultra",
            updatedAt: now,
            geminiWeeklyResetLabel: geminiWeeklyReset,
            geminiFiveHourResetLabel: geminiFiveHourReset,
            partnerWeeklyResetLabel: partnerWeeklyReset,
            partnerFiveHourResetLabel: partnerFiveHourReset
        )
    }

    internal static func parseRetrieveUserQuotaSummaryResponse(
        _ resp: [String: JSONValue],
        fallbackPlanName: String? = nil,
        now: Date = Date()
    ) -> ModelUsageQuota? {
        let root = resp["response"]?.objectValue
            ?? resp["quotaSummary"]?.objectValue
            ?? resp["quota_summary"]?.objectValue
            ?? resp

        var geminiWeekly: Double?
        var geminiFiveHour: Double?
        var partnerWeekly: Double?
        var partnerFiveHour: Double?
        var geminiWeeklyReset = ""
        var geminiFiveHourReset = ""
        var partnerWeeklyReset = ""
        var partnerFiveHourReset = ""
        var foundAny = false

        func isPartnerToken(_ text: String) -> Bool {
            let l = text.lowercased()
            return l.contains("claude") ||
                l.contains("gpt") ||
                l.contains("openai") ||
                l.contains("anthropic") ||
                l.contains("partner") ||
                l.contains("opus") ||
                l.contains("sonnet")
        }

        func isGeminiToken(_ text: String) -> Bool {
            let l = text.lowercased()
            return l.contains("gemini") ||
                l.contains("neon") ||
                l.contains("carbon") ||
                l.contains("argon") ||
                l.contains("hydrogen") ||
                l.contains("google")
        }

        func isWeeklyBucket(window: String, displayName: String, bucketId: String) -> Bool {
            let w = window.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if w == "weekly" || w == "7d" || w == "1w" { return true }
            let combined = "\(displayName) \(bucketId)".lowercased()
            return combined.contains("weekly") || combined.contains("7d") || combined.contains("week")
        }

        func isFiveHourOrShortBucket(window: String, displayName: String, bucketId: String) -> Bool {
            let w = window.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if w == "5h" || w == "daily" { return true }
            if w.count >= 2, let unit = w.last, ["s", "m", "h", "d"].contains(unit) {
                let amount = w.dropLast()
                if amount.allSatisfy(\.isNumber) {
                    return w != "7d"
                }
            }
            let combined = "\(displayName) \(bucketId)".lowercased()
            return combined.contains("5h") || combined.contains("hour") || combined.contains("daily")
        }

        func ingestBucket(_ bucket: [String: JSONValue], groupDisplayName: String) {
            if bucket["disabled"]?.boolValue == true { return }
            let bucketId = Self.nonEmptyString(bucket["bucketId"]?.stringValue)
                ?? Self.nonEmptyString(bucket["bucket_id"]?.stringValue) ?? ""
            let displayName = Self.nonEmptyString(bucket["displayName"]?.stringValue)
                ?? Self.nonEmptyString(bucket["display_name"]?.stringValue) ?? ""
            let window = Self.nonEmptyString(bucket["window"]?.stringValue) ?? ""

            let isPartner: Bool
            if !groupDisplayName.isEmpty && isPartnerToken(groupDisplayName) {
                isPartner = true
            } else if !groupDisplayName.isEmpty && isGeminiToken(groupDisplayName) {
                isPartner = false
            } else {
                isPartner = isPartnerToken(displayName) || isPartnerToken(bucketId)
            }
            let isGemini = !isPartner && (
                isGeminiToken(groupDisplayName) ||
                    isGeminiToken(displayName) ||
                    isGeminiToken(bucketId) ||
                    groupDisplayName.isEmpty
            )
            guard isGemini || isPartner else { return }

            let remainingObj = bucket["remaining"]?.objectValue
            let remFrac = bucket["remainingFraction"]?.doubleValue
                ?? bucket["remaining_fraction"]?.doubleValue
                ?? remainingObj?["remainingFraction"]?.doubleValue
                ?? remainingObj?["remaining_fraction"]?.doubleValue
                ?? remainingObj?["value"]?.doubleValue

            let resetLabel = Self.parseResetLabelField(
                directLabel: Self.nonEmptyString(bucket["resetLabel"]?.stringValue)
                    ?? Self.nonEmptyString(bucket["reset_label"]?.stringValue),
                timestampValue: bucket["resetTime"]
                    ?? bucket["reset_time"]
                    ?? bucket["resetTimeMs"]
                    ?? bucket["reset_time_ms"],
                now: now
            )
            guard remFrac != nil || !resetLabel.isEmpty else { return }
            let clamped = remFrac.map { min(1.0, max(0.0, $0)) }
            foundAny = true

            let weekly = isWeeklyBucket(window: window, displayName: displayName, bucketId: bucketId)
            let fiveHour = !weekly && isFiveHourOrShortBucket(window: window, displayName: displayName, bucketId: bucketId)
            if isGemini {
                if weekly {
                    if let clamped { geminiWeekly = geminiWeekly.map { min($0, clamped) } ?? clamped }
                    if geminiWeeklyReset.isEmpty && !resetLabel.isEmpty { geminiWeeklyReset = resetLabel }
                } else if fiveHour || geminiFiveHour == nil {
                    if let clamped { geminiFiveHour = geminiFiveHour.map { min($0, clamped) } ?? clamped }
                    if geminiFiveHourReset.isEmpty && !resetLabel.isEmpty { geminiFiveHourReset = resetLabel }
                }
            } else {
                if weekly {
                    if let clamped { partnerWeekly = partnerWeekly.map { min($0, clamped) } ?? clamped }
                    if partnerWeeklyReset.isEmpty && !resetLabel.isEmpty { partnerWeeklyReset = resetLabel }
                } else if fiveHour || partnerFiveHour == nil {
                    if let clamped { partnerFiveHour = partnerFiveHour.map { min($0, clamped) } ?? clamped }
                    if partnerFiveHourReset.isEmpty && !resetLabel.isEmpty { partnerFiveHourReset = resetLabel }
                }
            }
        }

        if let groups = root["groups"]?.arrayValue {
            for grpEl in groups {
                guard let grpObj = grpEl.objectValue else { continue }
                let grpName = Self.nonEmptyString(grpObj["displayName"]?.stringValue)
                    ?? Self.nonEmptyString(grpObj["display_name"]?.stringValue) ?? ""
                for bucketEl in grpObj["buckets"]?.arrayValue ?? [] {
                    guard let bucketObj = bucketEl.objectValue else { continue }
                    ingestBucket(bucketObj, groupDisplayName: grpName)
                }
            }
        }
        if let topBuckets = root["buckets"]?.arrayValue {
            for bucketEl in topBuckets {
                guard let bucketObj = bucketEl.objectValue else { continue }
                ingestBucket(bucketObj, groupDisplayName: "")
            }
        }
        guard foundAny else { return nil }

        let gw = min(1.0, max(0.0, geminiWeekly ?? geminiFiveHour ?? 1.0))
        let g5 = min(1.0, max(0.0, geminiFiveHour ?? geminiWeekly ?? 1.0))
        let pw = min(1.0, max(0.0, partnerWeekly ?? partnerFiveHour ?? 1.0))
        let p5 = min(1.0, max(0.0, partnerFiveHour ?? partnerWeekly ?? 1.0))
        let planName = Self.nonEmptyString(fallbackPlanName) ?? "Google AI"
        return ModelUsageQuota(
            geminiWeeklyRemaining: gw,
            geminiFiveHourRemaining: g5,
            partnerWeeklyRemaining: pw,
            partnerFiveHourRemaining: p5,
            aiCreditOveragesEnabled: false,
            planDisplayName: planName,
            updatedAt: now,
            geminiWeeklyResetLabel: geminiWeeklyReset,
            geminiFiveHourResetLabel: geminiFiveHourReset,
            partnerWeeklyResetLabel: partnerWeeklyReset,
            partnerFiveHourResetLabel: partnerFiveHourReset
        )
    }

    internal static func synthesizeUsageQuota(
        fromClientModelConfigs configs: [JSONValue],
        now: Date = Date()
    ) -> ModelUsageQuota? {
        var geminiWeekly: Double? = nil
        var geminiFiveHour: Double? = nil
        var partnerWeekly: Double? = nil
        var partnerFiveHour: Double? = nil
        var geminiWeeklyReset = ""
        var geminiFiveHourReset = ""
        var partnerWeeklyReset = ""
        var partnerFiveHourReset = ""
        var foundAny = false

        for entry in configs {
            guard let cfg = entry.objectValue else { continue }
            let label = (cfg["label"]?.stringValue ?? "").lowercased()
            let modelId = (cfg["modelOrAlias"]?.objectValue?["model"]?.stringValue ?? "").lowercased()
            let isPartner = label.contains("claude")
                || label.contains("opus")
                || label.contains("sonnet")
                || label.contains("gpt")
                || label.contains("openai")
                || modelId.contains("claude")
                || modelId.contains("gpt")
            let isGemini = !isPartner && (
                label.contains("gemini")
                    || label.contains("neon")
                    || label.contains("carbon")
                    || label.contains("argon")
                    || label.contains("hydrogen")
                    || modelId.contains("gemini")
            )
            guard isGemini || isPartner else { continue }

            let quotaInfo = cfg["quotaInfo"]?.objectValue
            let weeklyObj = cfg["weeklyQuotaInfo"]?.objectValue ?? quotaInfo?["weekly"]?.objectValue
            let fiveHourObj = cfg["fiveHourQuotaInfo"]?.objectValue ?? quotaInfo?["fiveHour"]?.objectValue

            let weeklyFrac = weeklyObj?["remainingFraction"]?.doubleValue
            let fiveHourFrac = fiveHourObj?["remainingFraction"]?.doubleValue
            let genericFrac = quotaInfo?["remainingFraction"]?.doubleValue

            let weeklyReset = Self.parseResetLabelField(
                directLabel: Self.nonEmptyString(weeklyObj?["resetLabel"]?.stringValue),
                timestampValue: weeklyObj?["resetTime"],
                now: now
            )
            let fiveHourReset = Self.parseResetLabelField(
                directLabel: Self.nonEmptyString(fiveHourObj?["resetLabel"]?.stringValue),
                timestampValue: fiveHourObj?["resetTime"],
                now: now
            )
            let genericReset = Self.parseResetLabelField(
                directLabel: Self.nonEmptyString(quotaInfo?["resetLabel"]?.stringValue),
                timestampValue: quotaInfo?["resetTime"],
                now: now
            )

            if weeklyFrac == nil && fiveHourFrac == nil && genericFrac == nil
                && weeklyReset.isEmpty && fiveHourReset.isEmpty && genericReset.isEmpty {
                continue
            }
            foundAny = true

            if isGemini {
                if let wf = weeklyFrac {
                    geminiWeekly = geminiWeekly.map { min($0, wf) } ?? wf
                }
                if let eff5 = fiveHourFrac ?? genericFrac {
                    geminiFiveHour = geminiFiveHour.map { min($0, eff5) } ?? eff5
                }
                if geminiWeeklyReset.isEmpty && !weeklyReset.isEmpty { geminiWeeklyReset = weeklyReset }
                let eff5Reset = fiveHourReset.isEmpty ? genericReset : fiveHourReset
                if geminiFiveHourReset.isEmpty && !eff5Reset.isEmpty { geminiFiveHourReset = eff5Reset }
            } else {
                if let wf = weeklyFrac {
                    partnerWeekly = partnerWeekly.map { min($0, wf) } ?? wf
                }
                if let eff5 = fiveHourFrac ?? genericFrac {
                    partnerFiveHour = partnerFiveHour.map { min($0, eff5) } ?? eff5
                }
                if partnerWeeklyReset.isEmpty && !weeklyReset.isEmpty { partnerWeeklyReset = weeklyReset }
                let eff5Reset = fiveHourReset.isEmpty ? genericReset : fiveHourReset
                if partnerFiveHourReset.isEmpty && !eff5Reset.isEmpty { partnerFiveHourReset = eff5Reset }
            }
        }

        guard foundAny else { return nil }
        return ModelUsageQuota(
            geminiWeeklyRemaining: geminiWeekly ?? geminiFiveHour ?? 1.0,
            geminiFiveHourRemaining: geminiFiveHour ?? geminiWeekly ?? 1.0,
            partnerWeeklyRemaining: partnerWeekly ?? partnerFiveHour ?? 1.0,
            partnerFiveHourRemaining: partnerFiveHour ?? partnerWeekly ?? 1.0,
            aiCreditOveragesEnabled: false,
            planDisplayName: "Google AI",
            updatedAt: now,
            geminiWeeklyResetLabel: geminiWeeklyReset,
            geminiFiveHourResetLabel: geminiFiveHourReset,
            partnerWeeklyResetLabel: partnerWeeklyReset,
            partnerFiveHourResetLabel: partnerFiveHourReset
        )
    }

    private static func parseResetLabelField(
        directLabel: String?,
        timestampValue: JSONValue?,
        now: Date
    ) -> String {
        if let directLabel, !directLabel.isEmpty {
            return directLabel
        }
        guard let timestampValue else { return "" }
        if let rawStr = Self.nonEmptyString(timestampValue.stringValue) {
            if let formatted = ModelUsageQuota.formatResetCountdown(fromISOOrEpoch: rawStr, now: now) {
                return formatted
            }
            return rawStr
        }
        if let num = timestampValue.doubleValue, num > 0 {
            let secs = num > 10_000_000_000 ? num / 1000.0 : num
            return ModelUsageQuota.formatResetCountdown(targetDate: Date(timeIntervalSince1970: secs), now: now)
        }
        if let obj = timestampValue.objectValue {
            if let secNum = obj["seconds"]?.doubleValue ?? obj["seconds"]?.stringValue.flatMap(Double.init), secNum > 0 {
                return ModelUsageQuota.formatResetCountdown(targetDate: Date(timeIntervalSince1970: secNum), now: now)
            }
        }
        return ""
    }

    internal static func defaultSubtitle(forModelLabel label: String) -> String {
        CascadeModelConfig.descriptiveSubtitle(forModelLabel: label)
    }


    // MARK: - Server-Streaming Envelope Subscription

    internal static func hasBase64TransferHeader(_ headers: [AnyHashable: Any]) -> Bool {
        headers.contains { key, val in
            let lowerKey = String(describing: key).lowercased()
            guard lowerKey == "x-goog-safety-encoding"
                || lowerKey == "content-transfer-encoding"
                || lowerKey == "x-content-transfer-encoding" else {
                return false
            }
            return String(describing: val).lowercased().contains("base64")
        }
    }

    internal static func extractConnectEndStreamError(from data: Data, decoder: JSONDecoder) -> AntigravityRPCError? {
        guard !data.isEmpty else { return nil }
        if let obj = try? decoder.decode([String: JSONValue].self, from: data) {
            let errObj = obj["error"]?.objectValue
            let code = nonEmptyString(errObj?["code"]?.stringValue) ?? nonEmptyString(obj["code"]?.stringValue)
            let msg = nonEmptyString(errObj?["message"]?.stringValue) ?? nonEmptyString(obj["message"]?.stringValue)
            guard code != nil || msg != nil else { return nil }
            let combined = [code, msg].compactMap { $0 }.joined(separator: ": ")
            let lowerCode = (code ?? "").lowercased()
            if lowerCode == "unauthenticated" || lowerCode == "permission_denied" {
                return .unauthorized(combined)
            }
            if lowerCode == "unimplemented"
                || ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: 400, body: combined) {
                return .httpError(statusCode: 501, body: combined)
            }
            if lowerCode == "not_found" {
                return .httpError(statusCode: 404, body: combined)
            }
            if lowerCode == "deadline_exceeded" {
                return .httpError(statusCode: 504, body: combined)
            }
            if lowerCode == "unavailable" {
                return .httpError(statusCode: 503, body: combined)
            }
            if lowerCode == "resource_exhausted" {
                return .httpError(statusCode: 429, body: combined)
            }
            if lowerCode == "internal" || lowerCode == "data_loss" {
                return .httpError(statusCode: 500, body: combined)
            }
            return .httpError(statusCode: 400, body: combined)
        }

        // gRPC-Web 0x80 trailer frame (`grpc-status: <N>\r\ngrpc-message: <msg>`)
        guard let text = String(data: data, encoding: .utf8) else { return nil }
        var grpcStatus: Int? = nil
        var grpcMessage: String? = nil
        for rawLine in text.split(whereSeparator: \.isNewline) {
            let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            guard let colon = line.firstIndex(of: ":") else { continue }
            let key = line[..<colon].trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let value = line[line.index(after: colon)...].trimmingCharacters(in: .whitespacesAndNewlines)
            if key == "grpc-status", let parsed = Int(value) {
                grpcStatus = parsed
            } else if key == "grpc-message", !value.isEmpty {
                grpcMessage = CloudRelayJSPBStreamParser.percentDecodeGrpcMessage(value)
            }
        }
        if let statusCode = grpcStatus, statusCode != 0 {
            return CloudRelayJSPBStreamParser.mapGrpcStatusCodeToError(
                statusCode,
                message: grpcMessage ?? "gRPC status \(statusCode)"
            )
        }
        return nil
    }

    private static func isLikelyDirectConnectErrorObject(_ obj: [String: JSONValue]) -> Bool {
        let dataKeys: [String] = [
            "update", "agentStateUpdate", "agent_state_update", "stateUpdate", "state_update",
            "mainTrajectoryUpdate", "main_trajectory_update", "stepsUpdate", "steps_update",
            "steps", "summaryUpdates", "summary_updates", "updates", "diff", "project",
            "projects", "trajectories", "trajectory"
        ]
        if dataKeys.contains(where: { obj[$0] != nil }) {
            return false
        }
        return obj["error"]?.objectValue != nil || obj["code"]?.stringValue != nil
    }

    /// Subscribes to a Connect-RPC server-streaming method (`JetboxSubscribeToSummaries`, `StreamCascadeReactiveUpdates`, etc.)
    public func subscribeEnvelopeStream(
        method: String,
        requestPayload: [String: JSONValue] = [:],
        instanceUuidOverride: String? = nil,
        allowCrossHostFailover: Bool = false
    ) throws -> AsyncThrowingStream<[String: JSONValue], Error> {
        let rawJSON = requestPayload.isEmpty ? Data("{}".utf8) : try JSONEncoder().encode(requestPayload)
        let framedPayload = ConnectEnvelopeFrame(flags: [], payload: rawJSON).encode()

        if channel == .cloudRelay {
            let isCloudRequest = requestPayload["backend"]?.stringValue == "BACKEND_TYPE_REMOTE_AICODE"
                || requestPayload["backendType"]?.stringValue == "BACKEND_TYPE_REMOTE_AICODE"
            let effectiveAllowCrossHost = allowCrossHostFailover || isCloudRequest
            let initialUuid = selectReachableRelayUuid(
                preferred: instanceUuidOverride,
                allowCrossHostFailover: effectiveAllowCrossHost
            )
            let originStr = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
            guard var comps = URLComponents(string: "\(originStr)\(SAPISIDHashGenerator.apiServicePrefix)/StreamProxyCommand") else {
                throw AntigravityRPCError.invalidEndpoint
            }
            comps.queryItems = [URLQueryItem(name: "$unique", value: "\(method)-\(UUID().uuidString.prefix(8))")]
            guard let relayURL = comps.url else {
                throw AntigravityRPCError.invalidEndpoint
            }
            let capturedCookie = sessionCookie ?? ""
            let capturedAuthUser = authUser
            let cachedApiKey = relayApiKey
            let session = (method == "StreamAgentStateUpdates")
                ? self.interactiveStreamURLSession
                : self.streamingURLSession
            let capturedTargetIdentifier = targetInstanceIdentifier
            let rpcPath = "\(Self.servicePrefix)/\(method)"
            let cidTag = String((requestPayload["conversationId"]?.stringValue ?? "-").prefix(16))
            return AsyncThrowingStream { continuation in
                let task = Task {
                    let traceStream = (method == "StreamAgentStateUpdates")
                    let streamStartDate = Date()
                    var targetPrefix = String((initialUuid ?? "unresolved").prefix(8))
                    var resolvedStreamTargetUuid: String? = nil
                    do {
                        let targetUuid: String
                        if let initialUuid, !initialUuid.isEmpty {
                            targetUuid = initialUuid
                        } else if instanceUuidOverride == nil {
                            let resolved = try await self.resolveCloudRelayInstance(
                                preferredIdentifier: capturedTargetIdentifier,
                                allowCrossHostFallback: effectiveAllowCrossHost,
                                timeoutInterval: 6.0
                            )
                            guard !resolved.selected.uuid.isEmpty else {
                                throw AntigravityRPCError.httpError(
                                    statusCode: 503,
                                    body: "Selected Antigravity Desktop host is offline"
                                )
                            }
                            targetUuid = resolved.selected.uuid
                        } else {
                            throw AntigravityRPCError.httpError(
                                statusCode: 503,
                                body: "Selected Antigravity Desktop host is offline"
                            )
                        }
                        resolvedStreamTargetUuid = targetUuid
                        targetPrefix = String(targetUuid.prefix(8))

                        let encodedStreamBody = try CloudRelayJSPBCodec.encodeProxyCommandRequest(
                            targetInstanceUuid: targetUuid,
                            rpcPath: rpcPath,
                            payload: framedPayload,
                            contentType: "application/connect+json",
                            isStreaming: true
                        )

                        func makeStreamRequest(apiKey: String?, cookieHeader: String) -> URLRequest {
                            var req = URLRequest(url: relayURL)
                            req.httpMethod = "POST"
                            req.cachePolicy = .reloadIgnoringLocalCacheData
                            req.timeoutInterval = (method == "StreamAgentStateUpdates") ? 30 : 300
                            #if os(iOS) || os(macOS)
                            req.assumesHTTP3Capable = false
                            #endif
                            SAPISIDHashGenerator.applyApiServiceHeaders(
                                to: &req,
                                cookieHeader: cookieHeader,
                                origin: originStr,
                                authUser: capturedAuthUser,
                                apiKey: apiKey,
                                isStreaming: true
                            )
                            req.httpBody = encodedStreamBody
                            return req
                        }

                        var activeApiKey: String?
                        if let cachedApiKey, !cachedApiKey.isEmpty {
                            activeApiKey = cachedApiKey
                        } else {
                            activeApiKey = await self.resolveRelayApiKey()
                        }

                        let liveCookie = self.currentSessionCookieHeader() ?? capturedCookie
                        var streamHandle = try await AntigravityChunkStream.open(
                            session: session,
                            request: makeStreamRequest(apiKey: activeApiKey, cookieHeader: liveCookie)
                        )
                        defer { streamHandle.cancel() }
                        var http = streamHandle.response
                        await self.recordResponseSetCookies(from: http, originURL: self.relayOriginURL)
                        if traceStream {
                            let openMs = Int(Date().timeIntervalSince(streamStartDate) * 1000)
                            let ct = http.value(forHTTPHeaderField: "Content-Type") ?? "?"
                            let b64Hdr = Self.hasBase64TransferHeader(http.allHeaderFields)
                            Self.logStepSyncDiagnostic(
                                "StepSync StreamProxy open cid=\(cidTag) method=\(method) target=\(targetPrefix) http=\(http.statusCode) ct=\(ct) b64Hdr=\(b64Hdr) t=\(openMs)ms"
                            )
                        }
                        if http.statusCode == 400 || http.statusCode == 403 {
                            var errData = Data()
                            for try await chunk in streamHandle.chunks {
                                errData.append(chunk)
                                if errData.count >= 2048 { break }
                            }
                            let errText = String(decoding: errData.prefix(2048), as: UTF8.self)
                            if SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: http.statusCode, responseBody: errText),
                               let refreshedKey = await self.resolveRelayApiKey(forceRefresh: true, rejectedKey: activeApiKey),
                               refreshedKey != activeApiKey {
                                activeApiKey = refreshedKey
                                streamHandle.cancel()
                                let retryCookie = self.currentSessionCookieHeader() ?? capturedCookie
                                streamHandle = try await AntigravityChunkStream.open(
                                    session: session,
                                    request: makeStreamRequest(apiKey: activeApiKey, cookieHeader: retryCookie)
                                )
                                http = streamHandle.response
                                await self.recordResponseSetCookies(from: http, originURL: self.relayOriginURL)
                            } else if http.statusCode == 403 {
                                throw AntigravityRPCError.unauthorized(
                                    errText.isEmpty ? "StreamProxyCommand HTTP 403" : errText
                                )
                            } else {
                                throw AntigravityRPCError.httpError(
                                    statusCode: http.statusCode,
                                    body: errText.isEmpty ? "StreamProxyCommand HTTP \(http.statusCode)" : errText
                                )
                            }
                        }
                        if http.statusCode == 401 || http.statusCode == 403 {
                            throw AntigravityRPCError.unauthorized("StreamProxyCommand HTTP \(http.statusCode)")
                        }
                        guard (200..<300).contains(http.statusCode) else {
                            throw AntigravityRPCError.httpError(
                                statusCode: http.statusCode,
                                body: "StreamProxyCommand HTTP \(http.statusCode)"
                            )
                        }

                        let decoder = JSONDecoder()
                        var jspbStreamParser = CloudRelayJSPBStreamParser()
                        var connectParser = ConnectStreamParser()
                        var outerB64Decoder = StreamingBase64Decoder()
                        // 0 = auto-detect outer base64 vs raw UTF-8 JSPB, 1 = raw, 2 = base64
                        var outerMode: Int = Self.hasBase64TransferHeader(http.allHeaderFields) ? 2 : 0
                        var sniffBuffer: [UInt8] = []
                        var yieldedAny = false
                        var totalBytesRead: Int = 0
                        var totalNetChunks: Int = 0
                        var firstChunkMs: Int = -1
                        var totalJspbChunks: Int = 0
                        var totalEmittedFrames: Int = 0
                        var droppedFrames: Int = 0
                        var firstChunkLen: Int = 0
                        var firstChunkHex: String = "-"
                        var firstFrameKeys: String? = nil
                        var terminalDiag: String? = nil

                        defer {
                            if traceStream {
                                let elapsedMs = Int(Date().timeIntervalSince(streamStartDate) * 1000)
                                let innerErr = jspbStreamParser.lastInnerHeaderError()?.localizedDescription.prefix(80)
                                let boqErr = jspbStreamParser.lastErrorTrailer?.prefix(80)
                                let errStr = terminalDiag
                                    ?? innerErr.map(String.init)
                                    ?? boqErr.map(String.init)
                                    ?? (Task.isCancelled ? "cancelled" : "none")
                                Self.logStepSyncDiagnostic(
                                    "StepSync StreamProxy end cid=\(cidTag) method=\(method) target=\(targetPrefix) mode=\(outerMode) bytes=\(totalBytesRead) netChunks=\(totalNetChunks) firstMs=\(firstChunkMs) chunks=\(totalJspbChunks) c1Len=\(firstChunkLen) c1Hex=\(firstChunkHex) buf=\(connectParser.bufferedByteCount) frames=\(totalEmittedFrames) drop=\(droppedFrames) keys=\(firstFrameKeys ?? "-") err=\(errStr) t=\(elapsedMs)ms"
                                )
                            }
                        }

                        func processStreamData(_ decodedData: Data) throws -> Bool {
                            guard !decodedData.isEmpty else { return true }
                            let chunks = jspbStreamParser.feed(decodedData)
                            guard !chunks.isEmpty else { return true }
                            for rawChunk in chunks {
                                totalJspbChunks += 1
                                let chunkData = CloudRelayJSPBCodec.decompressPayloadIfNeeded(rawChunk)
                                if totalJspbChunks == 1 {
                                    firstChunkLen = chunkData.count
                                    firstChunkHex = chunkData.prefix(8).map { String(format: "%02x", $0) }.joined()
                                }
                                if !connectParser.hasBufferedBytes,
                                   chunkData.first == UInt8(ascii: "{"),
                                   let obj = try? decoder.decode([String: JSONValue].self, from: chunkData) {
                                    if Self.isLikelyDirectConnectErrorObject(obj),
                                       let directErr = Self.extractConnectEndStreamError(from: chunkData, decoder: decoder) {
                                        terminalDiag = String(directErr.localizedDescription.prefix(120))
                                        throw directErr
                                    }
                                    if firstFrameKeys == nil {
                                        firstFrameKeys = obj.keys.sorted().prefix(6).joined(separator: ",")
                                    }
                                    yieldedAny = true
                                    totalEmittedFrames += 1
                                    continuation.yield(obj)
                                } else {
                                    for frame in connectParser.feed(chunkData) {
                                        let frameBytes = frame.isCompressed
                                            ? CloudRelayJSPBCodec.decompressPayloadIfNeeded(frame.payload)
                                            : frame.payload
                                        if frame.isEndStream {
                                            if let streamErr = Self.extractConnectEndStreamError(from: frameBytes, decoder: decoder) {
                                                terminalDiag = String(streamErr.localizedDescription.prefix(120))
                                                throw streamErr
                                            }
                                            continuation.finish()
                                            return false
                                        }
                                        if let obj = try? decoder.decode([String: JSONValue].self, from: frameBytes) {
                                            if firstFrameKeys == nil {
                                                firstFrameKeys = obj.keys.sorted().prefix(6).joined(separator: ",")
                                            }
                                            yieldedAny = true
                                            totalEmittedFrames += 1
                                            continuation.yield(obj)
                                        } else {
                                            droppedFrames += 1
                                        }
                                    }
                                }
                            }
                            return true
                        }

                        for try await chunk in streamHandle.chunks {
                            guard !chunk.isEmpty else { continue }
                            totalNetChunks += 1
                            totalBytesRead += chunk.count
                            if firstChunkMs < 0 {
                                firstChunkMs = Int(Date().timeIntervalSince(streamStartDate) * 1000)
                            }
                            if outerMode == 1 {
                                if !(try processStreamData(chunk)) { return }
                            } else if outerMode == 2 {
                                let decodedChunk = outerB64Decoder.feed(chunk)
                                if !(try processStreamData(decodedChunk)) { return }
                            } else {
                                var offset = 0
                                let count = chunk.count
                                while offset < count && outerMode == 0 {
                                    let byte = chunk[chunk.index(chunk.startIndex, offsetBy: offset)]
                                    offset += 1
                                    if sniffBuffer.isEmpty,
                                       byte == UInt8(ascii: " ") || byte == UInt8(ascii: "\t")
                                        || byte == UInt8(ascii: "\r") || byte == UInt8(ascii: "\n") {
                                        continue
                                    }
                                    if sniffBuffer.isEmpty,
                                       byte == UInt8(ascii: "[") || byte == UInt8(ascii: "{")
                                        || byte == UInt8(ascii: ")") || byte == UInt8(ascii: "(")
                                        || (byte >= UInt8(ascii: "0") && byte <= UInt8(ascii: "9")) {
                                        outerMode = 1
                                        let sliceStart = chunk.index(chunk.startIndex, offsetBy: offset - 1)
                                        if !(try processStreamData(Data(chunk[sliceStart..<chunk.endIndex]))) { return }
                                        offset = count
                                        break
                                    } else {
                                        sniffBuffer.append(byte)
                                        if sniffBuffer.count == 4 {
                                            let candidateStr = String(decoding: sniffBuffer, as: UTF8.self)
                                            if let decodedPrefix = CloudRelayJSPBCodec.decodeBase64Flexible(candidateStr),
                                               let firstByte = decodedPrefix.first,
                                               firstByte == UInt8(ascii: ")") || firstByte == UInt8(ascii: "[")
                                                || firstByte == UInt8(ascii: "{") || firstByte == UInt8(ascii: " ")
                                                || firstByte == UInt8(ascii: "\n") {
                                                outerMode = 2
                                                if !(try processStreamData(decodedPrefix)) { return }
                                            } else {
                                                outerMode = 1
                                                if !(try processStreamData(Data(sniffBuffer))) { return }
                                            }
                                            sniffBuffer.removeAll(keepingCapacity: false)
                                        }
                                    }
                                }
                                if offset < count {
                                    let rest = Data(chunk[chunk.index(chunk.startIndex, offsetBy: offset)..<chunk.endIndex])
                                    if outerMode == 1 {
                                        if !(try processStreamData(rest)) { return }
                                    } else if outerMode == 2 {
                                        let decodedRest = outerB64Decoder.feed(rest)
                                        if !(try processStreamData(decodedRest)) { return }
                                    }
                                }
                            }
                            if yieldedAny {
                                self.clearRelayInstanceHealthCooldown(targetUuid)
                            }
                        }

                        if outerMode == 2 {
                            let trailing = outerB64Decoder.flush()
                            if !(try processStreamData(trailing)) { return }
                        } else if !sniffBuffer.isEmpty {
                            if !(try processStreamData(Data(sniffBuffer))) { return }
                        }

                        if !yieldedAny {
                            if let innerHeaderErr = jspbStreamParser.lastInnerHeaderError() {
                                terminalDiag = String(innerHeaderErr.localizedDescription.prefix(120))
                                throw innerHeaderErr
                            }
                            if let boqErr = jspbStreamParser.lastErrorTrailer {
                                terminalDiag = String(boqErr.prefix(120))
                                throw AntigravityRPCError.httpError(statusCode: 502, body: boqErr)
                            }
                        }
                        continuation.finish()
                    } catch {
                        if let deadTarget = resolvedStreamTargetUuid,
                           ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                            // Avoid immediately poisoning a known-live host into DISCONNECTED cooldown
                            // on a single passive stream drop (Desktop's ~1.2-1.5s WebChannel reconnect,
                            // even after > 2 min idle).
                            if !self.isRelayInstanceKnownLive(deadTarget) {
                                self.markRelayInstanceDead(deadTarget, reasonIsUnregistered: true)
                            }
                        }
                        if traceStream {
                            let elapsedMs = Int(Date().timeIntervalSince(streamStartDate) * 1000)
                            Self.logStepSyncDiagnostic(
                                "StepSync StreamProxy throw cid=\(cidTag) method=\(method) target=\(targetPrefix) err=\(String(error.localizedDescription.prefix(120))) t=\(elapsedMs)ms"
                            )
                        }
                        continuation.finish(throwing: error)
                    }
                }
                continuation.onTermination = { _ in task.cancel() }
            }
        }

        let url = endpointURL.appendingPathComponent("\(Self.servicePrefix)/\(method)")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = (method == "StreamAgentStateUpdates") ? 30 : 300
        request.setValue("application/connect+json", forHTTPHeaderField: "Content-Type")
        request.setValue("1", forHTTPHeaderField: "Connect-Protocol-Version")
        request.setValue("gzip", forHTTPHeaderField: "Connect-Accept-Encoding")
        applyAuthHeaders(to: &request)
        request.httpBody = framedPayload

        let session = (method == "StreamAgentStateUpdates")
            ? self.interactiveStreamURLSession
            : self.streamingURLSession
        let immutableRequest = request
        return AsyncThrowingStream { continuation in
            let task = Task {
                do {
                    let streamHandle = try await AntigravityChunkStream.open(
                        session: session,
                        request: immutableRequest
                    )
                    defer { streamHandle.cancel() }
                    let http = streamHandle.response
                    if http.statusCode == 401 || http.statusCode == 403 {
                        throw AntigravityRPCError.unauthorized("Stream HTTP \(http.statusCode)")
                    }
                    guard (200..<300).contains(http.statusCode) else {
                        var errData = Data()
                        for try await chunk in streamHandle.chunks {
                            errData.append(chunk)
                            if errData.count >= 2048 { break }
                        }
                        let errText = String(decoding: errData.prefix(2048), as: UTF8.self)
                        throw AntigravityRPCError.httpError(
                            statusCode: http.statusCode,
                            body: errText.isEmpty ? "Stream HTTP \(http.statusCode)" : errText
                        )
                    }
                    var parser = ConnectStreamParser()
                    let decoder = JSONDecoder()
                    for try await chunk in streamHandle.chunks {
                        guard !chunk.isEmpty else { continue }
                        for frame in parser.feed(chunk) {
                            let frameBytes = frame.isCompressed
                                ? CloudRelayJSPBCodec.decompressPayloadIfNeeded(frame.payload)
                                : frame.payload
                            if frame.isEndStream {
                                if let streamErr = Self.extractConnectEndStreamError(from: frameBytes, decoder: decoder) {
                                    throw streamErr
                                }
                                continuation.finish()
                                return
                            }
                            if let obj = try? decoder.decode([String: JSONValue].self, from: frameBytes) {
                                continuation.yield(obj)
                            }
                        }
                    }
                    continuation.finish()
                } catch {
                    continuation.finish(throwing: error)
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    internal func applyAuthHeaders(to request: inout URLRequest) {
        if let csrfToken, !csrfToken.isEmpty {
            request.setValue(csrfToken, forHTTPHeaderField: "x-codeium-csrf-token")
        }
        if let sessionCookie, !sessionCookie.isEmpty {
            request.setValue(sessionCookie, forHTTPHeaderField: "Cookie")
        }
    }

}

// MARK: - High-Throughput Chunked URLSession Streaming Helper

/// Delivers raw `URLSession` response `Data` chunks directly via per-task `URLSessionDataDelegate`
/// instead of Swift `URLSession.bytes(for:)` 1-byte-at-a-time async iteration (which runs at ~30 KB/s
/// in unoptimized Debug builds and stalls 185KB–4MB Cloud Relay frames for 6–60+ seconds).
internal struct AntigravityChunkStream: Sendable {
    let response: HTTPURLResponse
    let chunks: AsyncThrowingStream<Data, Error>
    let cancel: @Sendable () -> Void

    static func open(
        session: URLSession,
        request: URLRequest
    ) async throws -> AntigravityChunkStream {
        try Task.checkCancellation()
        #if os(iOS) || os(macOS) || os(tvOS) || os(watchOS) || os(visionOS)
        let (stream, chunkCont) = AsyncThrowingStream.makeStream(of: Data.self, throwing: Error.self)
        let delegate = URLSessionChunkStreamDelegate(chunkContinuation: chunkCont)
        chunkCont.onTermination = { _ in
            delegate.cancelTask()
        }
        do {
            let http = try await delegate.startAndAwaitResponse(session: session, request: request)
            return AntigravityChunkStream(
                response: http,
                chunks: stream,
                cancel: { delegate.cancelTask() }
            )
        } catch {
            delegate.cancelTask()
            chunkCont.finish(throwing: error)
            throw error
        }
        #else
        let (bytes, response) = try await session.bytes(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw AntigravityRPCError.invalidEndpoint
        }
        let stream = AsyncThrowingStream<Data, Error> { cont in
            let task = Task {
                do {
                    var buf: [UInt8] = []
                    buf.reserveCapacity(16_384)
                    for try await byte in bytes {
                        buf.append(byte)
                        if buf.count >= 16_384 {
                            cont.yield(Data(buf))
                            buf.removeAll(keepingCapacity: true)
                        }
                    }
                    if !buf.isEmpty {
                        cont.yield(Data(buf))
                    }
                    cont.finish()
                } catch {
                    cont.finish(throwing: error)
                }
            }
            cont.onTermination = { _ in task.cancel() }
        }
        return AntigravityChunkStream(response: http, chunks: stream, cancel: {})
        #endif
    }
}

#if os(iOS) || os(macOS) || os(tvOS) || os(watchOS) || os(visionOS)
private final class URLSessionChunkStreamDelegate: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private let lock = NSLock()
    private let chunkContinuation: AsyncThrowingStream<Data, Error>.Continuation
    private var activeTask: URLSessionDataTask?
    private var responseContinuation: CheckedContinuation<HTTPURLResponse, Error>?
    private var resolvedResponse: HTTPURLResponse?
    private var completionError: Error?
    private var didComplete: Bool = false
    private var didCancelEarly: Bool = false

    init(chunkContinuation: AsyncThrowingStream<Data, Error>.Continuation) {
        self.chunkContinuation = chunkContinuation
        super.init()
    }

    func startAndAwaitResponse(session: URLSession, request: URLRequest) async throws -> HTTPURLResponse {
        try Task.checkCancellation()
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { cont in
                var immediateResponse: HTTPURLResponse?
                var immediateError: Error?
                var taskToResume: URLSessionDataTask?
                lock.lock()
                if didCancelEarly {
                    immediateError = CancellationError()
                } else if let resp = resolvedResponse {
                    immediateResponse = resp
                } else if didComplete {
                    immediateError = completionError ?? AntigravityRPCError.invalidEndpoint
                } else {
                    responseContinuation = cont
                    let task = session.dataTask(with: request)
                    task.delegate = self
                    activeTask = task
                    taskToResume = task
                }
                lock.unlock()

                if let immediateResponse {
                    cont.resume(returning: immediateResponse)
                } else if let immediateError {
                    cont.resume(throwing: immediateError)
                } else {
                    taskToResume?.resume()
                }
            }
        } onCancel: {
            self.cancelTask()
        }
    }

    func cancelTask() {
        var taskToCancel: URLSessionDataTask?
        var contToFail: CheckedContinuation<HTTPURLResponse, Error>?
        lock.lock()
        didCancelEarly = true
        taskToCancel = activeTask
        activeTask = nil
        if let cont = responseContinuation {
            responseContinuation = nil
            contToFail = cont
        }
        lock.unlock()

        taskToCancel?.cancel()
        contToFail?.resume(throwing: CancellationError())
    }

    func urlSession(
        _ session: URLSession,
        dataTask: URLSessionDataTask,
        didReceive response: URLResponse,
        completionHandler: @escaping (URLSession.ResponseDisposition) -> Void
    ) {
        guard let http = response as? HTTPURLResponse else {
            completionHandler(.cancel)
            var contToFail: CheckedContinuation<HTTPURLResponse, Error>?
            lock.lock()
            didComplete = true
            completionError = AntigravityRPCError.invalidEndpoint
            contToFail = responseContinuation
            responseContinuation = nil
            activeTask = nil
            lock.unlock()
            contToFail?.resume(throwing: AntigravityRPCError.invalidEndpoint)
            chunkContinuation.finish(throwing: AntigravityRPCError.invalidEndpoint)
            return
        }

        var contToResume: CheckedContinuation<HTTPURLResponse, Error>?
        var cancelled = false
        lock.lock()
        cancelled = didCancelEarly
        if !cancelled {
            resolvedResponse = http
            contToResume = responseContinuation
            responseContinuation = nil
        }
        lock.unlock()

        if cancelled {
            completionHandler(.cancel)
            return
        }
        completionHandler(.allow)
        contToResume?.resume(returning: http)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        if !data.isEmpty {
            chunkContinuation.yield(data)
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        var contToFail: CheckedContinuation<HTTPURLResponse, Error>?
        var wasCancelled = false
        lock.lock()
        didComplete = true
        wasCancelled = didCancelEarly
        let mappedError: Error? = {
            if let error {
                if wasCancelled || (error as? URLError)?.code == .cancelled {
                    return CancellationError()
                }
                return error
            }
            return wasCancelled ? CancellationError() : nil
        }()
        completionError = mappedError
        activeTask = nil
        if resolvedResponse == nil, let cont = responseContinuation {
            responseContinuation = nil
            contToFail = cont
        }
        lock.unlock()

        let finalErr: Error = mappedError ?? AntigravityRPCError.invalidEndpoint
        contToFail?.resume(throwing: finalErr)
        if let mappedError {
            chunkContinuation.finish(throwing: mappedError)
        } else {
            chunkContinuation.finish()
        }
    }
}
#endif
