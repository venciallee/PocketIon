package dev.antigravity.shared.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.Throws
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal class ActiveSchedulerPermitElement(
    val scheduler: UnifiedTaskNetworkScheduler,
    val permit: SchedulerPermit,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ActiveSchedulerPermitElement>
}

/**
 * Six-lane priority hierarchy for all mobile network and background tasks (P0 highest .. P5 lowest).
 */
public enum class SchedulerPriority(public val rank: Int) {
    /** Send, approval, cancel, and blocking auth/recovery. Never starved behind background work. */
    P0_INTERACTIVE_CRITICAL(0),
    /** Active chat first screen, live catch-up, and explicit user history paging. */
    P1_ACTIVE_CHAT(1),
    /** Essential summary sync, Waiting & Completed+Unread preparation. */
    P2_ESSENTIAL_SYNC(2),
    /** Running conversation incremental background preload. */
    P3_RUNNING_PRELOAD(3),
    /** List/project metadata, slash commands, workspaces. */
    P4_METADATA(4),
    /** Cache maintenance and low-priority housekeeping. */
    P5_MAINTENANCE(5),
}

/**
 * Resource class isolating interactive writes, ordinary unary reads, single-slot bulk downloads,
 * long-lived push/agent streams, and local cache maintenance.
 */
public enum class SchedulerResourceClass {
    INTERACTIVE_WRITE,
    ORDINARY_READ,
    BULK_RESPONSE,
    LONG_STREAM,
    LOCAL_MAINTENANCE,
}

/**
 * Semantic intent of a scheduled task. The same underlying RPC method (e.g. step history fetch)
 * receives different priority, resource class, and speculative gating depending on intent.
 */
public enum class SchedulerTaskIntent(
    public val defaultPriority: SchedulerPriority,
    public val defaultResourceClass: SchedulerResourceClass,
    public val isSpeculative: Boolean,
    public val defaultCancelable: Boolean,
    public val defaultMergeable: Boolean,
) {
    SEND_MESSAGE(
        defaultPriority = SchedulerPriority.P0_INTERACTIVE_CRITICAL,
        defaultResourceClass = SchedulerResourceClass.INTERACTIVE_WRITE,
        isSpeculative = false,
        defaultCancelable = false,
        defaultMergeable = false,
    ),
    APPROVAL(
        defaultPriority = SchedulerPriority.P0_INTERACTIVE_CRITICAL,
        defaultResourceClass = SchedulerResourceClass.INTERACTIVE_WRITE,
        isSpeculative = false,
        defaultCancelable = false,
        defaultMergeable = false,
    ),
    /** P0-Sync approval discovery, running-session approval catch-up, and pre-submit verification. */
    APPROVAL_DISCOVERY_SYNC(
        defaultPriority = SchedulerPriority.P0_INTERACTIVE_CRITICAL,
        defaultResourceClass = SchedulerResourceClass.INTERACTIVE_WRITE,
        isSpeculative = false,
        defaultCancelable = true,
        defaultMergeable = true,
    ),
    CANCEL_OPERATION(
        defaultPriority = SchedulerPriority.P0_INTERACTIVE_CRITICAL,
        defaultResourceClass = SchedulerResourceClass.INTERACTIVE_WRITE,
        isSpeculative = false,
        defaultCancelable = false,
        defaultMergeable = false,
    ),
    AUTH_RECOVERY(
        defaultPriority = SchedulerPriority.P0_INTERACTIVE_CRITICAL,
        defaultResourceClass = SchedulerResourceClass.INTERACTIVE_WRITE,
        isSpeculative = false,
        defaultCancelable = false,
        defaultMergeable = true,
    ),
    OPEN_CHAT_FIRST_SCREEN(
        defaultPriority = SchedulerPriority.P1_ACTIVE_CHAT,
        defaultResourceClass = SchedulerResourceClass.ORDINARY_READ,
        isSpeculative = false,
        defaultCancelable = true,
        defaultMergeable = true,
    ),
    LIVE_STREAM(
        defaultPriority = SchedulerPriority.P1_ACTIVE_CHAT,
        defaultResourceClass = SchedulerResourceClass.LONG_STREAM,
        isSpeculative = false,
        defaultCancelable = true,
        defaultMergeable = false,
    ),
    USER_PAGE_HISTORY(
        defaultPriority = SchedulerPriority.P1_ACTIVE_CHAT,
        defaultResourceClass = SchedulerResourceClass.ORDINARY_READ,
        isSpeculative = false,
        defaultCancelable = true,
        defaultMergeable = true,
    ),
    ESSENTIAL_SUMMARY_SYNC(
        defaultPriority = SchedulerPriority.P2_ESSENTIAL_SYNC,
        defaultResourceClass = SchedulerResourceClass.ORDINARY_READ,
        isSpeculative = false,
        defaultCancelable = true,
        defaultMergeable = true,
    ),
    WAITING_OR_COMPLETED_UNREAD_PREP(
        defaultPriority = SchedulerPriority.P2_ESSENTIAL_SYNC,
        defaultResourceClass = SchedulerResourceClass.BULK_RESPONSE,
        isSpeculative = true,
        defaultCancelable = true,
        defaultMergeable = true,
    ),
    RUNNING_INCREMENTAL_PRELOAD(
        defaultPriority = SchedulerPriority.P3_RUNNING_PRELOAD,
        defaultResourceClass = SchedulerResourceClass.BULK_RESPONSE,
        isSpeculative = true,
        defaultCancelable = true,
        defaultMergeable = true,
    ),
    LIST_OR_PROJECT_METADATA(
        defaultPriority = SchedulerPriority.P4_METADATA,
        defaultResourceClass = SchedulerResourceClass.ORDINARY_READ,
        isSpeculative = false,
        defaultCancelable = true,
        defaultMergeable = true,
    ),
    CACHE_MAINTENANCE(
        defaultPriority = SchedulerPriority.P5_MAINTENANCE,
        defaultResourceClass = SchedulerResourceClass.LOCAL_MAINTENANCE,
        isSpeculative = true,
        defaultCancelable = true,
        defaultMergeable = true,
    ),
}

/**
 * Full scheduling metadata attached to every task submitted to [UnifiedTaskNetworkScheduler].
 */
