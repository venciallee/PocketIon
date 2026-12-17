package dev.antigravity.shared.protocol

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.random.Random

/** High-priority automatic anomaly categories tracked for message delivery consistency. */
public enum class MessageDeliveryAnomalyKind(public val wireTag: String) {
    DUPLICATE_CLIENT_MESSAGE_ID("duplicate_client_message_id"),
    CONCURRENT_SEND_SAME_ID("concurrent_send_same_id"),
    CONFIRMED_REENTERED_PENDING("confirmed_reentered_pending"),
    SINGLE_STEP_MATCHED_MULTIPLE_LOCAL("single_step_matched_multiple_local"),
    DUPLICATE_UI_NODE("duplicate_ui_node"),
    HISTORY_PAGE_DROPPED_TAIL("history_page_dropped_tail"),
    OPTIMISTIC_POLLUTED_SERVER_BOUNDS("optimistic_polluted_server_bounds"),
    CONFIRMED_STATE_REGRESSION("confirmed_state_regression"),
    UNVERIFIED_TIMEOUT_RETRY("unverified_timeout_retry"),
}

/** Immutable message delivery diagnostics counters matching the P0 delivery telemetry spec. */
public data class MessageDeliveryCounters(
    public val created: Long = 0L,
    public val optimisticInserted: Long = 0L,
    public val sendAttempts: Long = 0L,
    public val accepted: Long = 0L,
    public val serverEchoes: Long = 0L,
    public val confirmed: Long = 0L,
    public val pending: Long = 0L,
    public val failed: Long = 0L,
    public val unknown: Long = 0L,
    public val duplicateCandidates: Long = 0L,
    public val duplicateRendered: Long = 0L,
    public val retrySuppressed: Long = 0L,
    public val anomaliesByKind: Map<MessageDeliveryAnomalyKind, Long> = emptyMap(),
)

/** One anonymized message lifecycle trace line. Never stores raw message text, images, tokens, or paths. */
public data class MessageLifecycleRecord(
    public val timestampEpochMs: Long,
    public val relativeOffsetMs: Long,
    public val stage: String,
    public val messageTag: String?,
    public val cascadeTag: String?,
    public val displayTag: String? = null,
    public val details: String = "",
) {
    public fun formatLine(): String = buildString {
        append("[+${relativeOffsetMs}ms] $stage")
        messageTag?.let { append(" mid=$it") }
        cascadeTag?.let { append(" cid=$it") }
        displayTag?.let { append(" displayId=$it") }
        if (details.isNotBlank()) {
            append(" ")
            append(details)
        }
    }
}

/** One anonymized merge-source audit record emitted on every server/cache/stream/paging merge. */
public data class MessageMergeRecord(
    public val timestampEpochMs: Long,
    public val cascadeTag: String?,
    public val source: String,
    public val revisionBefore: Long,
    public val revisionAfter: Long,
    public val confirmedBefore: Int,
    public val confirmedAfter: Int,
    public val pendingBefore: Int,
    public val pendingAfter: Int,
    public val tailPreserved: Boolean,
    public val staleRejected: Boolean,
    public val duplicateCandidates: Int,
) {
    public fun formatLine(nowMs: Long): String {
        val ageSec = ((nowMs - timestampEpochMs).coerceAtLeast(0L)) / 1_000L
        return buildString {
            append("[-${ageSec}s] source=$source")
            cascadeTag?.let { append(" cid=$it") }
            append(" rev=$revisionBefore->$revisionAfter")
            append(" confirmed=$confirmedBefore->$confirmedAfter")
            append(" pending=$pendingBefore->$pendingAfter")
            append(" tailPreserved=$tailPreserved")
            append(" staleRejected=$staleRejected")
            append(" duplicateCandidates=$duplicateCandidates")
        }
    }
}

/**
 * Privacy-safe, process-wide message delivery & reconciliation diagnostics tracker shared across
 * KMP domain/protocol layers and surfaced in `connectionDiagnosticsReport()`.
 */
