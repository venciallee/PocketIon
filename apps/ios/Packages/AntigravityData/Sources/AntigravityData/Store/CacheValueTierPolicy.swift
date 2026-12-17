import Foundation

/// Explicit IM-grade message send delivery lifecycle state (Swift parity with KMP `SendDeliveryState`).
public enum SendDeliveryState: String, Codable, Sendable, Equatable {
    case pending = "PENDING"
    case sending = "SENDING"
    case accepted = "ACCEPTED"
    case unknownPendingReconciliation = "UNKNOWN_PENDING_RECONCILIATION"
    case failed = "FAILED"

    public static func fromWireValue(_ raw: String?) -> SendDeliveryState {
        guard let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return .failed
        }
        return SendDeliveryState.allCases.first { $0.rawValue.caseInsensitiveCompare(trimmed) == .orderedSame } ?? .failed
    }
}

extension SendDeliveryState: CaseIterable {}

/// Business-value cache protection tiers (highest protection first).
/// Pure Swift 6 parity with KMP `CacheValueTier`.
public enum CacheValueTier: Int, Codable, Sendable, Equatable, Comparable {
    /// Pending sends, pending confirmations, failed sends & required attachment refs — independent durable storage, never evicted.
    case pinnedDurable = 0
    /// Currently visible conversation or Waiting / Pending Approval.
    case tierS = 1
    /// Running agents, Completed+Unread, Failed+Unread — never demoted purely by time.
    case tierA = 2
    /// Recently user-opened or pinned conversations.
    case tierB = 3
    /// Normal read history — older distant pages trimmed/evicted first.
    case tierC = 4
    /// Unopened background preloads or long-untouched read history.
    case tierD = 5
    /// Archived (without conflicting active/unread/outbox protection) or invalidated entries — evicted first.
    case tierE = 6

    public var priorityRank: Int { rawValue }

    public var label: String {
        switch self {
        case .pinnedDurable: return "durable-outbox"
        case .tierS: return "S-visible-waiting"
        case .tierA: return "A-running-unread"
        case .tierB: return "B-recent-pinned"
        case .tierC: return "C-read"
        case .tierD: return "D-preload-stale"
        case .tierE: return "E-archived-invalidated"
        }
    }

    public static func < (lhs: CacheValueTier, rhs: CacheValueTier) -> Bool {
        lhs.rawValue < rhs.rawValue
    }
}

/// Device memory pressure severity mapped from iOS memory warnings.
public enum MemoryPressureLevel: Int, Codable, Sendable, Equatable {
    case normal = 0
    case moderate = 1
    case critical = 2

    public static func fromCode(_ code: Int) -> MemoryPressureLevel {
        if code >= 2 { return .critical }
        if code == 1 { return .moderate }
        return .normal
    }
}

/// Separated in-memory byte footprint breakdown (never confusing compressed wire payload sizes with decoded RAM).
public struct CacheMemoryFootprint: Sendable, Equatable {
    public var stepsObjectBytes: Int64
    public var mediaEmbedBytes: Int64
    public var renderedMarkdownBytes: Int64

    public init(
        stepsObjectBytes: Int64 = 0,
        mediaEmbedBytes: Int64 = 0,
        renderedMarkdownBytes: Int64 = 0
    ) {
        self.stepsObjectBytes = stepsObjectBytes
        self.mediaEmbedBytes = mediaEmbedBytes
        self.renderedMarkdownBytes = renderedMarkdownBytes
    }

    public var totalEstimatedBytes: Int64 {
        max(0, stepsObjectBytes) + max(0, mediaEmbedBytes) + max(0, renderedMarkdownBytes)
    }

    public static func + (lhs: CacheMemoryFootprint, rhs: CacheMemoryFootprint) -> CacheMemoryFootprint {
        CacheMemoryFootprint(
            stepsObjectBytes: lhs.stepsObjectBytes + rhs.stepsObjectBytes,
            mediaEmbedBytes: lhs.mediaEmbedBytes + rhs.mediaEmbedBytes,
            renderedMarkdownBytes: lhs.renderedMarkdownBytes + rhs.renderedMarkdownBytes
        )
    }
}

/// Snapshot of signals used to assign a conversation's `CacheValueTier`.
public struct ConversationCacheSignals: Sendable, Equatable {
    public var cascadeId: String
    public var isActiveVisible: Bool
    public var isWaitingApproval: Bool
    public var isRunning: Bool
    public var isCompletedUnread: Bool
    public var isFailedUnread: Bool
    public var isPinned: Bool
    public var isArchived: Bool
    public var hasPendingOutboxOrFailed: Bool
    public var isPreloadOnly: Bool
    public var lastRealUserAccessEpochMs: Int64
    public var userVisitCount: Int
    public var stepCount: Int
    public var estimatedMemoryBytes: Int64
    public var isOriginHostOffline: Bool
    public var isInvalidated: Bool
    public var stepsObjectBytes: Int64
    public var mediaEmbedBytes: Int64
    public var renderedMarkdownBytes: Int64
    public var accountScopeKey: String
    public var hostScopeKey: String