public data class ScheduledTaskDescriptor(
    public val intent: SchedulerTaskIntent,
    public val rpcMethod: String,
    public val accountKey: String = "default",
    public val hostKey: String = "default-host",
    public val cascadeId: String? = null,
    public val consumer: String = "coordinator",
    public val priority: SchedulerPriority = intent.defaultPriority,
    public val deadlineMs: Long? = null,
    public val estimatedBytes: Long = 0L,
    public val cancelable: Boolean = intent.defaultCancelable,
    public val mergeable: Boolean = intent.defaultMergeable,
    public val resourceClass: SchedulerResourceClass = intent.defaultResourceClass,
    public val idempotencyKey: String? = null,
    public val generation: Long = 0L,
    public val isSpeculative: Boolean = intent.isSpeculative,
)

/** Reason a scheduled task was rejected before execution. */
public enum class SchedulerRejectReason {
    SPECULATIVE_DISABLED,
    CONGESTION_SHED,
    DEADLINE_EXPIRED,
    PREEMPTED,
}

/** Thrown when a speculative or expired task is shed or rejected by the scheduler. */
public class SchedulerRejectedException(
    public val reason: SchedulerRejectReason,
    message: String = "Task rejected by scheduler: ${reason.name}",
) : IllegalStateException(message)

/**
 * Active permit lease handed to a running task. Released automatically by [UnifiedTaskNetworkScheduler.execute]
 * immediately upon task completion or failure (never held across backoff sleeps).
 */
public data class SchedulerPermit(
    public val permitId: Long,
    public val hostKey: String,
    public val resourceClass: SchedulerResourceClass,
    public val effectivePriority: SchedulerPriority,
    public val enqueuedAtMs: Long,
    public val grantedAtMs: Long,
    public val queueWaitMs: Long,
    public val reservedBytes: Long,
    public val wasAgePromoted: Boolean,
    /** Set for ordinary reads only. */
    public val readLane: ReadLane? = null,
    /** Reads and downloads on this host, this one included, when the permit was granted. */
    public val competingReads: Int = 0,
)

/** Per-host anonymized scheduler status snapshot. */
public data class HostSchedulerDiagnostics(
    public val hostTag: String,
    public val effectiveTier: NetworkQualityTier,
    public val congestionLevel: CongestionLevel,
    public val speculativePreloadPaused: Boolean,
    public val activeInteractive: Int,
    public val activeOrdinaryReads: Int,
    public val activeBulkResponses: Int,
    public val activeLongStreams: Int,
    public val inFlightBytes: Long,
    /** Reads this host may run at once right now: the guaranteed places plus the shared ones. */
    public val ordinaryReadConcurrencyCap: Int,
)

/** Immutable scheduler diagnostics snapshot for Section 10 observability and regression assertions. */
public data class SchedulerDiagnosticsSnapshot(
    public val totalExecuted: Long = 0L,
    public val totalRejected: Long = 0L,
    public val expiredSpeculativeDropped: Long = 0L,
    public val speculativeDisabledDrops: Long = 0L,
    public val congestionShedDrops: Long = 0L,
    public val decodeBackpressurePauses: Long = 0L,
    public val agePromotions: Long = 0L,
    public val lastQueueWaitMs: Long = 0L,
    public val maxQueueWaitMs: Long = 0L,
    public val avgQueueWaitMs: Long = 0L,
    public val globalInFlightBytes: Long = 0L,
    public val globalDecodeBacklog: Int = 0,
    public val decodeBackpressureActive: Boolean = false,
    public val queuedCount: Int = 0,
    public val activeByClass: Map<SchedulerResourceClass, Int> = emptyMap(),
    public val preloadHitCount: Long = 0L,
    public val preloadTotalCount: Long = 0L,
    public val wastedPreloadBytes: Long = 0L,
    public val hosts: List<HostSchedulerDiagnostics> = emptyList(),
) {
    public fun formatCompactLine(): String =
        "Scheduler: exec=$totalExecuted rej=$totalRejected qWait(last=${lastQueueWaitMs}ms,max=${maxQueueWaitMs}ms,avg=${avgQueueWaitMs}ms) " +
            "queued=$queuedCount decodeBacklog=$globalDecodeBacklog(bp=$decodeBackpressureActive) " +
            "ageProm=$agePromotions expDrop=$expiredSpeculativeDropped " +
            "preloadHits=$preloadHitCount/$preloadTotalCount wastedKB=${wastedPreloadBytes / 1_024L}"
}

/**
 * Configuration knobs for [UnifiedTaskNetworkScheduler].
 */
public data class SchedulerBudgetConfig(
    public val maxPerHostInteractive: Int = 2,
    public val globalInteractiveCap: Int = 4,
    public val maxPerHostBulk: Int = 1,
    public val globalBulkCap: Int = 2,
    /** Limits shared reads across all hosts. The guaranteed places of [ReadLane] do not count. */
    public val globalOrdinaryReadCap: Int = 6,
    public val maxPerHostLongStreams: Int = 2,
    public val globalLongStreamCap: Int = 6,
    public val maxLocalMaintenance: Int = 2,
    public val perHostInFlightBytesCap: Long = 4L * 1024L * 1024L,
    public val globalInFlightBytesCap: Long = 8L * 1024L * 1024L,
    public val agePromotionIntervalMs: Long = 1_500L,
    public val decodePauseWatermark: Int = 16,
    public val decodeResumeWatermark: Int = 8,
    public val congestionRecoveryHoldMs: Long = AdaptiveCongestionController.DEFAULT_RECOVERY_HOLD_MS,
    public val congestionMinHealthySamples: Int = AdaptiveCongestionController.DEFAULT_MIN_HEALTHY_SAMPLES,
)

/**
 * Unified Task & Network Scheduler with:
 * - Six priority lanes (P0..P5) where the same RPC gets different priority by [SchedulerTaskIntent]
 * - Reserved interactive capacity (P0 never starved behind background preloads, yet burst-bounded)
 * - Per-Desktop independent budgets + global cap (1 bulk response per Desktop, long streams isolated)
 * - Guaranteed read places for the list, the open chat and the status check ([ReadLane]), plus shared
 *   places that follow measured answers ([AdaptiveReadLimit]); waiting in our own line never counts
 *   as a bad network
 * - Age-promotion for starved essential tasks & automatic dropping of expired speculative preloads
 * - Reverse decode backpressure pausing new bulk downloads until UI/decode drains
 * - Per-host [AdaptiveCongestionController] deciding whether preloading may run
 * - Zero permit holding while waiting in queue or sleeping in retry backoff
 * - Internal rollback flag [ConnectionPowerPolicy.enableSpeculativePreload]
 */
