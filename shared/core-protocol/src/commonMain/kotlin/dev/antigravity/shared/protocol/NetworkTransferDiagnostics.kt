package dev.antigravity.shared.protocol

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * One anonymized record of a large network transfer (`>= 1 MiB` request or response) across
 * Cloud Relay, Direct Cloud, or Direct LAN (unary or streaming).
 *
 * Strictly retains metadata only — never message text, payloads, URLs, hostnames, or credentials.
 */
public data class LargeTransferRecord(
    public val timestampEpochMs: Long,
    public val channel: DiagnosticChannel,
    public val method: String,
    public val isStreaming: Boolean = false,
    public val targetTag: String? = null,
    public val conversationTag: String? = null,
    public val requestBytes: Long = 0L,
    public val responseBytes: Long = 0L,
    public val durationMs: Long = 0L,
    public val httpStatus: Int? = null,
    public val outcome: String = "ok",
) {
    public fun formatLine(nowMs: Long): String {
        val ageSec = ((nowMs - timestampEpochMs).coerceAtLeast(0L)) / 1_000L
        val mode = if (isStreaming) "(stream)" else ""
        val totalBytes = maxOf(requestBytes, responseBytes)
        val rateKBps = NetworkTransferDiagnostics.computeRateKBps(totalBytes, durationMs)
        return buildString {
            append("[-${ageSec}s] ${channel.label}/$method$mode")
            conversationTag?.let { append(" $it") }
            targetTag?.let { append(" $it") }
            append(" $outcome")
            httpStatus?.let { append(" http=$it") }
            if (requestBytes > 0L) {
                append(" req=${NetworkTransferDiagnostics.formatByteSize(requestBytes)}")
            }
            if (responseBytes > 0L) {
                append(" resp=${NetworkTransferDiagnostics.formatByteSize(responseBytes)} (${responseBytes}B)")
            } else if (requestBytes >= NetworkTransferDiagnostics.LARGE_TRANSFER_THRESHOLD_BYTES) {
                append(" (${requestBytes}B)")
            }
            append(" t=${durationMs}ms")
            if (rateKBps > 0L) {
                append(" rate=${rateKBps}KB/s")
            }
        }
    }
}

/**
 * Lightweight per-transfer progress tracker that fires at every `1 MiB` download/stream milestone
 * (`1 MiB`, `2 MiB`, ..., capped at [maxMilestones]) with zero allocation on transfers `< 1 MiB`.
 */
internal class LargeTransferProgressTracker(
    private val startedAtMs: Long,
    private val clockMs: () -> Long = OperationDeadlineBudget::defaultMonotonicClockMs,
    private val stepBytes: Long = NetworkTransferDiagnostics.LARGE_TRANSFER_THRESHOLD_BYTES,
    private val maxMilestones: Int = NetworkTransferDiagnostics.MAX_MILESTONES_PER_TRANSFER,
    private val onMilestone: (totalBytes: Long, elapsedMs: Long, rateKBps: Long) -> Unit,
) {
    private var nextMilestoneBytes: Long = stepBytes
    private var emittedCount: Int = 0

    fun onTotalBytes(totalBytes: Long) {
        if (emittedCount >= maxMilestones || totalBytes < nextMilestoneBytes) return
        val elapsedMs = (clockMs() - startedAtMs).coerceAtLeast(0L)
        val rateKBps = NetworkTransferDiagnostics.computeRateKBps(totalBytes, elapsedMs)
        while (emittedCount < maxMilestones && totalBytes >= nextMilestoneBytes) {
            emittedCount += 1
            nextMilestoneBytes += stepBytes
        }
        onMilestone(totalBytes, elapsedMs, rateKBps)
    }
}

/**
 * Process-wide bounded diagnostic ring buffer for large network transfers (`>= 1 MiB`),
 * shared across KMP protocol transports and surfaced in `connectionDiagnosticsReport()`
 * on both iOS and Android.
 */
