package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.Throws

/** Critical stream events that bypass coalescing delays and must ALWAYS be delivered reliably. */
public enum class StreamCriticalEventKind {
    FIRST_READABLE_CONTENT,
    TERMINAL_DONE,
    TERMINAL_FAILED,
    ERROR,
    SEND_ACK,
    WAITING_APPROVAL,
    DELETE,
    DISCONNECT,
    RECONNECT,
}

/** Category of an incoming stream/projection update managed by [StreamBackpressureController]. */
public enum class StreamEventChannel {
    /** Active conversation streaming text deltas (16–50ms UI coalescing window). */
    ACTIVE_UI_DELTA,
    /** Non-active conversation summary updates (100–300ms coalescing window). */
    NON_ACTIVE_SUMMARY,
    /** Ordinary local cache disk persistence writes (500–2000ms coalescing window). */
    ORDINARY_DISK_WRITE,
    /** Critical lifecycle/approval/terminal/ACK/delete event (0ms immediate delivery). */
    CRITICAL_EVENT,
}

/**
 * Single ordered raw event ingested into [StreamBackpressureController].
 */
public data class StreamRawEvent(
    public val cascadeId: String,
    public val generation: Long,
    public val sequence: Long,
    public val channel: StreamEventChannel,
    public val stepIndex: Int? = null,
    public val textDelta: String? = null,
    public val summaryRevision: Long? = null,
    public val payloadBytes: Int = 0,
    public val criticalKind: StreamCriticalEventKind? = null,
    public val detailTag: String? = null,
)

/**
 * Coalesced streaming text delta emitted to the UI for a single `(cascadeId, stepIndex, generation)`.
 * Concatenates consecutive raw text deltas in strict arrival order without dropping characters.
 */
public data class CoalescedStepTextDelta(
    public val cascadeId: String,
    public val generation: Long,
    public val stepIndex: Int,
    public val combinedText: String,
    public val firstSequence: Long,
    public val lastSequence: Long,
    public val mergedDeltaCount: Int,
    public val totalPayloadBytes: Int,
)

/** Coalesced non-active summary update ready for UI list commit. */
public data class CoalescedSummaryCommit(
    public val cascadeId: String,
    public val generation: Long,
    public val latestSequence: Long,
    public val latestSummaryRevision: Long?,
    public val mergedUpdateCount: Int,
)

/** Coalesced ordinary cache disk persistence request ready for storage write. */
public data class CoalescedDiskWriteCommit(
    public val cascadeId: String,
    public val generation: Long,
    public val latestSequence: Long,
    public val mergedWriteCount: Int,
    public val totalPayloadBytes: Int,
)

/** Delivered critical event that bypassed coalescing. */
public data class DeliveredCriticalEvent(
    public val cascadeId: String,
    public val generation: Long,
    public val sequence: Long,
    public val kind: StreamCriticalEventKind,
    public val stepIndex: Int? = null,
    public val detailTag: String? = null,
    public val emittedAtMs: Long,
)

/** Ordered batch emitted by [StreamBackpressureController] on ingest, timer drain, or flush. */
public data class StreamCommitBatch(
    public val uiDeltas: List<CoalescedStepTextDelta> = emptyList(),
    public val criticalEvents: List<DeliveredCriticalEvent> = emptyList(),
    public val summaryCommits: List<CoalescedSummaryCommit> = emptyList(),
    public val diskWrites: List<CoalescedDiskWriteCommit> = emptyList(),
    public val emittedAtMs: Long = 0L,
    public val isImmediateCriticalFlush: Boolean = false,
) {
    public val isEmpty: Boolean
        get() = uiDeltas.isEmpty() && criticalEvents.isEmpty() && summaryCommits.isEmpty() && diskWrites.isEmpty()
}

/** Result returned synchronously from [StreamBackpressureController.ingest]. */
public data class StreamIngestResult(
    public val accepted: Boolean,
    public val droppedAsStale: Boolean,
    public val emittedBatch: StreamCommitBatch?,
    public val currentUiBacklog: Int,
    public val isBackpressureActive: Boolean,
)