    public init(
        cascadeId: String,
        isActiveVisible: Bool = false,
        isWaitingApproval: Bool = false,
        isRunning: Bool = false,
        isCompletedUnread: Bool = false,
        isFailedUnread: Bool = false,
        isPinned: Bool = false,
        isArchived: Bool = false,
        hasPendingOutboxOrFailed: Bool = false,
        isPreloadOnly: Bool = false,
        lastRealUserAccessEpochMs: Int64 = 0,
        userVisitCount: Int = 0,
        stepCount: Int = 0,
        estimatedMemoryBytes: Int64 = 0,
        isOriginHostOffline: Bool = false,
        isInvalidated: Bool = false,
        stepsObjectBytes: Int64 = 0,
        mediaEmbedBytes: Int64 = 0,
        renderedMarkdownBytes: Int64 = 0,
        accountScopeKey: String = "",
        hostScopeKey: String = ""
    ) {
        self.cascadeId = cascadeId
        self.isActiveVisible = isActiveVisible
        self.isWaitingApproval = isWaitingApproval
        self.isRunning = isRunning
        self.isCompletedUnread = isCompletedUnread
        self.isFailedUnread = isFailedUnread
        self.isPinned = isPinned
        self.isArchived = isArchived
        self.hasPendingOutboxOrFailed = hasPendingOutboxOrFailed
        self.isPreloadOnly = isPreloadOnly
        self.lastRealUserAccessEpochMs = lastRealUserAccessEpochMs
        self.userVisitCount = userVisitCount
        self.stepCount = stepCount
        self.estimatedMemoryBytes = estimatedMemoryBytes
        self.isOriginHostOffline = isOriginHostOffline
        self.isInvalidated = isInvalidated
        self.stepsObjectBytes = stepsObjectBytes
        self.mediaEmbedBytes = mediaEmbedBytes
        self.renderedMarkdownBytes = renderedMarkdownBytes
        self.accountScopeKey = accountScopeKey
        self.hostScopeKey = hostScopeKey
    }

    public var effectiveMemoryBytes: Int64 {
        if estimatedMemoryBytes > 0 { return estimatedMemoryBytes }
        return max(0, stepsObjectBytes) + max(0, mediaEmbedBytes) + max(0, renderedMarkdownBytes)
    }
}

/// Per-pressure-level cache budgets.
public struct CacheBudgetConfig: Sendable, Equatable {
    public var maxConversations: Int
    public var maxTotalEstimatedBytes: Int64
    public var maxSingleSessionBytes: Int64
    public var readSessionTrimSteps: Int
    public var protectedSessionTrimSteps: Int

    public init(
        maxConversations: Int,
        maxTotalEstimatedBytes: Int64,
        maxSingleSessionBytes: Int64,
        readSessionTrimSteps: Int,
        protectedSessionTrimSteps: Int
    ) {
        self.maxConversations = maxConversations
        self.maxTotalEstimatedBytes = maxTotalEstimatedBytes
        self.maxSingleSessionBytes = maxSingleSessionBytes
        self.readSessionTrimSteps = readSessionTrimSteps
        self.protectedSessionTrimSteps = protectedSessionTrimSteps
    }

    public static let normal = CacheBudgetConfig(
        maxConversations: 48,
        maxTotalEstimatedBytes: 24 * 1024 * 1024,
        maxSingleSessionBytes: 6 * 1024 * 1024,
        readSessionTrimSteps: 50,
        protectedSessionTrimSteps: 80
    )

    public static let moderate = CacheBudgetConfig(
        maxConversations: 24,
        maxTotalEstimatedBytes: 10 * 1024 * 1024,
        maxSingleSessionBytes: 3 * 1024 * 1024,
        readSessionTrimSteps: 20,
        protectedSessionTrimSteps: 50
    )

    public static let critical = CacheBudgetConfig(
        maxConversations: 12,
        maxTotalEstimatedBytes: 4 * 1024 * 1024,
        maxSingleSessionBytes: 1 * 1024 * 1024,
        readSessionTrimSteps: 8,
        protectedSessionTrimSteps: 20
    )

    public static func forPressure(_ level: MemoryPressureLevel) -> CacheBudgetConfig {
        switch level {
        case .normal: return .normal
        case .moderate: return .moderate
        case .critical: return .critical
        }
    }
}

