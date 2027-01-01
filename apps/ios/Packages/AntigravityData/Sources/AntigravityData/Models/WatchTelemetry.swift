import Foundation
#if canImport(os)
import os
#endif

// MARK: - Apple Watch Performance Signposts

/// Extension-safe Swift 6 `OSSignposter` facade for Apple Watch & iPhone WatchConnectivity
/// performance tracing (`Instruments` / `XCTOSSignpostMetric`).
public enum WatchPerfSignpost {
    public struct Token: @unchecked Sendable {
        #if canImport(os)
        let state: OSSignpostIntervalState
        #endif
    }

    public static let subsystem = "com.thousandtimes.pocketion.watch.perf"
    public static let category = "Watch"

    #if canImport(os)
    public static let signposter = OSSignposter(
        subsystem: subsystem,
        category: category
    )
    #endif

    public static let watchSyncRefresh: StaticString = "watch.sync.refresh"
    public static let watchContextDecode: StaticString = "watch.sync.contextDecode"
    public static let watchCommandSend: StaticString = "watch.command.send"
    public static let watchVoiceDeliver: StaticString = "watch.voice.deliver"
    public static let watchSnapshotPersist: StaticString = "watch.snapshot.persist"
    public static let watchBridgeWirePush: StaticString = "watch.bridge.wirePush"
    public static let watchBridgeReplyEncode: StaticString = "watch.bridge.replyEncode"

    @inline(__always)
    public static func begin(_ name: StaticString) -> Token {
        #if canImport(os)
        let id = signposter.makeSignpostID()
        return Token(state: signposter.beginInterval(name, id: id))
        #else
        return Token()
        #endif
    }

    @inline(__always)
    public static func end(_ name: StaticString, _ token: Token) {
        #if canImport(os)
        signposter.endInterval(name, token.state)
        #endif
    }

    @inline(__always)
    public static func event(_ name: StaticString) {
        #if canImport(os)
        signposter.emitEvent(name)
        #endif
    }
}

// MARK: - Watch Power & Battery Sampling

/// Point-in-time power, battery, and thermal state sampled on Apple Watch.
public struct WatchPowerSample: Sendable, Equatable {
    public var batteryLevelPercent: Int?
    public var batteryState: String
    public var isLowPowerMode: Bool
    public var thermalState: String

    public init(
        batteryLevelPercent: Int? = nil,
        batteryState: String = "unknown",
        isLowPowerMode: Bool = false,
        thermalState: String = "nominal"
    ) {
        self.batteryLevelPercent = batteryLevelPercent
        self.batteryState = batteryState
        self.isLowPowerMode = isLowPowerMode
        self.thermalState = thermalState
    }

    public var isThermalThrottled: Bool {
        thermalState == "serious" || thermalState == "critical"
    }

    public static func thermalStateLabel(_ state: ProcessInfo.ThermalState) -> String {
        switch state {
        case .nominal: return "nominal"
        case .fair: return "fair"
        case .serious: return "serious"
        case .critical: return "critical"
        @unknown default: return "unknown"
        }
    }
}

// MARK: - Watch Runtime Performance & Battery Telemetry Snapshot

/// Compact, wire-safe telemetry snapshot piggybacked onto periodic Watch `.requestRefresh`
/// commands (at most once per 30s, zero extra radio wakeups) and surfaced in iPhone diagnostics.
public struct WatchTelemetrySnapshot: Codable, Sendable, Equatable {
    public var batteryLevelPercent: Int?
    public var batteryState: String
    public var batteryDrainPercentPerHour: Double?
    public var isLowPowerMode: Bool
    public var thermalState: String

    public var foregroundRefreshSentCount: Int
    public var unreachableProbeCount: Int
    public var backgroundWakeCount: Int
    public var complicationReloadCount: Int
    public var contextDecodeCount: Int
    public var contextDecodeSkippedCount: Int

    public var commandSentCount: Int
    public var commandFailedCount: Int
    public var userInfoFallbackCount: Int
    public var voiceMessageSentCount: Int
    public var voiceFileSentCount: Int

