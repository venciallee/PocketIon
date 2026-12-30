import Foundation
#if canImport(Network)
import Network
#endif

/// Snapshot of device-level IP connectivity reported by `NWPathMonitor`.
public enum NetworkReachabilityStatus: Sendable, Equatable {
    case satisfied(interfaceFingerprint: String, isExpensive: Bool, isConstrained: Bool)
    case unsatisfied

    public var isSatisfied: Bool {
        if case .satisfied = self {
            return true
        }
        return false
    }

    public var isExpensiveOrConstrained: Bool {
        if case let .satisfied(_, isExpensive, isConstrained) = self {
            return isExpensive || isConstrained
        }
        return false
    }

    public var interfaceFingerprint: String? {
        if case let .satisfied(fingerprint, _, _) = self {
            return fingerprint
        }
        return nil
    }
}

/// Lifecycle state of the backend connectivity state machine.
public enum ConnectionLifecyclePhase: Sendable, Equatable {
    case disconnected
    case suspended
    case noNetwork
    case connecting
    case onlineIdle
    case onlineStreaming
    case offlineBackoff(attempt: Int, nextRetrySeconds: TimeInterval)

    public var isOfflineBackoff: Bool {
        if case .offlineBackoff = self {
            return true
        }
        return false
    }
}

/// Centralized, power-aware scheduling policy for mobile heartbeat, step streaming,
/// offline detection debounce, and exponential reconnect backoff.
public enum ConnectionPowerPolicy: Sendable {
    /// Internal rollback flag mirroring Shared KMP `ConnectionPowerPolicy.enableAdaptiveHeartbeat`.
    /// When `false`, ONLY self-learning interval adaptation reverts to fixed baseline intervals;
    /// passive deferral, unified evidence arbitration, generation isolation, and coalescing stay active.
    public nonisolated(unsafe) static var enableAdaptiveHeartbeat: Bool = true

    /// Exponential backoff sequence (in seconds) when the paired host is offline while the app is foregrounded.
    public static let offlineBackoffScheduleSeconds: [TimeInterval] = [2.0, 4.0, 8.0, 16.0, 32.0, 60.0]

    /// Maximum offline backoff delay (in seconds) under normal power conditions.
    public static let maxOfflineBackoffSeconds: TimeInterval = 60.0

    /// Maximum offline backoff delay (in seconds) when iOS Low Power Mode is enabled.
    public static let maxLowPowerOfflineBackoffSeconds: TimeInterval = 120.0

    /// Minimum spacing between automatic push-stream reopen attempts to prevent tight reconnect loops.
    public static let minStreamReopenSpacingSeconds: TimeInterval = 3.0

    /// Debounce before committing an `unsatisfied` network path change (absorbs brief 5GA/VPN flaps).
    public static let networkUnsatisfiedDebounceSeconds: TimeInterval = 3.0

    /// Settle delay after interface handoff (Wi-Fi <-> 5G / VPN) before probing on fresh sockets.
    public static let networkHandoffSettleSeconds: TimeInterval = 1.5

    /// Grace window before suspending warm HTTP/2 connections when briefly switching apps (< 12s).
    public static let shortBackgroundGraceSeconds: TimeInterval = 12.0

    /// Delay before confirming an unexpected Cloud Relay `DISCONNECTED` heartbeat flip.
    public static let softOfflineRecheckDelaySeconds: TimeInterval = 2.5

    /// Consecutive non-fatal summary stream drops before degrading to unary HTTP short-polling fallback.
    public static let streamShortPollDegradationThreshold: Int = 3

    /// Probe retry interval while running in degraded HTTP short-polling fallback mode.
    public static let streamShortPollDegradedRetrySeconds: TimeInterval = 60.0

    /// Silence watchdog ceiling (seconds) when a host has an actively running conversation on Cloud Relay:
    /// recycles half-open VPN/iOS streaming sockets instead of stalling up to 180s without HTTP/2 PING.
    public static let streamActiveSilenceWatchdogSeconds: TimeInterval = 45.0