/// Eviction and progressive page-trimming actions produced by `CacheValueTierPolicy.planEviction`.
public struct CacheEvictionPlan: Sendable, Equatable {
    public var cascadeIdsToEvict: [String]
    public var cascadeStepTrimTargets: [String: Int]
    public var evictionReasonsByCascadeId: [String: String]
    public var dropOffscreenRenderedCaches: Bool
    public var cascadeIdsToPersistBeforeTrimOrEvict: [String]
    public var evictionStagesApplied: [String]

    public init(
        cascadeIdsToEvict: [String] = [],
        cascadeStepTrimTargets: [String: Int] = [:],
        evictionReasonsByCascadeId: [String: String] = [:],
        dropOffscreenRenderedCaches: Bool = false,
        cascadeIdsToPersistBeforeTrimOrEvict: [String] = [],
        evictionStagesApplied: [String] = []
    ) {
        self.cascadeIdsToEvict = cascadeIdsToEvict
        self.cascadeStepTrimTargets = cascadeStepTrimTargets
        self.evictionReasonsByCascadeId = evictionReasonsByCascadeId
        self.dropOffscreenRenderedCaches = dropOffscreenRenderedCaches
        self.cascadeIdsToPersistBeforeTrimOrEvict = cascadeIdsToPersistBeforeTrimOrEvict
        self.evictionStagesApplied = evictionStagesApplied
    }
}

/// Pure, deterministic value-tiered cache policy & tail-index sync helpers (Swift 6 parity with KMP).
public enum CacheValueTierPolicy {
    public static let defaultRecentAccessWindowMs: Int64 = 30 * 60 * 1_000
    public static let defaultLongUntouchedWindowMs: Int64 = 24 * 3600 * 1_000

    public static func refetchCostWeight(_ signals: ConversationCacheSignals) -> Int {
        if signals.hasPendingOutboxOrFailed { return 4 }
        if signals.isOriginHostOffline && (signals.isCompletedUnread || signals.isFailedUnread || signals.isWaitingApproval) {
            return 3
        }
        if signals.isOriginHostOffline && (signals.isRunning || signals.isPinned || signals.lastRealUserAccessEpochMs > 0) {
            return 2
        }
        if signals.isCompletedUnread || signals.isFailedUnread || signals.isWaitingApproval || signals.isRunning {
            return 1
        }
        return 0
    }

    public static func resolveTier(
        _ signals: ConversationCacheSignals,
        nowEpochMs: Int64,
        recentAccessWindowMs: Int64 = defaultRecentAccessWindowMs,
        longUntouchedWindowMs: Int64 = defaultLongUntouchedWindowMs
    ) -> CacheValueTier {
        if signals.isInvalidated { return .tierE }
        if signals.hasPendingOutboxOrFailed { return .pinnedDurable }
        if signals.isActiveVisible || signals.isWaitingApproval { return .tierS }
        if signals.isRunning || signals.isCompletedUnread || signals.isFailedUnread { return .tierA }
        if signals.isArchived { return .tierE }
        if signals.isPreloadOnly && signals.lastRealUserAccessEpochMs <= 0 { return .tierD }
        if signals.isPinned { return .tierB }
        if signals.lastRealUserAccessEpochMs > 0 {
            let ageMs = nowEpochMs - signals.lastRealUserAccessEpochMs
            if ageMs >= 0 && ageMs <= recentAccessWindowMs {
                return .tierB
            }
            if longUntouchedWindowMs > 0 && ageMs > longUntouchedWindowMs {
                return .tierD
            }
            return .tierC
        }
        return .tierD
    }

