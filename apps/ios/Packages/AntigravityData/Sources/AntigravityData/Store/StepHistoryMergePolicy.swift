import Foundation

/// Explicit write semantics for every trajectory step mutation.
/// Mirrors KMP `StepWriteSemantics` (`dev.antigravity.shared.model`).
/// Write authority is ALWAYS explicit — never guessed from `incoming.first` or array length.
public enum StepWriteSemantics: Sendable, Equatable {
    /// Earlier history page backfill covering ONLY `approvedRange`.
    /// ZERO authority to delete, rollback, or overwrite confirmed steps outside `approvedRange`,
    /// nor to clear pending sends, failed bubbles, approvals, or streaming replies.
    case earlierPage(approvedRange: StepInterval)
    /// Tail refresh fetching latest steps. Preserves contiguous earlier prefix and adopts clean
    /// disjoint fresh tail slices when stale cache has a large middle gap, while NEVER dropping
    /// newer confirmed tail steps unless authoritative shrink is explicit.
    case tailRefresh(totalLengthHint: Int? = nil, isSnapshotComplete: Bool = true, allowDisjointFreshTailAdoption: Bool = true)
    /// Live streaming delta or sparse push frame. Never truncates tail or earlier prefix unless
    /// `isSnapshotComplete == true` and `totalLengthHint` explicitly shrinks.
    case liveDelta(totalLengthHint: Int? = nil, isSnapshotComplete: Bool = false)
    /// Detail repair enriching step payloads strictly inside `approvedRange`. Never downgrades or deletes.
    case detailRepair(approvedRange: StepInterval)
    /// Authoritative full replacement snapshot (e.g. full `0..<N` authoritative sync).
    case authoritativeSnapshot(totalLengthHint: Int? = nil, historyGeneration: Int64 = 0)
    /// Explicit authoritative rollback/revert/regeneration at higher `historyGeneration`.
    /// Deletes steps beyond `targetStepIndex` and invalidates stale range caches.
    case rollback(targetStepIndex: Int, historyGeneration: Int64)

    public var wireName: String {
        switch self {
        case .earlierPage: return "EARLIER_PAGE"
        case .tailRefresh: return "TAIL_REFRESH"
        case .liveDelta: return "LIVE_DELTA"
        case .detailRepair: return "DETAIL_REPAIR"
        case .authoritativeSnapshot: return "AUTHORITATIVE_SNAPSHOT"
        case .rollback: return "ROLLBACK"
        }
    }
}

/// Request source tags mirrored 1:1 with KMP `ChatStepReadSource`.
public enum ChatStepReadSource: String, Sendable, Equatable {
    case initialOpenTail = "INITIAL_OPEN_TAIL"
    case foregroundRecoveryTail = "FOREGROUND_RECOVERY_TAIL"
    case pullToRefresh = "PULL_TO_REFRESH"
    case liveStreamDelta = "LIVE_STREAM_DELTA"
    case liveWatchdogCatchUp = "LIVE_WATCHDOG_CATCH_UP"
    case earlierPageExplicit = "EARLIER_PAGE_EXPLICIT"
    case earlierPageIdlePrefetch = "EARLIER_PAGE_IDLE_PREFETCH"
    case earlierPageScrollPrefetch = "EARLIER_PAGE_SCROLL_PREFETCH"
    case detailRepair = "DETAIL_REPAIR"
    case outboxReconciliation = "OUTBOX_RECONCILIATION"
    case rollbackSync = "ROLLBACK_SYNC"
}

/// Reason tags for step detail repair mirrored with KMP `StepDetailRepairReason`.
public enum StepDetailRepairReason: String, Sendable, Equatable {
    case approvalVerification = "APPROVAL_VERIFICATION"
    case userExpandedTool = "USER_EXPANDED_TOOL"
    case deferredToolDetail = "DEFERRED_TOOL_DETAIL"
}

/// Metadata tagging every step read/sync/repair request for dedup, diagnostics, and P0 protection.
public struct StepReadRequestMeta: Sendable, Equatable {
    public let operationId: UUID
    public let cascadeId: String
    public let writeSemanticsName: String
    public let readSource: ChatStepReadSource
    public let historyGeneration: Int64
    public let startContentRevision: UInt64
    public let requestedRange: StepInterval?
    public let reusedInFlight: Bool
    public let repairReason: StepDetailRepairReason?

    public init(
        operationId: UUID = UUID(),
        cascadeId: String,
        writeSemanticsName: String,
        readSource: ChatStepReadSource,
        historyGeneration: Int64,
        startContentRevision: UInt64,
        requestedRange: StepInterval? = nil,
        reusedInFlight: Bool = false,
        repairReason: StepDetailRepairReason? = nil
    ) {
        self.operationId = operationId
        self.cascadeId = cascadeId
        self.writeSemanticsName = writeSemanticsName
        self.readSource = readSource
        self.historyGeneration = historyGeneration
        self.startContentRevision = startContentRevision
        self.requestedRange = requestedRange
        self.reusedInFlight = reusedInFlight
        self.repairReason = repairReason
    }
}

/// Explicit request context carried by every earlier-history page request.
public struct EarlierHistoryRequestContext: Sendable, Equatable {
    public let accountKey: String
    public let hostId: String
    public let cascadeId: String
    public let historyGeneration: Int64
    public let requestedRange: StepInterval
    public let operationId: UUID
    public let startContentRevision: UInt64
    public let isAuthoritativeSnapshot: Bool
    public let triggerSource: ChatHistoryTriggerSource
    public let readSource: ChatStepReadSource