    /// Silence probe interval (seconds) when a host is idle: runs a single lightweight unary probe and
    /// only recycles the stream if the probe fails (zero false-positive churn while idle & healthy).
    public static let streamIdleSilenceProbeSeconds: TimeInterval = 90.0

    /// First-frame (TTFB) timeout (seconds) after opening a push stream: prevents VPN proxies that
    /// blackhole `StreamProxyCommand` before byte 0 from stalling 180s before falling back to HTTPS polling.
    public static let streamFirstFrameTimeoutSeconds: TimeInterval = 20.0

    /// Consecutive fast core unary successes required to accelerate degraded short-poll recovery back to streaming.
    public static let streamFastRecoverySuccessThreshold: Int = 2

    /// Maximum unary RTT (seconds) considered fast enough to accelerate degraded stream recovery.
    public static let streamFastRecoveryMaxRttSeconds: TimeInterval = 2.0

    /// Consecutive core Relay transport failures before temporarily shedding non-critical metadata RPCs.
    public static let metadataSheddingFailureThreshold: Int = 2

    /// Cooldown duration (seconds) for shedding non-critical metadata RPCs during VPN/network wobble.
    public static let metadataSheddingCooldownSeconds: TimeInterval = 15.0

    /// Maximum wait cap (seconds) for concurrent reads waiting on the post-reset HTTP/2 pre-warm request.
    public static let postResetPreWarmWaitCapSeconds: TimeInterval = 1.2

    /// EWMA smoothing factor for core RPC round-trip latency tracking.
    public static let ewmaRttAlpha: Double = 0.25

    /// EWMA RTT threshold (seconds) above which background silent preloads are paused to protect interactive traffic.
    public static let ewmaWeakNetworkRttSeconds: TimeInterval = 2.5

    /// Lower and upper bounds (seconds) for EWMA-derived adaptive unary RPC timeouts.
    public static let adaptiveUnaryTimeoutMinSeconds: TimeInterval = 8.0
    public static let adaptiveUnaryTimeoutMaxSeconds: TimeInterval = 20.0

    private final class AtomicBoolFlag: @unchecked Sendable {
        private let lock = NSLock()
        private var storage: Bool

        init(_ initialValue: Bool) {
            self.storage = initialValue
        }

        var value: Bool {
            get {
                lock.lock()
                defer { lock.unlock() }
                return storage
            }
            set {
                lock.lock()
                storage = newValue
                lock.unlock()
            }
        }
    }

    private static let readRequestCoalescingFlag = AtomicBoolFlag(true)

    /// Internal rollback flag for unified read request coalescing, monotonic completed-result reuse,
    /// and bounded step-range subtraction. Intentionally not exposed as a user-facing UI toggle.
    public static var enableReadRequestCoalescing: Bool {
        get { readRequestCoalescingFlag.value }
        set { readRequestCoalescingFlag.value = newValue }
    }

    /// Clamping bounds (seconds) for server-returned `Retry-After` headers on HTTP 429 / 503.
    public static let retryAfterMinSeconds: TimeInterval = 1.0
    public static let retryAfterMaxSeconds: TimeInterval = 30.0

    /// Short-TTL memory micro-cache durations for low-volatility read RPCs.
    public static let workspaceInfosMicroCacheTtlSeconds: TimeInterval = 20.0
    public static let lowVolatilityMetadataMicroCacheTtlSeconds: TimeInterval = 60.0

    /// Interval between lightweight reachability heartbeats while online in the foreground.
    /// Deliberately stays well above cellular RRC tail-time (~12s) on Cloud Relay so the 5G modem can sleep.
    public static func onlineHeartbeatInterval(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Bool,
        isExpensiveNetwork: Bool,
        isStreamHealthy: Bool
    ) -> TimeInterval {
        let base: TimeInterval
        switch channel {
        case .cloudRelay:
            if isStreamHealthy {
                base = isExpensiveNetwork ? 45.0 : 30.0
            } else {
                // Stream not connected: still avoid cellular tail-time lock while recovering reasonably fast
                base = isExpensiveNetwork ? 20.0 : 15.0
            }
        case .directHost:
            base = isStreamHealthy ? 15.0 : 8.0
        }
        return isLowPowerMode ? base * 2.0 : base
    }

