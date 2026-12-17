package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/**
 * Explicit knowledge state for a conversation's remote total step count.
 * Distinguishes unknown/missing summary (`UNKNOWN`) from an authoritatively empty
 * conversation (`EXPLICITLY_EMPTY`) and a known positive total (`KNOWN`).
 */
public enum class StepTotalKnowledge(public val label: String) {
    UNKNOWN("unknown"),
    EXPLICITLY_EMPTY("explicitly-empty"),
    KNOWN("known"),
}

/**
 * Explicit caller read intent attached to trajectory/stream reads so diagnostics never
 * misclassify open, refresh, preload, or live-stream requests by inspecting step offset sign.
 */
public enum class DiagnosticReadIntent(public val label: String) {
    OPEN("open"),
    PAGE_EARLIER("page-earlier"),
    REFRESH("refresh"),
    LIVE_STREAM("live-stream"),
    PRELOAD("preload"),
    FULL_HISTORY("full-history"),
    ;

    public fun toOperationKind(): DiagnosticOperationKind = when (this) {
        OPEN, REFRESH, FULL_HISTORY -> DiagnosticOperationKind.OPEN_CHAT
        PAGE_EARLIER -> DiagnosticOperationKind.PAGE_EARLIER
        LIVE_STREAM -> DiagnosticOperationKind.LIVE_STREAM
        PRELOAD -> DiagnosticOperationKind.PRELOAD
    }
}

/**
 * Anonymized target-selection decision record proving strict session/host ownership and
 * preventing silent cross-host target drift.
 */
public data class TargetSelectionTraceRecord(
    public val timestampEpochMs: Long,
    public val originalTarget: String,
    public val pinnedTarget: String,
    public val finalTarget: String,
    public val selectionReason: String,
    public val isWrite: Boolean = false,
    public val conversationTag: String? = null,
) {
    public fun formatLine(nowMs: Long): String {
        val ageSec = ((nowMs - timestampEpochMs).coerceAtLeast(0L)) / 1_000L
        val mode = if (isWrite) "write" else "read"
        val cidPart = conversationTag?.let { " $it" } ?: ""
        return "[-${ageSec}s] $mode$cidPart orig=$originalTarget pinned=$pinnedTarget final=$finalTarget reason=$selectionReason"
    }
}

/** High-level user or background operation class that owns one or more RPC attempts. */
public enum class DiagnosticOperationKind(public val label: String) {
    OPEN_CHAT("open-chat"),
    PAGE_EARLIER("page-earlier"),
    LIVE_STREAM("live-stream"),
    SEND_MESSAGE("send"),
    APPROVAL("approval"),
    CANCEL("cancel"),
    PRELOAD("preload"),
    SUMMARY_SYNC("summary-sync"),
    POOL_RESET("pool-reset"),
    RECONNECT("reconnect"),
    TARGET_VERIFY("target-verify"),
    CACHE_MAINTENANCE("cache"),
}

/**
 * Failure taxonomy required to separate client-side timeouts, local offline blocks, real HTTP
 * errors, tunnel faults, transport errors, cancellations, auth errors, decode errors, and
 * unsupported protocol capabilities.
 */
public enum class DiagnosticFailureCategory(public val label: String) {
    NONE("ok"),
    CLIENT_TIMEOUT("client-timeout"),
    LOCAL_OFFLINE_BLOCKED("local-offline"),
    HTTP_ERROR("http-error"),
    TUNNEL_UNAVAILABLE("tunnel-unavailable"),
    TRANSPORT_ERROR("transport-error"),
    CANCELLED("cancelled"),
    PROTOCOL_UNSUPPORTED("protocol-unsupported"),
    AUTH_ERROR("auth-error"),
    DECODE_ERROR("decode-error"),
}

/** Transport channel recorded for each diagnostic event. */
public enum class DiagnosticChannel(public val label: String) {
    CLOUD_RELAY("relay"),
    DIRECT_HOST("direct"),
    DIRECT_CLOUD("cloud"),
    LOCAL("local");

    public companion object {
        public fun from(channel: RemoteConnectionChannel?, isDirectCloud: Boolean = false): DiagnosticChannel =
            when {
                isDirectCloud -> DIRECT_CLOUD
                channel == RemoteConnectionChannel.CLOUD_RELAY -> CLOUD_RELAY
                channel == RemoteConnectionChannel.DIRECT_HOST -> DIRECT_HOST
                else -> LOCAL
            }
    }
}

/**
 * Per-phase timing breakdown in milliseconds. Phases not exposed by the active platform HTTP
 * engine remain `null` and are rendered as `n/a` so unavailable metrics are never fabricated.
 */