    public var lastRefreshRttMs: Int?
    public var avgRefreshRttMs: Int?
    public var maxRefreshRttMs: Int?
    public var lastCommandRttMs: Int?
    public var maxCommandRttMs: Int?
    public var lastSnapshotBytes: Int?
    public var maxSnapshotDecodeMs: Int?

    public var capturedAt: Date
    public var uptimeSeconds: Int

    public init(
        batteryLevelPercent: Int? = nil,
        batteryState: String = "unknown",
        batteryDrainPercentPerHour: Double? = nil,
        isLowPowerMode: Bool = false,
        thermalState: String = "nominal",
        foregroundRefreshSentCount: Int = 0,
        unreachableProbeCount: Int = 0,
        backgroundWakeCount: Int = 0,
        complicationReloadCount: Int = 0,
        contextDecodeCount: Int = 0,
        contextDecodeSkippedCount: Int = 0,
        commandSentCount: Int = 0,
        commandFailedCount: Int = 0,
        userInfoFallbackCount: Int = 0,
        voiceMessageSentCount: Int = 0,
        voiceFileSentCount: Int = 0,
        lastRefreshRttMs: Int? = nil,
        avgRefreshRttMs: Int? = nil,
        maxRefreshRttMs: Int? = nil,
        lastCommandRttMs: Int? = nil,
        maxCommandRttMs: Int? = nil,
        lastSnapshotBytes: Int? = nil,
        maxSnapshotDecodeMs: Int? = nil,
        capturedAt: Date = Date(),
        uptimeSeconds: Int = 0
    ) {
        self.batteryLevelPercent = batteryLevelPercent
        self.batteryState = batteryState
        self.batteryDrainPercentPerHour = batteryDrainPercentPerHour
        self.isLowPowerMode = isLowPowerMode
        self.thermalState = thermalState
        self.foregroundRefreshSentCount = foregroundRefreshSentCount
        self.unreachableProbeCount = unreachableProbeCount
        self.backgroundWakeCount = backgroundWakeCount
        self.complicationReloadCount = complicationReloadCount
        self.contextDecodeCount = contextDecodeCount
        self.contextDecodeSkippedCount = contextDecodeSkippedCount
        self.commandSentCount = commandSentCount
        self.commandFailedCount = commandFailedCount
        self.userInfoFallbackCount = userInfoFallbackCount
        self.voiceMessageSentCount = voiceMessageSentCount
        self.voiceFileSentCount = voiceFileSentCount
        self.lastRefreshRttMs = lastRefreshRttMs
        self.avgRefreshRttMs = avgRefreshRttMs
        self.maxRefreshRttMs = maxRefreshRttMs
        self.lastCommandRttMs = lastCommandRttMs
        self.maxCommandRttMs = maxCommandRttMs
        self.lastSnapshotBytes = lastSnapshotBytes
        self.maxSnapshotDecodeMs = maxSnapshotDecodeMs
        self.capturedAt = capturedAt
        self.uptimeSeconds = uptimeSeconds
    }

    public func formattedDiagnosticLine(now: Date = Date()) -> String {
        let ageSec = max(0, Int(now.timeIntervalSince(capturedAt)))
        let battLabel: String = {
            var parts: [String] = []
            if let pct = batteryLevelPercent {
                parts.append("\(pct)%")
            } else {
                parts.append("unknown")
            }
            var meta = batteryState
            if let drain = batteryDrainPercentPerHour {
                meta += String(format: ",drain=%.1f%%/h", drain)
            }
            return "\(parts.joined())(\(meta))"
        }()
        let refreshRtt: String = {
            let last = lastRefreshRttMs.map(String.init) ?? "-"
            let avg = avgRefreshRttMs.map(String.init) ?? "-"
            let maxV = maxRefreshRttMs.map(String.init) ?? "-"
            return "\(last)/avg\(avg)/max\(maxV)"
        }()
        let cmdRtt: String = {
            let last = lastCommandRttMs.map(String.init) ?? "-"
            let maxV = maxCommandRttMs.map(String.init) ?? "-"
            return "\(last)/max\(maxV)"
        }()
        let decodeMax = maxSnapshotDecodeMs.map { "\($0)ms" } ?? "-"
        let snapBytes = lastSnapshotBytes.map(String.init) ?? "-"
        return "Apple Watch Telemetry (age=\(ageSec)s, up=\(uptimeSeconds)s): batt=\(battLabel) lowPower=\(isLowPowerMode) thermal=\(thermalState) | polls=\(foregroundRefreshSentCount) probes=\(unreachableProbeCount) bgWakes=\(backgroundWakeCount) compReloads=\(complicationReloadCount) ctxDec(run=\(contextDecodeCount),skip=\(contextDecodeSkippedCount)) | rttMs(refresh=\(refreshRtt),cmd=\(cmdRtt)) snap(bytes=\(snapBytes),decMax=\(decodeMax)) | cmds=\(commandSentCount)(fail=\(commandFailedCount),fallback=\(userInfoFallbackCount)) voice(msg=\(voiceMessageSentCount),file=\(voiceFileSentCount))"
    }
}