/** Configuration bounds matching Section 6 end-side coalescing & backpressure specifications. */
public data class StreamBackpressureConfig(
    /** Streaming text UI commit coalescing window, clamped to `[16, 50]` ms. */
    public val uiCommitWindowMs: Long = 32L,
    /** Non-active summary commit coalescing window, clamped to `[100, 300]` ms. */
    public val summaryCommitWindowMs: Long = 200L,
    /** Ordinary cache disk write coalescing window, clamped to `[500, 2000]` ms. */
    public val diskWriteWindowMs: Long = 1_000L,
    /** Hard cap on distinct pending step-delta slots before forcing an immediate compact flush. */
    public val maxPendingStepSlots: Int = 32,
    /** Hard cap on pending non-active summary slots before forcing an immediate flush. */
    public val maxPendingSummarySlots: Int = 64,
    /** Hard cap on pending disk write slots before forcing an immediate flush. */
    public val maxPendingDiskWriteSlots: Int = 32,
    /** Pending UI backlog high watermark that activates reverse backpressure to the scheduler. */
    public val backpressureHighWatermark: Int = 16,
    /** Pending UI backlog low watermark that clears reverse backpressure. */
    public val backpressureLowWatermark: Int = 8,
) {
    public val effectiveUiCommitWindowMs: Long
        get() = uiCommitWindowMs.coerceIn(16L, 50L)

    public val effectiveSummaryCommitWindowMs: Long
        get() = summaryCommitWindowMs.coerceIn(100L, 300L)

    public val effectiveDiskWriteWindowMs: Long
        get() = diskWriteWindowMs.coerceIn(500L, 2_000L)
}

/** Immutable diagnostics snapshot for Section 10 observability and regression assertions. */
public data class StreamBackpressureDiagnostics(
    public val staleUpdatesDropped: Long = 0L,
    public val uiBacklogPeak: Int = 0,
    public val currentUiBacklog: Int = 0,
    public val pendingSummaryCount: Int = 0,
    public val pendingDiskWriteCount: Int = 0,
    public val rawDeltasIngested: Long = 0L,
    public val uiCommitsEmitted: Long = 0L,
    public val summaryCommitsEmitted: Long = 0L,
    public val diskWritesEmitted: Long = 0L,
    public val criticalEventsDelivered: Long = 0L,
    public val backpressureActivations: Long = 0L,
    public val isBackpressureActive: Boolean = false,
) {
    public fun formatCompactLine(): String =
        "Backpressure: rawDeltas=$rawDeltasIngested uiCommits=$uiCommitsEmitted summaryCommits=$summaryCommitsEmitted " +
            "diskWrites=$diskWritesEmitted critical=$criticalEventsDelivered " +
            "uiBacklog=$currentUiBacklog(peak=$uiBacklogPeak,bp=$isBackpressureActive,acts=$backpressureActivations) " +
            "staleDropped=$staleUpdatesDropped"
}

/**
 * Bounded, generation-aware end-side decode/I/O/UI backpressure controller.
 *
 * Key invariants:
 * 1. **Zero arbitrary raw delta drops**: consecutive text deltas for the same `(cascadeId, stepIndex)`
 *    are folded in strict arrival order into a single bounded slot so full text stays 100% intact.
 * 2. **Strictly bounded memory**: pending step slots, summary slots, and disk write slots are all
 *    capped; exceeding high watermark triggers reverse backpressure (`onBackpressureChanged`) and
 *    hitting slot capacity forces an ordered compact flush rather than growing unboundedly.
 * 3. **Windowed coalescing + 0ms critical bypass**:
 *    - Streaming text UI commits coalesce within `16–50ms`.
 *    - Non-active summary updates coalesce within `100–300ms`.
 *    - Ordinary cache disk writes coalesce within `500–2000ms`.
 *    - Critical events (`FIRST_READABLE_CONTENT`, `TERMINAL_DONE`, `TERMINAL_FAILED`, `ERROR`,
 *      `SEND_ACK`, `WAITING_APPROVAL`, `DELETE`, `DISCONNECT`, `RECONNECT`) flush pending text
 *      for that generation first and deliver immediately with 0ms delay.
 * 4. **Stale-generation rejection**: any update with `generation < activeGeneration(cascadeId)` is
 *    rejected and counted in `staleUpdatesDropped`.
 */
