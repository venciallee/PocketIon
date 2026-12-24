import Foundation

/// Separated body-completeness predicates for a conversation timeline.
/// Mirrors KMP `CascadeTimelineCompleteness` (`dev.antigravity.shared.model`).
///
/// Crucially, this NEVER breaks `CascadeStep.hasRenderableChatContent` — tool evidence rows,
/// errors, and approvals remain visible while body-completeness and timeline visibility metrics
/// distinguish process-only rows from readable message bodies and current-turn agent replies.
public struct CascadeTimelineCompleteness: Sendable, Equatable {
    public let hasAnyDisplayRow: Bool
    public let hasReadableBody: Bool
    public let hasCurrentTurnAgentReply: Bool
    public let hasTerminalOutcome: Bool
    public let hasPendingInteraction: Bool
    public let isRemoteCaughtUp: Bool
    public let isProcessOnly: Bool
    public let lastConfirmedStepIndex: Int?
    public let latestReadableBodyStepIndex: Int?
    public let coveredIntervals: [CascadeStep.StepInterval]
    public let missingGaps: [CascadeStep.StepInterval]

    public init(
        hasAnyDisplayRow: Bool,
        hasReadableBody: Bool,
        hasCurrentTurnAgentReply: Bool,
        hasTerminalOutcome: Bool,
        hasPendingInteraction: Bool,
        isRemoteCaughtUp: Bool,
        isProcessOnly: Bool,
        lastConfirmedStepIndex: Int?,
        latestReadableBodyStepIndex: Int?,
        coveredIntervals: [CascadeStep.StepInterval],
        missingGaps: [CascadeStep.StepInterval]
    ) {
        self.hasAnyDisplayRow = hasAnyDisplayRow
        self.hasReadableBody = hasReadableBody
        self.hasCurrentTurnAgentReply = hasCurrentTurnAgentReply
        self.hasTerminalOutcome = hasTerminalOutcome
        self.hasPendingInteraction = hasPendingInteraction
        self.isRemoteCaughtUp = isRemoteCaughtUp
        self.isProcessOnly = isProcessOnly
        self.lastConfirmedStepIndex = lastConfirmedStepIndex
        self.latestReadableBodyStepIndex = latestReadableBodyStepIndex
        self.coveredIntervals = coveredIntervals
        self.missingGaps = missingGaps
    }

