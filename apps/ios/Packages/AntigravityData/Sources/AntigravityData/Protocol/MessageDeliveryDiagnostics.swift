import Foundation

/// High-priority automatic anomaly categories tracked for message delivery consistency.
public enum MessageDeliveryAnomalyKind: String, Sendable, CaseIterable, Hashable {
    case duplicateClientMessageId = "duplicate_client_message_id"
    case concurrentSendSameId = "concurrent_send_same_id"
    case confirmedReenteredPending = "confirmed_reentered_pending"
    case singleStepMatchedMultipleLocal = "single_step_matched_multiple_local"
    case duplicateUiNode = "duplicate_ui_node"
    case historyPageDroppedTail = "history_page_dropped_tail"
    case optimisticPollutedServerBounds = "optimistic_polluted_server_bounds"
    case confirmedStateRegression = "confirmed_state_regression"
    case unverifiedTimeoutRetry = "unverified_timeout_retry"
}

/// Immutable message delivery counters matching KMP `MessageDeliveryCounters`.
public struct MessageDeliveryCounters: Sendable, Equatable {
    public var created: Int = 0
    public var optimisticInserted: Int = 0
    public var sendAttempts: Int = 0
    public var accepted: Int = 0
    public var serverEchoes: Int = 0
    public var confirmed: Int = 0
    public var pending: Int = 0
    public var failed: Int = 0
    public var unknown: Int = 0
    public var duplicateCandidates: Int = 0
    public var duplicateRendered: Int = 0
    public var retrySuppressed: Int = 0
    public var anomaliesByKind: [MessageDeliveryAnomalyKind: Int] = [:]

    public init() {}
}

public struct MessageLifecycleRecord: Sendable, Equatable {
    public let timestampEpochMs: Int64
    public let relativeOffsetMs: Int64
    public let stage: String
    public let messageTag: String?
    public let cascadeTag: String?
    public let displayTag: String?
    public let details: String

    public func formatLine() -> String {
        var parts = ["[+\(relativeOffsetMs)ms] \(stage)"]
        if let messageTag { parts.append("mid=\(messageTag)") }
        if let cascadeTag { parts.append("cid=\(cascadeTag)") }
        if let displayTag { parts.append("displayId=\(displayTag)") }
        if !details.isEmpty { parts.append(details) }
        return parts.joined(separator: " ")
    }
}

public struct MessageMergeRecord: Sendable, Equatable {
    public let timestampEpochMs: Int64
    public let cascadeTag: String?
    public let source: String
    public let revisionBefore: Int64
    public let revisionAfter: Int64
    public let confirmedBefore: Int
    public let confirmedAfter: Int
    public let pendingBefore: Int
    public let pendingAfter: Int
    public let tailPreserved: Bool
    public let staleRejected: Bool
    public let duplicateCandidates: Int

    public func formatLine(nowMs: Int64) -> String {
        let ageSec = max(0, (nowMs - timestampEpochMs) / 1000)
        var parts = ["[-\(ageSec)s] source=\(source)"]
        if let cascadeTag { parts.append("cid=\(cascadeTag)") }
        parts.append("rev=\(revisionBefore)->\(revisionAfter)")
        parts.append("confirmed=\(confirmedBefore)->\(confirmedAfter)")
        parts.append("pending=\(pendingBefore)->\(pendingAfter)")
        parts.append("tailPreserved=\(tailPreserved)")
        parts.append("staleRejected=\(staleRejected)")
        parts.append("duplicateCandidates=\(duplicateCandidates)")
        return parts.joined(separator: " ")
    }
}

/// Privacy-safe, lock-protected message delivery diagnostics tracker mirroring KMP `MessageDeliveryDiagnostics`.
public final class MessageDeliveryDiagnostics: @unchecked Sendable {
    public static let shared = MessageDeliveryDiagnostics()

    private let lock = NSLock()
    private let maxLifecycleRecords: Int
    private let maxMergeRecords: Int
    private var sessionSalt: UInt32
    private var counters = MessageDeliveryCounters()
    private var firstEventMsByMessageTag: [String: Int64] = [:]
    private var messageTagOrder: [String] = []
    private var lifecycleRecords: [MessageLifecycleRecord] = []
    private var mergeRecords: [MessageMergeRecord] = []