public class NetworkTransferDiagnostics(
    private val maxRecords: Int = DEFAULT_MAX_RECORDS,
    public val thresholdBytes: Long = LARGE_TRANSFER_THRESHOLD_BYTES,
) {
    private val records = MutableStateFlow<List<LargeTransferRecord>>(emptyList())

    public fun recordsSnapshot(): List<LargeTransferRecord> = records.value

    public fun resetForTesting() {
        records.value = emptyList()
    }

    /**
     * Records a completed, timed-out, or failed transfer when either [requestBytes] or
     * [responseBytes] reaches [thresholdBytes]. Returns a concise single-line summary for
     * console/protocol trace logging, or `null` if below threshold.
     */
    public fun recordIfLarge(
        channel: DiagnosticChannel,
        method: String,
        isStreaming: Boolean = false,
        targetRaw: String? = null,
        cascadeIdRaw: String? = null,
        requestBytes: Long = 0L,
        responseBytes: Long = 0L,
        durationMs: Long = 0L,
        httpStatus: Int? = null,
        outcome: String = "ok",
        nowMs: Long = currentTimeMillis(),
    ): String? {
        if (requestBytes < thresholdBytes && responseBytes < thresholdBytes) return null
        val rec = LargeTransferRecord(
            timestampEpochMs = nowMs,
            channel = channel,
            method = sanitizeToken(method, "rpc"),
            isStreaming = isStreaming,
            targetTag = OperationDiagnosticTrace.anonymizeTag("h", targetRaw),
            conversationTag = OperationDiagnosticTrace.anonymizeTag("c", cascadeIdRaw),
            requestBytes = requestBytes.coerceAtLeast(0L),
            responseBytes = responseBytes.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            httpStatus = httpStatus,
            outcome = sanitizeToken(outcome, "ok"),
        )
        records.update { prev -> (prev + rec).takeLast(maxRecords) }
        return buildString {
            val mode = if (rec.isStreaming) "(stream)" else ""
            val rateKBps = computeRateKBps(maxOf(rec.requestBytes, rec.responseBytes), rec.durationMs)
            append("NetTransfer done ch=${rec.channel.label} method=${rec.method}$mode")
            rec.conversationTag?.let { append(" $it") }
            rec.targetTag?.let { append(" $it") }
            append(" outcome=${rec.outcome}")
            rec.httpStatus?.let { append(" http=$it") }
            append(" req=${formatByteSize(rec.requestBytes)} resp=${formatByteSize(rec.responseBytes)}")
            append(" t=${rec.durationMs}ms")
            if (rateKBps > 0L) append(" rate=${rateKBps}KB/s")
        }
    }

    /** Formats anonymized large-transfer lines for `connectionDiagnosticsReport()`; empty if none occurred. */
    public fun formatReportLines(nowMs: Long, maxLines: Int = DEFAULT_REPORT_LINES): List<String> {
        val snap = records.value
        if (snap.isEmpty()) return emptyList()
        val recent = snap.takeLast(maxLines).asReversed()
        return buildList {
            add("Large Transfers (>=1MB, ${recent.size}/${snap.size}):")
            for (rec in recent) {
                add("  ${rec.formatLine(nowMs)}")
            }
        }
    }

    public companion object {
        public val shared: NetworkTransferDiagnostics = NetworkTransferDiagnostics()

        public const val LARGE_TRANSFER_THRESHOLD_BYTES: Long = 1_048_576L // 1 MiB
        public const val MAX_MILESTONES_PER_TRANSFER: Int = 8
        public const val DEFAULT_MAX_RECORDS: Int = 24
        public const val DEFAULT_REPORT_LINES: Int = 10
        private const val BYTES_PER_KB: Long = 1_024L

        public fun formatByteSize(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe >= LARGE_TRANSFER_THRESHOLD_BYTES -> {
                    val tenths = (safe * 10L + LARGE_TRANSFER_THRESHOLD_BYTES / 2L) / LARGE_TRANSFER_THRESHOLD_BYTES
                    "${tenths / 10L}.${tenths % 10L}MB"
                }
                safe >= BYTES_PER_KB -> {
                    val tenths = (safe * 10L + BYTES_PER_KB / 2L) / BYTES_PER_KB
                    "${tenths / 10L}.${tenths % 10L}KB"
                }
                else -> "${safe}B"
            }
        }

        public fun computeRateKBps(bytes: Long, durationMs: Long): Long {
            if (bytes <= 0L || durationMs <= 0L) return 0L
            return ((bytes * 1_000L) / durationMs) / BYTES_PER_KB
        }

        internal fun formatProgressLine(
            channel: DiagnosticChannel,
            method: String,
            isStreaming: Boolean,
            targetRaw: String?,
            cascadeIdRaw: String?,
            totalBytes: Long,
            elapsedMs: Long,
            rateKBps: Long,
        ): String = buildString {
            val mode = if (isStreaming) "(stream)" else ""
            append("NetTransfer progress ch=${channel.label} method=${sanitizeToken(method, "rpc")}$mode")
            OperationDiagnosticTrace.anonymizeTag("c", cascadeIdRaw)?.let { append(" $it") }
            OperationDiagnosticTrace.anonymizeTag("h", targetRaw)?.let { append(" $it") }
            append(" bytes=${formatByteSize(totalBytes)} (${totalBytes}B) t=${elapsedMs}ms")
            if (rateKBps > 0L) append(" rate=${rateKBps}KB/s")
        }

        private fun sanitizeToken(raw: String, fallback: String): String {
            val cleaned = raw.trim()
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .take(48)
            return cleaned.ifEmpty { fallback }
        }
    }
}