    public static func estimateMemoryFootprint(
        steps: [CascadeStep],
        renderedMarkdownBytes: Int64 = 0
    ) -> CacheMemoryFootprint {
        guard !steps.isEmpty else {
            return CacheMemoryFootprint(
                stepsObjectBytes: 0,
                mediaEmbedBytes: 0,
                renderedMarkdownBytes: max(0, renderedMarkdownBytes)
            )
        }
        var stepObjBytes: Int64 = 256
        var mediaBytes: Int64 = 0
        for step in steps {
            stepObjBytes += 512
            if let input = step.userInput {
                stepObjBytes += Int64(input.utf16.count) * 2
            }
            if let pr = step.plannerResponse {
                stepObjBytes += Int64(pr.response.utf16.count) * 2
                if let thinking = pr.thinking {
                    stepObjBytes += Int64(thinking.utf16.count) * 2
                }
            }
            if let cmd = step.runCommand {
                stepObjBytes += Int64(cmd.commandLine.utf16.count) * 2
                if let out = cmd.outputPreview {
                    stepObjBytes += Int64(out.utf16.count) * 2
                }
            }
            if let ca = step.codeAction {
                if let content = ca.fileContent {
                    stepObjBytes += Int64(content.utf16.count) * 2
                }
                for line in ca.diffPreviewLines {
                    stepObjBytes += Int64(line.utf16.count) * 2 + 40
                }
            }
            if let fb = step.fallbackSummary {
                stepObjBytes += Int64(fb.utf16.count) * 2
            }
            for media in step.attachedMedia {
                let inlineLen = Int64(media.inlineBase64Data?.utf16.count ?? 0)
                let thumbLen = Int64(media.thumbnailBase64Data?.utf16.count ?? 0)
                let isImage = media.mimeType.lowercased().hasPrefix("image/")
                let inlineRam: Int64
                if inlineLen > 0 {
                    let decodedPayload = (inlineLen * 3) / 4
                    inlineRam = isImage ? max(inlineLen * 2, decodedPayload * 4) : inlineLen * 2
                } else if isImage && !(media.uri ?? "").isEmpty {
                    inlineRam = 32 * 1024
                } else {
                    inlineRam = 0
                }
                mediaBytes += inlineRam + thumbLen * 2 + 256
            }
        }
        return CacheMemoryFootprint(
            stepsObjectBytes: stepObjBytes,
            mediaEmbedBytes: mediaBytes,
            renderedMarkdownBytes: max(0, renderedMarkdownBytes)
        )
    }

    public static func estimateRenderedMarkdownBytes(steps: [CascadeStep]) -> Int64 {
        guard !steps.isEmpty else { return 0 }
        var total: Int64 = 0
        for step in steps {
            if let pr = step.plannerResponse {
                if !pr.response.isEmpty {
                    total += 256 + Int64(pr.response.utf16.count) * 3
                }
                if let thinking = pr.thinking, !thinking.isEmpty {
                    total += 128 + Int64(thinking.utf16.count) * 2
                }
            }
            if let ca = step.codeAction, !ca.diffPreviewLines.isEmpty {
                total += 128
                for line in ca.diffPreviewLines {
                    total += Int64(line.utf16.count) * 2 + 32
                }
            }
        }
        return total
    }

    public static func estimateStepsMemoryBytes(_ steps: [CascadeStep]) -> Int64 {
        estimateMemoryFootprint(steps: steps).totalEstimatedBytes
    }

    public static func trimStepsPreservingCore(_ steps: [CascadeStep], maxSteps: Int) -> [CascadeStep] {
        let safeMax = max(4, maxSteps)
        guard steps.count > safeMax else { return steps }
        var mustKeep: [Int: CascadeStep] = [:]
        for step in steps {
            if step.isQueuedInOutbox ||
                step.status == .waiting ||
                step.status == .blocked ||
                step.status == .inProgress ||
                step.status == .pending {
                mustKeep[step.stepIndex] = step
            }
        }
        if let lastUser = steps.last(where: { $0.type == .userInput }) {
            mustKeep[lastUser.stepIndex] = lastUser
        }
        if let lastReply = steps.last(where: { $0.type == .plannerResponse || $0.type == .notifyUser }) {
            mustKeep[lastReply.stepIndex] = lastReply
        }
        let tailCount = max(2, safeMax - mustKeep.count)
        for step in steps.suffix(tailCount) {
            mustKeep[step.stepIndex] = step
        }
        return mustKeep.values.sorted { $0.stepIndex < $1.stepIndex }
    }