// MARK: - Watch-Side Thread-Safe Telemetry Recorder

/// Thread-safe runtime performance and battery telemetry recorder owned by `WatchAppStore`.
public final class WatchTelemetryRecorder: @unchecked Sendable {
    /// Minimum unplugged observation window before reporting an hourly battery drain estimate.
    public static let minDrainObservationSeconds: TimeInterval = 300
    /// Minimum interval between piggybacked telemetry payloads on `.requestRefresh`.
    public static let defaultPiggybackInterval: TimeInterval = 30

    private let lock = NSLock()
    private let startedAt: Date
    private var lastPiggybackAt: Date = .distantPast

    private var latestPower = WatchPowerSample()
    private var drainBaselinePercent: Int?
    private var drainBaselineAt: Date?
    private var latestDrainPercentPerHour: Double?

    private var foregroundRefreshSentCount: Int = 0
    private var unreachableProbeCount: Int = 0
    private var backgroundWakeCount: Int = 0
    private var complicationReloadCount: Int = 0
    private var contextDecodeCount: Int = 0
    private var contextDecodeSkippedCount: Int = 0

    private var commandSentCount: Int = 0
    private var commandFailedCount: Int = 0
    private var userInfoFallbackCount: Int = 0
    private var voiceMessageSentCount: Int = 0
    private var voiceFileSentCount: Int = 0

    private var lastRefreshRttMs: Int?
    private var refreshRttSumMs: Int = 0
    private var refreshRttSamples: Int = 0
    private var maxRefreshRttMs: Int?

    private var lastCommandRttMs: Int?
    private var maxCommandRttMs: Int?

    private var lastSnapshotBytes: Int?
    private var maxSnapshotDecodeMs: Int?

    public init(startedAt: Date = Date()) {
        self.startedAt = startedAt
    }

    public func recordPowerSample(_ sample: WatchPowerSample, now: Date = Date()) {
        lock.lock()
        defer { lock.unlock() }
        updatePowerSampleLocked(sample, now: now)
    }

    private func updatePowerSampleLocked(_ sample: WatchPowerSample, now: Date) {
        latestPower = sample
        guard sample.batteryState == "unplugged", let pct = sample.batteryLevelPercent else {
            drainBaselinePercent = nil
            drainBaselineAt = nil
            latestDrainPercentPerHour = nil
            return
        }
        guard let basePct = drainBaselinePercent, let baseAt = drainBaselineAt else {
            drainBaselinePercent = pct
            drainBaselineAt = now
            latestDrainPercentPerHour = nil
            return
        }
        if pct > basePct {
            // Battery increased (e.g., briefly placed on charger between samples): reset baseline.
            drainBaselinePercent = pct
            drainBaselineAt = now
            latestDrainPercentPerHour = nil
            return
        }
        let elapsed = now.timeIntervalSince(baseAt)
        guard elapsed >= Self.minDrainObservationSeconds else { return }
        let drop = Double(basePct - pct)
        latestDrainPercentPerHour = (drop / elapsed) * 3600.0
    }