    public init(
        accountKey: String,
        hostId: String,
        cascadeId: String,
        historyGeneration: Int64,
        requestedRange: StepInterval,
        operationId: UUID = UUID(),
        startContentRevision: UInt64,
        isAuthoritativeSnapshot: Bool = false,
        triggerSource: ChatHistoryTriggerSource
    ) {
        self.accountKey = accountKey
        self.hostId = hostId
        self.cascadeId = cascadeId
        self.historyGeneration = historyGeneration
        self.requestedRange = requestedRange
        self.operationId = operationId
        self.startContentRevision = startContentRevision
        self.isAuthoritativeSnapshot = isAuthoritativeSnapshot
        self.triggerSource = triggerSource
        switch triggerSource {
        case .explicitTopOrRetry:
            self.readSource = .earlierPageExplicit
        case .postEntryIdle:
            self.readSource = .earlierPageIdlePrefetch
        case .scrollProgress:
            self.readSource = .earlierPageScrollPrefetch
        }
    }
}

/// Output of `StepHistoryMergePolicy.merge(...)` with explicit interval/gap tracking and invariant status.
public struct StepSliceMergeResult: Sendable, Equatable {
    public let steps: [CascadeStep]
    public let nonAdjacentCachedPages: [Int: CascadeStep]
    public let changedIndices: [Int]
    public let changedInterval: StepInterval?
    public let coveredIntervals: [CascadeStep.StepInterval]
    public let missingGaps: [CascadeStep.StepInterval]
    public let truncatedStepsCount: Int
    public let writeSemanticsName: String
    public let didRejectLossyCommit: Bool
    public let rejectionReason: String?

    public init(
        steps: [CascadeStep],
        nonAdjacentCachedPages: [Int: CascadeStep] = [:],
        changedIndices: [Int] = [],
        changedInterval: StepInterval? = nil,
        coveredIntervals: [CascadeStep.StepInterval] = [],
        missingGaps: [CascadeStep.StepInterval] = [],
        truncatedStepsCount: Int = 0,
        writeSemanticsName: String,
        didRejectLossyCommit: Bool = false,
        rejectionReason: String? = nil
    ) {
        self.steps = steps
        self.nonAdjacentCachedPages = nonAdjacentCachedPages
        self.changedIndices = changedIndices
        self.changedInterval = changedInterval
        self.coveredIntervals = coveredIntervals
        self.missingGaps = missingGaps
        self.truncatedStepsCount = truncatedStepsCount
        self.writeSemanticsName = writeSemanticsName
        self.didRejectLossyCommit = didRejectLossyCommit
        self.rejectionReason = rejectionReason
    }
}

/// Anonymized per-layer checkpoint for history data consistency diagnostics.
/// NEVER records message text, user prompts, file contents, hostnames, or real cascade IDs.
public struct HistoryConsistencyCheckpoint: Sendable, Equatable {
    public enum Layer: String, Sendable, Equatable {
        case rpc = "rpc"
        case kmp = "kmp"
        case bridge = "bridge"
        case swiftCommit = "swift_commit"
        case persistenceRev = "persistence_rev"
        case displayItems = "display_items"
        case viewportBodyAnchor = "viewport_body_anchor"
    }

    public let timestampMs: Int64
    public let conversationTag: String
    public let layer: Layer
    public let writeSemantics: String
    public let readSource: String
    public let contentRevision: UInt64
    public let historyGeneration: Int64
    public let coveredIntervals: [String]
    public let missingGaps: [String]
    public let reason: String

    public init(
        timestampMs: Int64,
        conversationTag: String,
        layer: Layer,
        writeSemantics: String,
        readSource: String,
        contentRevision: UInt64,
        historyGeneration: Int64,
        coveredIntervals: [String],
        missingGaps: [String],
        reason: String
    ) {
        self.timestampMs = timestampMs
        self.conversationTag = conversationTag
        self.layer = layer
        self.writeSemantics = writeSemantics
        self.readSource = readSource
        self.contentRevision = contentRevision
        self.historyGeneration = historyGeneration
        self.coveredIntervals = coveredIntervals
        self.missingGaps = missingGaps
        self.reason = reason
    }
}

/// Anonymized diagnostic summary mirroring KMP `ChatConsistencyDiagnosticSummary`.
public struct ChatConsistencyDiagnosticSummary: Sendable, Equatable {
    public let conversationTag: String
    public let contentRevision: UInt64
    public let historyGeneration: Int64
    public let coveredIntervals: [String]
    public let missingGaps: [String]
    public let lastConfirmedStepIndex: Int?
    public let latestReadableBodyStepIndex: Int?
    public let isProcessOnly: Bool
    public let lastWriteSemantics: String?
    public let lastReadSource: String?
    public let lastRepairReason: String?
    public let isLoadingEarlierHistory: Bool
    public let isSyncingLatestSteps: Bool
    public let hasPendingFailedSend: Bool
    public let hasPendingApproval: Bool

    public init(
        conversationTag: String,
        contentRevision: UInt64,
        historyGeneration: Int64,
        coveredIntervals: [String],
        missingGaps: [String],
        lastConfirmedStepIndex: Int?,
        latestReadableBodyStepIndex: Int?,
        isProcessOnly: Bool,
        lastWriteSemantics: String?,
        lastReadSource: String?,
        lastRepairReason: String?,
        isLoadingEarlierHistory: Bool,
        isSyncingLatestSteps: Bool,
        hasPendingFailedSend: Bool,
        hasPendingApproval: Bool
    ) {
        self.conversationTag = conversationTag
        self.contentRevision = contentRevision
        self.historyGeneration = historyGeneration
        self.coveredIntervals = coveredIntervals
        self.missingGaps = missingGaps
        self.lastConfirmedStepIndex = lastConfirmedStepIndex
        self.latestReadableBodyStepIndex = latestReadableBodyStepIndex
        self.isProcessOnly = isProcessOnly
        self.lastWriteSemantics = lastWriteSemantics
        self.lastReadSource = lastReadSource
        self.lastRepairReason = lastRepairReason
        self.isLoadingEarlierHistory = isLoadingEarlierHistory
        self.isSyncingLatestSteps = isSyncingLatestSteps
        self.hasPendingFailedSend = hasPendingFailedSend
        self.hasPendingApproval = hasPendingApproval
    }
}