public class UnifiedTaskNetworkScheduler(
    private val clockMs: () -> Long = { currentTimeMillis() },
    private val config: SchedulerBudgetConfig = SchedulerBudgetConfig(),
    private val speculativeFlagProvider: () -> Boolean = { ConnectionPowerPolicy.enableSpeculativePreload },
    initialTier: NetworkQualityTier = NetworkQualityTier.EXCELLENT_WIFI,
) {
    private class HostBudgetState(
        val hostKey: String,
        val congestionController: AdaptiveCongestionController,
    ) {
        var lastSignals: CongestionSignals = CongestionSignals()
        var lastDecision: CongestionDecision = congestionController.evaluate(
            signals = lastSignals,
            nowMs = 0L,
        )
        var activeInteractive: Int = 0
        val activeReadsByLane: MutableMap<ReadLane, Int> = mutableMapOf()
        var readLimit: AdaptiveReadLimit = AdaptiveReadLimit()
        var activeBulkResponses: Int = 0
        var activeLongStreams: Int = 0
        var inFlightBytes: Long = 0L
        var decodeBacklog: Int = 0

        val activeOrdinaryReads: Int get() = activeReadsByLane.values.sum()

        /** Reads running beyond the guaranteed places. */
        val sharedReadsInUse: Int
            get() = activeReadsByLane.entries.sumOf { (lane, active) -> (active - lane.guaranteedPlaces).coerceAtLeast(0) }

        fun activeReads(lane: ReadLane): Int = activeReadsByLane[lane] ?: 0
    }

    private class PendingEntry(
        val seq: Long,
        val descriptor: ScheduledTaskDescriptor,
        val enqueuedAtMs: Long,
        val gate: CompletableDeferred<SchedulerPermit>,
    )

    private data class PreloadTrackingRecord(
        val bytes: Long,
        var wasHit: Boolean = false,
    )

    private val mutex = Mutex()
    private val defaultInitialTier: NetworkQualityTier = initialTier
    private val hosts = LinkedHashMap<String, HostBudgetState>()
    private val waitQueue = mutableListOf<PendingEntry>()
    private val activePermits = LinkedHashMap<Long, SchedulerPermit>()
    private val preloadTrackingByCascadeId = LinkedHashMap<String, PreloadTrackingRecord>()

    private var nextSeq: Long = 1L
    private var nextPermitId: Long = 1L
    private var globalActiveInteractive: Int = 0
    private var globalActiveOrdinaryReads: Int = 0
    private var globalActiveBulkResponses: Int = 0
    private var globalActiveLongStreams: Int = 0
    private var globalActiveMaintenance: Int = 0
    private var globalInFlightBytes: Long = 0L
    private var globalDecodeBacklog: Int = 0
    private var decodeBackpressureActive: Boolean = false

    private var totalExecuted: Long = 0L
    private var totalRejected: Long = 0L
    private var expiredSpeculativeDropped: Long = 0L
    private var speculativeDisabledDrops: Long = 0L
    private var congestionShedDrops: Long = 0L
    private var decodeBackpressurePauses: Long = 0L
    private var agePromotions: Long = 0L
    private var lastQueueWaitMs: Long = 0L
    private var maxQueueWaitMs: Long = 0L
    private var totalQueueWaitMs: Long = 0L
    private var queueWaitSamples: Long = 0L
    private var preloadHitCount: Long = 0L
    private var preloadTotalCount: Long = 0L
    private var wastedPreloadBytes: Long = 0L

    /**
     * Updates multi-signal congestion inputs for a specific Desktop/Cloud [hostKey] and returns
     * the updated [CongestionDecision]. Isolated per host so one degraded Desktop never penalizes
     * another healthy Desktop or Cloud.
     */
    @Throws(Throwable::class)
    public suspend fun updateHostCongestionSignals(
        hostKey: String,
        signals: CongestionSignals,
        nowMs: Long = clockMs(),
    ): CongestionDecision = mutex.withLock {
        val host = hostStateLocked(hostKey, nowMs)
        // Our own waiting line is deliberately left out: it says how busy we are, not how the network is.
        val mergedSignals = signals.copy(
            inFlightBytes = maxOf(signals.inFlightBytes, host.inFlightBytes),
            decodeBacklog = maxOf(signals.decodeBacklog, maxOf(host.decodeBacklog, globalDecodeBacklog)),
            enableSpeculativePreload = signals.enableSpeculativePreload && speculativeFlagProvider(),
        )
        host.lastSignals = mergedSignals
        val decision = host.congestionController.evaluate(mergedSignals, nowMs)
        host.lastDecision = decision
        if (decision.speculativePreloadPaused) {
            shedQueuedSpeculativeLocked(hostKey = hostKey, reason = SchedulerRejectReason.CONGESTION_SHED)
        }
        dispatchEligibleLocked(nowMs)
        decision
    }

    /**
     * Returns the current [CongestionDecision] for [hostKey].
     */
    @Throws(Throwable::class)
    public suspend fun hostCongestionDecision(
        hostKey: String,
        nowMs: Long = clockMs(),
    ): CongestionDecision = mutex.withLock {
        hostStateLocked(hostKey, nowMs).lastDecision
    }

    /**
     * Reports how a read under [permit] ended so the host's shared places follow the real network.
     * [hostKey] is the host that answered; it differs from the permit's when one permit covers several calls.
     */
    @Throws(Throwable::class)
    public suspend fun recordReadOutcome(
        permit: SchedulerPermit,
        outcome: ReadOutcome,
        hostKey: String = permit.hostKey,
        nowMs: Long = clockMs(),
    ) {
        if (permit.resourceClass != SchedulerResourceClass.ORDINARY_READ &&
            permit.resourceClass != SchedulerResourceClass.BULK_RESPONSE
        ) {
            return
        }
        mutex.withLock {
            for (key in setOf(permit.hostKey, hostKey)) {
                val host = hostStateLocked(key, nowMs)
                val competing = maxOf(permit.competingReads, host.activeOrdinaryReads + host.activeBulkResponses)
                host.readLimit = host.readLimit.after(outcome, competingReads = competing, nowMs = nowMs)
            }
            dispatchEligibleLocked(nowMs)
        }
    }

    /** Forgets what was measured on the previous network, for example after switching from cellular to Wi-Fi. */
    @Throws(Throwable::class)
    public suspend fun resetNetworkMeasurements(nowMs: Long = clockMs()) {
        mutex.withLock {
            for (host in hosts.values) {
                host.readLimit = AdaptiveReadLimit()
                host.congestionController.reset(defaultInitialTier)
                host.lastDecision = host.congestionController.evaluate(
                    signals = CongestionSignals(enableSpeculativePreload = speculativeFlagProvider()),
                    nowMs = nowMs,
                )
            }
            dispatchEligibleLocked(nowMs)
        }
    }

    /**
     * Updates end-side decode/UI backlog for reverse backpressure.
     * When backlog reaches [SchedulerBudgetConfig.decodePauseWatermark], new bulk downloads and
     * speculative preloads pause until backlog drains to [SchedulerBudgetConfig.decodeResumeWatermark].
     */
    @Throws(Throwable::class)
    public suspend fun updateDecodeBacklog(
        pendingDecodeCount: Int,
        hostKey: String? = null,
        nowMs: Long = clockMs(),
    ) {
        val clamped = pendingDecodeCount.coerceAtLeast(0)
        mutex.withLock {
            if (hostKey != null) {
                hostStateLocked(hostKey, nowMs).decodeBacklog = clamped
            } else {
                // Global decode backlog update/clear also clamps per-host decode backlogs so
                // clearing global pressure unblocks every previously pressured host cleanly.
                for (h in hosts.values) {
                    h.decodeBacklog = minOf(h.decodeBacklog, clamped)
                }
            }
            globalDecodeBacklog = clamped
            val wasActive = decodeBackpressureActive
            if (!wasActive && clamped >= config.decodePauseWatermark) {
                decodeBackpressureActive = true
                decodeBackpressurePauses += 1L
            } else if (wasActive && clamped <= config.decodeResumeWatermark) {
                decodeBackpressureActive = false
            }
            dispatchEligibleLocked(nowMs)
        }
    }

    /**
     * Executes [block] under a scheduler permit matching [descriptor].
     *
     * Guarantees:
     * - Permits are released immediately inside `finally` when [block] completes or throws.
     * - Never holds a permit while waiting in the queue.
     * - Cancelling while queued cleanly removes the entry and rethrows [CancellationException].
     */
    @Throws(Throwable::class)
    public suspend fun <T> execute(
        descriptor: ScheduledTaskDescriptor,
        block: suspend (SchedulerPermit) -> T,
    ): T {
        val held = currentCoroutineContext()[ActiveSchedulerPermitElement]
        if (held != null && held.scheduler === this) {
            return block(held.permit)
        }
        val permit = acquirePermit(descriptor)
        return try {
            withContext(ActiveSchedulerPermitElement(this, permit)) {
                block(permit)
            }
        } finally {
            withContext(NonCancellable) {
                releasePermit(permit.permitId)
            }
        }
    }

    /**
     * Executes [block] with retries where **permits are strictly released before sleeping in backoff**
     * and re-acquired on each retry attempt so read/bulk slots are NEVER held during backoff waits.
     */
    @Throws(Throwable::class)
    public suspend fun <T> executeWithBackoff(
        descriptor: ScheduledTaskDescriptor,
        maxAttempts: Int = 2,
        backoffDelayMs: (attempt: Int) -> Long = { attempt ->
            OperationBudgetPolicy.jitteredDelayMs(baseMs = 250L * attempt.coerceAtLeast(1))
        },
        shouldRetry: (Throwable) -> Boolean = { it !is CancellationException && it !is SchedulerRejectedException },
        delayFn: suspend (Long) -> Unit = { delay(it) },
        block: suspend (attempt: Int, permit: SchedulerPermit) -> T,
    ): T {
        val attempts = maxAttempts.coerceAtLeast(1)
        var lastError: Throwable? = null
        for (attempt in 1..attempts) {
            val nowBefore = clockMs()
            if (descriptor.deadlineMs != null && nowBefore >= descriptor.deadlineMs) {
                throw lastError ?: SchedulerRejectedException(
                    reason = SchedulerRejectReason.DEADLINE_EXPIRED,
                    message = "Task ${descriptor.rpcMethod} exhausted deadline before attempt $attempt",
                )
            }
            try {
                return execute(descriptor) { permit ->
                    block(attempt, permit)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                if (attempt >= attempts || !shouldRetry(e)) {
                    throw e
                }
                // Permit is ALREADY released by execute()'s finally block before sleeping!
                val rawWaitMs = backoffDelayMs(attempt).coerceAtLeast(0L)
                val nowAfter = clockMs()
                val deadline = descriptor.deadlineMs
                if (deadline != null && nowAfter + rawWaitMs >= deadline) {
                    throw e
                }
                if (rawWaitMs > 0L) {
                    delayFn(rawWaitMs)
                }
            }
        }
        throw lastError ?: IllegalStateException("Retry loop terminated without result")
    }

    /**
     * Acquires a permit directly (for callers that must pair [acquirePermit] with [releasePermit]).
     * Prefer [execute] whenever possible.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Throws(Throwable::class)
    public suspend fun acquirePermit(descriptor: ScheduledTaskDescriptor): SchedulerPermit {
        val gate = CompletableDeferred<SchedulerPermit>()
        val entry = mutex.withLock {
            val nowMs = clockMs()
            pruneExpiredWaitersLocked(nowMs)

            if (descriptor.deadlineMs != null && nowMs >= descriptor.deadlineMs) {
                totalRejected += 1L
                if (descriptor.isSpeculative) {
                    expiredSpeculativeDropped += 1L
                }
                throw SchedulerRejectedException(
                    reason = SchedulerRejectReason.DEADLINE_EXPIRED,
                    message = "Task ${descriptor.rpcMethod} expired before enqueue",
                )
            }

            if (descriptor.isSpeculative && !speculativeFlagProvider()) {
                totalRejected += 1L
                speculativeDisabledDrops += 1L
                throw SchedulerRejectedException(
                    reason = SchedulerRejectReason.SPECULATIVE_DISABLED,
                    message = "Speculative preloads disabled by ConnectionPowerPolicy.enableSpeculativePreload",
                )
            }

            val host = hostStateLocked(descriptor.hostKey, nowMs)
            if (descriptor.isSpeculative && host.lastDecision.speculativePreloadPaused) {
                totalRejected += 1L
                congestionShedDrops += 1L
                throw SchedulerRejectedException(
                    reason = SchedulerRejectReason.CONGESTION_SHED,
                    message = "Speculative task shed under congestion/budget on host",
                )
            }

            val pending = PendingEntry(
                seq = nextSeq++,
                descriptor = descriptor,
                enqueuedAtMs = nowMs,
                gate = gate,
            )
            waitQueue.add(pending)
            dispatchEligibleLocked(nowMs)
            pending
        }

        return try {
            val deadline = descriptor.deadlineMs
            if (deadline != null && !gate.isCompleted) {
                val remaining = (deadline - clockMs()).coerceAtLeast(1L)
                val awaited = withTimeoutOrNull(remaining) { gate.await() }
                if (awaited != null) {
                    awaited
                } else {
                    var grantedLate: SchedulerPermit? = null
                    withContext(NonCancellable) {
                        mutex.withLock {
                            val removed = waitQueue.removeAll { it.seq == entry.seq }
                            if (removed) {
                                totalRejected += 1L
                                if (descriptor.isSpeculative) {
                                    expiredSpeculativeDropped += 1L
                                }
                            } else if (gate.isCompleted && !gate.isCancelled) {
                                grantedLate = runCatching { gate.getCompleted() }.getOrNull()
                                if (grantedLate != null) {
                                    releasePermitLocked(grantedLate!!.permitId, clockMs())
                                }
                            }
                        }
                    }
                    throw SchedulerRejectedException(
                        reason = SchedulerRejectReason.DEADLINE_EXPIRED,
                        message = "Task ${descriptor.rpcMethod} expired while queued",
                    )
                }
            } else {
                gate.await()
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                mutex.withLock {
                    waitQueue.removeAll { it.seq == entry.seq }
                    if (gate.isCompleted && !gate.isCancelled) {
                        val granted = runCatching { gate.getCompleted() }.getOrNull()
                        if (granted != null) {
                            releasePermitLocked(granted.permitId, clockMs())
                        }
                    }
                }
            }
            throw e
        }
    }

    /** Releases a previously acquired [SchedulerPermit] and wakes eligible waiters immediately. */
    @Throws(Throwable::class)
    public suspend fun releasePermit(permitId: Long) {
        mutex.withLock {
            releasePermitLocked(permitId, clockMs())
        }
    }

    /**
     * Cancels queued speculative tasks for [hostKey] (except optional [keepCascadeId]) when an
     * interactive foreground action needs immediate headroom.
     */
    @Throws(Throwable::class)
    public suspend fun preemptQueuedSpeculative(
        hostKey: String? = null,
        keepCascadeId: String? = null,
    ): Int = mutex.withLock {
        var count = 0
        val iter = waitQueue.iterator()
        while (iter.hasNext()) {
            val item = iter.next()
            val matchesHost = hostKey == null || item.descriptor.hostKey == hostKey
            val keep = keepCascadeId != null && item.descriptor.cascadeId == keepCascadeId
            if (matchesHost && item.descriptor.isSpeculative && !keep) {
                iter.remove()
                totalRejected += 1L
                item.gate.completeExceptionally(
                    SchedulerRejectedException(
                        reason = SchedulerRejectReason.PREEMPTED,
                        message = "Speculative task preempted by foreground interactive traffic",
                    ),
                )
                count += 1
            }
        }
        count
    }

    /** Records a completed speculative preload transfer for hit-rate & wasted-byte diagnostics. */
    @Throws(Throwable::class)
    public suspend fun recordPreloadCompleted(cascadeId: String, estimatedBytes: Long) {
        val key = cascadeId.trim().takeIf { it.isNotEmpty() } ?: return
        val bytes = estimatedBytes.coerceAtLeast(0L)
        mutex.withLock {
            val prev = preloadTrackingByCascadeId.remove(key)
            if (prev != null && !prev.wasHit) {
                wastedPreloadBytes += prev.bytes
            }
            preloadTotalCount += 1L
            preloadTrackingByCascadeId[key] = PreloadTrackingRecord(bytes = bytes, wasHit = false)
            if (preloadTrackingByCascadeId.size > MAX_TRACKED_PRELOADS) {
                val eldestKey = preloadTrackingByCascadeId.keys.firstOrNull()
                if (eldestKey != null) {
                    val evicted = preloadTrackingByCascadeId.remove(eldestKey)
                    if (evicted != null && !evicted.wasHit) {
                        wastedPreloadBytes += evicted.bytes
                    }
                }
            }
        }
    }

    /** Records that the user opened a conversation, converting any pending preload into a useful hit. */
    @Throws(Throwable::class)
    public suspend fun recordPreloadConsumedByUser(cascadeId: String): Boolean {
        val key = cascadeId.trim().takeIf { it.isNotEmpty() } ?: return false
        return mutex.withLock {
            val record = preloadTrackingByCascadeId[key]
            if (record != null && !record.wasHit) {
                record.wasHit = true
                preloadHitCount += 1L
                true
            } else {
                false
            }
        }
    }

    /** Accounts bytes wasted when a preload is evicted or cancelled before any user open. */
    @Throws(Throwable::class)
    public suspend fun recordPreloadEvictedOrCancelled(cascadeId: String?, wastedBytes: Long = 0L) {
        mutex.withLock {
            val key = cascadeId?.trim()?.takeIf { it.isNotEmpty() }
            val record = if (key != null) preloadTrackingByCascadeId.remove(key) else null
            if (record != null && !record.wasHit) {
                wastedPreloadBytes += maxOf(record.bytes, wastedBytes.coerceAtLeast(0L))
            } else if (wastedBytes > 0L) {
                wastedPreloadBytes += wastedBytes
            }
        }
    }

    /** Returns an immutable, privacy-safe diagnostics snapshot. */
    @Throws(Throwable::class)
    public suspend fun diagnosticsSnapshot(nowMs: Long = clockMs()): SchedulerDiagnosticsSnapshot = mutex.withLock {
        pruneExpiredWaitersLocked(nowMs)
        if (!speculativeFlagProvider()) {
            shedDisabledSpeculativeLocked()
        }
        val activeMap = mapOf(
            SchedulerResourceClass.INTERACTIVE_WRITE to globalActiveInteractive,
            SchedulerResourceClass.ORDINARY_READ to globalActiveOrdinaryReads,
            SchedulerResourceClass.BULK_RESPONSE to globalActiveBulkResponses,
            SchedulerResourceClass.LONG_STREAM to globalActiveLongStreams,
            SchedulerResourceClass.LOCAL_MAINTENANCE to globalActiveMaintenance,
        )
        val hostSnaps = hosts.values.map { h ->
            HostSchedulerDiagnostics(
                hostTag = OperationDiagnosticTrace.anonymizeTag("h", h.hostKey) ?: "h#00000000",
                effectiveTier = h.lastDecision.effectiveTier,
                congestionLevel = h.lastDecision.congestionLevel,
                speculativePreloadPaused = h.lastDecision.speculativePreloadPaused,
                activeInteractive = h.activeInteractive,
                activeOrdinaryReads = h.activeOrdinaryReads,
                activeBulkResponses = h.activeBulkResponses,
                activeLongStreams = h.activeLongStreams,
                inFlightBytes = h.inFlightBytes,
                ordinaryReadConcurrencyCap = ReadLane.entries.sumOf { it.guaranteedPlaces } + h.readLimit.sharedPlaces,
            )
        }
        val avgWait = if (queueWaitSamples > 0L) totalQueueWaitMs / queueWaitSamples else 0L
        SchedulerDiagnosticsSnapshot(
            totalExecuted = totalExecuted,
            totalRejected = totalRejected,
            expiredSpeculativeDropped = expiredSpeculativeDropped,
            speculativeDisabledDrops = speculativeDisabledDrops,
            congestionShedDrops = congestionShedDrops,
            decodeBackpressurePauses = decodeBackpressurePauses,
            agePromotions = agePromotions,
            lastQueueWaitMs = lastQueueWaitMs,
            maxQueueWaitMs = maxQueueWaitMs,
            avgQueueWaitMs = avgWait,
            globalInFlightBytes = globalInFlightBytes,
            globalDecodeBacklog = globalDecodeBacklog,
            decodeBackpressureActive = decodeBackpressureActive,
            queuedCount = waitQueue.size,
            activeByClass = activeMap,
            preloadHitCount = preloadHitCount,
            preloadTotalCount = preloadTotalCount,
            wastedPreloadBytes = wastedPreloadBytes,
            hosts = hostSnaps,
        )
    }

    /** Non-suspending best-effort active count snapshot for synchronous assertions/diagnostics. */
    public fun currentActivePermitsCountUnsafe(): Int = activePermits.size

    /**
     * Non-suspending best-effort check for whether any P0 interactive write/approval is active
     * (globally or for [hostKey]). Used to suppress non-essential diagnostic probes during user actions.
     */
    public fun hasActiveInteractiveWritesUnsafe(hostKey: String? = null): Boolean {
        val clean = hostKey?.trim()?.takeIf { it.isNotEmpty() }
        return if (clean != null) {
            (hosts[clean]?.activeInteractive ?: 0) > 0
        } else {
            globalActiveInteractive > 0
        }
    }

    /** Whether the app itself is reading from [hostKey] right now. */
    public suspend fun hasActiveReads(hostKey: String): Boolean = mutex.withLock {
        hosts[hostKey.trim()]?.let { it.activeOrdinaryReads + it.activeBulkResponses > 0 } ?: false
    }

    /** Non-suspending best-effort compact diagnostic summary for synchronous report formatting. */
    public fun formatCompactLineUnsafe(): String {
        val avgWait = if (queueWaitSamples > 0L) totalQueueWaitMs / queueWaitSamples else 0L
        return "Scheduler: exec=$totalExecuted rej=$totalRejected qWait(last=${lastQueueWaitMs}ms,max=${maxQueueWaitMs}ms,avg=${avgWait}ms) " +
            "queued=${waitQueue.size} decodeBacklog=$globalDecodeBacklog(bp=$decodeBackpressureActive) " +
            "ageProm=$agePromotions expDrop=$expiredSpeculativeDropped " +
            "preloadHits=$preloadHitCount/$preloadTotalCount wastedKB=${wastedPreloadBytes / 1_024L}"
    }

    private fun hostStateLocked(hostKey: String, nowMs: Long): HostBudgetState {
        val normalized = hostKey.trim().ifEmpty { "default-host" }
        return hosts.getOrPut(normalized) {
            val controller = AdaptiveCongestionController(
                clockMs = clockMs,
                recoveryHoldDurationMs = config.congestionRecoveryHoldMs,
                minHealthySamplesForStepUp = config.congestionMinHealthySamples,
                initialTier = defaultInitialTier,
            )
            HostBudgetState(normalized, controller).also { st ->
                st.lastDecision = controller.evaluate(
                    signals = CongestionSignals(enableSpeculativePreload = speculativeFlagProvider()),
                    nowMs = nowMs,
                )
            }
        }
    }

    private fun effectivePriorityLocked(entry: PendingEntry, nowMs: Long): Pair<SchedulerPriority, Boolean> {
        val base = entry.descriptor.priority
        if (base == SchedulerPriority.P0_INTERACTIVE_CRITICAL || entry.descriptor.isSpeculative) {
            return base to false
        }
        val waitedMs = (nowMs - entry.enqueuedAtMs).coerceAtLeast(0L)
        if (config.agePromotionIntervalMs <= 0L || waitedMs < config.agePromotionIntervalMs) {
            return base to false
        }
        val boost = (waitedMs / config.agePromotionIntervalMs).toInt()
        val promotedRank = (base.rank - boost).coerceAtLeast(SchedulerPriority.P1_ACTIVE_CHAT.rank)
        val promoted = SchedulerPriority.entries.firstOrNull { it.rank == promotedRank } ?: base
        return promoted to (promoted.rank < base.rank)
    }

    private fun pruneExpiredWaitersLocked(nowMs: Long) {
        val iter = waitQueue.iterator()
        while (iter.hasNext()) {
            val item = iter.next()
            val deadline = item.descriptor.deadlineMs
            if (deadline != null && nowMs >= deadline) {
                iter.remove()
                totalRejected += 1L
                if (item.descriptor.isSpeculative) {
                    expiredSpeculativeDropped += 1L
                }
                item.gate.completeExceptionally(
                    SchedulerRejectedException(
                        reason = SchedulerRejectReason.DEADLINE_EXPIRED,
                        message = "Queued task ${item.descriptor.rpcMethod} expired after deadline",
                    ),
                )
            }
        }
    }

    private fun shedDisabledSpeculativeLocked() {
        val iter = waitQueue.iterator()
        while (iter.hasNext()) {
            val item = iter.next()
            if (item.descriptor.isSpeculative) {
                iter.remove()
                totalRejected += 1L
                speculativeDisabledDrops += 1L
                item.gate.completeExceptionally(
                    SchedulerRejectedException(
                        reason = SchedulerRejectReason.SPECULATIVE_DISABLED,
                        message = "Queued speculative task shed after enableSpeculativePreload flipped false",
                    ),
                )
            }
        }
    }

    private fun shedQueuedSpeculativeLocked(hostKey: String, reason: SchedulerRejectReason) {
        val iter = waitQueue.iterator()
        while (iter.hasNext()) {
            val item = iter.next()
            if (item.descriptor.hostKey == hostKey && item.descriptor.isSpeculative) {
                iter.remove()
                totalRejected += 1L
                if (reason == SchedulerRejectReason.CONGESTION_SHED) {
                    congestionShedDrops += 1L
                }
                item.gate.completeExceptionally(
                    SchedulerRejectedException(reason = reason),
                )
            }
        }
    }

    private fun canAcquireLocked(entry: PendingEntry, host: HostBudgetState): Boolean {
        val desc = entry.descriptor
        if (desc.isSpeculative) {
            if (!speculativeFlagProvider() || host.lastDecision.speculativePreloadPaused) {
                return false
            }
            if (decodeBackpressureActive) {
                return false
            }
            // Preloading gives way first: never next to a list download, never when shared places are used up.
            if (host.activeReads(ReadLane.CONVERSATION_LIST) > 0 ||
                host.sharedReadsInUse >= host.readLimit.backgroundPlaces
            ) {
                return false
            }
        }

        val estimated = desc.estimatedBytes.coerceAtLeast(0L)
        val hostByteLimit = config.perHostInFlightBytesCap
        val globalByteLimit = config.globalInFlightBytesCap
        val bytesOk = desc.priority == SchedulerPriority.P0_INTERACTIVE_CRITICAL ||
            estimated == 0L ||
            ((host.inFlightBytes == 0L || host.inFlightBytes + estimated <= hostByteLimit) &&
                (globalInFlightBytes == 0L || globalInFlightBytes + estimated <= globalByteLimit))
        if (!bytesOk) return false

        return when (desc.resourceClass) {
            SchedulerResourceClass.INTERACTIVE_WRITE -> {
                // Dedicated fast-lane isolation inside the interactive tier:
                // - Explicit user APPROVAL / CANCEL_OPERATION get +1 reserved fast-lane headroom
                //   above `maxPerHostInteractive` so even saturated slow `SEND_MESSAGE` calls
                //   (e.g. 20s+ weak-network sends) NEVER queue or starve an Approve/Deny/Stop tap.
                // - Background `APPROVAL_DISCOVERY_SYNC` stays strictly capped below `maxPerHostInteractive`
                //   so background catch-up cannot crowd out explicit user actions.
                val perHostCap = when (desc.intent) {
                    SchedulerTaskIntent.APPROVAL,
                    SchedulerTaskIntent.CANCEL_OPERATION,
                    -> config.maxPerHostInteractive + 1
                    SchedulerTaskIntent.APPROVAL_DISCOVERY_SYNC ->
                        (config.maxPerHostInteractive - 1).coerceAtLeast(1)
                    else -> config.maxPerHostInteractive
                }
                val globalCap = when (desc.intent) {
                    SchedulerTaskIntent.APPROVAL,
                    SchedulerTaskIntent.CANCEL_OPERATION,
                    -> config.globalInteractiveCap + 2
                    SchedulerTaskIntent.APPROVAL_DISCOVERY_SYNC ->
                        (config.globalInteractiveCap - 1).coerceAtLeast(1)
                    else -> config.globalInteractiveCap
                }
                host.activeInteractive < perHostCap &&
                    globalActiveInteractive < globalCap
            }
            SchedulerResourceClass.BULK_RESPONSE -> {
                val hostBackpressured = decodeBackpressureActive || host.decodeBacklog >= config.decodePauseWatermark
                if (hostBackpressured) {
                    false
                } else {
                    host.activeBulkResponses < config.maxPerHostBulk &&
                        globalActiveBulkResponses < config.globalBulkCap
                }
            }
            SchedulerResourceClass.ORDINARY_READ -> {
                val hasGuaranteedPlace = host.activeReads(desc.readLane) < desc.guaranteedPlaces
                hasGuaranteedPlace ||
                    (host.sharedReadsInUse < host.readLimit.sharedPlaces &&
                        hosts.values.sumOf { it.sharedReadsInUse } < config.globalOrdinaryReadCap)
            }
            SchedulerResourceClass.LONG_STREAM ->
                host.activeLongStreams < config.maxPerHostLongStreams &&
                    globalActiveLongStreams < config.globalLongStreamCap
            SchedulerResourceClass.LOCAL_MAINTENANCE ->
                !decodeBackpressureActive && globalActiveMaintenance < config.maxLocalMaintenance
        }
    }

    private fun dispatchEligibleLocked(nowMs: Long) {
        pruneExpiredWaitersLocked(nowMs)
        if (!speculativeFlagProvider()) {
            shedDisabledSpeculativeLocked()
        }
        var progress = true
        while (progress && waitQueue.isNotEmpty()) {
            progress = false
            var bestIndex = -1
            var bestPriorityRank = Int.MAX_VALUE
            var bestSubRank = Int.MAX_VALUE
            var bestSeq = Long.MAX_VALUE
            var bestPriority = SchedulerPriority.P5_MAINTENANCE
            var bestPromoted = false

            for (i in waitQueue.indices) {
                val candidate = waitQueue[i]
                val host = hostStateLocked(candidate.descriptor.hostKey, nowMs)
                if (candidate.descriptor.isSpeculative && !speculativeFlagProvider()) {
                    continue
                }
                if (!canAcquireLocked(candidate, host)) continue
                val (effPriority, promoted) = effectivePriorityLocked(candidate, nowMs)
                val subRank = when {
                    candidate.descriptor.intent == SchedulerTaskIntent.APPROVAL ||
                        candidate.descriptor.intent == SchedulerTaskIntent.CANCEL_OPERATION -> 0
                    candidate.descriptor.intent == SchedulerTaskIntent.SEND_MESSAGE ||
                        candidate.descriptor.intent == SchedulerTaskIntent.AUTH_RECOVERY -> 1
                    candidate.descriptor.intent == SchedulerTaskIntent.APPROVAL_DISCOVERY_SYNC -> 2
                    !promoted && candidate.descriptor.priority == SchedulerPriority.P1_ACTIVE_CHAT -> 2
                    else -> 3
                }
                if (effPriority.rank < bestPriorityRank ||
                    (effPriority.rank == bestPriorityRank && subRank < bestSubRank) ||
                    (effPriority.rank == bestPriorityRank && subRank == bestSubRank && candidate.seq < bestSeq)
                ) {
                    bestIndex = i
                    bestPriorityRank = effPriority.rank
                    bestSubRank = subRank
                    bestSeq = candidate.seq
                    bestPriority = effPriority
                    bestPromoted = promoted
                }
            }

            if (bestIndex >= 0) {
                val chosen = waitQueue.removeAt(bestIndex)
                val host = hostStateLocked(chosen.descriptor.hostKey, nowMs)
                val reservedBytes = chosen.descriptor.estimatedBytes.coerceAtLeast(0L)
                when (chosen.descriptor.resourceClass) {
                    SchedulerResourceClass.INTERACTIVE_WRITE -> {
                        host.activeInteractive += 1
                        globalActiveInteractive += 1
                    }
                    SchedulerResourceClass.ORDINARY_READ -> {
                        val lane = chosen.descriptor.readLane
                        host.activeReadsByLane[lane] = host.activeReads(lane) + 1
                        globalActiveOrdinaryReads += 1
                    }
                    SchedulerResourceClass.BULK_RESPONSE -> {
                        host.activeBulkResponses += 1
                        globalActiveBulkResponses += 1
                    }
                    SchedulerResourceClass.LONG_STREAM -> {
                        host.activeLongStreams += 1
                        globalActiveLongStreams += 1
                    }
                    SchedulerResourceClass.LOCAL_MAINTENANCE -> {
                        globalActiveMaintenance += 1
                    }
                }
                host.inFlightBytes += reservedBytes
                globalInFlightBytes += reservedBytes

                val waitMs = (nowMs - chosen.enqueuedAtMs).coerceAtLeast(0L)
                lastQueueWaitMs = waitMs
                if (waitMs > maxQueueWaitMs) maxQueueWaitMs = waitMs
                totalQueueWaitMs += waitMs
                queueWaitSamples += 1L
                totalExecuted += 1L
                if (bestPromoted) {
                    agePromotions += 1L
                }

                val permit = SchedulerPermit(
                    permitId = nextPermitId++,
                    hostKey = host.hostKey,
                    resourceClass = chosen.descriptor.resourceClass,
                    effectivePriority = bestPriority,
                    enqueuedAtMs = chosen.enqueuedAtMs,
                    grantedAtMs = nowMs,
                    queueWaitMs = waitMs,
                    reservedBytes = reservedBytes,
                    wasAgePromoted = bestPromoted,
                    readLane = chosen.descriptor.readLane
                        .takeIf { chosen.descriptor.resourceClass == SchedulerResourceClass.ORDINARY_READ },
                    competingReads = host.activeOrdinaryReads + host.activeBulkResponses,
                )
                activePermits[permit.permitId] = permit
                if (!chosen.gate.complete(permit)) {
                    // Caller was cancelled concurrently; immediately release so slot is never leaked.
                    releasePermitLocked(permit.permitId, nowMs)
                }
                progress = true
            }
        }
    }

    private fun releasePermitLocked(permitId: Long, nowMs: Long) {
        val permit = activePermits.remove(permitId) ?: return
        val host = hosts[permit.hostKey]
        when (permit.resourceClass) {
            SchedulerResourceClass.INTERACTIVE_WRITE -> {
                if (host != null) host.activeInteractive = (host.activeInteractive - 1).coerceAtLeast(0)
                globalActiveInteractive = (globalActiveInteractive - 1).coerceAtLeast(0)
            }
            SchedulerResourceClass.ORDINARY_READ -> {
                if (host != null && permit.readLane != null) {
                    host.activeReadsByLane[permit.readLane] = (host.activeReads(permit.readLane) - 1).coerceAtLeast(0)
                }
                globalActiveOrdinaryReads = (globalActiveOrdinaryReads - 1).coerceAtLeast(0)
            }
            SchedulerResourceClass.BULK_RESPONSE -> {
                if (host != null) host.activeBulkResponses = (host.activeBulkResponses - 1).coerceAtLeast(0)
                globalActiveBulkResponses = (globalActiveBulkResponses - 1).coerceAtLeast(0)
            }
            SchedulerResourceClass.LONG_STREAM -> {
                if (host != null) host.activeLongStreams = (host.activeLongStreams - 1).coerceAtLeast(0)
                globalActiveLongStreams = (globalActiveLongStreams - 1).coerceAtLeast(0)
            }
            SchedulerResourceClass.LOCAL_MAINTENANCE -> {
                globalActiveMaintenance = (globalActiveMaintenance - 1).coerceAtLeast(0)
            }
        }
        if (host != null) {
            host.inFlightBytes = (host.inFlightBytes - permit.reservedBytes).coerceAtLeast(0L)
        }
        globalInFlightBytes = (globalInFlightBytes - permit.reservedBytes).coerceAtLeast(0L)
        dispatchEligibleLocked(nowMs)
    }

    public companion object {
        private const val MAX_TRACKED_PRELOADS: Int = 64
    }
}