public class StreamBackpressureController(
    private val clockMs: () -> Long = { currentTimeMillis() },
    public val config: StreamBackpressureConfig = StreamBackpressureConfig(),
    private val onBackpressureChanged: ((pendingBacklog: Int, isPressured: Boolean) -> Unit)? = null,
) {
    private data class StepSlotKey(
        val cascadeId: String,
        val generation: Long,
        val stepIndex: Int,
    )

    private class PendingStepAccumulator(
        val key: StepSlotKey,
        val firstSequence: Long,
        var lastSequence: Long,
        val firstEnqueuedAtMs: Long,
        val textBuilder: StringBuilder = StringBuilder(),
        var mergedDeltaCount: Int = 0,
        var totalPayloadBytes: Int = 0,
    ) {
        fun toCoalesced(): CoalescedStepTextDelta = CoalescedStepTextDelta(
            cascadeId = key.cascadeId,
            generation = key.generation,
            stepIndex = key.stepIndex,
            combinedText = textBuilder.toString(),
            firstSequence = firstSequence,
            lastSequence = lastSequence,
            mergedDeltaCount = mergedDeltaCount,
            totalPayloadBytes = totalPayloadBytes,
        )
    }

    private class PendingSummaryAccumulator(
        val cascadeId: String,
        var generation: Long,
        var latestSequence: Long,
        var latestSummaryRevision: Long?,
        val firstEnqueuedAtMs: Long,
        var mergedUpdateCount: Int = 0,
    ) {
        fun toCoalesced(): CoalescedSummaryCommit = CoalescedSummaryCommit(
            cascadeId = cascadeId,
            generation = generation,
            latestSequence = latestSequence,
            latestSummaryRevision = latestSummaryRevision,
            mergedUpdateCount = mergedUpdateCount,
        )
    }

    private class PendingDiskWriteAccumulator(
        val cascadeId: String,
        var generation: Long,
        var latestSequence: Long,
        val firstEnqueuedAtMs: Long,
        var mergedWriteCount: Int = 0,
        var totalPayloadBytes: Int = 0,
    ) {
        fun toCoalesced(): CoalescedDiskWriteCommit = CoalescedDiskWriteCommit(
            cascadeId = cascadeId,
            generation = generation,
            latestSequence = latestSequence,
            mergedWriteCount = mergedWriteCount,
            totalPayloadBytes = totalPayloadBytes,
        )
    }

    private val mutex = Mutex()

    private val activeGenerationByCascadeId = HashMap<String, Long>()
    private val firstReadableDeliveredByKey = HashSet<Pair<String, Long>>()

    private val pendingStepDeltas = LinkedHashMap<StepSlotKey, PendingStepAccumulator>()
    private val pendingSummaries = LinkedHashMap<String, PendingSummaryAccumulator>()
    private val pendingDiskWrites = LinkedHashMap<String, PendingDiskWriteAccumulator>()

    private var uiPendingBatchCount: Int = 0
    private var uiWindowStartedAtMs: Long? = null
    private var summaryWindowStartedAtMs: Long? = null
    private var diskWindowStartedAtMs: Long? = null

    private var staleUpdatesDropped: Long = 0L
    private var uiBacklogPeak: Int = 0
    private var rawDeltasIngested: Long = 0L
    private var uiCommitsEmitted: Long = 0L
    private var summaryCommitsEmitted: Long = 0L
    private var diskWritesEmitted: Long = 0L
    private var criticalEventsDelivered: Long = 0L
    private var backpressureActivations: Long = 0L
    private var isBackpressureActive: Boolean = false

    /**
     * Advances the active generation for [cascadeId] (e.g. on reconnect, host switch, or reopen).
     * Discards any un-flushed non-critical deltas belonging to older generations so stale frames
     * cannot overwrite newer state.
     */
    @Throws(Throwable::class)
    public suspend fun advanceGeneration(cascadeId: String, newGeneration: Long): Long {
        val bpNotification = mutex.withLock {
            val current = activeGenerationByCascadeId[cascadeId] ?: 0L
            val effective = maxOf(current, newGeneration)
            activeGenerationByCascadeId[cascadeId] = effective
            pruneStalePendingForCascadeLocked(cascadeId, effective)
            updateBackpressureLocked()
        }
        bpNotification?.let { (backlog, pressured) -> onBackpressureChanged?.invoke(backlog, pressured) }
        return activeGeneration(cascadeId)
    }

    /** Returns the active generation recorded for [cascadeId] (`0L` if none yet). */
    @Throws(Throwable::class)
    public suspend fun activeGeneration(cascadeId: String): Long = mutex.withLock {
        activeGenerationByCascadeId[cascadeId] ?: 0L
    }

    /**
     * Ingests a raw ordered event into the bounded backpressure controller.
     *
     * - Drops and counts any event whose `generation < activeGeneration(cascadeId)`.
     * - Folds streaming text deltas into bounded slots without dropping characters.
     * - Immediately flushes pending text + delivers critical events with 0ms delay.
     * - Automatically promotes the first non-empty readable content of a `(cascadeId, generation)`
     *   to immediate delivery (`FIRST_READABLE_CONTENT`).
     */
    @Throws(Throwable::class)
    public suspend fun ingest(
        event: StreamRawEvent,
        nowMs: Long = clockMs(),
    ): StreamIngestResult {
        var bpNotification: Pair<Int, Boolean>? = null
        val result = mutex.withLock {
            val currentGen = activeGenerationByCascadeId[event.cascadeId] ?: 0L
            if (event.generation < currentGen) {
                staleUpdatesDropped += 1L
                return@withLock StreamIngestResult(
                    accepted = false,
                    droppedAsStale = true,
                    emittedBatch = null,
                    currentUiBacklog = currentUiBacklogLocked(),
                    isBackpressureActive = isBackpressureActive,
                )
            }
            if (event.generation > currentGen) {
                activeGenerationByCascadeId[event.cascadeId] = event.generation
                pruneStalePendingForCascadeLocked(event.cascadeId, event.generation)
            }

            var emitted: StreamCommitBatch? = null
            when (event.channel) {
                StreamEventChannel.ACTIVE_UI_DELTA -> {
                    rawDeltasIngested += 1L
                    val stepIdx = event.stepIndex ?: 0
                    val key = StepSlotKey(event.cascadeId, event.generation, stepIdx)
                    val acc = pendingStepDeltas.getOrPut(key) {
                        PendingStepAccumulator(
                            key = key,
                            firstSequence = event.sequence,
                            lastSequence = event.sequence,
                            firstEnqueuedAtMs = nowMs,
                        )
                    }
                    event.textDelta?.let { acc.textBuilder.append(it) }
                    acc.lastSequence = maxOf(acc.lastSequence, event.sequence)
                    acc.mergedDeltaCount += 1
                    acc.totalPayloadBytes += event.payloadBytes.coerceAtLeast(event.textDelta?.length ?: 0)
                    uiPendingBatchCount = (uiPendingBatchCount + 1).coerceAtMost(config.maxPendingStepSlots)
                    if (uiWindowStartedAtMs == null) {
                        uiWindowStartedAtMs = nowMs
                    }

                    val firstReadableKey = event.cascadeId to event.generation
                    val hasReadableText = !event.textDelta.isNullOrEmpty()
                    val isFirstReadable = hasReadableText && firstReadableDeliveredByKey.add(firstReadableKey)
                    val windowExpired = uiWindowStartedAtMs != null &&
                        (nowMs - uiWindowStartedAtMs!!) >= config.effectiveUiCommitWindowMs
                    val capacityReached = pendingStepDeltas.size >= config.maxPendingStepSlots

                    bpNotification = updateBackpressureLocked()

                    if (isFirstReadable) {
                        val flushedDeltas = drainPendingStepDeltasLocked(
                            cascadeIdFilter = event.cascadeId,
                            generationFilter = event.generation,
                        )
                        val critical = DeliveredCriticalEvent(
                            cascadeId = event.cascadeId,
                            generation = event.generation,
                            sequence = event.sequence,
                            kind = StreamCriticalEventKind.FIRST_READABLE_CONTENT,
                            stepIndex = stepIdx,
                            detailTag = event.detailTag,
                            emittedAtMs = nowMs,
                        )
                        criticalEventsDelivered += 1L
                        emitted = StreamCommitBatch(
                            uiDeltas = flushedDeltas,
                            criticalEvents = listOf(critical),
                            emittedAtMs = nowMs,
                            isImmediateCriticalFlush = true,
                        )
                        bpNotification = updateBackpressureLocked() ?: bpNotification
                    } else if (capacityReached || windowExpired) {
                        val flushedDeltas = drainPendingStepDeltasLocked()
                        emitted = StreamCommitBatch(
                            uiDeltas = flushedDeltas,
                            emittedAtMs = nowMs,
                            isImmediateCriticalFlush = false,
                        )
                        bpNotification = updateBackpressureLocked() ?: bpNotification
                    }
                }

                StreamEventChannel.CRITICAL_EVENT -> {
                    val kind = event.criticalKind ?: StreamCriticalEventKind.ERROR
                    if (kind == StreamCriticalEventKind.DELETE) {
                        // Delete clears any pending coalesced writes for this cascade before delivering DELETE
                        // and recomputes backlog & window anchors so backpressure never stays stuck.
                        pendingStepDeltas.entries.removeAll { it.key.cascadeId == event.cascadeId }
                        pendingSummaries.remove(event.cascadeId)
                        pendingDiskWrites.remove(event.cascadeId)
                        uiPendingBatchCount = pendingStepDeltas.size
                        uiWindowStartedAtMs = pendingStepDeltas.values.minOfOrNull { it.firstEnqueuedAtMs }
                        summaryWindowStartedAtMs = pendingSummaries.values.minOfOrNull { it.firstEnqueuedAtMs }
                        diskWindowStartedAtMs = pendingDiskWrites.values.minOfOrNull { it.firstEnqueuedAtMs }
                    }
                    // Always flush accumulated pending text for this generation BEFORE/WITH the critical
                    // event so full text is intact when approval / terminal DONE / disconnect lands.
                    val flushedDeltas = if (kind != StreamCriticalEventKind.DELETE) {
                        drainPendingStepDeltasLocked(
                            cascadeIdFilter = event.cascadeId,
                            generationFilter = event.generation,
                        )
                    } else {
                        emptyList()
                    }
                    if (!event.textDelta.isNullOrEmpty() && event.stepIndex != null) {
                        // Also preserve any inline text payload attached to the critical event.
                        val inlineDelta = CoalescedStepTextDelta(
                            cascadeId = event.cascadeId,
                            generation = event.generation,
                            stepIndex = event.stepIndex,
                            combinedText = event.textDelta,
                            firstSequence = event.sequence,
                            lastSequence = event.sequence,
                            mergedDeltaCount = 1,
                            totalPayloadBytes = event.payloadBytes.coerceAtLeast(event.textDelta.length),
                        )
                        uiCommitsEmitted += 1L
                        criticalEventsDelivered += 1L
                        emitted = StreamCommitBatch(
                            uiDeltas = flushedDeltas + inlineDelta,
                            criticalEvents = listOf(
                                DeliveredCriticalEvent(
                                    cascadeId = event.cascadeId,
                                    generation = event.generation,
                                    sequence = event.sequence,
                                    kind = kind,
                                    stepIndex = event.stepIndex,
                                    detailTag = event.detailTag,
                                    emittedAtMs = nowMs,
                                ),
                            ),
                            emittedAtMs = nowMs,
                            isImmediateCriticalFlush = true,
                        )
                    } else {
                        criticalEventsDelivered += 1L
                        emitted = StreamCommitBatch(
                            uiDeltas = flushedDeltas,
                            criticalEvents = listOf(
                                DeliveredCriticalEvent(
                                    cascadeId = event.cascadeId,
                                    generation = event.generation,
                                    sequence = event.sequence,
                                    kind = kind,
                                    stepIndex = event.stepIndex,
                                    detailTag = event.detailTag,
                                    emittedAtMs = nowMs,
                                ),
                            ),
                            emittedAtMs = nowMs,
                            isImmediateCriticalFlush = true,
                        )
                    }
                    bpNotification = updateBackpressureLocked()
                }

                StreamEventChannel.NON_ACTIVE_SUMMARY -> {
                    val acc = pendingSummaries.getOrPut(event.cascadeId) {
                        PendingSummaryAccumulator(
                            cascadeId = event.cascadeId,
                            generation = event.generation,
                            latestSequence = event.sequence,
                            latestSummaryRevision = event.summaryRevision,
                            firstEnqueuedAtMs = nowMs,
                        )
                    }
                    acc.generation = maxOf(acc.generation, event.generation)
                    acc.latestSequence = maxOf(acc.latestSequence, event.sequence)
                    if (event.summaryRevision != null) {
                        acc.latestSummaryRevision = event.summaryRevision
                    }
                    acc.mergedUpdateCount += 1
                    if (summaryWindowStartedAtMs == null) {
                        summaryWindowStartedAtMs = nowMs
                    }
                    val due = (nowMs - summaryWindowStartedAtMs!!) >= config.effectiveSummaryCommitWindowMs ||
                        pendingSummaries.size >= config.maxPendingSummarySlots
                    if (due) {
                        val commits = drainPendingSummariesLocked()
                        emitted = StreamCommitBatch(
                            summaryCommits = commits,
                            emittedAtMs = nowMs,
                        )
                    }
                }

                StreamEventChannel.ORDINARY_DISK_WRITE -> {
                    val acc = pendingDiskWrites.getOrPut(event.cascadeId) {
                        PendingDiskWriteAccumulator(
                            cascadeId = event.cascadeId,
                            generation = event.generation,
                            latestSequence = event.sequence,
                            firstEnqueuedAtMs = nowMs,
                        )
                    }
                    acc.generation = maxOf(acc.generation, event.generation)
                    acc.latestSequence = maxOf(acc.latestSequence, event.sequence)
                    acc.mergedWriteCount += 1
                    acc.totalPayloadBytes += event.payloadBytes.coerceAtLeast(0)
                    if (diskWindowStartedAtMs == null) {
                        diskWindowStartedAtMs = nowMs
                    }
                    val due = (nowMs - diskWindowStartedAtMs!!) >= config.effectiveDiskWriteWindowMs ||
                        pendingDiskWrites.size >= config.maxPendingDiskWriteSlots
                    if (due) {
                        val writes = drainPendingDiskWritesLocked()
                        emitted = StreamCommitBatch(
                            diskWrites = writes,
                            emittedAtMs = nowMs,
                        )
                    }
                }
            }

            StreamIngestResult(
                accepted = true,
                droppedAsStale = false,
                emittedBatch = emitted?.takeUnless { it.isEmpty },
                currentUiBacklog = currentUiBacklogLocked(),
                isBackpressureActive = isBackpressureActive,
            )
        }
        bpNotification?.let { (backlog, pressured) -> onBackpressureChanged?.invoke(backlog, pressured) }
        return result
    }

    /**
     * Drains any pending UI deltas, non-active summary commits, or ordinary disk writes whose
     * respective coalescing windows have elapsed as of [nowMs].
     */
    @Throws(Throwable::class)
    public suspend fun drainDue(nowMs: Long = clockMs()): StreamCommitBatch {
        var bpNotification: Pair<Int, Boolean>? = null
        val batch = mutex.withLock {
            val uiDeltas = if (uiWindowStartedAtMs != null &&
                pendingStepDeltas.isNotEmpty() &&
                (nowMs - uiWindowStartedAtMs!!) >= config.effectiveUiCommitWindowMs
            ) {
                drainPendingStepDeltasLocked()
            } else {
                emptyList()
            }

            val summaries = if (summaryWindowStartedAtMs != null &&
                pendingSummaries.isNotEmpty() &&
                (nowMs - summaryWindowStartedAtMs!!) >= config.effectiveSummaryCommitWindowMs
            ) {
                drainPendingSummariesLocked()
            } else {
                emptyList()
            }

            val diskWrites = if (diskWindowStartedAtMs != null &&
                pendingDiskWrites.isNotEmpty() &&
                (nowMs - diskWindowStartedAtMs!!) >= config.effectiveDiskWriteWindowMs
            ) {
                drainPendingDiskWritesLocked()
            } else {
                emptyList()
            }

            if (uiDeltas.isNotEmpty()) {
                bpNotification = updateBackpressureLocked()
            }

            StreamCommitBatch(
                uiDeltas = uiDeltas,
                summaryCommits = summaries,
                diskWrites = diskWrites,
                emittedAtMs = nowMs,
            )
        }
        bpNotification?.let { (backlog, pressured) -> onBackpressureChanged?.invoke(backlog, pressured) }
        return batch
    }

    /** Forces immediate flush of all pending coalesced buffers regardless of window timers. */
    @Throws(Throwable::class)
    public suspend fun flushAll(nowMs: Long = clockMs()): StreamCommitBatch {
        var bpNotification: Pair<Int, Boolean>? = null
        val batch = mutex.withLock {
            val uiDeltas = drainPendingStepDeltasLocked()
            val summaries = drainPendingSummariesLocked()
            val diskWrites = drainPendingDiskWritesLocked()
            bpNotification = updateBackpressureLocked()
            StreamCommitBatch(
                uiDeltas = uiDeltas,
                summaryCommits = summaries,
                diskWrites = diskWrites,
                emittedAtMs = nowMs,
            )
        }
        bpNotification?.let { (backlog, pressured) -> onBackpressureChanged?.invoke(backlog, pressured) }
        return batch
    }

    /** Returns an immutable, privacy-safe diagnostics snapshot. */
    @Throws(Throwable::class)
    public suspend fun diagnosticsSnapshot(): StreamBackpressureDiagnostics = mutex.withLock {
        StreamBackpressureDiagnostics(
            staleUpdatesDropped = staleUpdatesDropped,
            uiBacklogPeak = uiBacklogPeak,
            currentUiBacklog = currentUiBacklogLocked(),
            pendingSummaryCount = pendingSummaries.size,
            pendingDiskWriteCount = pendingDiskWrites.size,
            rawDeltasIngested = rawDeltasIngested,
            uiCommitsEmitted = uiCommitsEmitted,
            summaryCommitsEmitted = summaryCommitsEmitted,
            diskWritesEmitted = diskWritesEmitted,
            criticalEventsDelivered = criticalEventsDelivered,
            backpressureActivations = backpressureActivations,
            isBackpressureActive = isBackpressureActive,
        )
    }

    /** Synchronous lightweight diagnostics snapshot for report formatting. */
    public fun diagnosticsSnapshotUnsafe(): StreamBackpressureDiagnostics =
        StreamBackpressureDiagnostics(
            staleUpdatesDropped = staleUpdatesDropped,
            uiBacklogPeak = uiBacklogPeak,
            currentUiBacklog = currentUiBacklogLocked(),
            pendingSummaryCount = pendingSummaries.size,
            pendingDiskWriteCount = pendingDiskWrites.size,
            rawDeltasIngested = rawDeltasIngested,
            uiCommitsEmitted = uiCommitsEmitted,
            summaryCommitsEmitted = summaryCommitsEmitted,
            diskWritesEmitted = diskWritesEmitted,
            criticalEventsDelivered = criticalEventsDelivered,
            backpressureActivations = backpressureActivations,
            isBackpressureActive = isBackpressureActive,
        )

    private fun currentUiBacklogLocked(): Int = maxOf(pendingStepDeltas.size, uiPendingBatchCount)

    private fun updateBackpressureLocked(): Pair<Int, Boolean>? {
        val backlog = currentUiBacklogLocked()
        if (backlog > uiBacklogPeak) {
            uiBacklogPeak = backlog
        }
        val wasPressured = isBackpressureActive
        if (!wasPressured && backlog >= config.backpressureHighWatermark) {
            isBackpressureActive = true
            backpressureActivations += 1L
            return backlog to true
        }
        if (wasPressured && backlog <= config.backpressureLowWatermark) {
            isBackpressureActive = false
            return backlog to false
        }
        return null
    }

    private fun pruneStalePendingForCascadeLocked(cascadeId: String, activeGeneration: Long) {
        var removedCount = 0
        val iter = pendingStepDeltas.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.key.cascadeId == cascadeId && entry.key.generation < activeGeneration) {
                iter.remove()
                removedCount += 1
            }
        }
        if (removedCount > 0) {
            staleUpdatesDropped += removedCount.toLong()
        }
        if (pendingStepDeltas.isEmpty()) {
            uiPendingBatchCount = 0
            uiWindowStartedAtMs = null
        } else {
            uiPendingBatchCount = pendingStepDeltas.size
        }
        val sum = pendingSummaries[cascadeId]
        if (sum != null && sum.generation < activeGeneration) {
            pendingSummaries.remove(cascadeId)
            staleUpdatesDropped += 1L
            if (pendingSummaries.isEmpty()) summaryWindowStartedAtMs = null
        }
        val disk = pendingDiskWrites[cascadeId]
        if (disk != null && disk.generation < activeGeneration) {
            pendingDiskWrites.remove(cascadeId)
            staleUpdatesDropped += 1L
            if (pendingDiskWrites.isEmpty()) diskWindowStartedAtMs = null
        }
    }

    private fun drainPendingStepDeltasLocked(
        cascadeIdFilter: String? = null,
        generationFilter: Long? = null,
    ): List<CoalescedStepTextDelta> {
        if (pendingStepDeltas.isEmpty()) return emptyList()
        val emitted = mutableListOf<CoalescedStepTextDelta>()
        val iter = pendingStepDeltas.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val matchesCascade = cascadeIdFilter == null || entry.key.cascadeId == cascadeIdFilter
            val matchesGen = generationFilter == null || entry.key.generation == generationFilter
            if (matchesCascade && matchesGen) {
                emitted.add(entry.value.toCoalesced())
                iter.remove()
            }
        }
        if (emitted.isNotEmpty()) {
            uiCommitsEmitted += 1L
        }
        if (pendingStepDeltas.isEmpty()) {
            uiPendingBatchCount = 0
            uiWindowStartedAtMs = null
        } else {
            uiPendingBatchCount = pendingStepDeltas.size
            uiWindowStartedAtMs = pendingStepDeltas.values.minOf { it.firstEnqueuedAtMs }
        }
        return emitted
    }

    private fun drainPendingSummariesLocked(): List<CoalescedSummaryCommit> {
        if (pendingSummaries.isEmpty()) return emptyList()
        val emitted = pendingSummaries.values.map { it.toCoalesced() }
        pendingSummaries.clear()
        summaryWindowStartedAtMs = null
        summaryCommitsEmitted += 1L
        return emitted
    }

    private fun drainPendingDiskWritesLocked(): List<CoalescedDiskWriteCommit> {
        if (pendingDiskWrites.isEmpty()) return emptyList()
        val emitted = pendingDiskWrites.values.map { it.toCoalesced() }
        pendingDiskWrites.clear()
        diskWindowStartedAtMs = null
        diskWritesEmitted += 1L
        return emitted
    }
}