/// Pure Swift 6 policy for step detail repair deferral and incomplete approval verification.
public enum StepDetailRepairPolicy {
    public enum Decision: Sendable, Equatable {
        case repairImmediately(reason: StepDetailRepairReason)
        case deferUntilBodyAndInteractiveIdle(reason: StepDetailRepairReason)
        case notNeeded
    }

    /// Returns `false` if a waiting approval step is missing critical payload details so UI
    /// verifies/repairs it before enabling interactive Approve/Reject buttons.
    public static func isApprovalActionReady(for step: CascadeStep) -> Bool {
        guard step.isWaitingForUser else { return true }
        if step.requestedInteraction != nil {
            return true
        }
        if let cmd = step.runCommand, !cmd.commandLine.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return true
        }
        if let ca = step.codeAction, !ca.targetFileUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return true
        }
        if let mcp = step.mcpToolCall, !mcp.toolName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return true
        }
        if let resp = step.plannerResponse?.response, !resp.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return true
        }
        if let summary = step.displayToolSummary, !summary.isEmpty {
            return true
        }
        return false
    }

    /// Evaluates whether a step detail repair should run immediately or defer behind first-screen
    /// body rendering and P0 interactive sends.
    public static func evaluateRepair(
        step: CascadeStep,
        isUserExpanded: Bool,
        hasRenderedReadableBody: Bool,
        hasActiveInteractiveSend: Bool
    ) -> Decision {
        if step.isWaitingForUser && !isApprovalActionReady(for: step) {
            return .repairImmediately(reason: .approvalVerification)
        }
        let needsToolDetail: Bool = {
            switch step.type {
            case .runCommand:
                return step.runCommand == nil
            case .codeAction:
                return step.codeAction == nil
            case .viewFile, .viewContentChunk:
                return step.viewFile == nil
            case .search, .listDirectory:
                return step.search == nil && step.viewFile == nil
            case .mcpToolCall:
                return step.mcpToolCall == nil
            default:
                return false
            }
        }()
        guard needsToolDetail else { return .notNeeded }
        if isUserExpanded {
            return hasActiveInteractiveSend
                ? .deferUntilBodyAndInteractiveIdle(reason: .userExpandedTool)
                : .repairImmediately(reason: .userExpandedTool)
        }
        if !hasRenderedReadableBody || hasActiveInteractiveSend {
            return .deferUntilBodyAndInteractiveIdle(reason: .deferredToolDetail)
        }
        return .repairImmediately(reason: .deferredToolDetail)
    }
}