    /// Lightweight foreground Cloud Relay `ListInstances` topology refresh interval.
    /// Runs independently of single-host stream activity so peer hosts going online/offline
    /// stay accurate within ~15s (matching web Remote Control) while staying above cellular RRC tail-time (~12s).
    public static func relayTopologyHeartbeatInterval(
        isLowPowerMode: Bool,
        isExpensiveNetwork: Bool
    ) -> TimeInterval {
        relayTopologyHeartbeatInterval(
            isLowPowerMode: isLowPowerMode,
            isExpensiveNetwork: isExpensiveNetwork,
            isHostPickerOpen: true
        )
    }

    public static func relayTopologyHeartbeatInterval(
        isLowPowerMode: Bool,
        isExpensiveNetwork: Bool,
        isHostPickerOpen: Bool
    ) -> TimeInterval {
        let base: TimeInterval = if isHostPickerOpen {
            isExpensiveNetwork ? 25.0 : 15.0
        } else {
            isExpensiveNetwork ? 45.0 : 30.0
        }
        let adjusted = isLowPowerMode ? base * 2.0 : base
        return isHostPickerOpen ? adjusted : min(adjusted, 60.0)
    }

    /// Interval between full federated workspace/summary reconciliations while online and push-stream healthy.
    public static func onlineFullSyncInterval(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Bool
    ) -> TimeInterval {
        let base: TimeInterval = (channel == .cloudRelay) ? 60.0 : 30.0
        return isLowPowerMode ? base * 2.0 : base
    }

    /// Faster reconciliation interval used ONLY while at least one reachable task is actively
    /// running or awaiting approval (covers Direct OnePlatform Cloud, which has no push summary
    /// stream, and multi-host Relay accounts beyond the 2-stream cap). Reverts immediately to
    /// `onlineFullSyncInterval` once all active tasks finish.
    public static func activeLiveSyncInterval(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Bool
    ) -> TimeInterval {
        let base: TimeInterval = (channel == .cloudRelay) ? 10.0 : 5.0
        return isLowPowerMode ? base * 2.0 : base
    }

    /// Wait before repeating a full sync that left some reachable host without summaries.
    /// Same schedule as the shared core: 10, 20, 40, then 60 seconds.
    public static func incompleteSyncRetryInterval(attempt: Int) -> TimeInterval {
        min(10.0 * pow(2.0, Double(max(0, attempt))), 60.0)
    }

    /// Step polling interval while an active agent turn is streaming (`stillActive == true`).
    public static func activeStreamingStepPollInterval(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Bool
    ) -> TimeInterval {
        switch channel {
        case .cloudRelay:
            return isLowPowerMode ? 1.5 : 1.0
        case .directHost:
            return isLowPowerMode ? 1.0 : 0.5
        }
    }

    /// Fallback step polling interval when viewing an idle chat ONLY if the push stream is unavailable.
    /// When the push stream is healthy, idle chats do NOT poll steps at all (`nil`).
    public static func idleChatFallbackStepPollInterval(
        isStreamHealthy: Bool,
        isLowPowerMode: Bool
    ) -> TimeInterval? {
        guard !isStreamHealthy else { return nil }
        return isLowPowerMode ? 30.0 : 15.0
    }

    /// Deterministic exponential backoff delay (seconds) for offline reconnect attempt `attempt` (0-indexed).
    public static func offlineBackoffBaseDelay(
        attempt: Int,
        isLowPowerMode: Bool
    ) -> TimeInterval {
        let clampedIndex = max(0, min(attempt, offlineBackoffScheduleSeconds.count - 1))
        let base = offlineBackoffScheduleSeconds[clampedIndex]
        if isLowPowerMode {
            return min(base * 2.0, maxLowPowerOfflineBackoffSeconds)
        }
        return min(base, maxOfflineBackoffSeconds)
    }

