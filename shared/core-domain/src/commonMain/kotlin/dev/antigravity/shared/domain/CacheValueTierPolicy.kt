package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType

/**
 * Business-value cache protection tiers (highest protection first).
 *
 * LRU alone only measures recency; eviction always consults business value first so an agent
 * running for 2 hours (or a completed/failed unread reply) is never displaced by opening 100
 * normal read conversations.
 */
public enum class CacheValueTier(public val priorityRank: Int, public val label: String) {
    /** Pending sends, pending confirmations, failed sends & required attachment refs — never evicted. */
    PINNED_DURABLE(priorityRank = 0, label = "durable-outbox"),

    /** Currently visible conversation or Waiting / Pending Approval. */
    TIER_S(priorityRank = 1, label = "S-visible-waiting"),

    /** Running agents, Completed+Unread, Failed+Unread — never demoted purely by time. */
    TIER_A(priorityRank = 2, label = "A-running-unread"),

    /** Recently user-opened or pinned conversations. */
    TIER_B(priorityRank = 3, label = "B-recent-pinned"),

    /** Normal read history — older distant pages trimmed/evicted first. */
    TIER_C(priorityRank = 4, label = "C-read"),

    /** Unopened background preloads, long-unvisited, or archived — evicted first. */
    TIER_D(priorityRank = 5, label = "D-preload-archive"),
}

/** Device memory pressure severity mapped from iOS memory warnings and Android `onTrimMemory`. */
public enum class MemoryPressureLevel(public val code: Int) {
    NORMAL(0),
    MODERATE(1),
    CRITICAL(2);

    public companion object {
        public fun fromCode(code: Int): MemoryPressureLevel = when {
            code >= 2 -> CRITICAL
            code == 1 -> MODERATE
            else -> NORMAL
        }
    }
}

/** Snapshot of signals used to assign a conversation's [CacheValueTier]. */
public data class ConversationCacheSignals(
    public val cascadeId: String,
    public val isActiveVisible: Boolean = false,
    public val isWaitingApproval: Boolean = false,
    public val isRunning: Boolean = false,
    public val isCompletedUnread: Boolean = false,
    public val isFailedUnread: Boolean = false,
    public val isPinned: Boolean = false,
    public val isArchived: Boolean = false,
    public val hasPendingOutboxOrFailed: Boolean = false,
    public val isPreloadOnly: Boolean = false,
    public val lastRealUserAccessEpochMs: Long = 0L,
    public val userVisitCount: Int = 0,
    public val stepCount: Int = 0,
    public val estimatedMemoryBytes: Long = 0L,
    /** True when the conversation's origin Desktop host is currently offline/sleeping (high refetch cost). */
    public val isOriginHostOffline: Boolean = false,
)

/** Per-pressure-level cache budgets (conversations, total estimated RAM bytes, and per-session step trim targets). */
public data class CacheBudgetConfig(
    public val maxConversations: Int,
    public val maxTotalEstimatedBytes: Long,
    public val maxSingleSessionBytes: Long,
    public val readSessionTrimSteps: Int,
    public val protectedSessionTrimSteps: Int,
) {
    public companion object {
        public val NORMAL: CacheBudgetConfig = CacheBudgetConfig(
            maxConversations = 48,
            maxTotalEstimatedBytes = 24L * 1024L * 1024L,
            maxSingleSessionBytes = 6L * 1024L * 1024L,
            readSessionTrimSteps = 50,
            protectedSessionTrimSteps = 80,
        )
        public val MODERATE: CacheBudgetConfig = CacheBudgetConfig(
            maxConversations = 24,
            maxTotalEstimatedBytes = 10L * 1024L * 1024L,
            maxSingleSessionBytes = 3L * 1024L * 1024L,
            readSessionTrimSteps = 20,
            protectedSessionTrimSteps = 50,
        )
        public val CRITICAL: CacheBudgetConfig = CacheBudgetConfig(
            maxConversations = 12,
            maxTotalEstimatedBytes = 4L * 1024L * 1024L,
            maxSingleSessionBytes = 1L * 1024L * 1024L,
            readSessionTrimSteps = 8,
            protectedSessionTrimSteps = 20,
        )

        public fun forPressure(level: MemoryPressureLevel): CacheBudgetConfig = when (level) {
            MemoryPressureLevel.NORMAL -> NORMAL
            MemoryPressureLevel.MODERATE -> MODERATE
            MemoryPressureLevel.CRITICAL -> CRITICAL
        }
    }
}