public data class DiagnosticPhaseTimings(
    public val totalMs: Long,
    public val queueMs: Long? = null,
    public val dnsMs: Long? = null,
    public val tcpMs: Long? = null,
    public val tlsMs: Long? = null,
    public val uploadMs: Long? = null,
    public val ttfbMs: Long? = null,
    public val downloadMs: Long? = null,
    public val decompressMs: Long? = null,
    public val decodeMs: Long? = null,
) {
    public fun formatCompact(): String = buildString {
        append("tot=${totalMs}ms")
        queueMs?.let { append(" q=${it}ms") }
        ttfbMs?.let { append(" ttfb=${it}ms") }
        downloadMs?.let { append(" dl=${it}ms") }
        decompressMs?.let { append(" gunzip=${it}ms") }
        decodeMs?.let { append(" dec=${it}ms") }
    }
}

/** Requested vs. actually returned step range for trajectory/stream verification. */
public data class DiagnosticStepRange(
    public val requestedStart: Int? = null,
    public val requestedEndExclusive: Int? = null,
    public val returnedStart: Int? = null,
    public val returnedEndExclusive: Int? = null,
    public val returnedCount: Int = 0,
    public val totalLength: Int? = null,
) {
    public fun formatCompact(): String {
        val req = when {
            requestedStart != null && requestedEndExclusive != null -> "[$requestedStart,$requestedEndExclusive)"
            requestedStart != null -> "[$requestedStart,*)"
            else -> "none"
        }
        val ret = when {
            returnedStart != null && returnedEndExclusive != null -> "[$returnedStart,$returnedEndExclusive)"
            returnedCount > 0 -> "n=$returnedCount"
            else -> "empty"
        }
        val tot = totalLength?.let { "/$it" } ?: ""
        return "req=$req ret=$ret$tot"
    }
}

/** Cache lookup tier for L1/L2 hit-rate accounting. */
public enum class CacheLookupTier {
    L1_MEMORY,
    L2_DISK,
    MISS,
}

/** Outcome of a background preload decision or execution. */
public enum class PreloadDiagnosticOutcome {
    QUEUED,
    FETCHED,
    USEFUL_HIT,
    SKIPPED_BUDGET,
    NEGATIVE_CACHED,
    PREEMPTED,
}

/**
 * One anonymized diagnostic record correlating a user operation (`opId`) with an RPC attempt,
 * subscription generation, requested/returned step bounds, bytes, timing, retry, and state change.
 */
public data class DiagnosticEventRecord(
    public val opId: String,
    public val timestampEpochMs: Long,
    public val operationKind: DiagnosticOperationKind,
    public val channel: DiagnosticChannel,
    public val method: String,
    public val attempt: Int = 1,
    public val conversationTag: String? = null,
    public val hostTag: String? = null,
    public val subscriptionGeneration: Long? = null,
    public val parentOpId: String? = null,
    public val selectionGeneration: Long? = null,
    public val originTaskId: Long? = null,
    public val source: String? = null,
    public val timings: DiagnosticPhaseTimings = DiagnosticPhaseTimings(totalMs = 0L),
    public val stepRange: DiagnosticStepRange? = null,
    public val wireBytes: Int = 0,
    public val decodedBytes: Int = 0,
    public val failureCategory: DiagnosticFailureCategory = DiagnosticFailureCategory.NONE,
    public val httpStatus: Int? = null,
    public val stateTransition: String? = null,
    public val readIntent: DiagnosticReadIntent? = null,
) {
    public fun formatLine(nowMs: Long): String {
        val ageSec = ((nowMs - timestampEpochMs).coerceAtLeast(0L)) / 1_000L
        return buildString {
            append("[-${ageSec}s] $opId ${operationKind.label} ${channel.label}/$method")
            if (attempt > 1) append(" try#$attempt")
            parentOpId?.let { append(" parent=$it") }
            selectionGeneration?.let { append(" sel#$it") }
            source?.let { append(" src=$it") }
            originTaskId?.let { append(" shared=#$it") }
            readIntent?.let { append(" intent=${it.label}") }
            conversationTag?.let { append(" $it") }
            hostTag?.let { append(" $it") }
            subscriptionGeneration?.let { append(" sub#$it") }
            append(" ")
            append(
                if (failureCategory == DiagnosticFailureCategory.HTTP_ERROR && httpStatus != null) {
                    "http-$httpStatus"
                } else {
                    failureCategory.label
                },
            )
            append(" ${timings.formatCompact()}")
            stepRange?.let { append(" ${it.formatCompact()}") }
            if (wireBytes > 0 || decodedBytes > 0) {
                append(" bytes=${wireBytes}w/${decodedBytes}d")
            }
            stateTransition?.takeIf { it.isNotBlank() }?.let { append(" -> $it") }
        }
    }
}

/** 5-way wire-level history fetch telemetry classification (P0-4). */
public enum class HistoryFetchBucket(public val label: String) {
    UNBOUNDED_ATTEMPT("unbounded-attempt"),
    FULL_RETURNED("full-returned"),
    BOUNDED("bounded"),
    BLOCKED("blocked"),
    CANCELLED("cancelled"),
}