    public func recordRefreshDispatched(isUnreachableProbe: Bool) {
        lock.lock()
        foregroundRefreshSentCount += 1
        if isUnreachableProbe {
            unreachableProbeCount += 1
        }
        lock.unlock()
    }

    public func recordRefreshCompleted(rttMs: Int) {
        let clamped = max(0, rttMs)
        lock.lock()
        lastRefreshRttMs = clamped
        refreshRttSumMs += clamped
        refreshRttSamples += 1
        maxRefreshRttMs = max(maxRefreshRttMs ?? 0, clamped)
        lock.unlock()
    }

    public func recordCommandSent() {
        lock.lock()
        commandSentCount += 1
        lock.unlock()
    }

    public func recordCommandCompleted(rttMs: Int) {
        let clamped = max(0, rttMs)
        lock.lock()
        lastCommandRttMs = clamped
        maxCommandRttMs = max(maxCommandRttMs ?? 0, clamped)
        lock.unlock()
    }

    public func recordCommandFailed() {
        lock.lock()
        commandFailedCount += 1
        lock.unlock()
    }

    public func recordUserInfoFallback() {
        lock.lock()
        userInfoFallbackCount += 1
        lock.unlock()
    }

    public func recordVoiceSent(asFile: Bool) {
        lock.lock()
        if asFile {
            voiceFileSentCount += 1
        } else {
            voiceMessageSentCount += 1
        }
        lock.unlock()
    }

    public func recordBackgroundWake() {
        lock.lock()
        backgroundWakeCount += 1
        lock.unlock()
    }

    public func recordComplicationReload() {
        lock.lock()
        complicationReloadCount += 1
        lock.unlock()
    }

    public func recordContextDecode(byteCount: Int, durationMs: Int) {
        let clampedMs = max(0, durationMs)
        lock.lock()
        contextDecodeCount += 1
        lastSnapshotBytes = max(0, byteCount)
        maxSnapshotDecodeMs = max(maxSnapshotDecodeMs ?? 0, clampedMs)
        lock.unlock()
    }

    public func recordContextDecodeSkipped() {
        lock.lock()
        contextDecodeSkippedCount += 1
        lock.unlock()
    }

    public func recordSnapshotDecoded(byteCount: Int?, durationMs: Int) {
        let clampedMs = max(0, durationMs)
        lock.lock()
        if let byteCount {
            lastSnapshotBytes = max(0, byteCount)
        }
        maxSnapshotDecodeMs = max(maxSnapshotDecodeMs ?? 0, clampedMs)
        lock.unlock()
    }

    /// Returns a snapshot to piggyback onto `.requestRefresh` at most once per `minInterval`.
    public func takePiggybackSnapshotIfDue(
        minInterval: TimeInterval = WatchTelemetryRecorder.defaultPiggybackInterval,
        now: Date = Date(),
        powerState: WatchPowerSample? = nil
    ) -> WatchTelemetrySnapshot? {
        lock.lock()
        defer { lock.unlock() }
        if let powerState {
            updatePowerSampleLocked(powerState, now: now)
        }
        let elapsed = now.timeIntervalSince(lastPiggybackAt)
        guard elapsed < 0 || elapsed >= minInterval else { return nil }
        lastPiggybackAt = now
        return buildSnapshotLocked(now: now)
    }

    public func snapshot(now: Date = Date(), powerState: WatchPowerSample? = nil) -> WatchTelemetrySnapshot {
        lock.lock()
        defer { lock.unlock() }
        if let powerState {
            updatePowerSampleLocked(powerState, now: now)
        }
        return buildSnapshotLocked(now: now)
    }