/** Eviction and page-trimming actions produced by [CacheValueTierPolicy.planEviction]. */
public data class CacheEvictionPlan(
    public val cascadeIdsToEvict: List<String>,
    public val cascadeStepTrimTargets: Map<String, Int>,
    public val evictionReasonsByCascadeId: Map<String, String>,
)

/**
 * Pure, deterministic value-tiered cache policy shared across KMP, iOS, and Android.
 */
public object CacheValueTierPolicy {

    /**
     * Computes a refetch-cost retention weight (higher = more expensive/impossible to re-fetch).
     * For example, an unread Completed/Failed result from a Desktop Mac that just went to sleep
     * (`isOriginHostOffline = true`) receives the highest weight (`3`) so it is retained last.
     */
    public fun refetchCostWeight(signals: ConversationCacheSignals): Int = when {
        signals.hasPendingOutboxOrFailed -> 4
        signals.isOriginHostOffline && (signals.isCompletedUnread || signals.isFailedUnread || signals.isWaitingApproval) -> 3
        signals.isOriginHostOffline && (signals.isRunning || signals.isPinned || signals.lastRealUserAccessEpochMs > 0L) -> 2
        signals.isCompletedUnread || signals.isFailedUnread || signals.isWaitingApproval || signals.isRunning -> 1
        else -> 0
    }

    /**
     * Resolves the highest valid [CacheValueTier] for a conversation.
     *
     * Rules:
     * - Multiple matching conditions always resolve to the highest effective tier (e.g., an
     *   archived conversation that is still Running or has a pending outbox keeps its protection).
     * - Preload-only conversations without a real user visit stay in [CacheValueTier.TIER_D]
     *   unless they are Waiting, Running, Unread, or have pending outbox entries.
     */
    public fun resolveTier(
        signals: ConversationCacheSignals,
        nowEpochMs: Long,
        recentAccessWindowMs: Long = DEFAULT_RECENT_ACCESS_WINDOW_MS,
    ): CacheValueTier {
        if (signals.hasPendingOutboxOrFailed) return CacheValueTier.PINNED_DURABLE
        if (signals.isActiveVisible || signals.isWaitingApproval) return CacheValueTier.TIER_S
        if (signals.isRunning || signals.isCompletedUnread || signals.isFailedUnread) return CacheValueTier.TIER_A
        if (signals.isArchived) return CacheValueTier.TIER_D
        if (signals.isPreloadOnly && signals.lastRealUserAccessEpochMs <= 0L) return CacheValueTier.TIER_D
        if (signals.isPinned) return CacheValueTier.TIER_B
        if (signals.lastRealUserAccessEpochMs > 0L &&
            (nowEpochMs - signals.lastRealUserAccessEpochMs) in 0L..recentAccessWindowMs
        ) {
            return CacheValueTier.TIER_B
        }
        return if (signals.lastRealUserAccessEpochMs > 0L) CacheValueTier.TIER_C else CacheValueTier.TIER_D
    }

    /**
     * Estimates in-memory footprint (bytes) of a conversation's steps including object overhead,
     * UTF-16 text payload, and inline media blobs (never confusing compressed wire size with RAM).
     */
    public fun estimateStepsMemoryBytes(steps: List<CascadeStep>): Long {
        if (steps.isEmpty()) return 0L
        var total = 256L
        for (step in steps) {
            total += 512L // object headers, metadata, collections
            step.userInput?.let { total += it.length.toLong() * 2L }
            step.plannerResponse?.let {
                total += it.response.length.toLong() * 2L
                total += (it.thinking?.length?.toLong() ?: 0L) * 2L
            }
            step.runCommand?.let {
                total += it.commandLine.length.toLong() * 2L
                total += (it.outputPreview?.length?.toLong() ?: 0L) * 2L
            }
            step.codeAction?.let {
                total += (it.fileContent?.length?.toLong() ?: 0L) * 2L
                total += it.diffPreviewLines.sumOf { line -> line.length.toLong() * 2L + 40L }
            }
            step.fallbackSummary?.let { total += it.length.toLong() * 2L }
            for (media in step.attachedMedia) {
                total += (media.inlineBase64Data?.length?.toLong() ?: 0L) * 2L
                total += (media.thumbnailBase64Data?.length?.toLong() ?: 0L) * 2L + 256L
            }
        }
        return total
    }