/** Anonymized snapshot of an in-flight (not yet finished) diagnostic operation. */
public data class ActiveDiagnosticOperation(
    public val opId: String,
    public val operationKind: DiagnosticOperationKind,
    public val conversationTag: String? = null,
    public val source: String? = null,
    public val parentOpId: String? = null,
    public val selectionGeneration: Long? = null,
    public val startedAtEpochMs: Long,
) {
    public fun formatLine(nowMs: Long): String {
        val elapsedMs = (nowMs - startedAtEpochMs).coerceAtLeast(0L)
        return buildString {
            append("ACTIVE $opId ${operationKind.label}")
            source?.let { append(" src=$it") }
            parentOpId?.let { append(" parent=$it") }
            selectionGeneration?.let { append(" sel#$it") }
            conversationTag?.let { append(" $it") }
            append(" elapsed=${elapsedMs}ms")
        }
    }
}

/** Immutable counter snapshot for diagnostics and automated test assertions. */
public data class OperationDiagnosticCounters(
    public val boundedPageFetchCount: Long = 0L,
    public val fullHistoryFetchCount: Long = 0L,
    public val unboundedAttemptCount: Long = 0L,
    public val fullResponseCount: Long = 0L,
    public val boundedReadCount: Long = 0L,
    public val rejectedCount: Long = 0L,
    public val cancelledCount: Long = 0L,
    public val fullHistoryReturnedCount: Long = 0L,
    public val unboundedBlockedCount: Long = 0L,
    public val cancelledHistoryFetchCount: Long = 0L,
    public val legitimateShortZeroReadCount: Long = 0L,
    public val staleResponseDroppedCount: Long = 0L,
    public val preloadTakeoverCount: Long = 0L,
    public val budgetExpiredCount: Long = 0L,
    public val streamFrameCount: Long = 0L,
    public val cacheL1Hits: Long = 0L,
    public val cacheL2Hits: Long = 0L,
    public val cacheMisses: Long = 0L,
    public val preloadQueued: Long = 0L,
    public val preloadFetched: Long = 0L,
    public val preloadUsefulHits: Long = 0L,
    public val preloadSkippedBudget: Long = 0L,
    public val preloadNegativeCached: Long = 0L,
    public val preloadPreempted: Long = 0L,
    public val preloadWastedBytes: Long = 0L,
    public val sharedReadHits: Long = 0L,
    public val wrongReuseCount: Long = 0L,
    public val graceRejoinHits: Long = 0L,
    public val wastedCancelBytes: Long = 0L,
    public val duplicateDecodeCount: Long = 0L,
    public val poolResetsByReason: Map<String, Long> = emptyMap(),
    public val poolResetTriggeredCount: Long = 0L,
    public val poolResetSuppressedCount: Long = 0L,
    public val poolResetActualReplacedCount: Long = 0L,
    public val poolResetPostFirstSuccessCount: Long = 0L,
    public val poolResetPostFirstFailureCount: Long = 0L,
    public val workspaceInfosBySource: Map<String, Long> = emptyMap(),
    public val physicalHttpAttemptCount: Long = 0L,
    public val schedulerExecutedRpcCount: Long = 0L,
    public val schedulerBypassByReason: Map<String, Long> = emptyMap(),
    public val evictionsByReason: Map<String, Long> = emptyMap(),
    public val failuresByCategory: Map<DiagnosticFailureCategory, Long> = emptyMap(),
)

/**
 * Bounded, privacy-safe, process-wide operation trace shared across KMP protocol and domain
 * layers (and surfaced identically on iOS and Android via `connectionDiagnosticsReport()`).
 *
 * Strictly records anonymous metadata only: conversation and host identifiers are hashed to
 * 8-hex tags (`c#<hex>`, `h#<hex>`) and never contain raw session IDs, user identities, tokens,
 * hostnames, or message content.
 */