    private func buildSnapshotLocked(now: Date) -> WatchTelemetrySnapshot {
        let avgRefresh = refreshRttSamples > 0 ? (refreshRttSumMs / refreshRttSamples) : nil
        return WatchTelemetrySnapshot(
            batteryLevelPercent: latestPower.batteryLevelPercent,
            batteryState: latestPower.batteryState,
            batteryDrainPercentPerHour: latestDrainPercentPerHour,
            isLowPowerMode: latestPower.isLowPowerMode,
            thermalState: latestPower.thermalState,
            foregroundRefreshSentCount: foregroundRefreshSentCount,
            unreachableProbeCount: unreachableProbeCount,
            backgroundWakeCount: backgroundWakeCount,
            complicationReloadCount: complicationReloadCount,
            contextDecodeCount: contextDecodeCount,
            contextDecodeSkippedCount: contextDecodeSkippedCount,
            commandSentCount: commandSentCount,
            commandFailedCount: commandFailedCount,
            userInfoFallbackCount: userInfoFallbackCount,
            voiceMessageSentCount: voiceMessageSentCount,
            voiceFileSentCount: voiceFileSentCount,
            lastRefreshRttMs: lastRefreshRttMs,
            avgRefreshRttMs: avgRefreshRttMs,
            maxRefreshRttMs: maxRefreshRttMs,
            lastCommandRttMs: lastCommandRttMs,
            maxCommandRttMs: maxCommandRttMs,
            lastSnapshotBytes: lastSnapshotBytes,
            maxSnapshotDecodeMs: maxSnapshotDecodeMs,
            capturedAt: now,
            uptimeSeconds: max(0, Int(now.timeIntervalSince(startedAt)))
        )
    }
}

// MARK: - Watch Received ApplicationContext Decode Deduplicator

/// Avoids re-running JSON decoding on every foreground tick when `WCSession.receivedApplicationContext`
/// contains the exact same raw snapshot bytes that were already decoded.
public final class WatchContextDecodeDeduplicator: @unchecked Sendable {
    public enum DecodeResult: Sendable {
        case empty
        case unchanged
        case decoded(snapshot: WatchCompanionSnapshot, byteCount: Int, decodeMs: Int)
    }

    private let lock = NSLock()
    private var lastDecodedRawData: Data?

    public init() {}

    public func decodeIfChanged(_ payload: [String: Any]) -> DecodeResult {
        let rawData: Data?
        if let data = payload[WatchConnectivityCodec.snapshotKey] as? Data {
            rawData = data
        } else if let b64 = payload[WatchConnectivityCodec.snapshotKey] as? String,
                  let data = Data(base64Encoded: b64) {
            rawData = data
        } else {
            return .empty
        }
        guard let rawData, !rawData.isEmpty else { return .empty }

        lock.lock()
        let isSame = (lastDecodedRawData == rawData)
        lock.unlock()
        if isSame {
            return .unchanged
        }

        let start = ContinuousClock.now
        let token = WatchPerfSignpost.begin(WatchPerfSignpost.watchContextDecode)
        let decoded = WatchConnectivityCodec.decodeSnapshot(from: rawData)
        WatchPerfSignpost.end(WatchPerfSignpost.watchContextDecode, token)
        let elapsed = start.duration(to: .now)
        let ms = max(0, Int(elapsed.components.seconds * 1000) + Int(elapsed.components.attoseconds / 1_000_000_000_000_000))

        guard let decoded else { return .empty }
        lock.lock()
        lastDecodedRawData = rawData
        lock.unlock()
        return .decoded(snapshot: decoded, byteCount: rawData.count, decodeMs: ms)
    }

    public func reset() {
        lock.lock()
        lastDecodedRawData = nil
        lock.unlock()
    }
}

// MARK: - iPhone-Side Watch Bridge Telemetry Recorder

/// Thread-safe telemetry aggregator owned by `WatchConnectivityBridge` on iPhone.
/// Tracks bridge wire compaction/push metrics and retains the latest `WatchTelemetrySnapshot`
/// piggybacked from Apple Watch for inclusion in `connectionDiagnosticsReport()`.
public final class WatchBridgeTelemetryRecorder: @unchecked Sendable {
    private let lock = NSLock()
    private var livePushCount: Int = 0
    private var livePushFailCount: Int = 0
    private var contextPushCount: Int = 0
    private var contextPushFailCount: Int = 0
    private var replyEncodedCount: Int = 0
    private var commandsReceivedCount: Int = 0
    private var voiceTranscriptionsCount: Int = 0
    private var lastWireBytes: Int?
    private var maxWireBytes: Int?
    private var lastWireCompactMs: Int?
    private var maxWireCompactMs: Int?
    private var lastReplyEncodeMs: Int?
    private var maxReplyEncodeMs: Int?
    private var latestWatchTelemetry: WatchTelemetrySnapshot?

