import Foundation

/// Trigger classification for an iOS launch or foreground-resume timeline session.
public enum LaunchResumeTrigger: String, Sendable, Equatable {
    case coldLaunch = "cold_launch"
    case foregroundResume = "foreground_resume"
    case briefActive = "brief_active"
    case deepLink = "deep_link"
    case manualReconnect = "manual_reconnect"
    case networkRecovery = "network_recovery"
}

/// One anonymized task span inside a launch/resume timeline session.
public struct LaunchResumeTaskSpan: Sendable, Equatable {
    public let taskId: String
    public let parentId: String
    public let attemptId: String
    public let generation: Int
    public let targetTag: String?
    public let kind: String
    public let blocking: Bool
    public let concurrency: Int
    public let queueMs: Int?
    public let httpMs: Int?
    public let retryCount: Int
    public let budgetMs: Int?
    public let elapsedMs: Int
    public let outcome: String
    public let waitingOn: String?

    public init(
        taskId: String,
        parentId: String,
        attemptId: String,
        generation: Int,
        targetTag: String? = nil,
        kind: String,
        blocking: Bool,
        concurrency: Int = 1,
        queueMs: Int? = nil,
        httpMs: Int? = nil,
        retryCount: Int = 0,
        budgetMs: Int? = nil,
        elapsedMs: Int,
        outcome: String,
        waitingOn: String? = nil
    ) {
        self.taskId = taskId
        self.parentId = parentId
        self.attemptId = attemptId
        self.generation = generation
        self.targetTag = targetTag
        self.kind = kind
        self.blocking = blocking
        self.concurrency = concurrency
        self.queueMs = queueMs
        self.httpMs = httpMs
        self.retryCount = retryCount
        self.budgetMs = budgetMs
        self.elapsedMs = elapsedMs
        self.outcome = outcome
        self.waitingOn = waitingOn
    }

    public func formatCompact() -> String {
        var parts = "\(taskId)(parent=\(parentId),att=\(attemptId),gen=\(generation)"
        if let targetTag, !targetTag.isEmpty {
            parts += ",t=\(targetTag)"
        }
        parts += ") \(kind)\(blocking ? "[blk]" : "[bg]")"
        if concurrency > 1 {
            parts += " conc=\(concurrency)"
        }
        parts += " \(outcome) elapsed=\(elapsedMs)ms"
        if let queueMs { parts += " q=\(queueMs)ms" }
        if let httpMs { parts += " http=\(httpMs)ms" }
        if retryCount > 0 { parts += " retries=\(retryCount)" }
        if let budgetMs { parts += " budget=\(budgetMs)ms" }
        if let waitingOn, !waitingOn.isEmpty { parts += " wait=\(waitingOn)" }
        return parts
    }
}

/// Completion state for one auxiliary hydration domain.
public struct LaunchResumeHydrationEntry: Sendable, Equatable {
    public let domain: String
    public let elapsedMs: Int
    public let succeeded: Bool
    public let errorTag: String?

    public func formatCompact() -> String {
        let status = succeeded ? "ok" : ((errorTag?.isEmpty == false ? errorTag! : "err"))
        return "\(domain)@\(elapsedMs)ms:\(status)"
    }
}

/// Immutable privacy-safe snapshot of one iOS launch/resume timeline.
public struct LaunchResumeSessionSnapshot: Sendable, Equatable {
    public let sessionId: String
    public let trigger: LaunchResumeTrigger
    public let connectGeneration: Int
    public let targetHostTag: String?
    public let cacheState: String
    public let clientOrigin: String
    public let relayListSource: String
    public let relayRegistrationStatus: String
    public let targetVerificationSource: String
    public let targetEvidenceAgeMs: Int?
    public let connectedLatencySource: String
    public let controlRttMs: Int?
    public let targetRpcLatencyMs: Int?
    public let businessSyncLatencyMs: Int?
    public let handshakeTrace: String?
    public let blockingDependency: String?
    public let milestones: [String: Int]
    public let tasks: [LaunchResumeTaskSpan]
    public let hydration: [String: LaunchResumeHydrationEntry]
}

/// Monotonic, privacy-safe iOS launch and foreground-resume timeline.
/// Uses `ContinuousClock` (or injectable monotonic ms provider in tests) so wall-clock jumps
/// never distort timings and KMP clock origins are never subtracted from Swift clock origins.
@MainActor
public final class LaunchResumeTimeline {
    public nonisolated static let unknown = "unknown"