    /**
     * Trims a conversation's step list to at most [maxSteps] while preserving:
     * 1. All queued outbox steps
     * 2. All non-terminal active/waiting steps (`WAITING`, `BLOCKED`, `IN_PROGRESS`, `PENDING`)
     * 3. The latest contiguous tail (including the last user turn and final reply)
     */
    public fun trimStepsPreservingCore(steps: List<CascadeStep>, maxSteps: Int): List<CascadeStep> {
        val safeMax = maxSteps.coerceAtLeast(4)
        if (steps.size <= safeMax) return steps
        val mustKeep = linkedMapOf<Int, CascadeStep>()
        for (step in steps) {
            if (step.isQueuedInOutbox ||
                step.status == CortexStepStatus.WAITING ||
                step.status == CortexStepStatus.BLOCKED ||
                step.status == CortexStepStatus.IN_PROGRESS ||
                step.status == CortexStepStatus.PENDING
            ) {
                mustKeep[step.stepIndex] = step
            }
        }
        // Always include the latest user prompt + trailing reply even in extreme trims.
        steps.lastOrNull { it.type == CortexStepType.USER_INPUT }?.let { mustKeep[it.stepIndex] = it }
        val tailCount = (safeMax - mustKeep.size).coerceAtLeast(4)
        for (step in steps.takeLast(tailCount)) {
            mustKeep[step.stepIndex] = step
        }
        return mustKeep.values.sortedBy { it.stepIndex }
    }