    public init() {}

    public func recordWireCompact(byteCount: Int, durationMs: Int) {
        let bytes = max(0, byteCount)
        let ms = max(0, durationMs)
        lock.lock()
        lastWireBytes = bytes
        maxWireBytes = max(maxWireBytes ?? 0, bytes)
        lastWireCompactMs = ms
        maxWireCompactMs = max(maxWireCompactMs ?? 0, ms)
        lock.unlock()
    }

    public func recordLivePushSent() {
        lock.lock()
        livePushCount += 1
        lock.unlock()
    }

    public func recordLivePushFailed() {
        lock.lock()
        livePushFailCount += 1
        lock.unlock()
    }

    public func recordContextPush(succeeded: Bool) {
        lock.lock()
        if succeeded {
            contextPushCount += 1
        } else {
            contextPushFailCount += 1
        }
        lock.unlock()
    }

    public func recordReplyEncoded(durationMs: Int) {
        let ms = max(0, durationMs)
        lock.lock()
        replyEncodedCount += 1
        lastReplyEncodeMs = ms
        maxReplyEncodeMs = max(maxReplyEncodeMs ?? 0, ms)
        lock.unlock()
    }

    public func recordCommandReceived(watchTelemetry: WatchTelemetrySnapshot?) {
        lock.lock()
        commandsReceivedCount += 1
        if let watchTelemetry {
            if let existing = latestWatchTelemetry {
                if watchTelemetry.capturedAt >= existing.capturedAt {
                    latestWatchTelemetry = watchTelemetry
                }
            } else {
                latestWatchTelemetry = watchTelemetry
            }
        }
        lock.unlock()
    }

    public func recordVoiceTranscription() {
        lock.lock()
        voiceTranscriptionsCount += 1
        lock.unlock()
    }

    public func currentWatchTelemetry() -> WatchTelemetrySnapshot? {
        lock.lock()
        defer { lock.unlock() }
        return latestWatchTelemetry
    }

    public func formatDiagnosticLines(
        isPaired: Bool,
        isWatchAppInstalled: Bool,
        isReachable: Bool,
        now: Date = Date()
    ) -> [String] {
        lock.lock()
        let livePush = livePushCount
        let liveFail = livePushFailCount
        let ctxPush = contextPushCount
        let ctxFail = contextPushFailCount
        let replies = replyEncodedCount
        let cmds = commandsReceivedCount
        let voices = voiceTranscriptionsCount
        let lastBytes = lastWireBytes
        let maxBytes = maxWireBytes
        let lastComp = lastWireCompactMs
        let maxComp = maxWireCompactMs
        let lastRep = lastReplyEncodeMs
        let maxRep = maxReplyEncodeMs
        let watch = latestWatchTelemetry
        lock.unlock()

        let hasActivity = livePush > 0 || ctxPush > 0 || cmds > 0 || voices > 0 || watch != nil
        guard isPaired || isWatchAppInstalled || hasActivity else {
            return []
        }

        let wireStr = "last=\(lastBytes.map(String.init) ?? "-"),max=\(maxBytes.map(String.init) ?? "-")"
        let compStr = "last=\(lastComp.map(String.init) ?? "-"),max=\(maxComp.map(String.init) ?? "-")"
        let repStr = "last=\(lastRep.map(String.init) ?? "-"),max=\(maxRep.map(String.init) ?? "-")"
        var lines = [
            "Apple Watch Bridge: paired=\(isPaired) installed=\(isWatchAppInstalled) reachable=\(isReachable) | livePush=\(livePush)(fail=\(liveFail)) ctxPush=\(ctxPush)(fail=\(ctxFail)) replies=\(replies) cmdsRx=\(cmds) voiceRx=\(voices) | wireB(\(wireStr)) compactMs(\(compStr)) replyEncMs(\(repStr))"
        ]
        if let watch {
            lines.append(watch.formattedDiagnosticLine(now: now))
        }
        return lines
    }
}