    public nonisolated static let stageAppEntry = "appEntry"
    public nonisolated static let stageForeground = "foreground"
    public nonisolated static let stageFirstFrame = "firstFrame"
    public nonisolated static let stageFirstContent = "firstContent"
    public nonisolated static let stageInteractive = "interactive"
    public nonisolated static let stageCredentialsReady = "credentialsReady"
    public nonisolated static let stageClientReady = "clientReady"
    public nonisolated static let stageRelayListed = "relayListed"
    public nonisolated static let stageTargetVerified = "targetVerified"
    public nonisolated static let stageOnlinePublished = "onlinePublished"
    public nonisolated static let stageOnlineVisible = "onlineVisible"
    public nonisolated static let stageSummaryFirstFrame = "summaryFirstFrame"
    public nonisolated static let stageChatFirstContent = "chatFirstContent"
    public nonisolated static let stageLatestReady = "latestReady"

    private nonisolated static let orderedMilestones: [String] = [
        stageAppEntry,
        stageForeground,
        stageFirstFrame,
        stageFirstContent,
        stageInteractive,
        stageCredentialsReady,
        stageClientReady,
        stageRelayListed,
        stageTargetVerified,
        stageOnlinePublished,
        stageOnlineVisible,
        stageSummaryFirstFrame,
        stageChatFirstContent,
        stageLatestReady,
    ]

    private nonisolated static let allowedMilestones = Set(orderedMilestones)

    private struct ActiveSession {
        let sessionId: String
        let trigger: LaunchResumeTrigger
        let startedAtMs: Int64
        var connectGeneration: Int
        var targetHostTag: String?
        var cacheState: String = LaunchResumeTimeline.unknown
        var clientOrigin: String = LaunchResumeTimeline.unknown
        var relayListSource: String = LaunchResumeTimeline.unknown
        var relayRegistrationStatus: String = LaunchResumeTimeline.unknown
        var targetVerificationSource: String = LaunchResumeTimeline.unknown
        var targetEvidenceAgeMs: Int? = nil
        var connectedLatencySource: String = LaunchResumeTimeline.unknown
        var controlRttMs: Int? = nil
        var targetRpcLatencyMs: Int? = nil
        var businessSyncLatencyMs: Int? = nil
        var handshakeTrace: String? = nil
        var blockingDependency: String? = nil
        var milestones: [String: Int] = [:]
        var tasks: [LaunchResumeTaskSpan] = []
        var hydration: [String: LaunchResumeHydrationEntry] = [:]

        func toSnapshot() -> LaunchResumeSessionSnapshot {
            LaunchResumeSessionSnapshot(
                sessionId: sessionId,
                trigger: trigger,
                connectGeneration: connectGeneration,
                targetHostTag: targetHostTag,
                cacheState: cacheState,
                clientOrigin: clientOrigin,
                relayListSource: relayListSource,
                relayRegistrationStatus: relayRegistrationStatus,
                targetVerificationSource: targetVerificationSource,
                targetEvidenceAgeMs: targetEvidenceAgeMs,
                connectedLatencySource: connectedLatencySource,
                controlRttMs: controlRttMs,
                targetRpcLatencyMs: targetRpcLatencyMs,
                businessSyncLatencyMs: businessSyncLatencyMs,
                handshakeTrace: handshakeTrace,
                blockingDependency: blockingDependency,
                milestones: milestones,
                tasks: tasks,
                hydration: hydration
            )
        }
    }

    private let nowMonotonicMs: () -> Int64
    private let maxSessions: Int
    private var nextLaunchSeq: Int = 1
    private var nextResumeSeq: Int = 1
    private var nextTaskSeq: Int = 1
    private var sessions: [ActiveSession] = []

    public init(
        maxSessions: Int = 6,
        nowMonotonicMs: @escaping () -> Int64 = LaunchResumeTimeline.defaultMonotonicMs
    ) {
        self.maxSessions = max(1, maxSessions)
        self.nowMonotonicMs = nowMonotonicMs
    }

    public nonisolated static func defaultMonotonicMs() -> Int64 {
        Int64(ProcessInfo.processInfo.systemUptime * 1_000.0)
    }