    public init(maxLifecycleRecords: Int = 160, maxMergeRecords: Int = 80) {
        self.maxLifecycleRecords = maxLifecycleRecords
        self.maxMergeRecords = maxMergeRecords
        self.sessionSalt = UInt32.random(in: 1...UInt32.max)
    }

    public func resetForTesting() {
        lock.lock()
        defer { lock.unlock() }
        sessionSalt = UInt32.random(in: 1...UInt32.max)
        counters = MessageDeliveryCounters()
        firstEventMsByMessageTag.removeAll()
        messageTagOrder.removeAll()
        lifecycleRecords.removeAll()
        mergeRecords.removeAll()
    }

    public func countersSnapshot() -> MessageDeliveryCounters {
        lock.lock()
        defer { lock.unlock() }
        return counters
    }

    public func lifecycleRecordsSnapshot() -> [MessageLifecycleRecord] {
        lock.lock()
        defer { lock.unlock() }
        return lifecycleRecords
    }

    public func mergeRecordsSnapshot() -> [MessageMergeRecord] {
        lock.lock()
        defer { lock.unlock() }
        return mergeRecords
    }

    public static func anonymizeTag(prefix: String, raw: String?) -> String? {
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

    public func saltedContentFingerprint(_ raw: String?) -> String? {
        guard let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        lock.lock()
        let salt = sessionSalt
        lock.unlock()
        var hash: UInt32 = 0x811c9dc5 ^ salt
        for scalar in trimmed.unicodeScalars {
            hash ^= scalar.value
            hash = hash &* 0x01000193
        }
        return "fp#\(String(format: "%08x", hash))"
    }

    public func recordCreate(
        clientMessageId: String,
        cascadeId: String,
        attachmentsCount: Int,
        baselineStepIndex: Int,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        appendLifecycle(
            nowMs: nowMs,
            stage: "create",
            messageTag: Self.anonymizeTag(prefix: "m", raw: clientMessageId),
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            details: "attachments=\(attachmentsCount) baseline=\(baselineStepIndex)"
        ) { c in c.created += 1 }
    }

    public func recordOptimisticInsert(
        clientMessageId: String,
        cascadeId: String,
        displayId: String,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        appendLifecycle(
            nowMs: nowMs,
            stage: "optimistic-insert",
            messageTag: Self.anonymizeTag(prefix: "m", raw: clientMessageId),
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            displayTag: Self.anonymizeTag(prefix: "d", raw: displayId)
        ) { c in c.optimisticInserted += 1 }
    }

    public func recordSendStart(
        clientMessageId: String,
        cascadeId: String,
        attempt: Int = 1,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        appendLifecycle(
            nowMs: nowMs,
            stage: "send-start",
            messageTag: Self.anonymizeTag(prefix: "m", raw: clientMessageId),
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            details: "attempt=\(attempt)"
        ) { c in c.sendAttempts += 1 }
    }

    public func recordSendAccepted(
        clientMessageId: String,
        cascadeId: String,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        appendLifecycle(
            nowMs: nowMs,
            stage: "send-accepted",
            messageTag: Self.anonymizeTag(prefix: "m", raw: clientMessageId),
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId)
        ) { c in c.accepted += 1 }
    }