    /// Exponential backoff delay with optional ±15% jitter (`jitterFactor` in `0.85 ... 1.15`).
    public static func offlineBackoffDelay(
        attempt: Int,
        isLowPowerMode: Bool,
        applyJitter: Bool = true,
        jitterFactor: Double? = nil
    ) -> TimeInterval {
        let base = offlineBackoffBaseDelay(attempt: attempt, isLowPowerMode: isLowPowerMode)
        guard applyJitter else { return base }
        let factor = jitterFactor ?? Double.random(in: 0.85...1.15)
        let cap = isLowPowerMode ? maxLowPowerOfflineBackoffSeconds : maxOfflineBackoffSeconds
        return max(1.0, min(base * factor, cap))
    }

    /// Consecutive sync/probe failure threshold before flipping a paired host to `Host Offline`.
    public static func offlineFailureThreshold(
        channel: RemoteConnectionChannel,
        error: Error
    ) -> Int {
        if let rpcErr = error as? AntigravityRPCError {
            switch rpcErr {
            case .unauthorized, .invalidEndpoint:
                return 1
            case .httpError(let statusCode, let body):
                // Explicit Relay `ListInstances` confirmation that 0 desktop instances are reachable
                if statusCode == 503 && body.localizedCaseInsensitiveContains("no reachable") {
                    return 1
                }
                return (channel == .cloudRelay || statusCode == 504) ? 2 : 1
            case .decodingError, .interactionRejected, .interactionRejectedDetail:
                return Int.max
            }
        }
        if let urlErr = error as? URLError {
            switch urlErr.code {
            case .notConnectedToInternet:
                return 1
            case .timedOut:
                return 2
            case .cannotConnectToHost, .cannotFindHost, .dnsLookupFailed:
                return (channel == .cloudRelay) ? 2 : 1
            default:
                return (channel == .cloudRelay) ? 2 : 1
            }
        }
        return (channel == .cloudRelay) ? 2 : 1
    }

    /// Classifies a raw connection/RPC error string into a concise, human-readable offline reason
    /// matching KMP `ConnectionPowerPolicy.formatConciseOfflineReason` (EN / ZH).
    public static func formatConciseOfflineReason(
        isDeviceNetworkReachable: Bool,
        requiresCloudSignIn: Bool,
        errorText: String?,
        isChinese: Bool = false
    ) -> String {
        if !isDeviceNetworkReachable {
            return PocketIonWords.noInternet(isChinese ? .zhHans : .english)
        }
        if requiresCloudSignIn {
            return isChinese ? "Google 登录已过期，需重新登录" : "Google sign-in expired"
        }
        let lower = errorText?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
        if lower.isEmpty {
            return isChinese ? "你的电脑未连接" : "Your computer isn’t connected"
        }
        if lower.contains("401") || lower.contains("403") || lower.contains("unauthorized") || lower.contains("sign in") || lower.contains("sign-in") {
            return isChinese ? "登录已过期，请重新登录" : "Sign-in expired · Sign in again"
        }
        if lower.contains("not registered") || lower.contains("tunnel") || lower.contains("unregistered") || lower.contains("offline or disconnected") || lower.contains("no online antigravity desktop") || lower.contains("no reachable") {
            return isChinese ? "电脑已离线，或未开启 Remote Control" : "Computer offline or Remote Control off"
        }
        if lower.contains("timed out") || lower.contains("timeout") || lower.contains("504") {
            return isChinese ? "连接超时，正在等待网络恢复" : "Connection timed out"
        }
        if lower.contains("502") || lower.contains("503") {
            return isChinese ? "中继服务暂时不可用" : "Relay temporarily unavailable"
        }
        if lower.contains("offline") {
            return isChinese ? "你的电脑已离线" : "Your computer is offline"
        }
        return isChinese ? "连接已断开，正在自动重试" : "Connection interrupted"
    }