    /// Deterministically hashes an identifier into an 8-hex anonymous tag (`h#1a2b3c4d`) using 32-bit FNV-1a.
    public nonisolated static func anonymizeTag(prefix: String, raw: String?) -> String? {
        guard let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        var hash: UInt32 = 0x811c9dc5
        for scalar in trimmed.unicodeScalars {
            hash ^= UInt32(truncatingIfNeeded: scalar.value)
            hash = hash &* 0x01000193
        }
        return "\(prefix)#\(String(format: "%08x", hash))"
    }

    @discardableResult
    public func beginSession(
        trigger: LaunchResumeTrigger,
        connectGeneration: Int = 0,
        targetHostId: String? = nil,
        cacheState: String = LaunchResumeTimeline.unknown
    ) -> String {
        let isLaunch = trigger == .coldLaunch
        let id: String
        if isLaunch {
            id = "launch-\(nextLaunchSeq)"
            nextLaunchSeq += 1
        } else {
            id = "resume-\(nextResumeSeq)"
            nextResumeSeq += 1
        }
        let nowMs = nowMonotonicMs()
        let entryStage = isLaunch ? Self.stageAppEntry : Self.stageForeground
        var session = ActiveSession(
            sessionId: id,
            trigger: trigger,
            startedAtMs: nowMs,
            connectGeneration: connectGeneration,
            targetHostTag: Self.anonymizeTag(prefix: "h", raw: targetHostId),
            cacheState: Self.sanitizeToken(cacheState, fallback: Self.unknown)
        )
        session.milestones[entryStage] = 0
        sessions.append(session)
        if sessions.count > maxSessions {
            sessions.removeFirst(sessions.count - maxSessions)
        }
        return id
    }

    public var currentSessionId: String? {
        sessions.last?.sessionId
    }

    public func nextTaskId() -> String {
        let id = "t-\(nextTaskSeq)"
        nextTaskSeq += 1
        return id
    }

    public func elapsedInCurrentSessionMs() -> Int? {
        guard let last = sessions.last else { return nil }
        return Int(max(0, nowMonotonicMs() - last.startedAtMs))
    }

    @discardableResult
    public func markMilestone(
        _ stage: String,
        sessionId: String? = nil,
        connectGeneration: Int? = nil,
        targetHostId: String? = nil
    ) -> Int? {
        guard Self.allowedMilestones.contains(stage),
              let idx = findSessionIndex(sessionId) else {
            return nil
        }
        if let gen = connectGeneration, sessions[idx].connectGeneration > 0, gen < sessions[idx].connectGeneration {
            return nil
        }
        let elapsed = Int(max(0, nowMonotonicMs() - sessions[idx].startedAtMs))
        if sessions[idx].milestones[stage] == nil {
            sessions[idx].milestones[stage] = elapsed
        }
        if let gen = connectGeneration, gen > sessions[idx].connectGeneration {
            sessions[idx].connectGeneration = gen
        }
        if sessions[idx].targetHostTag == nil, let tag = Self.anonymizeTag(prefix: "h", raw: targetHostId) {
            sessions[idx].targetHostTag = tag
        }
        return sessions[idx].milestones[stage]
    }

    public func recordClientReady(origin: String, sessionId: String? = nil, connectGeneration: Int? = nil) {
        guard let idx = findSessionIndex(sessionId) else { return }
        sessions[idx].clientOrigin = Self.sanitizeToken(origin, fallback: Self.unknown)
        if let gen = connectGeneration, gen > sessions[idx].connectGeneration {
            sessions[idx].connectGeneration = gen
        }
        _ = markMilestone(Self.stageClientReady, sessionId: sessions[idx].sessionId, connectGeneration: connectGeneration)
    }

    public func recordRelayListed(
        source: String,
        registrationStatus: String,
        controlRttMs: Int? = nil,
        targetHostId: String? = nil,
        sessionId: String? = nil,
        connectGeneration: Int? = nil
    ) {
        guard let idx = findSessionIndex(sessionId) else { return }
        sessions[idx].relayListSource = Self.sanitizeToken(source, fallback: Self.unknown)
        sessions[idx].relayRegistrationStatus = Self.sanitizeToken(registrationStatus, fallback: Self.unknown)
        if let rtt = controlRttMs, rtt > 0 {
            sessions[idx].controlRttMs = rtt
        }
        if let tag = Self.anonymizeTag(prefix: "h", raw: targetHostId) {
            sessions[idx].targetHostTag = tag
        }
        _ = markMilestone(Self.stageRelayListed, sessionId: sessions[idx].sessionId, connectGeneration: connectGeneration)
    }