    public static func planEviction(
        entries: [ConversationCacheSignals],
        budget: CacheBudgetConfig,
        nowEpochMs: Int64
    ) -> CacheEvictionPlan {
        guard !entries.isEmpty else { return CacheEvictionPlan() }
        var tierById: [String: CacheValueTier] = Dictionary(minimumCapacity: entries.count)
        for entry in entries {
            tierById[entry.cascadeId] = resolveTier(entry, nowEpochMs: nowEpochMs)
        }

        var toEvict: [String] = []
        var trimTargets: [String: Int] = [:]
        var reasons: [String: String] = [:]
        var persistOrder: [String] = []
        var persistSet: Set<String> = []
        var stagesApplied: [String] = []
        var dropOffscreenRendered = false

        func markPersist(_ cid: String) {
            if persistSet.insert(cid).inserted {
                persistOrder.append(cid)
            }
        }

        var remainingCount = entries.count
        var remainingBytes: Int64 = entries.reduce(0) { $0 + $1.effectiveMemoryBytes }

        func effectiveRemainingBytesFor(_ entry: ConversationCacheSignals) -> Int64 {
            let base = entry.effectiveMemoryBytes
            let renderDeduction: Int64 = (dropOffscreenRendered && !entry.isActiveVisible)
                ? min(base, max(0, entry.renderedMarkdownBytes))
                : 0
            let afterRender = max(0, base - renderDeduction)
            if let cap = trimTargets[entry.cascadeId], entry.stepCount > 0, cap < entry.stepCount {
                return (afterRender * Int64(cap)) / Int64(entry.stepCount)
            }
            return afterRender
        }

        // Step 0: Evict invalidated entries unconditionally first.
        let invalidated = entries.filter { $0.isInvalidated }.sorted { $0.cascadeId < $1.cascadeId }
        if !invalidated.isEmpty {
            stagesApplied.append("invalidated")
            for entry in invalidated {
                toEvict.append(entry.cascadeId)
                reasons[entry.cascadeId] = "evict_invalidated"
                remainingCount -= 1
                remainingBytes = max(0, remainingBytes - entry.effectiveMemoryBytes)
            }
        }

        // Step 1: Trim any oversized single non-durable session first.
        for entry in entries where reasons[entry.cascadeId] == nil {
            let tier = tierById[entry.cascadeId] ?? .tierD
            if tier == .pinnedDurable { continue }
            let entryBytes = entry.effectiveMemoryBytes
            if entryBytes > budget.maxSingleSessionBytes && entry.stepCount > budget.readSessionTrimSteps {
                let targetSteps = (tier.priorityRank <= CacheValueTier.tierA.priorityRank)
                    ? budget.protectedSessionTrimSteps
                    : budget.readSessionTrimSteps
                if entry.stepCount > targetSteps {
                    trimTargets[entry.cascadeId] = targetSteps
                    if tier.priorityRank <= CacheValueTier.tierA.priorityRank {
                        markPersist(entry.cascadeId)
                    }
                    let reclaimed = (entryBytes * Int64(entry.stepCount - targetSteps)) / Int64(entry.stepCount)
                    remainingBytes = max(0, remainingBytes - reclaimed)
                }
            }
        }

        // Step 2: Evict unhit preloads first when over count or byte budget.
        let unhitPreloads = entries
            .filter { entry in
                guard reasons[entry.cascadeId] == nil else { return false }
                let tier = tierById[entry.cascadeId] ?? .tierD
                return tier == .tierD && entry.isPreloadOnly && entry.lastRealUserAccessEpochMs <= 0
            }
            .sorted { lhs, rhs in
                let lw = refetchCostWeight(lhs)
                let rw = refetchCostWeight(rhs)
                if lw != rw { return lw < rw }
                if lhs.effectiveMemoryBytes != rhs.effectiveMemoryBytes {
                    return lhs.effectiveMemoryBytes > rhs.effectiveMemoryBytes
                }
                return lhs.cascadeId < rhs.cascadeId
            }
        if !unhitPreloads.isEmpty &&
            (remainingCount > budget.maxConversations || remainingBytes > budget.maxTotalEstimatedBytes) {
            var evictedAny = false
            for candidate in unhitPreloads {
                if remainingCount <= budget.maxConversations && remainingBytes <= budget.maxTotalEstimatedBytes {
                    break
                }
                let bytesNow = effectiveRemainingBytesFor(candidate)
                toEvict.append(candidate.cascadeId)
                trimTargets.removeValue(forKey: candidate.cascadeId)
                reasons[candidate.cascadeId] = "evict_unhit_preload"
                remainingCount -= 1
                remainingBytes = max(0, remainingBytes - bytesNow)
                evictedAny = true
            }
            if evictedAny { stagesApplied.append("unhit_preloads") }
        }

        // Step 3: Drop offscreen rebuildable renders under byte pressure.
        // Scale per-entry render bytes by `(trimTargets[id] / stepCount)` when Step 1 already trimmed
        // an oversized session so render bytes reclaimed in Step 1 are never double-counted.
        if remainingBytes > budget.maxTotalEstimatedBytes {
            let reclaimableRenderBytes: Int64 = entries.reduce(0) { acc, entry in
                guard reasons[entry.cascadeId] == nil, !entry.isActiveVisible else { return acc }
                let rawRender = min(entry.effectiveMemoryBytes, max(0, entry.renderedMarkdownBytes))
                if let trimmedCap = trimTargets[entry.cascadeId], entry.stepCount > 0, trimmedCap < entry.stepCount {
                    return acc + (rawRender * Int64(trimmedCap)) / Int64(entry.stepCount)
                }
                return acc + rawRender
            }
            if reclaimableRenderBytes > 0 {
                dropOffscreenRendered = true
                remainingBytes = max(0, remainingBytes - reclaimableRenderBytes)
                stagesApplied.append("offscreen_renders")
            }
        }

        // Step 4: Under byte pressure within conversation cap, trim ordinary read (TIER_C) older pages first.
        if remainingBytes > budget.maxTotalEstimatedBytes && remainingCount <= budget.maxConversations {
            let readCandidates = entries
                .filter { entry in
                    reasons[entry.cascadeId] == nil &&
                        tierById[entry.cascadeId] == .tierC &&
                        entry.stepCount > 0
                }
                .sorted { lhs, rhs in
                    let lw = refetchCostWeight(lhs)
                    let rw = refetchCostWeight(rhs)
                    if lw != rw { return lw < rw }
                    if lhs.lastRealUserAccessEpochMs != rhs.lastRealUserAccessEpochMs {
                        return lhs.lastRealUserAccessEpochMs < rhs.lastRealUserAccessEpochMs
                    }
                    if lhs.effectiveMemoryBytes != rhs.effectiveMemoryBytes {
                        return lhs.effectiveMemoryBytes > rhs.effectiveMemoryBytes
                    }
                    return lhs.cascadeId < rhs.cascadeId
                }
            var trimmedAny = false
            for stageSteps in [50, 20, 8] {
                if remainingBytes <= budget.maxTotalEstimatedBytes { break }
                for candidate in readCandidates {
                    if remainingBytes <= budget.maxTotalEstimatedBytes { break }
                    let currentCap = trimTargets[candidate.cascadeId] ?? candidate.stepCount
                    if currentCap > stageSteps {
                        let beforeBytes = effectiveRemainingBytesFor(candidate)
                        trimTargets[candidate.cascadeId] = stageSteps
                        let afterBytes = effectiveRemainingBytesFor(candidate)
                        remainingBytes = max(0, remainingBytes - (beforeBytes - afterBytes))
                        trimmedAny = true
                    }
                }
            }
            if trimmedAny { stagesApplied.append("ordinary_read_older_pages") }
        }

        // Step 5: Evict remaining lower tiers (`TIER_E` -> `TIER_D` -> `TIER_C` -> `TIER_B`).
        let evictableCandidates = entries
            .filter { entry in
                reasons[entry.cascadeId] == nil &&
                    (tierById[entry.cascadeId] ?? .tierD).priorityRank >= CacheValueTier.tierB.priorityRank
            }
            .sorted { lhs, rhs in
                let lt = (tierById[lhs.cascadeId] ?? .tierD).priorityRank
                let rt = (tierById[rhs.cascadeId] ?? .tierD).priorityRank
                if lt != rt { return lt > rt }
                let lw = refetchCostWeight(lhs)
                let rw = refetchCostWeight(rhs)
                if lw != rw { return lw < rw }
                if lhs.lastRealUserAccessEpochMs != rhs.lastRealUserAccessEpochMs {
                    return lhs.lastRealUserAccessEpochMs < rhs.lastRealUserAccessEpochMs
                }
                if lhs.userVisitCount != rhs.userVisitCount {
                    return lhs.userVisitCount < rhs.userVisitCount
                }
                if lhs.effectiveMemoryBytes != rhs.effectiveMemoryBytes {
                    return lhs.effectiveMemoryBytes > rhs.effectiveMemoryBytes
                }
                return lhs.cascadeId < rhs.cascadeId
            }

        var evictedLower = false
        for candidate in evictableCandidates {
            if remainingCount <= budget.maxConversations && remainingBytes <= budget.maxTotalEstimatedBytes {
                break
            }
            let tier = tierById[candidate.cascadeId] ?? .tierD
            let bytesNow = effectiveRemainingBytesFor(candidate)
            toEvict.append(candidate.cascadeId)
            trimTargets.removeValue(forKey: candidate.cascadeId)
            reasons[candidate.cascadeId] = "evict_\(tier.label)"
            remainingCount -= 1
            remainingBytes = max(0, remainingBytes - bytesNow)
            evictedLower = true
        }
        if evictedLower { stagesApplied.append("lower_tiers") }

        // Step 6: Progressive window shrinking (`50 -> 20 -> 4` core) of high-value chats under extreme byte pressure.
        if remainingBytes > budget.maxTotalEstimatedBytes {
            let protectedCandidates = entries
                .filter { entry in
                    let tier = tierById[entry.cascadeId] ?? .tierD
                    return reasons[entry.cascadeId] == nil &&
                        tier != .pinnedDurable &&
                        !entry.isActiveVisible
                }
                .sorted { lhs, rhs in
                    let lt = (tierById[lhs.cascadeId] ?? .tierA).priorityRank
                    let rt = (tierById[rhs.cascadeId] ?? .tierA).priorityRank
                    if lt != rt { return lt > rt }
                    let lw = refetchCostWeight(lhs)
                    let rw = refetchCostWeight(rhs)
                    if lw != rw { return lw < rw }
                    if lhs.lastRealUserAccessEpochMs != rhs.lastRealUserAccessEpochMs {
                        return lhs.lastRealUserAccessEpochMs < rhs.lastRealUserAccessEpochMs
                    }
                    if lhs.effectiveMemoryBytes != rhs.effectiveMemoryBytes {
                        return lhs.effectiveMemoryBytes > rhs.effectiveMemoryBytes
                    }
                    return lhs.cascadeId < rhs.cascadeId
                }

            var shrunkHighValue = false
            for stageSteps in [50, 20, 4] {
                if remainingBytes <= budget.maxTotalEstimatedBytes { break }
                for candidate in protectedCandidates {
                    if remainingBytes <= budget.maxTotalEstimatedBytes { break }
                    let currentCap = trimTargets[candidate.cascadeId] ?? candidate.stepCount
                    if currentCap > stageSteps && candidate.stepCount > 0 {
                        let beforeBytes = effectiveRemainingBytesFor(candidate)
                        trimTargets[candidate.cascadeId] = stageSteps
                        markPersist(candidate.cascadeId)
                        let afterBytes = effectiveRemainingBytesFor(candidate)
                        remainingBytes = max(0, remainingBytes - (beforeBytes - afterBytes))
                        shrunkHighValue = true
                    }
                }
            }
            if shrunkHighValue { stagesApplied.append("high_value_progressive_shrink") }

            // Step 6b: Trim active visible session's far-from-viewport history if still over hard cap.
            if remainingBytes > budget.maxTotalEstimatedBytes {
                let activeCandidates = entries.filter { entry in
                    reasons[entry.cascadeId] == nil &&
                        entry.isActiveVisible &&
                        tierById[entry.cascadeId] != .pinnedDurable &&
                        entry.stepCount > 20
                }
                for stageSteps in [50, 20] {
                    if remainingBytes <= budget.maxTotalEstimatedBytes { break }
                    for candidate in activeCandidates {
                        if remainingBytes <= budget.maxTotalEstimatedBytes { break }
                        let currentCap = trimTargets[candidate.cascadeId] ?? candidate.stepCount
                        if currentCap > stageSteps {
                            let beforeBytes = effectiveRemainingBytesFor(candidate)
                            trimTargets[candidate.cascadeId] = stageSteps
                            markPersist(candidate.cascadeId)
                            let afterBytes = effectiveRemainingBytesFor(candidate)
                            remainingBytes = max(0, remainingBytes - (beforeBytes - afterBytes))
                        }
                    }
                }
            }

            // Step 7: Absolute last resort — persist recoverable state and release non-active TIER_A from RAM.
            // PINNED_DURABLE (outbox) is NEVER evicted.
            if remainingBytes > budget.maxTotalEstimatedBytes {
                let lastResort = protectedCandidates.filter { (tierById[$0.cascadeId] ?? .tierA) == .tierA }
                var evictedLastResort = false
                for candidate in lastResort {
                    if remainingBytes <= budget.maxTotalEstimatedBytes { break }
                    let bytesNow = effectiveRemainingBytesFor(candidate)
                    markPersist(candidate.cascadeId)
                    toEvict.append(candidate.cascadeId)
                    trimTargets.removeValue(forKey: candidate.cascadeId)
                    reasons[candidate.cascadeId] = "evict_last_resort_hard_cap_\((tierById[candidate.cascadeId] ?? .tierA).label)"
                    remainingCount -= 1
                    remainingBytes = max(0, remainingBytes - bytesNow)
                    evictedLastResort = true
                }
                if evictedLastResort { stagesApplied.append("high_value_last_resort") }
            }
        }

        return CacheEvictionPlan(
            cascadeIdsToEvict: toEvict,
            cascadeStepTrimTargets: trimTargets,
            evictionReasonsByCascadeId: reasons,
            dropOffscreenRenderedCaches: dropOffscreenRendered,
            cascadeIdsToPersistBeforeTrimOrEvict: persistOrder,
            evictionStagesApplied: stagesApplied
        )
    }