    /// Formats remaining backoff seconds into a compact retry countdown label (EN / ZH).
    public static func formatRetryCountdownLabel(
        remainingSeconds: Int,
        isChinese: Bool = false
    ) -> String {
        let clamped = max(0, remainingSeconds)
        if clamped <= 0 {
            return isChinese ? "即将自动重连…" : "Retrying now…"
        }
        return isChinese ? "\(clamped) 秒后自动重连" : "Auto-retrying in \(clamped)s"
    }

    /// Updates an EWMA RTT estimate (seconds) from a fresh core RPC latency sample.
    public static func updateEwmaRttSeconds(
        previousEwmaSeconds: TimeInterval?,
        sampleRttSeconds: TimeInterval
    ) -> TimeInterval {
        let clamped = min(max(sampleRttSeconds, 0.01), 30.0)
        guard let prev = previousEwmaSeconds, prev > 0 else {
            return clamped
        }
        return (ewmaRttAlpha * clamped) + ((1.0 - ewmaRttAlpha) * prev)
    }

    /// Computes an adaptive unary RPC timeout from observed EWMA RTT (`clamp(ewma * 4, 8s, 20s)`).
    public static func adaptiveUnaryTimeoutSeconds(
        ewmaRttSeconds: TimeInterval?,
        defaultTimeoutSeconds: TimeInterval = 12.0
    ) -> TimeInterval {
        guard let ewma = ewmaRttSeconds, ewma > 0 else {
            return defaultTimeoutSeconds
        }
        return min(max(ewma * 4.0, adaptiveUnaryTimeoutMinSeconds), adaptiveUnaryTimeoutMaxSeconds)
    }

    /// Parses an HTTP `Retry-After` header (delta-seconds or RFC 7231 IMF-fixdate)
    /// into a clamped delay in `[1.0, 30.0]` seconds.
    public static func parseRetryAfterDelaySeconds(
        _ rawHeaderValue: String?,
        now: Date = Date()
    ) -> TimeInterval? {
        guard let trimmed = rawHeaderValue?.trimmingCharacters(in: .whitespacesAndNewlines),
              !trimmed.isEmpty else {
            return nil
        }
        if let deltaSec = Double(trimmed) {
            guard deltaSec > 0 else { return nil }
            return min(max(deltaSec, retryAfterMinSeconds), retryAfterMaxSeconds)
        }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = "EEE, dd MMM yyyy HH:mm:ss zzz"
        guard let targetDate = formatter.date(from: trimmed) else {
            return nil
        }
        let delta = targetDate.timeIntervalSince(now)
        guard delta > 0 else { return nil }
        return min(max(delta, retryAfterMinSeconds), retryAfterMaxSeconds)
    }
}

/// Pure Swift 6 `NWPathMonitor` wrapper (zero `UIKit` dependency) for detecting iPhone network loss
/// and Wi-Fi ↔ 5G interface handoffs.
public final class NetworkPathObserver: NetworkReachabilityMonitoring, @unchecked Sendable {
    #if canImport(Network)
    private let queue = DispatchQueue(label: "com.thousandtimes.pocketion.network-path-observer", qos: .utility)
    private var monitor: NWPathMonitor?
    private var lastStatus: NetworkReachabilityStatus?
    private var pendingUnsatisfiedWorkItem: DispatchWorkItem?
    #endif
    private let unsatisfiedDebounceSeconds: TimeInterval

    public init(unsatisfiedDebounceSeconds: TimeInterval = ConnectionPowerPolicy.networkUnsatisfiedDebounceSeconds) {
        self.unsatisfiedDebounceSeconds = max(0.0, unsatisfiedDebounceSeconds)
    }