    public func recordTargetVerified(
        source: String,
        targetHostId: String?,
        targetRpcLatencyMs: Int? = nil,
        evidenceAgeMs: Int? = nil,
        connectedLatencySource: String? = nil,
        sessionId: String? = nil,
        connectGeneration: Int? = nil
    ) {
        guard let idx = findSessionIndex(sessionId) else { return }
        sessions[idx].targetVerificationSource = Self.sanitizeToken(source, fallback: Self.unknown)
        if let age = evidenceAgeMs {
            sessions[idx].targetEvidenceAgeMs = max(0, age)
        }
        if let rtt = targetRpcLatencyMs, rtt > 0 {
            sessions[idx].targetRpcLatencyMs = rtt
        }
        let latSrc = connectedLatencySource
            ?? ((targetRpcLatencyMs ?? 0) > 0 ? "target_rpc_rtt" : "fresh_evidence")
        sessions[idx].connectedLatencySource = Self.sanitizeToken(latSrc, fallback: Self.unknown)
        if let tag = Self.anonymizeTag(prefix: "h", raw: targetHostId) {
            sessions[idx].targetHostTag = tag
        }
        _ = markMilestone(Self.stageTargetVerified, sessionId: sessions[idx].sessionId, connectGeneration: connectGeneration)
    }

    public func recordOnlinePublished(
        connectedLatencySource: String,
        handshakeTrace: String? = nil,
        businessSyncLatencyMs: Int? = nil,
        blockingDependency: String? = nil,
        targetHostId: String? = nil,
        sessionId: String? = nil,
        connectGeneration: Int? = nil
    ) {
        guard let idx = findSessionIndex(sessionId) else { return }
        sessions[idx].connectedLatencySource = Self.sanitizeToken(connectedLatencySource, fallback: Self.unknown)
        if let syncMs = businessSyncLatencyMs, syncMs >= 0 {
            sessions[idx].businessSyncLatencyMs = syncMs
        }
        if let trace = handshakeTrace?.trimmingCharacters(in: .whitespacesAndNewlines), !trace.isEmpty {
            sessions[idx].handshakeTrace = Self.sanitizeTrace(trace)
        }
        if let blocker = blockingDependency?.trimmingCharacters(in: .whitespacesAndNewlines), !blocker.isEmpty {
            sessions[idx].blockingDependency = Self.sanitizeToken(blocker, fallback: Self.unknown)
        }
        if let tag = Self.anonymizeTag(prefix: "h", raw: targetHostId) {
            sessions[idx].targetHostTag = tag
        }
        _ = markMilestone(Self.stageOnlinePublished, sessionId: sessions[idx].sessionId, connectGeneration: connectGeneration)
    }

    public func recordTaskSpan(_ span: LaunchResumeTaskSpan, sessionId: String? = nil) {
        guard let idx = findSessionIndex(sessionId) else { return }
        sessions[idx].tasks.append(span)
        if sessions[idx].tasks.count > 24 {
            sessions[idx].tasks.removeFirst(sessions[idx].tasks.count - 24)
        }
    }

    public func recordHydrationDone(domain: String, succeeded: Bool, errorTag: String? = nil, sessionId: String? = nil) {
        guard let idx = findSessionIndex(sessionId) else { return }
        let cleanDomain = Self.sanitizeToken(domain, fallback: "aux")
        let elapsed = Int(max(0, nowMonotonicMs() - sessions[idx].startedAtMs))
        let cleanErr = errorTag.map { Self.sanitizeToken($0, fallback: "err") }
        sessions[idx].hydration[cleanDomain] = LaunchResumeHydrationEntry(
            domain: cleanDomain,
            elapsedMs: elapsed,
            succeeded: succeeded,
            errorTag: cleanErr
        )
    }

    public func snapshots() -> [LaunchResumeSessionSnapshot] {
        sessions.map { $0.toSnapshot() }
    }