/// Core pure Swift 6 merge engine enforcing the P0 data consistency invariant:
/// Earlier history paging may ONLY supplement its approved historical interval.
/// It has ZERO authority to delete, rollback, or overwrite confirmed steps outside its approved interval.
public enum StepHistoryMergePolicy {
    /// Stable FNV-1a anonymized tag (`c:<8hex>`) safe for diagnostic logs (never leaks real cascade IDs).
    public static func anonymizeConversationTag(_ cascadeId: String) -> String {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "c:empty" }
        var hash: UInt64 = 0xcbf29ce484222325
        for byte in trimmed.utf8 {
            hash ^= UInt64(byte)
            hash &*= 0x100000001b3
        }
        let hex = String(hash & 0xffffffff, radix: 16)
        let padded = String(repeating: "0", count: max(0, 8 - hex.count)) + hex
        return "c:\(padded)"
    }

    public static func formatIntervals(_ intervals: [CascadeStep.StepInterval]) -> [String] {
        intervals.map { "[\($0.startIndex),\($0.endIndexExclusive))" }
    }

    /// Computes explicit missing gaps between non-adjacent covered intervals (plus leading `[0, first)` if `includeLeadingGap`).
    public static func computeMissingGaps(
        coveredIntervals: [CascadeStep.StepInterval],
        includeLeadingGap: Bool = false
    ) -> [CascadeStep.StepInterval] {
        guard !coveredIntervals.isEmpty else { return [] }
        let sorted = coveredIntervals.sorted { $0.startIndex < $1.startIndex }
        var gaps: [CascadeStep.StepInterval] = []
        if includeLeadingGap, let first = sorted.first, first.startIndex > 0 {
            gaps.append(CascadeStep.StepInterval(startIndex: 0, endIndexExclusive: first.startIndex))
        }
        for idx in 1..<sorted.count {
            let prevEnd = sorted[idx - 1].endIndexExclusive
            let nextStart = sorted[idx].startIndex
            if nextStart > prevEnd {
                gaps.append(CascadeStep.StepInterval(startIndex: prevEnd, endIndexExclusive: nextStart))
            }
        }
        return gaps
    }

    /// Extracts the contiguous tail cluster ending at `steps.last` (never spanning a middle gap).
    public static func contiguousTailSegment(in steps: [CascadeStep]) -> [CascadeStep] {
        let canonical = CascadeStep.canonicalizeSteps(steps)
        guard canonical.count > 1 else { return canonical }
        var startPos = canonical.count - 1
        while startPos > 0 {
            if canonical[startPos].stepIndex == canonical[startPos - 1].stepIndex + 1 {
                startPos -= 1
            } else {
                break
            }
        }
        return Array(canonical[startPos...])
    }

    /// Quantitative richness score used to prevent stale/thinner duplicates from downgrading
    /// already-confirmed step text, thinking, tool payloads, attachments, or terminal status.
    public static func richnessScore(of step: CascadeStep) -> Int {
        var score = 0
        let respLen = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines).count ?? 0
        let thinkLen = step.plannerResponse?.thinking?.trimmingCharacters(in: .whitespacesAndNewlines).count ?? 0
        let userLen = step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines).count ?? 0
        let errLen = step.errorMessage?.message.trimmingCharacters(in: .whitespacesAndNewlines).count ?? 0
        score += min(respLen, 4096) * 4
        score += min(thinkLen, 2048) * 2
        score += min(userLen, 4096) * 4
        score += min(errLen, 1024) * 4
        if step.requestedInteraction != nil { score += 500 }
        if step.runCommand != nil {
            score += 300 + min(step.runCommand?.outputPreview?.count ?? 0, 2048)
        }
        if step.codeAction != nil {
            score += 300 + min(step.codeAction?.fileContent?.count ?? 0, 2048)
        }
        if step.viewFile != nil {
            score += 250 + min(step.viewFile?.fileContent?.count ?? 0, 2048)
        }
        if step.search != nil { score += 200 }
        if step.mcpToolCall != nil { score += 250 }
        if step.subagent != nil { score += 250 }
        if step.dynamicWorkflow != nil { score += 250 }
        if step.swarmBoard != nil { score += 250 }
        if step.taskBoundary != nil { score += 150 }
        if step.voiceSummary != nil { score += 150 }
        score += step.attachedMedia.count * 200
        score += step.attachedMentions.count * 50
        score += step.userInputItems.count * 60
        score += (step.plannerResponse?.referencedFiles.count ?? 0) * 40
        if !(step.displayToolSummary ?? "").isEmpty { score += 40 }
        switch step.status {
        case .done, .error, .cancelled: score += 120
        case .waiting, .blocked: score += 100
        case .inProgress: score += 60
        case .pending: score += 30
        case .unspecified: score += 0
        }
        if step.type != .unspecified { score += 20 }
        return score
    }

    private static func statusProgressionRank(_ status: CortexStepStatus) -> Int {
        switch status {
        case .unspecified: return 0
        case .pending: return 1
        case .inProgress: return 2
        case .waiting, .blocked: return 3
        case .done, .error, .cancelled: return 4
        }
    }

    /// Selects the richer/more credible step at the same `stepIndex`, never downgrading text,
    /// status, attachments, or repaired details to empty or stale older versions.
    public static func selectRicherStep(
        existing: CascadeStep,
        incoming: CascadeStep,
        allowOverwriteSameOrLowerRichness: Bool = false
    ) -> CascadeStep {
        guard existing != incoming else { return existing }
        // Never let an empty/unspecified shell downgrade a populated confirmed step.
        let existingScore = richnessScore(of: existing)
        let incomingScore = richnessScore(of: incoming)

        let existingResp = existing.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let incomingResp = incoming.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !existingResp.isEmpty && incomingResp.isEmpty && existing.type == incoming.type {
            return existing
        }
        if !existingResp.isEmpty && !incomingResp.isEmpty && incomingResp.count < existingResp.count
            && existingResp.hasPrefix(incomingResp)
            && !allowOverwriteSameOrLowerRichness {
            return existing
        }

        let existingUser = existing.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let incomingUser = incoming.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !existingUser.isEmpty && incomingUser.isEmpty && existing.type == incoming.type {
            return existing
        }

        // Preserve repaired tool details & local media if incoming lacks them.
        var candidate: CascadeStep
        if allowOverwriteSameOrLowerRichness {
            // Live delta / fresh tail update / authoritative snapshot: accept newer non-empty
            // live updates (even when the updated text is shorter than the previous draft),
            // while still refusing to downgrade a populated step into an empty shell.
            let existingHasTool = existing.runCommand != nil || existing.codeAction != nil
                || existing.viewFile != nil || existing.search != nil || existing.mcpToolCall != nil
            let incomingHasTool = incoming.runCommand != nil || incoming.codeAction != nil
                || incoming.viewFile != nil || incoming.search != nil || incoming.mcpToolCall != nil
            if existingHasTool && !incomingHasTool && existing.type == incoming.type && incomingResp.isEmpty {
                candidate = existing
            } else {
                candidate = incoming
            }
        } else if incomingScore > existingScore {
            candidate = incoming
        } else if incomingScore < existingScore {
            candidate = existing
        } else {
            // Equal richness: prefer higher status progression; keep existing on tie.
            if statusProgressionRank(incoming.status) > statusProgressionRank(existing.status) {
                candidate = incoming
            } else {
                candidate = existing
            }
        }

        // Sparse live and earlier pages may omit metadata. Never cross a replacement execution.
        if incoming.type == existing.type && incoming.cascadeId == existing.cascadeId &&
            incoming.stepIndex == existing.stepIndex &&
            (incoming.executionId == nil || existing.executionId == nil || incoming.executionId == existing.executionId) {
            candidate.executionId = candidate.executionId ?? incoming.executionId ?? existing.executionId
            candidate.completedAt = candidate.completedAt ?? incoming.completedAt ?? existing.completedAt
            candidate.movedToBackgroundAt = candidate.movedToBackgroundAt ?? incoming.movedToBackgroundAt ?? existing.movedToBackgroundAt
            candidate.toolSummary = candidate.toolSummary ?? incoming.toolSummary ?? existing.toolSummary
            candidate.toolAction = candidate.toolAction ?? incoming.toolAction ?? existing.toolAction
        }

        // Preserve local attachments/mentions & valid timestamp if winner lost them.
        if candidate.attachedMedia.isEmpty && !existing.attachedMedia.isEmpty {
            candidate.attachedMedia = existing.attachedMedia
        }
        if candidate.attachedMentions.isEmpty && !existing.attachedMentions.isEmpty {
            candidate.attachedMentions = existing.attachedMentions
        }
        if candidate.userInputItems.isEmpty && !existing.userInputItems.isEmpty {
            candidate.userInputItems = existing.userInputItems
        }
        if candidate.createdAt.timeIntervalSince1970 <= 1.0 && existing.createdAt.timeIntervalSince1970 > 1.0 {
            candidate.createdAt = existing.createdAt
        }
        if candidate.deliveryStrategy == .unspecified && existing.deliveryStrategy != .unspecified {
            candidate.deliveryStrategy = existing.deliveryStrategy
        }
        return candidate
    }

    /// Merges `incoming` into `existing` (plus optional non-adjacent range cache `existingRangeCache`)
    /// under explicit `semantics`, enforcing post-merge invariants.
    public static func merge(
        existing: [CascadeStep],
        existingRangeCache: [Int: CascadeStep] = [:],
        incoming: [CascadeStep],
        semantics: StepWriteSemantics,
        onInvariantViolation: ((String) -> Void)? = nil
    ) -> StepSliceMergeResult {
        let canonicalExisting = CascadeStep.canonicalizeSteps(existing)
        let canonicalIncoming = CascadeStep.canonicalizeSteps(incoming)

        switch semantics {
        case .rollback(let targetStepIndex, _):
            let kept = canonicalExisting.filter { $0.stepIndex <= targetStepIndex }
            let incomingKept = canonicalIncoming.filter { $0.stepIndex <= targetStepIndex }
            let finalSteps: [CascadeStep]
            if incomingKept.isEmpty {
                finalSteps = kept
            } else {
                var byIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: kept.count + incomingKept.count)
                for step in kept { byIdx[step.stepIndex] = step }
                for step in incomingKept { byIdx[step.stepIndex] = step }
                finalSteps = CascadeStep.canonicalizeSteps(byIdx.values.sorted { $0.stepIndex < $1.stepIndex })
            }
            let truncated = max(0, canonicalExisting.count - finalSteps.count)
            let intervals = CascadeStep.coveredStepIntervals(in: finalSteps)
            let gaps = computeMissingGaps(coveredIntervals: intervals)
            return StepSliceMergeResult(
                steps: finalSteps,
                nonAdjacentCachedPages: [:],
                changedIndices: computeChangedIndices(before: canonicalExisting, after: finalSteps),
                changedInterval: computeChangedInterval(before: canonicalExisting, after: finalSteps),
                coveredIntervals: intervals,
                missingGaps: gaps,
                truncatedStepsCount: truncated,
                writeSemanticsName: semantics.wireName
            )

        case .earlierPage(let approvedRange):
            return mergeEarlierPage(
                canonicalExisting: canonicalExisting,
                existingRangeCache: existingRangeCache,
                canonicalIncoming: canonicalIncoming,
                approvedRange: approvedRange,
                semantics: semantics,
                onInvariantViolation: onInvariantViolation
            )

        case .detailRepair(let approvedRange):
            return mergeDetailRepair(
                canonicalExisting: canonicalExisting,
                existingRangeCache: existingRangeCache,
                canonicalIncoming: canonicalIncoming,
                approvedRange: approvedRange,
                semantics: semantics,
                onInvariantViolation: onInvariantViolation
            )

        case .authoritativeSnapshot(let totalLengthHint, _):
            guard !canonicalIncoming.isEmpty else {
                let intervals = CascadeStep.coveredStepIntervals(in: canonicalExisting)
                return StepSliceMergeResult(
                    steps: canonicalExisting,
                    nonAdjacentCachedPages: existingRangeCache,
                    coveredIntervals: intervals,
                    missingGaps: computeMissingGaps(coveredIntervals: intervals),
                    writeSemanticsName: semantics.wireName
                )
            }
            let boundedIncoming: [CascadeStep] = {
                if let limit = totalLengthHint, limit >= 0 {
                    return canonicalIncoming.filter { $0.stepIndex < limit }
                }
                return canonicalIncoming
            }()
            let truncated = max(0, canonicalExisting.count - boundedIncoming.count)
            let intervals = CascadeStep.coveredStepIntervals(in: boundedIncoming)
            return StepSliceMergeResult(
                steps: boundedIncoming,
                nonAdjacentCachedPages: [:],
                changedIndices: computeChangedIndices(before: canonicalExisting, after: boundedIncoming),
                changedInterval: computeChangedInterval(before: canonicalExisting, after: boundedIncoming),
                coveredIntervals: intervals,
                missingGaps: computeMissingGaps(coveredIntervals: intervals),
                truncatedStepsCount: truncated,
                writeSemanticsName: semantics.wireName
            )

        case .tailRefresh(let totalLengthHint, let isSnapshotComplete, let allowDisjointFreshTailAdoption):
            return mergeTailOrLive(
                canonicalExisting: canonicalExisting,
                existingRangeCache: existingRangeCache,
                canonicalIncoming: canonicalIncoming,
                totalLengthHint: totalLengthHint,
                isSnapshotComplete: isSnapshotComplete,
                allowDisjointFreshTailAdoption: allowDisjointFreshTailAdoption,
                semantics: semantics
            )

        case .liveDelta(let totalLengthHint, let isSnapshotComplete):
            return mergeTailOrLive(
                canonicalExisting: canonicalExisting,
                existingRangeCache: existingRangeCache,
                canonicalIncoming: canonicalIncoming,
                totalLengthHint: totalLengthHint,
                isSnapshotComplete: isSnapshotComplete,
                allowDisjointFreshTailAdoption: false,
                semantics: semantics
            )
        }
    }

    private static func mergeEarlierPage(
        canonicalExisting: [CascadeStep],
        existingRangeCache: [Int: CascadeStep],
        canonicalIncoming: [CascadeStep],
        approvedRange: StepInterval,
        semantics: StepWriteSemantics,
        onInvariantViolation: ((String) -> Void)?
    ) -> StepSliceMergeResult {
        // 1. Extract STRICTLY the approved requested-interval intersection.
        let approvedIncoming = canonicalIncoming.filter {
            $0.stepIndex >= approvedRange.startInclusive && $0.stepIndex < approvedRange.endExclusive
        }
        guard !approvedIncoming.isEmpty else {
            let allIntervals = CascadeStep.coveredStepIntervals(in: canonicalExisting + Array(existingRangeCache.values))
            return StepSliceMergeResult(
                steps: canonicalExisting,
                nonAdjacentCachedPages: existingRangeCache,
                coveredIntervals: allIntervals,
                missingGaps: computeMissingGaps(coveredIntervals: allIntervals),
                writeSemanticsName: semantics.wireName
            )
        }

        var existingByIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: canonicalExisting.count)
        for step in canonicalExisting {
            existingByIdx[step.stepIndex] = step
        }

        // Merge incoming approved steps into a temporary pool combining existingRangeCache + approvedIncoming.
        var rangePool = existingRangeCache
        for step in approvedIncoming {
            if let existingConfirmed = existingByIdx[step.stepIndex] {
                existingByIdx[step.stepIndex] = selectRicherStep(
                    existing: existingConfirmed,
                    incoming: step,
                    allowOverwriteSameOrLowerRichness: false
                )
            } else if let prevCached = rangePool[step.stepIndex] {
                rangePool[step.stepIndex] = selectRicherStep(
                    existing: prevCached,
                    incoming: step,
                    allowOverwriteSameOrLowerRichness: false
                )
            } else {
                rangePool[step.stepIndex] = step
            }
        }

        // 2. Stitch ONLY contiguous intervals touching `canonicalExisting` into the visible confirmed list;
        // keep any non-adjacent earlier pages (e.g. [183,188) when existing is [198,218)) in `rangePool`
        // with explicit gap tracking — NEVER fake contiguity and NEVER replace current window!
        if let firstExistingIdx = canonicalExisting.first?.stepIndex {
            // Walk backward contiguously from `firstExistingIdx - 1` promoting adjacent cached steps.
            var cursor = firstExistingIdx - 1
            while cursor >= 0, let adjacentStep = rangePool.removeValue(forKey: cursor) {
                existingByIdx[cursor] = adjacentStep
                cursor -= 1
            }
            // Also fill any holes strictly inside `[firstExistingIdx, lastExistingIdx]` if approvedIncoming covered them.
            if let lastExistingIdx = canonicalExisting.last?.stepIndex {
                for idx in firstExistingIdx...lastExistingIdx where existingByIdx[idx] == nil {
                    if let holeFiller = rangePool.removeValue(forKey: idx) {
                        existingByIdx[idx] = holeFiller
                    }
                }
            }
        } else {
            // Existing was completely empty: adopt the contiguous tail segment of `rangePool` and keep older gaps in `rangePool`.
            let sortedPool = CascadeStep.canonicalizeSteps(Array(rangePool.values))
            let tailCluster = contiguousTailSegment(in: sortedPool)
            for step in tailCluster {
                existingByIdx[step.stepIndex] = step
                rangePool.removeValue(forKey: step.stepIndex)
            }
        }

        let candidateSteps = CascadeStep.canonicalizeSteps(existingByIdx.values.sorted { $0.stepIndex < $1.stepIndex })

        // 3. Hard Post-Merge Invariant Verification:
        // Every confirmed step in `canonicalExisting` outside `approvedRange` MUST survive identically!
        if let violation = verifyOutsideApprovedRangePreserved(
            before: canonicalExisting,
            after: candidateSteps,
            approvedRange: approvedRange
        ) {
            onInvariantViolation?(violation)
            let fallbackIntervals = CascadeStep.coveredStepIntervals(in: canonicalExisting + Array(existingRangeCache.values))
            return StepSliceMergeResult(
                steps: canonicalExisting,
                nonAdjacentCachedPages: existingRangeCache,
                coveredIntervals: fallbackIntervals,
                missingGaps: computeMissingGaps(coveredIntervals: fallbackIntervals),
                writeSemanticsName: semantics.wireName,
                didRejectLossyCommit: true,
                rejectionReason: violation
            )
        }

        let allCoveredSteps = candidateSteps + Array(rangePool.values)
        let coveredIntervals = CascadeStep.coveredStepIntervals(in: allCoveredSteps)
        let missingGaps = computeMissingGaps(coveredIntervals: coveredIntervals)
        return StepSliceMergeResult(
            steps: candidateSteps,
            nonAdjacentCachedPages: rangePool,
            changedIndices: computeChangedIndices(before: canonicalExisting, after: candidateSteps),
            changedInterval: computeChangedInterval(before: canonicalExisting, after: candidateSteps),
            coveredIntervals: coveredIntervals,
            missingGaps: missingGaps,
            truncatedStepsCount: 0,
            writeSemanticsName: semantics.wireName
        )
    }

    private static func mergeDetailRepair(
        canonicalExisting: [CascadeStep],
        existingRangeCache: [Int: CascadeStep],
        canonicalIncoming: [CascadeStep],
        approvedRange: StepInterval,
        semantics: StepWriteSemantics,
        onInvariantViolation: ((String) -> Void)?
    ) -> StepSliceMergeResult {
        let approvedIncoming = canonicalIncoming.filter {
            $0.stepIndex >= approvedRange.startInclusive && $0.stepIndex < approvedRange.endExclusive
        }
        guard !approvedIncoming.isEmpty else {
            let intervals = CascadeStep.coveredStepIntervals(in: canonicalExisting + Array(existingRangeCache.values))
            return StepSliceMergeResult(
                steps: canonicalExisting,
                nonAdjacentCachedPages: existingRangeCache,
                coveredIntervals: intervals,
                missingGaps: computeMissingGaps(coveredIntervals: intervals),
                writeSemanticsName: semantics.wireName
            )
        }
        var byIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: canonicalExisting.count)
        for step in canonicalExisting { byIdx[step.stepIndex] = step }
        var rangePool = existingRangeCache
        for step in approvedIncoming {
            if let existing = byIdx[step.stepIndex] {
                byIdx[step.stepIndex] = selectRicherStep(
                    existing: existing,
                    incoming: step,
                    allowOverwriteSameOrLowerRichness: false
                )
            } else if let cached = rangePool[step.stepIndex] {
                rangePool[step.stepIndex] = selectRicherStep(
                    existing: cached,
                    incoming: step,
                    allowOverwriteSameOrLowerRichness: false
                )
            }
        }
        let candidateSteps = CascadeStep.canonicalizeSteps(byIdx.values.sorted { $0.stepIndex < $1.stepIndex })
        if let violation = verifyOutsideApprovedRangePreserved(
            before: canonicalExisting,
            after: candidateSteps,
            approvedRange: approvedRange
        ) {
            onInvariantViolation?(violation)
            let intervals = CascadeStep.coveredStepIntervals(in: canonicalExisting + Array(existingRangeCache.values))
            return StepSliceMergeResult(
                steps: canonicalExisting,
                nonAdjacentCachedPages: existingRangeCache,
                coveredIntervals: intervals,
                missingGaps: computeMissingGaps(coveredIntervals: intervals),
                writeSemanticsName: semantics.wireName,
                didRejectLossyCommit: true,
                rejectionReason: violation
            )
        }
        let intervals = CascadeStep.coveredStepIntervals(in: candidateSteps + Array(rangePool.values))
        return StepSliceMergeResult(
            steps: candidateSteps,
            nonAdjacentCachedPages: rangePool,
            changedIndices: computeChangedIndices(before: canonicalExisting, after: candidateSteps),
            changedInterval: computeChangedInterval(before: canonicalExisting, after: candidateSteps),
            coveredIntervals: intervals,
            missingGaps: computeMissingGaps(coveredIntervals: intervals),
            writeSemanticsName: semantics.wireName
        )
    }

    private static func mergeTailOrLive(
        canonicalExisting: [CascadeStep],
        existingRangeCache: [Int: CascadeStep],
        canonicalIncoming: [CascadeStep],
        totalLengthHint: Int?,
        isSnapshotComplete: Bool,
        allowDisjointFreshTailAdoption: Bool,
        semantics: StepWriteSemantics
    ) -> StepSliceMergeResult {
        guard !canonicalIncoming.isEmpty else {
            let intervals = CascadeStep.coveredStepIntervals(in: canonicalExisting + Array(existingRangeCache.values))
            return StepSliceMergeResult(
                steps: canonicalExisting,
                nonAdjacentCachedPages: existingRangeCache,
                coveredIntervals: intervals,
                missingGaps: computeMissingGaps(coveredIntervals: intervals),
                writeSemanticsName: semantics.wireName
            )
        }
        guard !canonicalExisting.isEmpty,
              let firstExistingIdx = canonicalExisting.first?.stepIndex,
              let lastExistingIdx = canonicalExisting.last?.stepIndex,
              let firstIncomingIdx = canonicalIncoming.first?.stepIndex,
              let lastIncomingIdx = canonicalIncoming.last?.stepIndex else {
            let intervals = CascadeStep.coveredStepIntervals(in: canonicalIncoming + Array(existingRangeCache.values))
            return StepSliceMergeResult(
                steps: canonicalIncoming,
                nonAdjacentCachedPages: existingRangeCache,
                changedIndices: canonicalIncoming.map(\.stepIndex),
                changedInterval: computeChangedInterval(before: [], after: canonicalIncoming),
                coveredIntervals: intervals,
                missingGaps: computeMissingGaps(coveredIntervals: intervals),
                writeSemanticsName: semantics.wireName
            )
        }

        // Case A: Disjoint fresh tail snapshot strictly ahead of stale cache (e.g. stale [0,16) + fresh [272,320)).
        // Adopt clean tail slice without creating a fake middle hole (`staleCacheLargeGapAdoptsCleanTailSliceWithoutMiddleHole`).
        // Also applies to contiguous tail pages and contiguous live-stream tail windows (>= 2 consecutive steps)
        // even when `isSnapshotComplete == false`, while preserving single-step sparse live frames.
        let isContiguousDisjointTail = firstIncomingIdx > lastExistingIdx + 1
            && CascadeStep.hasContiguousStepRange(in: canonicalIncoming)
        let shouldAdoptDisjointFreshTail = firstIncomingIdx > lastExistingIdx + 1 && (
            (allowDisjointFreshTailAdoption && (isSnapshotComplete || isContiguousDisjointTail))
                || (semantics.wireName == StepWriteSemantics.liveDelta().wireName && isContiguousDisjointTail)
        )
        if shouldAdoptDisjointFreshTail {
            let intervals = CascadeStep.coveredStepIntervals(in: canonicalIncoming)
            return StepSliceMergeResult(
                steps: canonicalIncoming,
                nonAdjacentCachedPages: [:],
                changedIndices: computeChangedIndices(before: canonicalExisting, after: canonicalIncoming),
                changedInterval: computeChangedInterval(before: canonicalExisting, after: canonicalIncoming),
                coveredIntervals: intervals,
                missingGaps: computeMissingGaps(coveredIntervals: intervals),
                truncatedStepsCount: 0,
                writeSemanticsName: semantics.wireName
            )
        }

        // Case B: Authoritative full origin snapshot (`firstIncomingIdx == 0 && firstExistingIdx == 0 && isSnapshotComplete`)
        // with no evidence of being a stale partial prefix (e.g., revert from [0,4) -> [0,2) via full snapshot).
        if isSnapshotComplete && firstIncomingIdx == 0 && firstExistingIdx == 0
            && (totalLengthHint == nil || totalLengthHint! <= lastIncomingIdx + 1)
            && allowDisjointFreshTailAdoption {
            // Still preserve richer step details at indices present in both.
            var existingByIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: canonicalExisting.count)
            for step in canonicalExisting { existingByIdx[step.stepIndex] = step }
            let merged = canonicalIncoming.map { incomingStep -> CascadeStep in
                if let prev = existingByIdx[incomingStep.stepIndex] {
                    return selectRicherStep(
                        existing: prev,
                        incoming: incomingStep,
                        allowOverwriteSameOrLowerRichness: true
                    )
                }
                return incomingStep
            }
            let truncated = max(0, canonicalExisting.count - merged.count)
            let intervals = CascadeStep.coveredStepIntervals(in: merged)
            return StepSliceMergeResult(
                steps: merged,
                nonAdjacentCachedPages: [:],
                changedIndices: computeChangedIndices(before: canonicalExisting, after: merged),
                changedInterval: computeChangedInterval(before: canonicalExisting, after: merged),
                coveredIntervals: intervals,
                missingGaps: computeMissingGaps(coveredIntervals: intervals),
                truncatedStepsCount: truncated,
                writeSemanticsName: semantics.wireName
            )
        }

        // Case C: Non-adjacent strictly earlier slice arriving through a generic path (e.g. [183,188) when existing is [198,218)).
        // NEVER replace the current tail window with an isolated old page! Store in non-adjacent cache with gap tracked.
        if lastIncomingIdx + 1 < firstExistingIdx {
            var updatedRangeCache = existingRangeCache
            for step in canonicalIncoming {
                if let prev = updatedRangeCache[step.stepIndex] {
                    updatedRangeCache[step.stepIndex] = selectRicherStep(
                        existing: prev,
                        incoming: step,
                        allowOverwriteSameOrLowerRichness: false
                    )
                } else {
                    updatedRangeCache[step.stepIndex] = step
                }
            }
            let allIntervals = CascadeStep.coveredStepIntervals(in: canonicalExisting + Array(updatedRangeCache.values))
            return StepSliceMergeResult(
                steps: canonicalExisting,
                nonAdjacentCachedPages: updatedRangeCache,
                coveredIntervals: allIntervals,
                missingGaps: computeMissingGaps(coveredIntervals: allIntervals),
                writeSemanticsName: semantics.wireName
            )
        }

        // Case D: Overlapping or contiguous merge (including `[198,218) + [193,198)` and `[198,219) + stale [193,218)`!).
        // Never drop confirmed steps beyond `lastIncomingIdx` unless `isSnapshotComplete && totalLengthHint` explicitly shrinks
        // AND `firstIncomingIdx == 0`.
        let incomingExtent = CascadeStep.coveredStepExtent(in: canonicalIncoming)
        let authoritativeUpperBound: Int? = {
            guard isSnapshotComplete, let hint = totalLengthHint, hint >= 0 else { return nil }
            // Smaller `totalLengthHint` on a non-origin or stale slice MUST NEVER truncate newer confirmed tail!
            guard firstIncomingIdx == 0 && hint >= incomingExtent else { return nil }
            return max(hint, incomingExtent)
        }()

        var byIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: canonicalExisting.count + canonicalIncoming.count)
        for step in canonicalExisting {
            if let upper = authoritativeUpperBound, step.stepIndex >= upper { continue }
            byIdx[step.stepIndex] = step
        }
        // Determine whether incoming is a stale merged snapshot starting earlier than existing and
        // lagging behind existing tail (e.g. [193,218) arriving when [198,219) already exists).
        // Targeted live updates inside `[firstExistingIdx, ...]` (e.g. updating step 3651 in-place)
        // ARE allowed to overwrite older text with newer non-empty content.
        let incomingIsStaleEarlierSnapshot = firstIncomingIdx < firstExistingIdx && lastIncomingIdx < lastExistingIdx
        for step in canonicalIncoming {
            if let upper = authoritativeUpperBound, step.stepIndex >= upper { continue }
            if let existingStep = byIdx[step.stepIndex] {
                byIdx[step.stepIndex] = selectRicherStep(
                    existing: existingStep,
                    incoming: step,
                    allowOverwriteSameOrLowerRichness: !incomingIsStaleEarlierSnapshot
                )
            } else {
                byIdx[step.stepIndex] = step
            }
        }

        // Also promote any contiguous cached range steps that now connect to the merged floor.
        var updatedRangeCache = existingRangeCache
        if let newFloor = byIdx.keys.min() {
            var cursor = newFloor - 1
            while cursor >= 0, let cached = updatedRangeCache.removeValue(forKey: cursor) {
                byIdx[cursor] = cached
                cursor -= 1
            }
        }

        let mergedSteps = CascadeStep.canonicalizeSteps(byIdx.values.sorted { $0.stepIndex < $1.stepIndex })
        let truncated = max(0, canonicalExisting.count - mergedSteps.count)
        let allIntervals = CascadeStep.coveredStepIntervals(in: mergedSteps + Array(updatedRangeCache.values))
        return StepSliceMergeResult(
            steps: mergedSteps,
            nonAdjacentCachedPages: updatedRangeCache,
            changedIndices: computeChangedIndices(before: canonicalExisting, after: mergedSteps),
            changedInterval: computeChangedInterval(before: canonicalExisting, after: mergedSteps),
            coveredIntervals: allIntervals,
            missingGaps: computeMissingGaps(coveredIntervals: allIntervals),
            truncatedStepsCount: truncated,
            writeSemanticsName: semantics.wireName
        )
    }

    internal static func verifyOutsideApprovedRangePreserved(
        before: [CascadeStep],
        after: [CascadeStep],
        approvedRange: StepInterval
    ) -> String? {
        guard !before.isEmpty else { return nil }
        var afterByIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: after.count)
        for step in after {
            afterByIdx[step.stepIndex] = step
        }
        for step in before {
            let insideApproved = step.stepIndex >= approvedRange.startInclusive && step.stepIndex < approvedRange.endExclusive
            guard !insideApproved else { continue }
            guard let surviving = afterByIdx[step.stepIndex] else {
                return "invariant_violation_missing_outside_step:\(step.stepIndex)"
            }
            if surviving != step {
                return "invariant_violation_mutated_outside_step:\(step.stepIndex)"
            }
        }
        if let beforeLast = before.last?.stepIndex,
           let afterLast = after.last?.stepIndex,
           afterLast < beforeLast {
            return "invariant_violation_tail_truncated:\(beforeLast)->\(afterLast)"
        }
        return nil
    }

    private static func computeChangedIndices(before: [CascadeStep], after: [CascadeStep]) -> [Int] {
        var beforeByIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: before.count)
        for s in before { beforeByIdx[s.stepIndex] = s }
        var afterByIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: after.count)
        for s in after { afterByIdx[s.stepIndex] = s }
        var changed: [Int] = []
        let allKeys = Set(beforeByIdx.keys).union(afterByIdx.keys)
        for idx in allKeys.sorted() {
            if beforeByIdx[idx] != afterByIdx[idx] {
                changed.append(idx)
            }
        }
        return changed
    }

    private static func computeChangedInterval(before: [CascadeStep], after: [CascadeStep]) -> StepInterval? {
        let indices = computeChangedIndices(before: before, after: after)
        guard let minIdx = indices.first, let maxIdx = indices.last else { return nil }
        return StepInterval(startInclusive: minIdx, endExclusive: maxIdx + 1)
    }
}