    public func start(onChange: @escaping @Sendable (NetworkReachabilityStatus) -> Void) {
        #if canImport(Network)
        queue.async { [weak self] in
            guard let self else { return }
            guard self.monitor == nil else { return }
            let newMonitor = NWPathMonitor()
            newMonitor.pathUpdateHandler = { [weak self] path in
                guard let self else { return }
                let mapped = Self.mapPath(path)
                if mapped.isSatisfied {
                    self.pendingUnsatisfiedWorkItem?.cancel()
                    self.pendingUnsatisfiedWorkItem = nil
                    guard self.lastStatus != mapped else { return }
                    self.lastStatus = mapped
                    onChange(mapped)
                    return
                }

                // Emit initial offline state immediately on startup; debounce transient
                // satisfied -> unsatisfied flaps (5GA cell handoff / VPN renegotiation).
                if self.lastStatus == nil || self.unsatisfiedDebounceSeconds <= 0 {
                    self.pendingUnsatisfiedWorkItem?.cancel()
                    self.pendingUnsatisfiedWorkItem = nil
                    guard self.lastStatus != mapped else { return }
                    self.lastStatus = mapped
                    onChange(mapped)
                    return
                }
                guard self.lastStatus != .unsatisfied else { return }
                guard self.pendingUnsatisfiedWorkItem == nil else { return }
                let work = DispatchWorkItem { [weak self] in
                    guard let self else { return }
                    self.pendingUnsatisfiedWorkItem = nil
                    guard self.monitor != nil else { return }
                    guard self.lastStatus != .unsatisfied else { return }
                    self.lastStatus = .unsatisfied
                    onChange(.unsatisfied)
                }
                self.pendingUnsatisfiedWorkItem = work
                self.queue.asyncAfter(deadline: .now() + self.unsatisfiedDebounceSeconds, execute: work)
            }
            self.monitor = newMonitor
            newMonitor.start(queue: self.queue)
        }
        #endif
    }

    public func stop() {
        #if canImport(Network)
        queue.async { [weak self] in
            guard let self else { return }
            self.pendingUnsatisfiedWorkItem?.cancel()
            self.pendingUnsatisfiedWorkItem = nil
            self.monitor?.cancel()
            self.monitor = nil
            self.lastStatus = nil
        }
        #endif
    }

    deinit {
        #if canImport(Network)
        pendingUnsatisfiedWorkItem?.cancel()
        monitor?.cancel()
        #endif
    }

    internal static func mapPathComponents(
        isSatisfied: Bool,
        usesWifi: Bool,
        usesCellular: Bool,
        usesWired: Bool,
        usesLoopback: Bool,
        usesOther: Bool,
        otherInterfaceNames: [String] = [],
        isExpensive: Bool,
        isConstrained: Bool
    ) -> NetworkReachabilityStatus {
        guard isSatisfied else {
            return .unsatisfied
        }
        var interfaces: [String] = []
        if usesWifi { interfaces.append("wifi") }
        if usesCellular { interfaces.append("cellular") }
        if usesWired { interfaces.append("wired") }
        if usesLoopback { interfaces.append("loopback") }
        let sortedOtherNames = Array(
            Set(
                otherInterfaceNames
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty }
            )
        ).sorted()
        if usesOther || !sortedOtherNames.isEmpty {
            // Explicitly include VPN / tunnel `.other` interfaces (e.g. utun*) even when Wi-Fi
            // or cellular is also active so VPN toggles or tunnel switches trigger clean socket resets.
            if sortedOtherNames.isEmpty {
                interfaces.append("other")
            } else {
                interfaces.append("other:\(sortedOtherNames.joined(separator: ","))")
            }
        }
        if interfaces.isEmpty { interfaces.append("other") }
        return .satisfied(
            interfaceFingerprint: interfaces.joined(separator: "+"),
            isExpensive: isExpensive,
            isConstrained: isConstrained
        )
    }

    #if canImport(Network)
    private static func mapPath(_ path: NWPath) -> NetworkReachabilityStatus {
        let otherNames = path.availableInterfaces
            .filter { $0.type == .other }
            .map(\.name)
        return mapPathComponents(
            isSatisfied: path.status == .satisfied,
            usesWifi: path.usesInterfaceType(.wifi),
            usesCellular: path.usesInterfaceType(.cellular),
            usesWired: path.usesInterfaceType(.wiredEthernet),
            usesLoopback: path.usesInterfaceType(.loopback),
            usesOther: path.usesInterfaceType(.other),
            otherInterfaceNames: otherNames,
            isExpensive: path.isExpensive,
            isConstrained: path.isConstrained
        )
    }
    #endif
}