    /// Computes the safe **absolute server `stepIndex`** to anchor incremental delta sync from,
    /// even when `steps` is a tail cache starting at `stepIndex > 0` (e.g. `[3601..3700]`).
    public static func incrementalSyncAnchorServerStepIndex(
        in steps: [CascadeStep],
        defaultBacktrackSteps: Int = 1,
        maxNonTerminalBacktrack: Int = 200
    ) -> Int? {
        let confirmed = steps.filter { !$0.isQueuedInOutbox && $0.stepIndex >= 0 }
        guard let minIndex = confirmed.map(\.stepIndex).min(),
              let maxIndex = confirmed.map(\.stepIndex).max() else {
            return nil
        }
        let defaultAnchor = max(minIndex, maxIndex - max(0, defaultBacktrackSteps))
        let earliestNonTerminal = confirmed
            .filter {
                $0.status == .inProgress ||
                    $0.status == .pending ||
                    $0.status == .waiting ||
                    $0.status == .blocked
            }
            .map(\.stepIndex)
            .min()
        if let earliestNonTerminal, earliestNonTerminal < defaultAnchor {
            let boundedFloor = max(minIndex, maxIndex - max(1, maxNonTerminalBacktrack))
            return max(earliestNonTerminal, boundedFloor)
        }
        return defaultAnchor
    }

