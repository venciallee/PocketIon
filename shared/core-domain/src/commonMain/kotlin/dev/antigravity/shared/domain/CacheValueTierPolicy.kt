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
    /** Pending sends, pending confirmations, failed sends & required attachment refs — independent durable storage, never evicted. */
    PINNED_DURABLE(priorityRank = 0, label = "durable-outbox"),

    /** Currently visible conversation or Waiting / Pending Approval. */
    TIER_S(priorityRank = 1, label = "S-visible-waiting"),

    /** Running agents, Completed+Unread, Failed+Unread — never demoted purely by time. */
    TIER_A(priorityRank = 2, label = "A-running-unread"),

    /** Recently user-opened or pinned conversations. */
    TIER_B(priorityRank = 3, label = "B-recent-pinned"),

    /** Normal read history — older distant pages trimmed/evicted first. */
    TIER_C(priorityRank = 4, label = "C-read"),

    /** Unopened background preloads or long-untouched read history — evicted ahead of active/read tiers. */
    TIER_D(priorityRank = 5, label = "D-preload-stale"),

    /** Archived (without conflicting active/unread/outbox protection) or invalidated entries — evicted first. */
    TIER_E(priorityRank = 6, label = "E-archived-invalidated"),
}

/**
 * Separated in-memory byte footprint breakdown so eviction & telemetry never confuse
 * compressed wire payload sizes with actual decoded RAM usage.
 */