    public func recordSendOutcome(
        clientMessageId: String,
        cascadeId: String,
        outcome: String,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        let safeOutcome = Self.sanitizeToken(outcome, fallback: "failed")
        appendLifecycle(
            nowMs: nowMs,
            stage: "send-\(safeOutcome)",
            messageTag: Self.anonymizeTag(prefix: "m", raw: clientMessageId),
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId)
        ) { c in
            if safeOutcome == "unknown" {
                c.unknown += 1
            } else if safeOutcome == "failed" {
                c.failed += 1
            }
        }
    }

    public func recordRetrySuppressed(
        clientMessageId: String,
        cascadeId: String,
        reason: String,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        appendLifecycle(
            nowMs: nowMs,
            stage: "retry-suppressed",
            messageTag: Self.anonymizeTag(prefix: "m", raw: clientMessageId),
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            details: "reason=\(Self.sanitizeToken(reason, fallback: "in_flight"))"
        ) { c in c.retrySuppressed += 1 }
    }

    public func recordServerEcho(
        cascadeId: String,
        serverStepIndex: Int,
        source: String,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        appendLifecycle(
            nowMs: nowMs,
            stage: "server-echo",
            messageTag: nil,
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            details: "serverStep=\(serverStepIndex) source=\(Self.sanitizeToken(source, fallback: "stream"))"
        ) { c in c.serverEchoes += 1 }
    }

    public func recordReconcile(
        clientMessageId: String,
        cascadeId: String,
        serverStepIndex: Int?,
        matched: Bool,
        reason: String,
        baselineStepIndex: Int? = nil,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        var parts: [String] = []
        if let serverStepIndex { parts.append("serverStep=\(serverStepIndex)") }
        parts.append("result=\(matched ? "matched" : "unmatched")")
        if !reason.isEmpty { parts.append("reason=\(Self.sanitizeToken(reason, fallback: "ok"))") }
        if let baselineStepIndex { parts.append("baseline=\(baselineStepIndex)") }
        appendLifecycle(
            nowMs: nowMs,
            stage: "reconcile",
            messageTag: Self.anonymizeTag(prefix: "m", raw: clientMessageId),
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            details: parts.joined(separator: " ")
        ) { c in
            if matched { c.confirmed += 1 }
        }
    }

    public func recordDuplicateCandidate(
        clientMessageId: String?,
        cascadeId: String,
        pendingCount: Int,
        confirmedCount: Int,
        visibleCopies: Int,
        reason: String,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        appendLifecycle(
            nowMs: nowMs,
            stage: "duplicate-candidate",
            messageTag: Self.anonymizeTag(prefix: "m", raw: clientMessageId),
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            details: "pending=\(pendingCount) confirmed=\(confirmedCount) visibleCopies=\(visibleCopies) reason=\(Self.sanitizeToken(reason, fallback: "ambiguous"))"
        ) { c in c.duplicateCandidates += 1 }
    }

    public func recordRenderCommit(
        cascadeId: String,
        pendingCount: Int,
        confirmedCount: Int,
        visibleCopies: Int,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        appendLifecycle(
            nowMs: nowMs,
            stage: "render-commit",
            messageTag: nil,
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            details: "pending=\(pendingCount) confirmed=\(confirmedCount) visibleCopies=\(visibleCopies)"
        ) { c in
            c.pending = max(0, pendingCount)
            if visibleCopies > 1 {
                c.duplicateRendered += (visibleCopies - 1)
            }
        }
    }

    public func recordMerge(
        cascadeId: String,
        source: String,
        revisionBefore: Int64,
        revisionAfter: Int64,
        confirmedBefore: Int,
        confirmedAfter: Int,
        pendingBefore: Int,
        pendingAfter: Int,
        tailPreserved: Bool,
        staleRejected: Bool,
        duplicateCandidates: Int,
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        let rec = MessageMergeRecord(
            timestampEpochMs: nowMs,
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            source: Self.sanitizeToken(source, fallback: "sync"),
            revisionBefore: revisionBefore,
            revisionAfter: revisionAfter,
            confirmedBefore: confirmedBefore,
            confirmedAfter: confirmedAfter,
            pendingBefore: pendingBefore,
            pendingAfter: pendingAfter,
            tailPreserved: tailPreserved,
            staleRejected: staleRejected,
            duplicateCandidates: duplicateCandidates
        )
        lock.lock()
        defer { lock.unlock() }
        counters.pending = max(0, pendingAfter)
        mergeRecords.append(rec)
        if mergeRecords.count > maxMergeRecords {
            mergeRecords.removeFirst(mergeRecords.count - maxMergeRecords)
        }
    }

    public func recordAnomaly(
        kind: MessageDeliveryAnomalyKind,
        cascadeId: String? = nil,
        clientMessageId: String? = nil,
        detail: String = "",
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        let suffix = detail.isEmpty ? "" : " detail=\(Self.sanitizeToken(detail, fallback: "detected"))"
        appendLifecycle(
            nowMs: nowMs,
            stage: "anomaly",
            messageTag: Self.anonymizeTag(prefix: "m", raw: clientMessageId),
            cascadeTag: Self.anonymizeTag(prefix: "c", raw: cascadeId),
            details: "kind=\(kind.rawValue)\(suffix)"
        ) { c in
            c.anomaliesByKind[kind, default: 0] += 1
            if kind == .duplicateUiNode {
                c.duplicateRendered += 1
            }
        }
    }

    public func formatReportLines(
        nowMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs(),
        maxLifecycleLines: Int = 24,
        maxMergeLines: Int = 12
    ) -> [String] {
        lock.lock()
        let c = counters
        let lifecycle = lifecycleRecords
        let merges = mergeRecords
        lock.unlock()

        let hasAnyActivity = c.created > 0 || c.optimisticInserted > 0 || c.sendAttempts > 0
            || c.accepted > 0 || c.serverEchoes > 0 || c.confirmed > 0
            || c.pending > 0 || c.failed > 0 || c.unknown > 0
            || c.duplicateCandidates > 0 || c.duplicateRendered > 0 || c.retrySuppressed > 0
            || !c.anomaliesByKind.isEmpty || !lifecycle.isEmpty || !merges.isEmpty
        guard hasAnyActivity else { return [] }

        var lines: [String] = []
        lines.append("Message Delivery:")
        lines.append(
            "  created=\(c.created) optimisticInserted=\(c.optimisticInserted) sendAttempts=\(c.sendAttempts) "
                + "accepted=\(c.accepted) serverEchoes=\(c.serverEchoes) confirmed=\(c.confirmed) "
                + "pending=\(c.pending) failed=\(c.failed) unknown=\(c.unknown) "
                + "duplicateCandidates=\(c.duplicateCandidates) duplicateRendered=\(c.duplicateRendered) "
                + "retrySuppressed=\(c.retrySuppressed)"
        )
        if !c.anomaliesByKind.isEmpty {
            let summary = c.anomaliesByKind
                .sorted { $0.value > $1.value }
                .map { "\($0.key.rawValue)=\($0.value)" }
                .joined(separator: " ")
            lines.append("Message Anomalies: \(summary)")
        }
        if !lifecycle.isEmpty {
            let recent = Array(lifecycle.suffix(maxLifecycleLines))
            lines.append("Message Lifecycle (\(recent.count)/\(lifecycle.count)):")
            for entry in recent {
                lines.append("  \(entry.formatLine())")
            }
        }
        if !merges.isEmpty {
            let recentMerges = Array(merges.suffix(maxMergeLines).reversed())
            lines.append("MessageMerge (\(recentMerges.count)/\(merges.count)):")
            for merge in recentMerges {
                lines.append("  \(merge.formatLine(nowMs: nowMs))")
            }
        }
        return lines
    }

    private func appendLifecycle(
        nowMs: Int64,
        stage: String,
        messageTag: String?,
        cascadeTag: String?,
        displayTag: String? = nil,
        details: String = "",
        mutateCounters: (inout MessageDeliveryCounters) -> Void
    ) {
        lock.lock()
        defer { lock.unlock() }
        mutateCounters(&counters)
        var originMs = nowMs
        if let messageTag {
            if let existing = firstEventMsByMessageTag[messageTag] {
                originMs = existing
            } else {
                firstEventMsByMessageTag[messageTag] = nowMs
                messageTagOrder.append(messageTag)
                if messageTagOrder.count > 256 {
                    let evicted = messageTagOrder.removeFirst()
                    firstEventMsByMessageTag.removeValue(forKey: evicted)
                }
            }
        }
        let rec = MessageLifecycleRecord(
            timestampEpochMs: nowMs,
            relativeOffsetMs: max(0, nowMs - originMs),
            stage: Self.sanitizeToken(stage, fallback: "event"),
            messageTag: messageTag,
            cascadeTag: cascadeTag,
            displayTag: displayTag,
            details: details
        )
        lifecycleRecords.append(rec)
        if lifecycleRecords.count > maxLifecycleRecords {
            lifecycleRecords.removeFirst(lifecycleRecords.count - maxLifecycleRecords)
        }
    }

    public static func currentEpochMs() -> Int64 {
        Int64(Date().timeIntervalSince1970 * 1000.0)
    }

    private static func sanitizeToken(_ raw: String, fallback: String) -> String {
        let allowed = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._-")
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return fallback }
        let scalars = trimmed.unicodeScalars.map { allowed.contains($0) ? Character($0) : "_" }
        let cleaned = String(scalars.prefix(48))
        return cleaned.isEmpty ? fallback : cleaned
    }
}