public class MessageDeliveryDiagnostics(
    private val maxLifecycleRecords: Int = DEFAULT_MAX_LIFECYCLE_RECORDS,
    private val maxMergeRecords: Int = DEFAULT_MAX_MERGE_RECORDS,
) {
    private data class DiagnosticsState(
        val sessionSalt: UInt = Random.nextInt().toUInt(),
        val counters: MessageDeliveryCounters = MessageDeliveryCounters(),
        val firstEventEpochMsByMessageTag: Map<String, Long> = emptyMap(),
        val lifecycleRecords: List<MessageLifecycleRecord> = emptyList(),
        val mergeRecords: List<MessageMergeRecord> = emptyList(),
    )

    private val state = MutableStateFlow(DiagnosticsState())

    public fun resetForTesting() {
        state.value = DiagnosticsState()
    }

    public fun countersSnapshot(): MessageDeliveryCounters = state.value.counters

    public fun lifecycleRecordsSnapshot(): List<MessageLifecycleRecord> = state.value.lifecycleRecords

    public fun mergeRecordsSnapshot(): List<MessageMergeRecord> = state.value.mergeRecords

    /** Computes a session-salted 8-hex fingerprint so short prompts cannot be reverse-looked up. */
    public fun saltedContentFingerprint(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val salt = state.value.sessionSalt
        var hash = 0x811c9dc5u xor salt
        for (ch in trimmed) {
            hash = hash xor ch.code.toUInt()
            hash *= 0x01000193u
        }
        return "fp#${hash.toString(16).padStart(8, '0')}"
    }

    public fun recordCreate(
        clientMessageId: String,
        cascadeId: String,
        attachmentsCount: Int,
        baselineStepIndex: Int,
        nowMs: Long = currentTimeMillis(),
    ) {
        val mid = OperationDiagnosticTrace.anonymizeTag("m", clientMessageId)
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        appendLifecycle(
            nowMs = nowMs,
            stage = "create",
            messageTag = mid,
            cascadeTag = cid,
            details = "attachments=$attachmentsCount baseline=$baselineStepIndex",
            counterTransform = { c -> c.copy(created = c.created + 1L) },
        )
    }

    public fun recordOptimisticInsert(
        clientMessageId: String,
        cascadeId: String,
        displayId: String,
        nowMs: Long = currentTimeMillis(),
    ) {
        val mid = OperationDiagnosticTrace.anonymizeTag("m", clientMessageId)
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        val did = OperationDiagnosticTrace.anonymizeTag("d", displayId)
        appendLifecycle(
            nowMs = nowMs,
            stage = "optimistic-insert",
            messageTag = mid,
            cascadeTag = cid,
            displayTag = did,
            counterTransform = { c -> c.copy(optimisticInserted = c.optimisticInserted + 1L) },
        )
    }

    public fun recordSendStart(
        clientMessageId: String,
        cascadeId: String,
        attempt: Int = 1,
        nowMs: Long = currentTimeMillis(),
    ) {
        val mid = OperationDiagnosticTrace.anonymizeTag("m", clientMessageId)
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        appendLifecycle(
            nowMs = nowMs,
            stage = "send-start",
            messageTag = mid,
            cascadeTag = cid,
            details = "attempt=$attempt",
            counterTransform = { c -> c.copy(sendAttempts = c.sendAttempts + 1L) },
        )
    }

    public fun recordSendAccepted(
        clientMessageId: String,
        cascadeId: String,
        nowMs: Long = currentTimeMillis(),
    ) {
        val mid = OperationDiagnosticTrace.anonymizeTag("m", clientMessageId)
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        appendLifecycle(
            nowMs = nowMs,
            stage = "send-accepted",
            messageTag = mid,
            cascadeTag = cid,
            counterTransform = { c -> c.copy(accepted = c.accepted + 1L) },
        )
    }

    public fun recordSendOutcome(
        clientMessageId: String,
        cascadeId: String,
        outcome: String,
        nowMs: Long = currentTimeMillis(),
    ) {
        val mid = OperationDiagnosticTrace.anonymizeTag("m", clientMessageId)
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        val safeOutcome = sanitizeToken(outcome, "failed")
        appendLifecycle(
            nowMs = nowMs,
            stage = "send-$safeOutcome",
            messageTag = mid,
            cascadeTag = cid,
            counterTransform = { c ->
                when (safeOutcome) {
                    "unknown" -> c.copy(unknown = c.unknown + 1L)
                    "failed" -> c.copy(failed = c.failed + 1L)
                    else -> c
                }
            },
        )
    }

    public fun recordRetrySuppressed(
        clientMessageId: String,
        cascadeId: String,
        reason: String,
        nowMs: Long = currentTimeMillis(),
    ) {
        val mid = OperationDiagnosticTrace.anonymizeTag("m", clientMessageId)
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        appendLifecycle(
            nowMs = nowMs,
            stage = "retry-suppressed",
            messageTag = mid,
            cascadeTag = cid,
            details = "reason=${sanitizeToken(reason, "in_flight")}",
            counterTransform = { c -> c.copy(retrySuppressed = c.retrySuppressed + 1L) },
        )
    }

    public fun recordServerEcho(
        cascadeId: String,
        serverStepIndex: Int,
        source: String,
        nowMs: Long = currentTimeMillis(),
    ) {
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        appendLifecycle(
            nowMs = nowMs,
            stage = "server-echo",
            messageTag = null,
            cascadeTag = cid,
            details = "serverStep=$serverStepIndex source=${sanitizeToken(source, "stream")}",
            counterTransform = { c -> c.copy(serverEchoes = c.serverEchoes + 1L) },
        )
    }

    public fun recordReconcile(
        clientMessageId: String,
        cascadeId: String,
        serverStepIndex: Int?,
        matched: Boolean,
        reason: String,
        baselineStepIndex: Int? = null,
        nowMs: Long = currentTimeMillis(),
    ) {
        val mid = OperationDiagnosticTrace.anonymizeTag("m", clientMessageId)
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        val details = buildString {
            serverStepIndex?.let { append("serverStep=$it ") }
            append("result=${if (matched) "matched" else "unmatched"}")
            if (reason.isNotBlank()) append(" reason=${sanitizeToken(reason, "ok")}")
            baselineStepIndex?.let { append(" baseline=$it") }
        }
        appendLifecycle(
            nowMs = nowMs,
            stage = "reconcile",
            messageTag = mid,
            cascadeTag = cid,
            details = details,
            counterTransform = { c ->
                if (matched) c.copy(confirmed = c.confirmed + 1L) else c
            },
        )
    }

    public fun recordDuplicateCandidate(
        clientMessageId: String?,
        cascadeId: String,
        pendingCount: Int,
        confirmedCount: Int,
        visibleCopies: Int,
        reason: String,
        nowMs: Long = currentTimeMillis(),
    ) {
        val mid = OperationDiagnosticTrace.anonymizeTag("m", clientMessageId)
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        appendLifecycle(
            nowMs = nowMs,
            stage = "duplicate-candidate",
            messageTag = mid,
            cascadeTag = cid,
            details = "pending=$pendingCount confirmed=$confirmedCount visibleCopies=$visibleCopies reason=${sanitizeToken(reason, "ambiguous")}",
            counterTransform = { c -> c.copy(duplicateCandidates = c.duplicateCandidates + 1L) },
        )
    }

    public fun recordRenderCommit(
        cascadeId: String,
        pendingCount: Int,
        confirmedCount: Int,
        visibleCopies: Int,
        nowMs: Long = currentTimeMillis(),
    ) {
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        appendLifecycle(
            nowMs = nowMs,
            stage = "render-commit",
            messageTag = null,
            cascadeTag = cid,
            details = "pending=$pendingCount confirmed=$confirmedCount visibleCopies=$visibleCopies",
            counterTransform = { c ->
                c.copy(
                    pending = pendingCount.toLong().coerceAtLeast(0L),
                    duplicateRendered = if (visibleCopies > 1) c.duplicateRendered + (visibleCopies - 1).toLong() else c.duplicateRendered,
                )
            },
        )
    }

    public fun recordMerge(
        cascadeId: String,
        source: String,
        revisionBefore: Long,
        revisionAfter: Long,
        confirmedBefore: Int,
        confirmedAfter: Int,
        pendingBefore: Int,
        pendingAfter: Int,
        tailPreserved: Boolean,
        staleRejected: Boolean,
        duplicateCandidates: Int,
        nowMs: Long = currentTimeMillis(),
    ) {
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        val rec = MessageMergeRecord(
            timestampEpochMs = nowMs,
            cascadeTag = cid,
            source = sanitizeToken(source, "sync"),
            revisionBefore = revisionBefore,
            revisionAfter = revisionAfter,
            confirmedBefore = confirmedBefore,
            confirmedAfter = confirmedAfter,
            pendingBefore = pendingBefore,
            pendingAfter = pendingAfter,
            tailPreserved = tailPreserved,
            staleRejected = staleRejected,
            duplicateCandidates = duplicateCandidates,
        )
        state.update { prev ->
            prev.copy(
                counters = prev.counters.copy(
                    pending = pendingAfter.toLong().coerceAtLeast(0L),
                ),
                mergeRecords = (prev.mergeRecords + rec).takeLast(maxMergeRecords),
            )
        }
    }

    public fun recordAnomaly(
        kind: MessageDeliveryAnomalyKind,
        cascadeId: String? = null,
        clientMessageId: String? = null,
        detail: String = "",
        nowMs: Long = currentTimeMillis(),
    ) {
        val mid = OperationDiagnosticTrace.anonymizeTag("m", clientMessageId)
        val cid = OperationDiagnosticTrace.anonymizeTag("c", cascadeId)
        val suffix = if (detail.isNotBlank()) " detail=${sanitizeToken(detail, "detected")}" else ""
        appendLifecycle(
            nowMs = nowMs,
            stage = "anomaly",
            messageTag = mid,
            cascadeTag = cid,
            details = "kind=${kind.wireTag}$suffix",
            counterTransform = { c ->
                val prevCount = c.anomaliesByKind[kind] ?: 0L
                val nextDupRendered = if (kind == MessageDeliveryAnomalyKind.DUPLICATE_UI_NODE) {
                    c.duplicateRendered + 1L
                } else {
                    c.duplicateRendered
                }
                c.copy(
                    duplicateRendered = nextDupRendered,
                    anomaliesByKind = c.anomaliesByKind + (kind to (prevCount + 1L)),
                )
            },
        )
    }

    public fun formatReportLines(
        nowMs: Long = currentTimeMillis(),
        maxLifecycleLines: Int = DEFAULT_REPORT_LIFECYCLE_LINES,
        maxMergeLines: Int = DEFAULT_REPORT_MERGE_LINES,
    ): List<String> {
        val snap = state.value
        val c = snap.counters
        val hasAnyActivity = c.created > 0L ||
            c.optimisticInserted > 0L ||
            c.sendAttempts > 0L ||
            c.accepted > 0L ||
            c.serverEchoes > 0L ||
            c.confirmed > 0L ||
            c.pending > 0L ||
            c.failed > 0L ||
            c.unknown > 0L ||
            c.duplicateCandidates > 0L ||
            c.duplicateRendered > 0L ||
            c.retrySuppressed > 0L ||
            c.anomaliesByKind.isNotEmpty() ||
            snap.lifecycleRecords.isNotEmpty() ||
            snap.mergeRecords.isNotEmpty()
        if (!hasAnyActivity) return emptyList()

        return buildList {
            add("Message Delivery:")
            add(
                "  created=${c.created} optimisticInserted=${c.optimisticInserted} sendAttempts=${c.sendAttempts} " +
                    "accepted=${c.accepted} serverEchoes=${c.serverEchoes} confirmed=${c.confirmed} " +
                    "pending=${c.pending} failed=${c.failed} unknown=${c.unknown} " +
                    "duplicateCandidates=${c.duplicateCandidates} duplicateRendered=${c.duplicateRendered} " +
                    "retrySuppressed=${c.retrySuppressed}",
            )
            if (c.anomaliesByKind.isNotEmpty()) {
                val summary = c.anomaliesByKind.entries
                    .sortedByDescending { it.value }
                    .joinToString(" ") { "${it.key.wireTag}=${it.value}" }
                add("Message Anomalies: $summary")
            }
            if (snap.lifecycleRecords.isNotEmpty()) {
                val recent = snap.lifecycleRecords.takeLast(maxLifecycleLines)
                add("Message Lifecycle (${recent.size}/${snap.lifecycleRecords.size}):")
                for (entry in recent) {
                    add("  ${entry.formatLine()}")
                }
            }
            if (snap.mergeRecords.isNotEmpty()) {
                val recentMerges = snap.mergeRecords.takeLast(maxMergeLines).asReversed()
                add("MessageMerge (${recentMerges.size}/${snap.mergeRecords.size}):")
                for (merge in recentMerges) {
                    add("  ${merge.formatLine(nowMs)}")
                }
            }
        }
    }

    private fun appendLifecycle(
        nowMs: Long,
        stage: String,
        messageTag: String?,
        cascadeTag: String?,
        displayTag: String? = null,
        details: String = "",
        counterTransform: (MessageDeliveryCounters) -> MessageDeliveryCounters = { it },
    ) {
        state.update { prev ->
            val nextFirstByMsg = if (messageTag != null && !prev.firstEventEpochMsByMessageTag.containsKey(messageTag)) {
                val mutable = LinkedHashMap(prev.firstEventEpochMsByMessageTag)
                mutable[messageTag] = nowMs
                while (mutable.size > MAX_TRACKED_MESSAGE_ORIGINS) {
                    val oldest = mutable.keys.firstOrNull() ?: break
                    mutable.remove(oldest)
                }
                mutable
            } else {
                prev.firstEventEpochMsByMessageTag
            }
            val originMs = messageTag?.let { nextFirstByMsg[it] } ?: nowMs
            val offsetMs = (nowMs - originMs).coerceAtLeast(0L)
            val rec = MessageLifecycleRecord(
                timestampEpochMs = nowMs,
                relativeOffsetMs = offsetMs,
                stage = sanitizeToken(stage, "event"),
                messageTag = messageTag,
                cascadeTag = cascadeTag,
                displayTag = displayTag,
                details = details,
            )
            prev.copy(
                counters = counterTransform(prev.counters),
                firstEventEpochMsByMessageTag = nextFirstByMsg,
                lifecycleRecords = (prev.lifecycleRecords + rec).takeLast(maxLifecycleRecords),
            )
        }
    }

    public companion object {
        public val shared: MessageDeliveryDiagnostics = MessageDeliveryDiagnostics()

        public const val DEFAULT_MAX_LIFECYCLE_RECORDS: Int = 160
        public const val DEFAULT_MAX_MERGE_RECORDS: Int = 80
        public const val DEFAULT_REPORT_LIFECYCLE_LINES: Int = 24
        public const val DEFAULT_REPORT_MERGE_LINES: Int = 12
        private const val MAX_TRACKED_MESSAGE_ORIGINS: Int = 256

        private fun sanitizeToken(raw: String, fallback: String): String {
            val cleaned = raw.trim()
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .take(48)
            return cleaned.ifEmpty { fallback }
        }
    }
}