    /// Tail-index-safe step slice merger supporting:
    /// - Same-step content updates inside `[3601..3700]` (preferring richer content)
    /// - Contiguous earlier page backfill `[3551..3600]` + `[3601..3700]`
    /// - Stale merged snapshot `[193..218)` arriving after step `218` was already persisted
    /// - Revert / regeneration truncation ONLY when `allowAuthoritativeShrink` or explicit `totalLengthHint` shrinks
    /// - Avoiding silent stitching across unpageable middle gaps
    public static func mergeTailAwareStepSlices(
        existing: [CascadeStep],
        incoming: [CascadeStep],
        totalLengthHint: Int? = nil,
        allowAuthoritativeShrink: Bool = false
    ) -> [CascadeStep] {
        let canonicalIncoming = CascadeStep.canonicalizeSteps(incoming)
        let canonicalExisting = CascadeStep.canonicalizeSteps(existing)
        if canonicalExisting.isEmpty {
            if let limit = totalLengthHint, limit >= 0 {
                return canonicalIncoming.filter { $0.stepIndex < limit }
            }
            return canonicalIncoming
        }
        if canonicalIncoming.isEmpty {
            if let limit = totalLengthHint, limit >= 0 {
                return canonicalExisting.filter { $0.stepIndex < limit }
            }
            return canonicalExisting
        }
        if allowAuthoritativeShrink {
            let result = StepHistoryMergePolicy.merge(
                existing: canonicalExisting,
                incoming: canonicalIncoming,
                semantics: .authoritativeSnapshot(totalLengthHint: totalLengthHint, historyGeneration: 0)
            )
            return result.steps
        }
        let firstExisting = canonicalExisting.first!.stepIndex
        let lastExisting = canonicalExisting.last!.stepIndex
        let firstIncoming = canonicalIncoming.first!.stepIndex
        let lastIncoming = canonicalIncoming.last!.stepIndex

        // Explicit totalLengthHint shrink (e.g. revert/regeneration) when caller provides an
        // authoritative totalLengthHint matching the incoming slice's upper bound:
        if let limit = totalLengthHint, limit >= 0, limit <= lastExisting,
           (firstIncoming == 0 || limit == lastIncoming + 1) {
            let trimmedExisting = canonicalExisting.filter { $0.stepIndex < limit }
            let trimmedIncoming = canonicalIncoming.filter { $0.stepIndex < limit }
            if trimmedExisting.isEmpty {
                return trimmedIncoming
            }
            let result = StepHistoryMergePolicy.merge(
                existing: trimmedExisting,
                incoming: trimmedIncoming,
                semantics: .tailRefresh(
                    totalLengthHint: limit,
                    isSnapshotComplete: false,
                    allowDisjointFreshTailAdoption: false
                )
            )
            return result.steps
        }

        // Disjoint fresh tail strictly ahead of stale cache (e.g. stale [0,16) -> fresh [272,320)):
        if firstIncoming > lastExisting + 1 {
            if let limit = totalLengthHint, limit >= 0 {
                return canonicalIncoming.filter { $0.stepIndex < limit }
            }
            return canonicalIncoming
        }

        // Non-adjacent strictly older slice (e.g. [183,188) when existing is [198,218)):
        // Never overwrite current tail window on disk with an isolated old page!
        if lastIncoming + 1 < firstExisting {
            return canonicalExisting
        }

        // Contiguous or overlapping merge (earlier page, stale merged snapshot, or tail update):
        // Preserve existing tail steps beyond `lastIncoming` and never downgrade richer steps.
        let result = StepHistoryMergePolicy.merge(
            existing: canonicalExisting,
            incoming: canonicalIncoming,
            semantics: .tailRefresh(
                totalLengthHint: totalLengthHint,
                isSnapshotComplete: false,
                allowDisjointFreshTailAdoption: false
            )
        )
        return result.steps
    }
}