    /**
     * Computes a deterministic eviction & progressive-trimming plan to bring memory within [budget].
     *
     * Eviction order:
     * 1. Evict lowest-value tier first (`TIER_D` -> `TIER_C` -> `TIER_B`), oldest real user access LRU within tier.
     * 2. Under byte pressure, trim distant older pages of remaining sessions before evicting higher tiers.
     * 3. `TIER_A` (Running / Completed+Unread / Failed+Unread) and `TIER_S` (Active / Waiting) are NEVER
     *    evicted when count exceeds `maxConversations` alone; under extreme byte pressure, only their
     *    non-core older history is trimmed (50 -> 20 -> core 4 steps), preserving core progress/reply.
     * 4. `PINNED_DURABLE` (pending outbox / failed sends) is NEVER evicted or trimmed.
     */
    public fun planEviction(
        entries: List<ConversationCacheSignals>,
        budget: CacheBudgetConfig,
        nowEpochMs: Long,
    ): CacheEvictionPlan {
        if (entries.isEmpty()) {
            return CacheEvictionPlan(emptyList(), emptyMap(), emptyMap())
        }
        val tierById = HashMap<String, CacheValueTier>(entries.size)
        for (entry in entries) {
            tierById[entry.cascadeId] = resolveTier(entry, nowEpochMs)
        }

        val toEvict = mutableListOf<String>()
        val trimTargets = linkedMapOf<String, Int>()
        val reasons = linkedMapOf<String, String>()

        var remainingCount = entries.size
        var remainingBytes = entries.sumOf { it.estimatedMemoryBytes.coerceAtLeast(0L) }

        // Step 1: Trim any oversized single non-durable session first to reclaim RAM without full eviction.
        for (entry in entries) {
            val tier = tierById[entry.cascadeId] ?: CacheValueTier.TIER_D
            if (tier == CacheValueTier.PINNED_DURABLE) continue
            if (entry.estimatedMemoryBytes > budget.maxSingleSessionBytes && entry.stepCount > budget.readSessionTrimSteps) {
                val targetSteps = if (tier.priorityRank <= CacheValueTier.TIER_A.priorityRank) {
                    budget.protectedSessionTrimSteps
                } else {
                    budget.readSessionTrimSteps
                }
                if (entry.stepCount > targetSteps) {
                    trimTargets[entry.cascadeId] = targetSteps
                    val reclaimed = (entry.estimatedMemoryBytes * (entry.stepCount - targetSteps)) / entry.stepCount
                    remainingBytes = (remainingBytes - reclaimed).coerceAtLeast(0L)
                }
            }
        }

        // Step 2: Evict lowest-value tiers (`TIER_D` -> `TIER_C` -> `TIER_B`), preferring lowest
        // refetch-cost weight and oldest real-user-access LRU within each tier.
        val evictableCandidates = entries
            .filter { (tierById[it.cascadeId] ?: CacheValueTier.TIER_D).priorityRank >= CacheValueTier.TIER_B.priorityRank }
            .sortedWith(
                compareByDescending<ConversationCacheSignals> { (tierById[it.cascadeId] ?: CacheValueTier.TIER_D).priorityRank }
                    .thenBy { refetchCostWeight(it) }
                    .thenBy { it.lastRealUserAccessEpochMs }
                    .thenBy { it.userVisitCount }
                    .thenByDescending { it.estimatedMemoryBytes }
                    .thenBy { it.cascadeId },
            )

        for (candidate in evictableCandidates) {
            if (remainingCount <= budget.maxConversations && remainingBytes <= budget.maxTotalEstimatedBytes) {
                break
            }
            val tier = tierById[candidate.cascadeId] ?: CacheValueTier.TIER_D
            toEvict.add(candidate.cascadeId)
            trimTargets.remove(candidate.cascadeId)
            reasons[candidate.cascadeId] = "evict_${tier.label}"
            remainingCount -= 1
            remainingBytes = (remainingBytes - candidate.estimatedMemoryBytes).coerceAtLeast(0L)
        }

        // Step 3: If STILL over hard byte budget (e.g., many TIER_A Running/Unread sessions under CRITICAL memory),
        // progressively shrink non-core history of TIER_A (and non-active TIER_S) while preserving core progress/final reply.
        if (remainingBytes > budget.maxTotalEstimatedBytes) {
            val shrinkStages = listOf(50, 20, 4)
            val protectedCandidates = entries
                .filter { entry ->
                    val tier = tierById[entry.cascadeId] ?: CacheValueTier.TIER_D
                    entry.cascadeId !in reasons &&
                        tier != CacheValueTier.PINNED_DURABLE &&
                        !entry.isActiveVisible
                }
                .sortedWith(
                    compareByDescending<ConversationCacheSignals> { (tierById[it.cascadeId] ?: CacheValueTier.TIER_A).priorityRank }
                        .thenBy { refetchCostWeight(it) }
                        .thenBy { it.lastRealUserAccessEpochMs }
                        .thenByDescending { it.estimatedMemoryBytes },
                )
            for (stageSteps in shrinkStages) {
                if (remainingBytes <= budget.maxTotalEstimatedBytes) break
                for (candidate in protectedCandidates) {
                    if (remainingBytes <= budget.maxTotalEstimatedBytes) break
                    val currentCap = trimTargets[candidate.cascadeId] ?: candidate.stepCount
                    if (currentCap > stageSteps && candidate.stepCount > 0) {
                        trimTargets[candidate.cascadeId] = stageSteps
                        val deltaSteps = currentCap - stageSteps
                        val reclaimed = (candidate.estimatedMemoryBytes * deltaSteps) / candidate.stepCount
                        remainingBytes = (remainingBytes - reclaimed).coerceAtLeast(0L)
                    }
                }
            }
        }

        return CacheEvictionPlan(
            cascadeIdsToEvict = toEvict,
            cascadeStepTrimTargets = trimTargets,
            evictionReasonsByCascadeId = reasons,
        )
    }

    public const val DEFAULT_RECENT_ACCESS_WINDOW_MS: Long = 30L * 60L * 1_000L
}