public class OperationDiagnosticTrace(
    private val maxRecords: Int = DEFAULT_MAX_RECORDS,
) {
    private data class TraceState(
        val nextOpSeq: Long = 1L,
        val stepTimings: Map<String, String> = emptyMap(),
        val activeOperations: Map<String, ActiveDiagnosticOperation> = emptyMap(),
        val records: List<DiagnosticEventRecord> = emptyList(),
        val targetSelectionRecords: List<TargetSelectionTraceRecord> = emptyList(),
        val counters: OperationDiagnosticCounters = OperationDiagnosticCounters(),
    )

    private val state = MutableStateFlow(TraceState())

    /** Allocates a fresh anonymous operation correlation ID (`op-<seq>`). */
    public fun nextOperationId(): String {
        val prev = state.getAndUpdate { it.copy(nextOpSeq = it.nextOpSeq + 1L) }
        return "op-${prev.nextOpSeq}"
    }

    public fun recordsSnapshot(): List<DiagnosticEventRecord> = state.value.records

    public fun targetSelectionRecordsSnapshot(): List<TargetSelectionTraceRecord> =
        state.value.targetSelectionRecords

    public fun countersSnapshot(): OperationDiagnosticCounters = state.value.counters

    public fun activeOperationsSnapshot(): List<ActiveDiagnosticOperation> =
        state.value.activeOperations.values.toList()

    public fun startActiveOperation(op: ActiveDiagnosticOperation) {
        state.update { prev ->
            val next = prev.activeOperations.toMutableMap()
            next[op.opId] = op
            if (next.size > maxRecords) next.remove(next.keys.first())
            prev.copy(activeOperations = next)
        }
    }

    public fun finishActiveOperation(opId: String) {
        state.update { prev ->
            if (opId !in prev.activeOperations) return@update prev
            prev.copy(activeOperations = prev.activeOperations - opId)
        }
    }

    internal fun finishStepTiming(id: String, timing: StepReadTiming) {
        val line = timing.line()
        state.update { prev ->
            val recent = prev.stepTimings.toMutableMap()
            recent[id] = line
            if (recent.size > maxRecords) recent.remove(recent.keys.first())
            prev.copy(stepTimings = recent)
        }
    }

    public fun resetForTesting() {
        state.value = TraceState()
    }

    public fun record(record: DiagnosticEventRecord) {
        state.update { prev ->
            val nextFailures = if (record.failureCategory != DiagnosticFailureCategory.NONE) {
                val existing = prev.counters.failuresByCategory[record.failureCategory] ?: 0L
                prev.counters.failuresByCategory + (record.failureCategory to (existing + 1L))
            } else {
                prev.counters.failuresByCategory
            }
            prev.copy(
                records = (prev.records + record).takeLast(maxRecords),
                counters = prev.counters.copy(failuresByCategory = nextFailures),
            )
        }
    }

    public fun recordHistoryFetch(isFullHistory: Boolean) {
        recordHistoryFetchBucket(
            if (isFullHistory) HistoryFetchBucket.FULL_RETURNED else HistoryFetchBucket.BOUNDED,
        )
    }

    public fun recordHistoryFetchBucket(bucket: HistoryFetchBucket) {
        state.update { prev ->
            val c = prev.counters
            prev.copy(
                counters = when (bucket) {
                    HistoryFetchBucket.UNBOUNDED_ATTEMPT -> c.copy(
                        unboundedAttemptCount = c.unboundedAttemptCount + 1L,
                        fullHistoryFetchCount = c.fullHistoryFetchCount + 1L,
                    )
                    HistoryFetchBucket.FULL_RETURNED -> c.copy(
                        fullHistoryReturnedCount = c.fullHistoryReturnedCount + 1L,
                        fullResponseCount = c.fullResponseCount + 1L,
                        fullHistoryFetchCount = c.fullHistoryFetchCount + 1L,
                    )
                    HistoryFetchBucket.BOUNDED -> c.copy(
                        boundedPageFetchCount = c.boundedPageFetchCount + 1L,
                    )
                    HistoryFetchBucket.BLOCKED -> c.copy(
                        unboundedBlockedCount = c.unboundedBlockedCount + 1L,
                    )
                    HistoryFetchBucket.CANCELLED -> c.copy(
                        cancelledHistoryFetchCount = c.cancelledHistoryFetchCount + 1L,
                    )
                },
            )
        }
    }

    public fun recordUnboundedAttempt(blocked: Boolean) {
        state.update { prev ->
            val c = prev.counters
            prev.copy(
                counters = if (blocked) {
                    c.copy(unboundedBlockedCount = c.unboundedBlockedCount + 1L)
                } else {
                    c.copy(unboundedAttemptCount = c.unboundedAttemptCount + 1L)
                },
            )
        }
    }

    /** Records an unbounded `[0, *)` or open-ended `offset=0` read attempt at dispatch time. */
    public fun recordUnboundedAttempt(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    unboundedAttemptCount = prev.counters.unboundedAttemptCount + count,
                ),
            )
        }
    }

    /** Records a full/oversized trajectory response returned from the server. */
    public fun recordFullResponse(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    fullResponseCount = prev.counters.fullResponseCount + count,
                ),
            )
        }
    }

    public fun recordLegitimateShortZeroRead() {
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    legitimateShortZeroReadCount = prev.counters.legitimateShortZeroReadCount + 1L,
                ),
            )
        }
    }

    public fun recordStaleResponseDropped() {
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    staleResponseDroppedCount = prev.counters.staleResponseDroppedCount + 1L,
                ),
            )
        }
    }

    public fun recordPreloadTakeover() {
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    preloadTakeoverCount = prev.counters.preloadTakeoverCount + 1L,
                ),
            )
        }
    }

    public fun recordBudgetExpired() {
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    budgetExpiredCount = prev.counters.budgetExpiredCount + 1L,
                ),
            )
        }
    }

    /** Records a bounded trajectory/page read dispatch or completion. */
    public fun recordBoundedRead(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    boundedReadCount = prev.counters.boundedReadCount + count,
                ),
            )
        }
    }

    /** Records a read attempt rejected locally by boundedness invariants or remotely by error. */
    public fun recordReadRejected(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    rejectedCount = prev.counters.rejectedCount + count,
                ),
            )
        }
    }

    /** Records a read attempt cancelled before completion. */
    public fun recordReadCancelled(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    cancelledCount = prev.counters.cancelledCount + count,
                ),
            )
        }
    }

    /** Records an anonymized target-selection decision (`originalTarget`, `pinnedTarget`, `finalTarget`, `selectionReason`). */
    public fun recordTargetSelection(
        originalTargetRaw: String?,
        pinnedTargetRaw: String?,
        finalTargetRaw: String?,
        selectionReason: String,
        isWrite: Boolean = false,
        cascadeId: String? = null,
        timestampEpochMs: Long = currentTimeMillis(),
    ) {
        val rec = TargetSelectionTraceRecord(
            timestampEpochMs = timestampEpochMs,
            originalTarget = anonymizeTag("h", originalTargetRaw) ?: "none",
            pinnedTarget = anonymizeTag("h", pinnedTargetRaw) ?: "none",
            finalTarget = anonymizeTag("h", finalTargetRaw) ?: "none",
            selectionReason = sanitizeToken(selectionReason, fallback = "unknown"),
            isWrite = isWrite,
            conversationTag = anonymizeTag("c", cascadeId),
        )
        state.update { prev ->
            prev.copy(
                targetSelectionRecords = (prev.targetSelectionRecords + rec).takeLast(MAX_TARGET_SELECTION_RECORDS),
            )
        }
    }

    public fun recordStreamFrame(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(counters = prev.counters.copy(streamFrameCount = prev.counters.streamFrameCount + count))
        }
    }

    public fun recordCacheLookup(tier: CacheLookupTier) {
        state.update { prev ->
            val c = prev.counters
            prev.copy(
                counters = when (tier) {
                    CacheLookupTier.L1_MEMORY -> c.copy(cacheL1Hits = c.cacheL1Hits + 1L)
                    CacheLookupTier.L2_DISK -> c.copy(cacheL2Hits = c.cacheL2Hits + 1L)
                    CacheLookupTier.MISS -> c.copy(cacheMisses = c.cacheMisses + 1L)
                },
            )
        }
    }

    public fun recordCacheEviction(reason: String, count: Int = 1) {
        if (count <= 0) return
        val key = sanitizeToken(reason, fallback = "evict")
        state.update { prev ->
            val existing = prev.counters.evictionsByReason[key] ?: 0L
            prev.copy(
                counters = prev.counters.copy(
                    evictionsByReason = prev.counters.evictionsByReason + (key to (existing + count)),
                ),
            )
        }
    }

    public fun recordPoolReset(
        reason: String,
        includeStreaming: Boolean,
        includeUnary: Boolean = true,
        outcome: PoolResetEvaluationOutcome = PoolResetEvaluationOutcome.ALLOWED_EVICTED,
    ) {
        val base = sanitizeToken(reason, fallback = "reset")
        val scopeLabel = when {
            includeUnary && includeStreaming -> "all"
            includeStreaming -> "stream"
            includeUnary -> "unary"
            else -> "none"
        }
        val key = "$base($scopeLabel)"
        state.update { prev ->
            val c = prev.counters
            val isSuppressed = outcome == PoolResetEvaluationOutcome.SUPPRESSED_NON_TRANSPORT ||
                outcome == PoolResetEvaluationOutcome.SUPPRESSED_RATE_LIMITED ||
                outcome == PoolResetEvaluationOutcome.SUPPRESSED_COALESCED
            val nextMap = if (isSuppressed) {
                c.poolResetsByReason
            } else {
                val existing = c.poolResetsByReason[key] ?: 0L
                c.poolResetsByReason + (key to (existing + 1L))
            }
            prev.copy(
                counters = c.copy(
                    poolResetsByReason = nextMap,
                    poolResetTriggeredCount = c.poolResetTriggeredCount + 1L,
                    poolResetSuppressedCount = c.poolResetSuppressedCount + if (isSuppressed) 1L else 0L,
                    poolResetActualReplacedCount = c.poolResetActualReplacedCount +
                        if (outcome == PoolResetEvaluationOutcome.ALLOWED_REPLACED) 1L else 0L,
                ),
            )
        }
    }

    public fun recordPoolResetPostOutcome(succeeded: Boolean) {
        state.update { prev ->
            val c = prev.counters
            prev.copy(
                counters = if (succeeded) {
                    c.copy(poolResetPostFirstSuccessCount = c.poolResetPostFirstSuccessCount + 1L)
                } else {
                    c.copy(poolResetPostFirstFailureCount = c.poolResetPostFirstFailureCount + 1L)
                },
            )
        }
    }

    public fun recordWorkspaceInfosAttempt(source: WorkspaceProbeSource) {
        val key = source.label
        state.update { prev ->
            val existing = prev.counters.workspaceInfosBySource[key] ?: 0L
            prev.copy(
                counters = prev.counters.copy(
                    workspaceInfosBySource = prev.counters.workspaceInfosBySource + (key to (existing + 1L)),
                ),
            )
        }
    }

    public fun recordPhysicalHttpAttempt(scheduledViaScheduler: Boolean, bypassReason: String? = null) {
        state.update { prev ->
            val c = prev.counters
            val nextBypass = if (!scheduledViaScheduler) {
                val key = sanitizeToken(bypassReason ?: "unwired", fallback = "unwired")
                val existing = c.schedulerBypassByReason[key] ?: 0L
                c.schedulerBypassByReason + (key to (existing + 1L))
            } else {
                c.schedulerBypassByReason
            }
            prev.copy(
                counters = c.copy(
                    physicalHttpAttemptCount = c.physicalHttpAttemptCount + 1L,
                    schedulerExecutedRpcCount = c.schedulerExecutedRpcCount + if (scheduledViaScheduler) 1L else 0L,
                    schedulerBypassByReason = nextBypass,
                ),
            )
        }
    }

    public fun recordPreloadOutcome(outcome: PreloadDiagnosticOutcome, wastedBytes: Long = 0L) {
        state.update { prev ->
            val c = prev.counters
            val next = when (outcome) {
                PreloadDiagnosticOutcome.QUEUED -> c.copy(preloadQueued = c.preloadQueued + 1L)
                PreloadDiagnosticOutcome.FETCHED -> c.copy(preloadFetched = c.preloadFetched + 1L)
                PreloadDiagnosticOutcome.USEFUL_HIT -> c.copy(preloadUsefulHits = c.preloadUsefulHits + 1L)
                PreloadDiagnosticOutcome.SKIPPED_BUDGET -> c.copy(preloadSkippedBudget = c.preloadSkippedBudget + 1L)
                PreloadDiagnosticOutcome.NEGATIVE_CACHED -> c.copy(preloadNegativeCached = c.preloadNegativeCached + 1L)
                PreloadDiagnosticOutcome.PREEMPTED -> c.copy(preloadPreempted = c.preloadPreempted + 1L)
            }
            prev.copy(
                counters = if (wastedBytes > 0L) {
                    next.copy(preloadWastedBytes = next.preloadWastedBytes + wastedBytes)
                } else {
                    next
                },
            )
        }
    }

    public fun recordSharedReadHit(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(counters = prev.counters.copy(sharedReadHits = prev.counters.sharedReadHits + count))
        }
    }

    public fun recordWrongReuse(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(counters = prev.counters.copy(wrongReuseCount = prev.counters.wrongReuseCount + count))
        }
    }

    public fun recordGraceRejoinHit(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(counters = prev.counters.copy(graceRejoinHits = prev.counters.graceRejoinHits + count))
        }
    }

    public fun recordWastedCancelBytes(bytes: Long) {
        if (bytes <= 0L) return
        state.update { prev ->
            prev.copy(counters = prev.counters.copy(wastedCancelBytes = prev.counters.wastedCancelBytes + bytes))
        }
    }

    public fun recordDuplicateDecode(count: Long = 1L) {
        if (count <= 0L) return
        state.update { prev ->
            prev.copy(counters = prev.counters.copy(duplicateDecodeCount = prev.counters.duplicateDecodeCount + count))
        }
    }

    /** Formats concise, anonymized diagnostic lines for `connectionDiagnosticsReport()`. */
    public fun formatReportLines(nowMs: Long, maxRecentLines: Int = DEFAULT_REPORT_RECENT_LINES): List<String> {
        val snap = state.value
        val c = snap.counters
        val hasAnyCounter = c.boundedPageFetchCount > 0L ||
            c.fullHistoryFetchCount > 0L ||
            c.unboundedAttemptCount > 0L ||
            c.fullResponseCount > 0L ||
            c.boundedReadCount > 0L ||
            c.rejectedCount > 0L ||
            c.cancelledCount > 0L ||
            c.fullHistoryReturnedCount > 0L ||
            c.unboundedBlockedCount > 0L ||
            c.cancelledHistoryFetchCount > 0L ||
            c.legitimateShortZeroReadCount > 0L ||
            c.staleResponseDroppedCount > 0L ||
            c.preloadTakeoverCount > 0L ||
            c.budgetExpiredCount > 0L ||
            c.streamFrameCount > 0L ||
            c.cacheL1Hits > 0L ||
            c.cacheL2Hits > 0L ||
            c.cacheMisses > 0L ||
            c.preloadFetched > 0L ||
            c.sharedReadHits > 0L ||
            c.wrongReuseCount > 0L ||
            c.graceRejoinHits > 0L ||
            c.wastedCancelBytes > 0L ||
            c.duplicateDecodeCount > 0L ||
            c.poolResetsByReason.isNotEmpty() ||
            c.poolResetTriggeredCount > 0L ||
            c.workspaceInfosBySource.isNotEmpty() ||
            c.physicalHttpAttemptCount > 0L ||
            c.failuresByCategory.isNotEmpty()
        if (snap.records.isEmpty() && snap.activeOperations.isEmpty() && snap.targetSelectionRecords.isEmpty() && !hasAnyCounter) return emptyList()

        return buildList {
            add(
                "Operation Counters: boundedPages=${c.boundedPageFetchCount} fullHistory=${c.fullHistoryFetchCount} " +
                    "unboundedAttempts=${c.unboundedAttemptCount} fullResp=${c.fullResponseCount} " +
                    "boundedReads=${c.boundedReadCount} rejected=${c.rejectedCount} " +
                    "blocked=${c.unboundedBlockedCount} cancelled=${c.cancelledCount} " +
                    "(fullReturned=${c.fullHistoryReturnedCount},short0=${c.legitimateShortZeroReadCount}) " +
                    "streamFrames=${c.streamFrameCount} | cache(L1=${c.cacheL1Hits},L2=${c.cacheL2Hits},miss=${c.cacheMisses})",
            )
            if (c.staleResponseDroppedCount > 0L || c.preloadTakeoverCount > 0L || c.budgetExpiredCount > 0L) {
                add(
                    "First-Open Guards: preloadTakeover=${c.preloadTakeoverCount} budgetExpired=${c.budgetExpiredCount} " +
                        "staleDropped=${c.staleResponseDroppedCount}",
                )
            }
            if (snap.activeOperations.isNotEmpty()) {
                add("Active In-Flight Operations (${snap.activeOperations.size}):")
                for (active in snap.activeOperations.values.take(8)) {
                    add("  ${active.formatLine(nowMs)}")
                }
            }
            if (c.preloadQueued > 0L || c.preloadFetched > 0L || c.preloadSkippedBudget > 0L || c.preloadNegativeCached > 0L) {
                add(
                    "Preload Stats: queued=${c.preloadQueued} fetched=${c.preloadFetched} useful=${c.preloadUsefulHits} " +
                        "skippedBudget=${c.preloadSkippedBudget} negCached=${c.preloadNegativeCached} " +
                        "preempted=${c.preloadPreempted} wastedKB=${c.preloadWastedBytes / 1_024L}",
                )
            }
            if (c.sharedReadHits > 0L || c.wrongReuseCount > 0L || c.graceRejoinHits > 0L || c.wastedCancelBytes > 0L || c.duplicateDecodeCount > 0L) {
                add(
                    "Read Coalescing: sharedHits=${c.sharedReadHits} graceRejoin=${c.graceRejoinHits} " +
                        "wrongReuse=${c.wrongReuseCount} dupDecode=${c.duplicateDecodeCount} " +
                        "wastedCancelKB=${c.wastedCancelBytes / 1_024L}",
                )
            }
            if (c.failuresByCategory.isNotEmpty()) {
                val summary = c.failuresByCategory.entries
                    .sortedByDescending { it.value }
                    .joinToString(" ") { "${it.key.label}=${it.value}" }
                add("Failure Taxonomy: $summary")
            }
            if (c.poolResetsByReason.isNotEmpty() || c.poolResetTriggeredCount > 0L) {
                val summary = c.poolResetsByReason.entries
                    .sortedByDescending { it.value }
                    .take(8)
                    .joinToString(" ") { "${it.key}=${it.value}" }
                val governance = "triggered=${c.poolResetTriggeredCount} suppressed=${c.poolResetSuppressedCount} " +
                    "replaced=${c.poolResetActualReplacedCount} postOk=${c.poolResetPostFirstSuccessCount} " +
                    "postFail=${c.poolResetPostFirstFailureCount}"
                add(if (summary.isNotEmpty()) "Pool Resets By Reason: $summary | $governance" else "Pool Reset Governance: $governance")
            }
            if (c.workspaceInfosBySource.isNotEmpty()) {
                val breakdown = c.workspaceInfosBySource.entries
                    .sortedByDescending { it.value }
                    .joinToString(" ") { "${it.key}=${it.value}" }
                add("GetWorkspaceInfos Sources (global): $breakdown")
            }
            if (c.physicalHttpAttemptCount > 0L) {
                val bypassSummary = if (c.schedulerBypassByReason.isEmpty()) {
                    "none"
                } else {
                    c.schedulerBypassByReason.entries.sortedByDescending { it.value }.joinToString(" ") { "${it.key}=${it.value}" }
                }
                add(
                    "HTTP vs Scheduler Parity: physicalHttp=${c.physicalHttpAttemptCount} " +
                        "scheduled=${c.schedulerExecutedRpcCount} bypass=[$bypassSummary]",
                )
            }
            if (c.evictionsByReason.isNotEmpty()) {
                val summary = c.evictionsByReason.entries
                    .sortedByDescending { it.value }
                    .take(6)
                    .joinToString(" ") { "${it.key}=${it.value}" }
                add("Cache Evictions: $summary")
            }
            if (snap.targetSelectionRecords.isNotEmpty()) {
                val recentTargets = snap.targetSelectionRecords.takeLast(8).asReversed()
                add("Target Selection Trace (${recentTargets.size}/${snap.targetSelectionRecords.size}):")
                for (rec in recentTargets) {
                    add("  ${rec.formatLine(nowMs)}")
                }
            }
            if (snap.records.isNotEmpty()) {
                val recent = snap.records.takeLast(maxRecentLines).asReversed()
                add("Correlated Operations (${recent.size}/${snap.records.size}):")
                for (rec in recent) {
                    add("  ${rec.formatLine(nowMs)}")
                    snap.stepTimings[rec.opId]?.let { add("    ${rec.opId} stages (+ms): $it") }
                }
            }
            if (this@OperationDiagnosticTrace === shared) {
                addAll(MessageDeliveryDiagnostics.shared.formatReportLines(nowMs))
            }
        }
    }

    public companion object {
        /** Process-wide operation trace shared across coordinator and RPC client instances. */
        public val shared: OperationDiagnosticTrace = OperationDiagnosticTrace()

        public const val DEFAULT_MAX_RECORDS: Int = 160
        public const val MAX_TARGET_SELECTION_RECORDS: Int = 64
        public const val DEFAULT_REPORT_RECENT_LINES: Int = 20

        /**
         * Deterministically hashes an identifier (`cascadeId`, `hostKey`, etc.) into a compact
         * anonymous tag (`c#1a2b3c4d`) using 32-bit FNV-1a so diagnostics correlate events without
         * exposing real session IDs, hostnames, emails, or account tokens.
         */
        public fun anonymizeTag(prefix: String, raw: String?): String? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            var hash = 0x811c9dc5u
            for (ch in trimmed) {
                hash = hash xor ch.code.toUInt()
                hash *= 0x01000193u
            }
            val hex = hash.toString(16).padStart(8, '0')
            return "$prefix#$hex"
        }

        /** Classifies any thrown error into the standardized Section 8.3 failure taxonomy. */
        public fun classifyThrowable(
            error: Throwable,
            isOfflineBlocked: Boolean = false,
        ): Pair<DiagnosticFailureCategory, Int?> {
            if (isOfflineBlocked) return DiagnosticFailureCategory.LOCAL_OFFLINE_BLOCKED to null
            if (error is CancellationException) return DiagnosticFailureCategory.CANCELLED to null
            when (error) {
                is AntigravityRpcError.Unauthorized -> return DiagnosticFailureCategory.AUTH_ERROR to 401
                is AntigravityRpcError.DecodingError -> return DiagnosticFailureCategory.DECODE_ERROR to null
                is AntigravityRpcError.InvalidEndpoint -> return DiagnosticFailureCategory.TRANSPORT_ERROR to null
                is AntigravityRpcError.InteractionRejected -> return DiagnosticFailureCategory.HTTP_ERROR to 400
                is AntigravityRpcError.HttpError -> {
                    val code = error.statusCode
                    val lower = error.body.lowercase()
                    return when {
                        code == 503 && (lower.startsWith("circuit_open:") ||
                            lower == "selected antigravity desktop host is offline") ->
                            DiagnosticFailureCategory.LOCAL_OFFLINE_BLOCKED to null
                        code == 504 && lower.startsWith("proxycommand/") && lower.endsWith(" timed out") ->
                            DiagnosticFailureCategory.CLIENT_TIMEOUT to null
                        code == 401 || code == 403 -> DiagnosticFailureCategory.AUTH_ERROR to code
                        ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) ||
                            lower.contains("tunnel session closed") ||
                            lower.contains("tunnel unavailable") ->
                            DiagnosticFailureCategory.TUNNEL_UNAVAILABLE to code
                        ProtocolCompatibilityEngine.isMethodUnimplementedResponse(code, error.body) ||
                            AntigravityKmpRpcClient.isBinaryProtobufUnsupportedError(error) ->
                            DiagnosticFailureCategory.PROTOCOL_UNSUPPORTED to code
                        code == 408 || (code == 504 && lower.contains("client timeout")) ->
                            DiagnosticFailureCategory.CLIENT_TIMEOUT to code
                        else -> DiagnosticFailureCategory.HTTP_ERROR to code
                    }
                }
                else -> {
                    val msg = (error.message ?: error::class.simpleName ?: "").lowercase()
                    return when {
                        msg.contains("local offline") || msg.contains("offline cache") ->
                            DiagnosticFailureCategory.LOCAL_OFFLINE_BLOCKED to null
                        msg.contains("timeout") || msg.contains("timed out") ->
                            DiagnosticFailureCategory.CLIENT_TIMEOUT to null
                        msg.contains("cancel") ->
                            DiagnosticFailureCategory.CANCELLED to null
                        else -> DiagnosticFailureCategory.TRANSPORT_ERROR to null
                    }
                }
            }
        }

        private fun sanitizeToken(raw: String, fallback: String): String {
            val cleaned = raw.trim()
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .take(40)
            return cleaned.ifEmpty { fallback }
        }
    }
}