    public func latestSnapshot() -> LaunchResumeSessionSnapshot? {
        sessions.last?.toSnapshot()
    }

    public func formatReportLines(maxRecentSessions: Int = 3) -> [String] {
        let recent = Array(sessions.suffix(maxRecentSessions).reversed())
        guard !recent.isEmpty else { return [] }
        let nowMs = nowMonotonicMs()
        var lines: [String] = []
        for s in recent {
            let ageMs = max(0, nowMs - s.startedAtMs)
            let targetLabel = s.targetHostTag ?? Self.unknown
            lines.append(
                "iOS Launch/Resume \(s.sessionId) [\(s.trigger.rawValue)] age=\(ageMs)ms gen=\(s.connectGeneration) target=\(targetLabel) cache=\(s.cacheState) client=\(s.clientOrigin) relay=\(s.relayListSource)/\(s.relayRegistrationStatus)"
            )
            let verifyAge = s.targetEvidenceAgeMs.map { "\($0)ms" } ?? Self.unknown
            let ctrlRtt = s.controlRttMs.map { "\($0)ms" } ?? Self.unknown
            let targetRtt = s.targetRpcLatencyMs.map { "\($0)ms" } ?? Self.unknown
            let syncMs = s.businessSyncLatencyMs.map { "\($0)ms" } ?? Self.unknown
            let blocker = s.blockingDependency ?? "none"
            lines.append(
                "  Verify: src=\(s.targetVerificationSource) evAge=\(verifyAge) connectedSrc=\(s.connectedLatencySource) | ctrlRtt=\(ctrlRtt) targetRtt=\(targetRtt) bizSync=\(syncMs) blocker=\(blocker)"
            )
            let milestoneLine = Self.orderedMilestones.map { key in
                if let value = s.milestones[key] {
                    return "\(key)=\(value)ms"
                }
                return "\(key)=\(Self.unknown)"
            }.joined(separator: " ")
            lines.append("  Milestones (+ms): \(milestoneLine)")
            if !s.hydration.isEmpty {
                let hyd = s.hydration.keys.sorted().compactMap { s.hydration[$0]?.formatCompact() }.joined(separator: " ")
                lines.append("  HydrationDone: \(hyd)")
            }
            if let trace = s.handshakeTrace, !trace.isEmpty {
                lines.append("  HandshakeTrace: \(trace)")
            }
            if !s.tasks.isEmpty {
                lines.append("  Tasks (\(s.tasks.count)):")
                for task in s.tasks.suffix(8) {
                    lines.append("    \(task.formatCompact())")
                }
            }
        }
        return lines
    }

    private func findSessionIndex(_ sessionId: String?) -> Int? {
        guard !sessions.isEmpty else { return nil }
        guard let sessionId, !sessionId.isEmpty else {
            return sessions.indices.last
        }
        return sessions.lastIndex(where: { $0.sessionId == sessionId })
    }

    private nonisolated static func sanitizeToken(_ raw: String, fallback: String) -> String {
        let cleaned = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "[^A-Za-z0-9._:/-]", with: "_", options: .regularExpression)
        let prefix = String(cleaned.prefix(48))
        return prefix.isEmpty ? fallback : prefix
    }

    private nonisolated static func sanitizeTrace(_ raw: String) -> String {
        var text = raw
            .replacingOccurrences(of: "\n", with: " ")
            .replacingOccurrences(of: "\r", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let patterns: [(String, String)] = [
            ("(?i)(cookie|authorization|x-codeium-csrf-token|sapisidhash)\\s*[:=]\\s*[^,;\\s]+", "$1=[redacted]"),
            ("(?i)(SAPISID|SID|HSID|SSID|APISID|SIDCC|__Secure-[^=\\s]+)=[^;\\s]+", "$1=[redacted]"),
            ("AIza[0-9A-Za-z_\\-]{20,}", "[api-key-redacted]"),
            ("(?i)Bearer\\s+[A-Za-z0-9._\\-]+", "Bearer [redacted]"),
        ]
        for (pattern, replacement) in patterns {
            if let regex = try? NSRegularExpression(pattern: pattern) {
                let range = NSRange(text.startIndex..<text.endIndex, in: text)
                text = regex.stringByReplacingMatches(in: text, options: [], range: range, withTemplate: replacement)
            }
        }
        return String(text.prefix(260))
    }
}