    /// True if a single step carries readable body prose/prompt/error text (NOT merely a collapsed tool/thinking process row).
    public static func hasReadableBodyStep(_ step: CascadeStep) -> Bool {
        if step.isInternalHousekeepingStep { return false }
        if step.isErrorMessageStep {
            let presentation = step.resolveErrorPresentation()
            let errText = (presentation.headline ?? presentation.shortReason ?? presentation.detail ?? step.errorMessage?.message ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return !errText.isEmpty
        }
        switch step.type {
        case .userInput:
            let hasText = !(step.userInput ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            return hasText || !step.userInputItems.isEmpty || !step.attachedMedia.isEmpty || !step.attachedMentions.isEmpty
        case .plannerResponse, .notifyUser:
            let hasResponse = !(step.plannerResponse?.response ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .isEmpty
            return hasResponse
        case .generateImage, .readUrlContent, .browserSubagent:
            let hasResponse = !(step.plannerResponse?.response ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .isEmpty
            return hasResponse
        default:
            if let resp = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines),
               !resp.isEmpty {
                return true
            }
            return false
        }
    }

    /// True if `step` is a readable assistant/agent reply (planner response or notify_user with non-empty prose).
    public static func isAgentReplyBodyStep(_ step: CascadeStep) -> Bool {
        guard !step.isInternalHousekeepingStep else { return false }
        switch step.type {
        case .plannerResponse, .notifyUser:
            return !(step.plannerResponse?.response ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .isEmpty
        default:
            return false
        }
    }

    /// True if `displayItem` holds readable body text (not solely a `Worked for` / `Working` group of tool steps). A line
    /// that `TurnFoldPolicy` folded a note into holds the note's text: rebuilding the projection would not add any.
    public static func displayItemHasReadableBody(_ item: CascadeDisplayItem) -> Bool {
        switch item {
        case .single(let step):
            return hasReadableBodyStep(step)
        case .evidenceGroup(_, _, let metadata):
            return metadata.segments.contains {
                if case .note(let note) = $0 { return hasReadableBodyStep(note) }
                return false
            }
        }
    }

    /// Evaluates full separated completeness predicates from confirmed steps & projected display items.
    public static func evaluate(
        steps: [CascadeStep],
        displayItems: [CascadeDisplayItem]? = nil,
        nonAdjacentRangeCacheSteps: [CascadeStep] = [],
        knownTotalStepCount: Int = 0,
        isRemoteSyncSettled: Bool = false,
        pendingOptimisticStepIndices: Set<Int> = [],
        subagentWaitingSteps: [CascadeStep] = []
    ) -> CascadeTimelineCompleteness {
        let canonical = CascadeStep.canonicalizeSteps(steps)
        let resolvedDisplayItems = displayItems ?? CascadeDisplayItem.buildDisplayItems(from: canonical)
        let hasAnyRow = !resolvedDisplayItems.isEmpty
        let latestReadableStep = canonical.last(where: { hasReadableBodyStep($0) })
        let hasReadableBody = resolvedDisplayItems.contains(where: { displayItemHasReadableBody($0) })
            || latestReadableStep != nil

        let turnSlice: ArraySlice<CascadeStep> = {
            if let lastUserPos = canonical.lastIndex(where: { $0.type == .userInput }) {
                return canonical[(lastUserPos + 1)...]
            }
            return canonical[...]
        }()
        let hasCurrentTurnReply = turnSlice.contains(where: { isAgentReplyBodyStep($0) })
        let hasTerminalOutcome = CascadeStep.hasTerminalTurnOutcome(in: canonical)
        let activeMainWaiting = !CascadeStep.activeMainWaitingSteps(
            in: canonical,
            ignoringStepIndices: pendingOptimisticStepIndices
        ).isEmpty
        let hasPendingInteraction = activeMainWaiting || subagentWaitingSteps.contains(where: \.isWaitingForUser)

        let extent = CascadeStep.coveredStepExtent(in: canonical)
        let hasActiveTrailing = CascadeStep.hasActiveTrailingStep(in: canonical)
        let isCaughtUp = isRemoteSyncSettled
            && !hasActiveTrailing
            && (knownTotalStepCount <= 0 || extent >= knownTotalStepCount)

        let isProcessOnly = hasAnyRow && !hasCurrentTurnReply && !hasReadableBody
            || (hasAnyRow && !hasCurrentTurnReply && turnSlice.contains(where: \.hasRenderableChatContent))

        let coveredIntervals = CascadeStep.coveredStepIntervals(in: canonical + nonAdjacentRangeCacheSteps)
        let missingGaps = StepHistoryMergePolicy.computeMissingGaps(coveredIntervals: coveredIntervals)

        return CascadeTimelineCompleteness(
            hasAnyDisplayRow: hasAnyRow,
            hasReadableBody: hasReadableBody,
            hasCurrentTurnAgentReply: hasCurrentTurnReply,
            hasTerminalOutcome: hasTerminalOutcome,
            hasPendingInteraction: hasPendingInteraction,
            isRemoteCaughtUp: isCaughtUp,
            isProcessOnly: isProcessOnly,
            lastConfirmedStepIndex: canonical.last?.stepIndex,
            latestReadableBodyStepIndex: latestReadableStep?.stepIndex,
            coveredIntervals: coveredIntervals,
            missingGaps: missingGaps
        )
    }
}

/// Ordered 5-step body recovery decision (P0-4).
/// Strictly avoids unnecessary network loops and never fakes replies or infinite spinners.
public enum ChatBodyRecoveryAction: Sendable, Equatable {
    /// Step 1: Confirmed data has readable body, but display items are missing it -> rebuild locally without network.
    case rebuildProjectionLocally
    /// Step 2: Display items have readable body, but viewport scrolled away -> check window/anchor & keep return-to-latest.
    case adjustViewportOrKeepReturnToLatest(latestBodyStepIndex: Int)
    /// Step 3: Memory missing body, but same-identity/same-generation valid cache has it -> restore locally without network.
    case restoreFromValidCache
    /// Step 4: Completed conversation with concrete evidence of missing tail -> single bounded tail verification (revision-deduped).
    case boundedTailVerification(startIndex: Int, endIndexExclusive: Int, dedupKey: String)
    /// Step 5: Legitimately process-only, pending approval, empty, failed, or actively streaming -> show real state without network loop.
    case showRealStateWithoutNetwork(reason: String)
}

public enum ChatBodyRecoveryPlanner {
    public static func evaluate(
        cascadeId: String,
        confirmedSteps: [CascadeStep],
        displayItems: [CascadeDisplayItem],
        hasReadableBodyInViewport: Bool,
        hasValidSameIdentityCacheWithBody: Bool,
        summaryStatus: CortexStepStatus?,
        knownTotalStepCount: Int,
        contentRevision: UInt64,
        verifiedTailDedupKeys: Set<String>,
        isActivelyStreaming: Bool,
        hasPendingInteraction: Bool,
        hasFailedSend: Bool,
        isRemoteSyncSettled: Bool
    ) -> ChatBodyRecoveryAction {
        let confirmedHasReadableBody = confirmedSteps.contains(where: { CascadeTimelineCompleteness.hasReadableBodyStep($0) })
        let displayHasReadableBody = displayItems.contains(where: { CascadeTimelineCompleteness.displayItemHasReadableBody($0) })

        // 1. Confirmed data has readable body, but display items missing it -> local projection rebuild (NO network).
        if confirmedHasReadableBody && !displayHasReadableBody {
            return .rebuildProjectionLocally
        }

        // 2. Display items have readable body, but viewport scrolled away -> anchor/window check (NO network).
        if displayHasReadableBody && !hasReadableBodyInViewport {
            let latestBodyIdx = confirmedSteps.last(where: { CascadeTimelineCompleteness.hasReadableBodyStep($0) })?.stepIndex
                ?? (confirmedSteps.last?.stepIndex ?? 0)
            return .adjustViewportOrKeepReturnToLatest(latestBodyStepIndex: latestBodyIdx)
        }

        // 3. Memory missing body, valid same-identity/generation cache has it -> restore locally (NO network).
        if !confirmedHasReadableBody && hasValidSameIdentityCacheWithBody {
            return .restoreFromValidCache
        }

        // If already displaying readable body in viewport, no recovery needed.
        if displayHasReadableBody && hasReadableBodyInViewport {
            return .showRealStateWithoutNetwork(reason: "body_already_visible")
        }

        // 5a. Actively streaming, pending approval, or failed send -> show real state, never loop.
        if isActivelyStreaming {
            return .showRealStateWithoutNetwork(reason: "actively_streaming")
        }
        if hasPendingInteraction {
            return .showRealStateWithoutNetwork(reason: "pending_interaction")
        }
        if hasFailedSend {
            return .showRealStateWithoutNetwork(reason: "failed_send")
        }

        // 4. Completed with concrete evidence of missing tail -> bounded single-range verification (revision-deduped!).
        let isCompletedSummary = summaryStatus == .done || summaryStatus == .unspecified
        let coveredExtent = CascadeStep.coveredStepExtent(in: confirmedSteps)
        let hasMissingTailEvidence = (knownTotalStepCount > coveredExtent)
            || (isCompletedSummary && CascadeStep.hasUnansweredLatestUserTurn(in: confirmedSteps) && !isRemoteSyncSettled)

        if isCompletedSummary && hasMissingTailEvidence {
            let dedupKey = "\(cascadeId)|rev:\(contentRevision)|total:\(knownTotalStepCount)|ext:\(coveredExtent)"
            if !verifiedTailDedupKeys.contains(dedupKey) {
                let targetEnd = knownTotalStepCount > coveredExtent
                    ? knownTotalStepCount
                    : (coveredExtent + 20)
                let startIdx = max(0, targetEnd - 20)
                return .boundedTailVerification(
                    startIndex: startIdx,
                    endIndexExclusive: targetEnd,
                    dedupKey: dedupKey
                )
            }
            return .showRealStateWithoutNetwork(reason: "bounded_tail_already_verified_for_revision")
        }

        // 5b. Legitimately process-only or genuinely empty settled conversation -> show real state without network loop.
        if !displayItems.isEmpty {
            return .showRealStateWithoutNetwork(reason: "legitimate_process_only")
        }
        return .showRealStateWithoutNetwork(reason: "legitimate_empty")
    }
}

/// Snapshot of real visibility metrics for a single conversation open lifecycle.
/// Mirrors KMP `ChatOpenTimelineSnapshot` (`dev.antigravity.shared.domain`).
public struct ChatOpenTimelineSnapshot: Sendable, Equatable {
    public let conversationTag: String
    public let firstRowVisibleMs: Int64?
    public let firstReadableBodyVisibleMs: Int64?
    public let latestReplyVisibleMs: Int64?
    public let remoteConfirmedCaughtUpMs: Int64?
    public let terminalOutcomeVisibleMs: Int64?
    public let processOnlyDurationMs: Int64?
    public let unobservedMilestones: [String]
    public let wasLeftBeforeCompletion: Bool

    public init(
        conversationTag: String,
        firstRowVisibleMs: Int64?,
        firstReadableBodyVisibleMs: Int64?,
        latestReplyVisibleMs: Int64?,
        remoteConfirmedCaughtUpMs: Int64?,
        terminalOutcomeVisibleMs: Int64?,
        processOnlyDurationMs: Int64?,
        unobservedMilestones: [String],
        wasLeftBeforeCompletion: Bool
    ) {
        self.conversationTag = conversationTag
        self.firstRowVisibleMs = firstRowVisibleMs
        self.firstReadableBodyVisibleMs = firstReadableBodyVisibleMs
        self.latestReplyVisibleMs = latestReplyVisibleMs
        self.remoteConfirmedCaughtUpMs = remoteConfirmedCaughtUpMs
        self.terminalOutcomeVisibleMs = terminalOutcomeVisibleMs
        self.processOnlyDurationMs = processOnlyDurationMs
        self.unobservedMilestones = unobservedMilestones
        self.wasLeftBeforeCompletion = wasLeftBeforeCompletion
    }
}

/// Pure Swift 6 tracker mirroring KMP `ChatOpenTimeline` extended metrics.
/// Does NOT terminate at process-group `"visible"`; records unobserved milestones on `"leave"` instead of `0ms`.
@MainActor
public final class ChatOpenVisibilityTracker {
    private struct Entry {
        let cascadeId: String
        let tag: String
        let startMs: Int64
        var stages: [String: Int64] = [:]
        var leftAtMs: Int64? = nil
    }

    private static let trackedMilestones: [String] = [
        "firstRowVisible",
        "firstReadableBodyVisible",
        "latestReplyVisible",
        "remoteConfirmedCaughtUp"
    ]

    private let clockMs: @Sendable () -> Int64
    private var entries: [Entry] = []

    public init(clockMs: @escaping @Sendable () -> Int64 = OperationDeadlineBudget.defaultMonotonicClockMs) {
        self.clockMs = clockMs
    }

    public func recordStage(cascadeId: String, stage: String) {
        guard !cascadeId.isEmpty else { return }
        let now = clockMs()
        if stage == "select" {
            // Auto-mark previous active entry as left if still open.
            if var last = entries.last, last.cascadeId != cascadeId, last.leftAtMs == nil {
                last.leftAtMs = now
                entries[entries.count - 1] = last
            }
            let entry = Entry(
                cascadeId: cascadeId,
                tag: StepHistoryMergePolicy.anonymizeConversationTag(cascadeId),
                startMs: now
            )
            entries.append(entry)
            if entries.count > 8 {
                entries.removeFirst(entries.count - 8)
            }
            return
        }

        guard let idx = entries.indices.last, entries[idx].cascadeId == cascadeId else { return }
        if entries[idx].leftAtMs != nil { return }

        if stage == "leave" {
            entries[idx].leftAtMs = now
            return
        }

        let elapsed = max(0, now - entries[idx].startMs)
        if stage == "visible" {
            // Keep legacy `"visible"` AND alias `"firstRowVisible"` WITHOUT closing the timeline!
            if entries[idx].stages["visible"] == nil {
                entries[idx].stages["visible"] = elapsed
            }
            if entries[idx].stages["firstRowVisible"] == nil {
                entries[idx].stages["firstRowVisible"] = elapsed
            }
            return
        }

        if entries[idx].stages[stage] == nil {
            entries[idx].stages[stage] = elapsed
        }
        if stage == "firstReadableBodyVisible" || stage == "latestReplyVisible" {
            if entries[idx].stages["firstRowVisible"] == nil {
                entries[idx].stages["firstRowVisible"] = elapsed
            }
            if entries[idx].stages["visible"] == nil {
                entries[idx].stages["visible"] = elapsed
            }
        }
        if stage == "latestReplyVisible", entries[idx].stages["firstReadableBodyVisible"] == nil {
            entries[idx].stages["firstReadableBodyVisible"] = elapsed
        }
    }

    public func snapshots() -> [ChatOpenTimelineSnapshot] {
        entries.reversed().map { entry in
            let firstRow = entry.stages["firstRowVisible"]
            let firstBody = entry.stages["firstReadableBodyVisible"]
            let latestReply = entry.stages["latestReplyVisible"]
            let caughtUp = entry.stages["remoteConfirmedCaughtUp"]
            let terminal = entry.stages["terminalOutcomeVisible"]

            let processOnlyDuration: Int64? = {
                guard let firstRow else { return nil }
                if let firstBody {
                    return max(0, firstBody - firstRow)
                }
                if let leftAt = entry.leftAtMs {
                    return max(0, max(0, leftAt - entry.startMs) - firstRow)
                }
                return nil
            }()

            let unobserved = Self.trackedMilestones.filter { entry.stages[$0] == nil }
            let isSettledProcessOnlyCompletion = (firstRow != nil && terminal != nil && caughtUp != nil)
            let leftBeforeCompletion = entry.leftAtMs != nil
                && !unobserved.isEmpty
                && !isSettledProcessOnlyCompletion

            return ChatOpenTimelineSnapshot(
                conversationTag: entry.tag,
                firstRowVisibleMs: firstRow,
                firstReadableBodyVisibleMs: firstBody,
                latestReplyVisibleMs: latestReply,
                remoteConfirmedCaughtUpMs: caughtUp,
                terminalOutcomeVisibleMs: terminal,
                processOnlyDurationMs: processOnlyDuration,
                unobservedMilestones: unobserved,
                wasLeftBeforeCompletion: leftBeforeCompletion
            )
        }
    }

    public func latestSnapshot(for cascadeId: String) -> ChatOpenTimelineSnapshot? {
        let tag = StepHistoryMergePolicy.anonymizeConversationTag(cascadeId)
        return snapshots().first(where: { $0.conversationTag == tag })
    }
}