public data class CacheMemoryFootprint(
    public val stepsObjectBytes: Long = 0L,
    public val mediaEmbedBytes: Long = 0L,
    public val renderedMarkdownBytes: Long = 0L,
) {
    public val totalEstimatedBytes: Long
        get() = stepsObjectBytes.coerceAtLeast(0L) +
            mediaEmbedBytes.coerceAtLeast(0L) +
            renderedMarkdownBytes.coerceAtLeast(0L)

    public operator fun plus(other: CacheMemoryFootprint): CacheMemoryFootprint = CacheMemoryFootprint(
        stepsObjectBytes = stepsObjectBytes + other.stepsObjectBytes,
        mediaEmbedBytes = mediaEmbedBytes + other.mediaEmbedBytes,
        renderedMarkdownBytes = renderedMarkdownBytes + other.renderedMarkdownBytes,
    )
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
    /** True when explicitly invalidated (deleted, superseded, or scope-revoked) — evicted unconditionally first. */
    public val isInvalidated: Boolean = false,
    /** Separated memory breakdown: decoded steps/objects RAM estimate (bytes). */
    public val stepsObjectBytes: Long = 0L,
    /** Separated memory breakdown: decoded images/media/embeds RAM estimate (bytes). */
    public val mediaEmbedBytes: Long = 0L,
    /** Separated memory breakdown: rebuildable markdown/rendered display cache estimate (bytes). */
    public val renderedMarkdownBytes: Long = 0L,
    /** Account scope key for strict cross-account cache isolation. */
    public val accountScopeKey: String = "",
    /** Host scope key for strict cross-host cache isolation. */
    public val hostScopeKey: String = "",
) {
    public val effectiveMemoryBytes: Long
        get() = if (estimatedMemoryBytes > 0L) {
            estimatedMemoryBytes
        } else {
            (stepsObjectBytes.coerceAtLeast(0L) +
                mediaEmbedBytes.coerceAtLeast(0L) +
                renderedMarkdownBytes.coerceAtLeast(0L))
        }
}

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
    public val dropOffscreenRenderedCaches: Boolean = false,
    public val cascadeIdsToPersistBeforeTrimOrEvict: List<String> = emptyList(),
    public val evictionStagesApplied: List<String> = emptyList(),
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
     *   archived conversation that is still Running, Waiting, Unread, or has pending outbox
     *   keeps its required state protected).
     * - Running / Completed+Unread / Failed+Unread NEVER auto-demote purely by elapsed time.
     * - Preload-only conversations without a real user visit stay in [CacheValueTier.TIER_D]
     *   unless they are Waiting, Running, Unread, or have pending outbox entries.
     * - Pure archived or invalidated entries resolve to [CacheValueTier.TIER_E].
     */
    public fun resolveTier(
        signals: ConversationCacheSignals,
        nowEpochMs: Long,
        recentAccessWindowMs: Long = DEFAULT_RECENT_ACCESS_WINDOW_MS,
        longUntouchedWindowMs: Long = DEFAULT_LONG_UNTOUCHED_WINDOW_MS,
    ): CacheValueTier {
        if (signals.isInvalidated) return CacheValueTier.TIER_E
        if (signals.hasPendingOutboxOrFailed) return CacheValueTier.PINNED_DURABLE
        if (signals.isActiveVisible || signals.isWaitingApproval) return CacheValueTier.TIER_S
        if (signals.isRunning || signals.isCompletedUnread || signals.isFailedUnread) return CacheValueTier.TIER_A
        if (signals.isArchived) return CacheValueTier.TIER_E
        if (signals.isPreloadOnly && signals.lastRealUserAccessEpochMs <= 0L) return CacheValueTier.TIER_D
        if (signals.isPinned) return CacheValueTier.TIER_B
        if (signals.lastRealUserAccessEpochMs > 0L) {
            val ageMs = nowEpochMs - signals.lastRealUserAccessEpochMs
            if (ageMs in 0L..recentAccessWindowMs) {
                return CacheValueTier.TIER_B
            }
            if (longUntouchedWindowMs > 0L && ageMs > longUntouchedWindowMs) {
                return CacheValueTier.TIER_D
            }
            return CacheValueTier.TIER_C
        }
        return CacheValueTier.TIER_D
    }

    /**
     * Estimates separated in-memory byte footprints (steps/objects, images/embeds, markdown/rendered)
     * using decoded in-memory representations (never compressed wire payload sizes).
     */
    public fun estimateMemoryFootprint(
        steps: List<CascadeStep>,
        renderedMarkdownBytes: Long = 0L,
    ): CacheMemoryFootprint {
        if (steps.isEmpty()) {
            return CacheMemoryFootprint(
                stepsObjectBytes = 0L,
                mediaEmbedBytes = 0L,
                renderedMarkdownBytes = renderedMarkdownBytes.coerceAtLeast(0L),
            )
        }
        var stepObjBytes = 256L
        var mediaBytes = 0L
        for (step in steps) {
            stepObjBytes += 512L // object headers, metadata, collections
            step.userInput?.let { stepObjBytes += it.length.toLong() * 2L }
            step.plannerResponse?.let {
                stepObjBytes += it.response.length.toLong() * 2L
                stepObjBytes += (it.thinking?.length?.toLong() ?: 0L) * 2L
            }
            step.runCommand?.let {
                stepObjBytes += it.commandLine.length.toLong() * 2L
                stepObjBytes += (it.outputPreview?.length?.toLong() ?: 0L) * 2L
            }
            step.codeAction?.let {
                stepObjBytes += (it.fileContent?.length?.toLong() ?: 0L) * 2L
                stepObjBytes += it.diffPreviewLines.sumOf { line -> line.length.toLong() * 2L + 40L }
            }
            step.fallbackSummary?.let { stepObjBytes += it.length.toLong() * 2L }
            for (media in step.attachedMedia) {
                val inlineLen = media.inlineBase64Data?.length?.toLong() ?: 0L
                val thumbLen = media.thumbnailBase64Data?.length?.toLong() ?: 0L
                val isImage = media.mimeType.startsWith("image/", ignoreCase = true)
                val inlineRam = if (inlineLen > 0L) {
                    val decodedPayload = (inlineLen * 3L) / 4L
                    if (isImage) maxOf(inlineLen * 2L, decodedPayload * 4L) else inlineLen * 2L
                } else if (isImage && !media.uri.isNullOrBlank()) {
                    32L * 1024L // conservative decoded thumbnail/embed surface placeholder
                } else {
                    0L
                }
                mediaBytes += inlineRam + thumbLen * 2L + 256L
            }
        }
        return CacheMemoryFootprint(
            stepsObjectBytes = stepObjBytes,
            mediaEmbedBytes = mediaBytes,
            renderedMarkdownBytes = renderedMarkdownBytes.coerceAtLeast(0L),
        )
    }

    /**
     * Estimates rebuildable rendered/markdown cache bytes for a conversation's renderable text
     * (UTF-16 string + AST/layout node expansion factor, distinct from raw step objects).
     */
    public fun estimateRenderedMarkdownBytes(steps: List<CascadeStep>): Long {
        if (steps.isEmpty()) return 0L
        var total = 0L
        for (step in steps) {
            step.plannerResponse?.let { pr ->
                if (pr.response.isNotEmpty()) {
                    total += 256L + pr.response.length.toLong() * 3L
                }
                pr.thinking?.takeIf { it.isNotEmpty() }?.let { thinking ->
                    total += 128L + thinking.length.toLong() * 2L
                }
            }
            step.codeAction?.let { ca ->
                if (ca.diffPreviewLines.isNotEmpty()) {
                    total += 128L + ca.diffPreviewLines.sumOf { it.length.toLong() * 2L + 32L }
                }
            }
        }
        return total
    }

    /**
     * Estimates in-memory footprint (bytes) of a conversation's steps including object overhead,
     * UTF-16 text payload, and inline media blobs (never confusing compressed wire size with RAM).
     */
    public fun estimateStepsMemoryBytes(steps: List<CascadeStep>): Long =
        estimateMemoryFootprint(steps).totalEstimatedBytes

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
        steps.lastOrNull { it.type == CortexStepType.PLANNER_RESPONSE || it.type == CortexStepType.NOTIFY_USER }
            ?.let { mustKeep[it.stepIndex] = it }
        val tailCount = (safeMax - mustKeep.size).coerceAtLeast(2)
        for (step in steps.takeLast(tailCount)) {
            mustKeep[step.stepIndex] = step
        }
        return mustKeep.values.sortedBy { it.stepIndex }
    }

    /**
     * Computes a deterministic eviction & progressive-trimming plan to bring memory within [budget].
     *
     * Eviction order:
     * 0. `PINNED_DURABLE` (pending/unconfirmed/failed outbox & attachment refs) NEVER enters eviction queues.
     * 1. Invalidated entries are evicted unconditionally first.
     * 2. Oversized single non-durable sessions are trimmed before bulk eviction.
     * 3. Unhit preloads are evicted before touching offscreen renders or user-read chats.
     * 4. Offscreen rebuildable renders (markdown/display caches) are dropped under byte pressure.
     * 5. Ordinary read (`TIER_C`) far-from-viewport older pages are trimmed before evicting read/pinned chats.
     * 6. Evict lowest-value tiers (`TIER_E` archived -> `TIER_D` long-untouched -> `TIER_C` read -> `TIER_B` recent/pinned),
     *    preferring lowest refetch-cost weight and oldest real-user-access LRU within each tier.
     * 7. Under extreme byte pressure, progressively shrink non-core history of high-value chats (`50 -> 20 -> 4` core)
     *    after marking recoverable state for disk persistence; Running & Completed+Unread core content is evicted LAST.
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
        val persistBeforeRelease = linkedSetOf<String>()
        val stagesApplied = mutableListOf<String>()
        var dropOffscreenRendered = false

        var remainingCount = entries.size
        var remainingBytes = entries.sumOf { it.effectiveMemoryBytes }

        fun effectiveRemainingBytesFor(entry: ConversationCacheSignals): Long {
            val base = entry.effectiveMemoryBytes
            val renderDeduction = if (dropOffscreenRendered && !entry.isActiveVisible) {
                entry.renderedMarkdownBytes.coerceAtLeast(0L).coerceAtMost(base)
            } else {
                0L
            }
            val afterRender = (base - renderDeduction).coerceAtLeast(0L)
            val trimmedCap = trimTargets[entry.cascadeId]
            return if (trimmedCap != null && entry.stepCount > 0 && trimmedCap < entry.stepCount) {
                (afterRender * trimmedCap) / entry.stepCount
            } else {
                afterRender
            }
        }

        // Step 0: Evict explicitly invalidated entries unconditionally first (even when under budget).
        val invalidatedEntries = entries.filter { it.isInvalidated }.sortedBy { it.cascadeId }
        if (invalidatedEntries.isNotEmpty()) {
            stagesApplied.add("invalidated")
            for (entry in invalidatedEntries) {
                toEvict.add(entry.cascadeId)
                reasons[entry.cascadeId] = "evict_invalidated"
                remainingCount -= 1
                remainingBytes = (remainingBytes - entry.effectiveMemoryBytes).coerceAtLeast(0L)
            }
        }

        // Step 1: Trim any oversized single non-durable session first to reclaim RAM without full eviction.
        for (entry in entries) {
            if (entry.cascadeId in reasons) continue
            val tier = tierById[entry.cascadeId] ?: CacheValueTier.TIER_D
            if (tier == CacheValueTier.PINNED_DURABLE) continue
            val entryBytes = entry.effectiveMemoryBytes
            if (entryBytes > budget.maxSingleSessionBytes && entry.stepCount > budget.readSessionTrimSteps) {
                val targetSteps = if (tier.priorityRank <= CacheValueTier.TIER_A.priorityRank) {
                    budget.protectedSessionTrimSteps
                } else {
                    budget.readSessionTrimSteps
                }
                if (entry.stepCount > targetSteps) {
                    trimTargets[entry.cascadeId] = targetSteps
                    if (tier.priorityRank <= CacheValueTier.TIER_A.priorityRank) {
                        persistBeforeRelease.add(entry.cascadeId)
                    }
                    val reclaimed = (entryBytes * (entry.stepCount - targetSteps)) / entry.stepCount
                    remainingBytes = (remainingBytes - reclaimed).coerceAtLeast(0L)
                }
            }
        }

        // Step 2: Evict unhit preloads first whenever over count or byte budget.
        val unhitPreloads = entries
            .filter { entry ->
                if (entry.cascadeId in reasons) return@filter false
                val tier = tierById[entry.cascadeId] ?: CacheValueTier.TIER_D
                tier == CacheValueTier.TIER_D && entry.isPreloadOnly && entry.lastRealUserAccessEpochMs <= 0L
            }
            .sortedWith(
                compareBy<ConversationCacheSignals> { refetchCostWeight(it) }
                    .thenByDescending { it.effectiveMemoryBytes }
                    .thenBy { it.cascadeId },
            )
        if (unhitPreloads.isNotEmpty() &&
            (remainingCount > budget.maxConversations || remainingBytes > budget.maxTotalEstimatedBytes)
        ) {
            var evictedAnyPreload = false
            for (candidate in unhitPreloads) {
                if (remainingCount <= budget.maxConversations && remainingBytes <= budget.maxTotalEstimatedBytes) {
                    break
                }
                val bytesNow = effectiveRemainingBytesFor(candidate)
                toEvict.add(candidate.cascadeId)
                trimTargets.remove(candidate.cascadeId)
                reasons[candidate.cascadeId] = "evict_unhit_preload"
                remainingCount -= 1
                remainingBytes = (remainingBytes - bytesNow).coerceAtLeast(0L)
                evictedAnyPreload = true
            }
            if (evictedAnyPreload) stagesApplied.add("unhit_preloads")
        }

        // Step 3: Under byte pressure, drop offscreen rebuildable renders (markdown/display caches)
        // before trimming ordinary read pages or evicting higher-value tiers.
        // Scale per-entry render bytes by `(trimTargets[id] / stepCount)` when Step 1 already trimmed
        // an oversized session so render bytes reclaimed in Step 1 are never double-counted.
        if (remainingBytes > budget.maxTotalEstimatedBytes) {
            val reclaimableRenderBytes = entries.sumOf { entry ->
                if (entry.cascadeId in reasons || entry.isActiveVisible) {
                    0L
                } else {
                    val rawRender = entry.renderedMarkdownBytes.coerceAtLeast(0L).coerceAtMost(entry.effectiveMemoryBytes)
                    val trimmedCap = trimTargets[entry.cascadeId]
                    if (trimmedCap != null && entry.stepCount > 0 && trimmedCap < entry.stepCount) {
                        (rawRender * trimmedCap) / entry.stepCount
                    } else {
                        rawRender
                    }
                }
            }
            if (reclaimableRenderBytes > 0L) {
                dropOffscreenRendered = true
                remainingBytes = (remainingBytes - reclaimableRenderBytes).coerceAtLeast(0L)
                stagesApplied.add("offscreen_renders")
            }
        }

        // Step 4: Under byte pressure (while within conversation count), trim far-from-viewport older pages
        // of ordinary read chats (TIER_C) before evicting whole conversations.
        if (remainingBytes > budget.maxTotalEstimatedBytes && remainingCount <= budget.maxConversations) {
            val readTrimCandidates = entries
                .filter { entry ->
                    entry.cascadeId !in reasons &&
                        tierById[entry.cascadeId] == CacheValueTier.TIER_C &&
                        entry.stepCount > 0
                }
                .sortedWith(
                    compareBy<ConversationCacheSignals> { refetchCostWeight(it) }
                        .thenBy { it.lastRealUserAccessEpochMs }
                        .thenByDescending { it.effectiveMemoryBytes }
                        .thenBy { it.cascadeId },
                )
            val readShrinkStages = listOf(50, 20, 8).filter { it <= budget.readSessionTrimSteps || it < 50 }
            var trimmedAnyRead = false
            for (stageSteps in readShrinkStages) {
                if (remainingBytes <= budget.maxTotalEstimatedBytes) break
                for (candidate in readTrimCandidates) {
                    if (remainingBytes <= budget.maxTotalEstimatedBytes) break
                    val currentCap = trimTargets[candidate.cascadeId] ?: candidate.stepCount
                    if (currentCap > stageSteps) {
                        val beforeBytes = effectiveRemainingBytesFor(candidate)
                        trimTargets[candidate.cascadeId] = stageSteps
                        val afterBytes = effectiveRemainingBytesFor(candidate)
                        remainingBytes = (remainingBytes - (beforeBytes - afterBytes)).coerceAtLeast(0L)
                        trimmedAnyRead = true
                    }
                }
            }
            if (trimmedAnyRead) stagesApplied.add("ordinary_read_older_pages")
        }

        // Step 5: Evict remaining evictable tiers (`TIER_E` archived -> `TIER_D` long-untouched ->
        // `TIER_C` ordinary read -> `TIER_B` recent/pinned), preferring lowest refetch-cost weight
        // and oldest real-user-access LRU within each tier.
        val evictableCandidates = entries
            .filter { entry ->
                entry.cascadeId !in reasons &&
                    (tierById[entry.cascadeId] ?: CacheValueTier.TIER_D).priorityRank >= CacheValueTier.TIER_B.priorityRank
            }
            .sortedWith(
                compareByDescending<ConversationCacheSignals> { (tierById[it.cascadeId] ?: CacheValueTier.TIER_D).priorityRank }
                    .thenBy { refetchCostWeight(it) }
                    .thenBy { it.lastRealUserAccessEpochMs }
                    .thenBy { it.userVisitCount }
                    .thenByDescending { it.effectiveMemoryBytes }
                    .thenBy { it.cascadeId },
            )

        var evictedOrdinaryTier = false
        for (candidate in evictableCandidates) {
            if (remainingCount <= budget.maxConversations && remainingBytes <= budget.maxTotalEstimatedBytes) {
                break
            }
            val tier = tierById[candidate.cascadeId] ?: CacheValueTier.TIER_D
            val bytesNow = effectiveRemainingBytesFor(candidate)
            toEvict.add(candidate.cascadeId)
            trimTargets.remove(candidate.cascadeId)
            reasons[candidate.cascadeId] = "evict_${tier.label}"
            remainingCount -= 1
            remainingBytes = (remainingBytes - bytesNow).coerceAtLeast(0L)
            evictedOrdinaryTier = true
        }
        if (evictedOrdinaryTier) stagesApplied.add("lower_tiers")

        // Step 6: If STILL over hard byte budget (e.g. many TIER_A Running/Unread sessions under CRITICAL memory),
        // progressively shrink non-core history of TIER_A and non-active TIER_S (`50 -> 20 -> 4` core reply/required state)
        // while marking recoverable state for disk persistence before releasing RAM.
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
                        .thenByDescending { it.effectiveMemoryBytes }
                        .thenBy { it.cascadeId },
                )
            var shrunkHighValue = false
            for (stageSteps in shrinkStages) {
                if (remainingBytes <= budget.maxTotalEstimatedBytes) break
                for (candidate in protectedCandidates) {
                    if (remainingBytes <= budget.maxTotalEstimatedBytes) break
                    val currentCap = trimTargets[candidate.cascadeId] ?: candidate.stepCount
                    if (currentCap > stageSteps && candidate.stepCount > 0) {
                        val beforeBytes = effectiveRemainingBytesFor(candidate)
                        trimTargets[candidate.cascadeId] = stageSteps
                        persistBeforeRelease.add(candidate.cascadeId)
                        val afterBytes = effectiveRemainingBytesFor(candidate)
                        remainingBytes = (remainingBytes - (beforeBytes - afterBytes)).coerceAtLeast(0L)
                        shrunkHighValue = true
                    }
                }
            }
            if (shrunkHighValue) stagesApplied.add("high_value_progressive_shrink")

            // Step 6b: If STILL over hard cap, trim active visible session's far-from-viewport older history (`50 -> 20`).
            if (remainingBytes > budget.maxTotalEstimatedBytes) {
                val activeCandidates = entries.filter { entry ->
                    entry.cascadeId !in reasons &&
                        entry.isActiveVisible &&
                        tierById[entry.cascadeId] != CacheValueTier.PINNED_DURABLE &&
                        entry.stepCount > 20
                }
                for (stageSteps in listOf(50, 20)) {
                    if (remainingBytes <= budget.maxTotalEstimatedBytes) break
                    for (candidate in activeCandidates) {
                        if (remainingBytes <= budget.maxTotalEstimatedBytes) break
                        val currentCap = trimTargets[candidate.cascadeId] ?: candidate.stepCount
                        if (currentCap > stageSteps) {
                            val beforeBytes = effectiveRemainingBytesFor(candidate)
                            trimTargets[candidate.cascadeId] = stageSteps
                            persistBeforeRelease.add(candidate.cascadeId)
                            val afterBytes = effectiveRemainingBytesFor(candidate)
                            remainingBytes = (remainingBytes - (beforeBytes - afterBytes)).coerceAtLeast(0L)
                        }
                    }
                }
            }

            // Step 7 (Absolute last resort): If hard byte cap STILL cannot be met after shrinking
            // every non-durable chat to core minimal state, persist recoverable state to disk and
            // release non-active TIER_A from RAM (Running & Completed+Unread core evicted LAST).
            // PINNED_DURABLE (outbox) is NEVER evicted even here.
            if (remainingBytes > budget.maxTotalEstimatedBytes) {
                val lastResortCandidates = protectedCandidates.filter { entry ->
                    val tier = tierById[entry.cascadeId] ?: CacheValueTier.TIER_A
                    tier == CacheValueTier.TIER_A
                }
                var evictedLastResort = false
                for (candidate in lastResortCandidates) {
                    if (remainingBytes <= budget.maxTotalEstimatedBytes) break
                    val bytesNow = effectiveRemainingBytesFor(candidate)
                    persistBeforeRelease.add(candidate.cascadeId)
                    toEvict.add(candidate.cascadeId)
                    trimTargets.remove(candidate.cascadeId)
                    reasons[candidate.cascadeId] = "evict_last_resort_hard_cap_${(tierById[candidate.cascadeId] ?: CacheValueTier.TIER_A).label}"
                    remainingCount -= 1
                    remainingBytes = (remainingBytes - bytesNow).coerceAtLeast(0L)
                    evictedLastResort = true
                }
                if (evictedLastResort) stagesApplied.add("high_value_last_resort")
            }
        }

        return CacheEvictionPlan(
            cascadeIdsToEvict = toEvict,
            cascadeStepTrimTargets = trimTargets,
            evictionReasonsByCascadeId = reasons,
            dropOffscreenRenderedCaches = dropOffscreenRendered,
            cascadeIdsToPersistBeforeTrimOrEvict = persistBeforeRelease.toList(),
            evictionStagesApplied = stagesApplied,
        )
    }

    public const val DEFAULT_RECENT_ACCESS_WINDOW_MS: Long = 30L * 60L * 1_000L
    public const val DEFAULT_LONG_UNTOUCHED_WINDOW_MS: Long = 24L * 3600L * 1_000L
}
