package dev.antigravity.shared.protocol

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Logical traffic bucket for developer diagnostics and bandwidth accounting. */
public enum class TrafficCategory(public val label: String) {
    PULL("pull"),
    SYNC("sync"),
    SEND("send"),
    OTHER("other"),
}

/** Aggregated byte and request counters for one channel or traffic category. */
public data class TrafficBucket(
    public val key: String,
    public val uploadBytes: Long = 0L,
    public val downloadBytes: Long = 0L,
    public val requests: Long = 0L,
) {
    public val totalBytes: Long
        get() = uploadBytes + downloadBytes
}

/** Immutable snapshot of session-wide network traffic counters. */
public data class SessionTrafficSnapshot(
    public val startedAtEpochMs: Long = 0L,
    public val uploadBytes: Long = 0L,
    public val downloadBytes: Long = 0L,
    public val requestCount: Long = 0L,
    public val largeTransferCount: Long = 0L,
    public val maxRequestBytes: Long = 0L,
    public val maxResponseBytes: Long = 0L,
    public val byChannel: List<TrafficBucket> = emptyList(),
    public val byCategory: List<TrafficBucket> = emptyList(),
) {
    public val totalBytes: Long
        get() = uploadBytes + downloadBytes
}

/**
 * Process-wide, privacy-safe session traffic accumulator shared across Cloud Relay,
 * Direct Cloud, Direct LAN, and streaming transports. Retains aggregate counts only.
 */
public class SessionTrafficStats {
    private data class InternalState(
        val startedAtEpochMs: Long = currentTimeMillis(),
        val uploadBytes: Long = 0L,
        val downloadBytes: Long = 0L,
        val requestCount: Long = 0L,
        val largeTransferCount: Long = 0L,
        val maxRequestBytes: Long = 0L,
        val maxResponseBytes: Long = 0L,
        val byChannel: Map<String, TrafficBucket> = emptyMap(),
        val byCategory: Map<String, TrafficBucket> = emptyMap(),
    )

    private val state = MutableStateFlow(InternalState())

    public fun record(
        channel: DiagnosticChannel,
        method: String,
        requestBytes: Long,
        responseBytes: Long,
        isStreaming: Boolean = false,
    ) {
        val req = requestBytes.coerceAtLeast(0L)
        val resp = responseBytes.coerceAtLeast(0L)
        val channelKey = if (isStreaming) "${channel.label}-stream" else channel.label
        val categoryKey = classifyMethod(method).label
        val isLarge = req >= NetworkTransferDiagnostics.LARGE_TRANSFER_THRESHOLD_BYTES ||
            resp >= NetworkTransferDiagnostics.LARGE_TRANSFER_THRESHOLD_BYTES

        state.update { prev ->
            val prevCh = prev.byChannel[channelKey] ?: TrafficBucket(channelKey)
            val prevCat = prev.byCategory[categoryKey] ?: TrafficBucket(categoryKey)
            prev.copy(
                uploadBytes = prev.uploadBytes + req,
                downloadBytes = prev.downloadBytes + resp,
                requestCount = prev.requestCount + 1L,
                largeTransferCount = prev.largeTransferCount + if (isLarge) 1L else 0L,
                maxRequestBytes = maxOf(prev.maxRequestBytes, req),
                maxResponseBytes = maxOf(prev.maxResponseBytes, resp),
                byChannel = prev.byChannel + (
                    channelKey to prevCh.copy(
                        uploadBytes = prevCh.uploadBytes + req,
                        downloadBytes = prevCh.downloadBytes + resp,
                        requests = prevCh.requests + 1L,
                    )
                ),
                byCategory = prev.byCategory + (
                    categoryKey to prevCat.copy(
                        uploadBytes = prevCat.uploadBytes + req,
                        downloadBytes = prevCat.downloadBytes + resp,
                        requests = prevCat.requests + 1L,
                    )
                ),
            )
        }
    }

    public fun snapshot(): SessionTrafficSnapshot {
        val s = state.value
        return SessionTrafficSnapshot(
            startedAtEpochMs = s.startedAtEpochMs,
            uploadBytes = s.uploadBytes,
            downloadBytes = s.downloadBytes,
            requestCount = s.requestCount,
            largeTransferCount = s.largeTransferCount,
            maxRequestBytes = s.maxRequestBytes,
            maxResponseBytes = s.maxResponseBytes,
            byChannel = s.byChannel.values.sortedByDescending { it.totalBytes },
            byCategory = s.byCategory.values.sortedByDescending { it.totalBytes },
        )
    }

    public fun reset(nowMs: Long = currentTimeMillis()) {
        state.value = InternalState(startedAtEpochMs = nowMs)
    }

    public fun formatReportLines(): List<String> {
        val snap = snapshot()
        if (snap.requestCount == 0L && snap.totalBytes == 0L) return emptyList()
        return buildList {
            add(
                "Session Traffic: total=${NetworkTransferDiagnostics.formatByteSize(snap.totalBytes)} " +
                    "(up=${NetworkTransferDiagnostics.formatByteSize(snap.uploadBytes)}, " +
                    "down=${NetworkTransferDiagnostics.formatByteSize(snap.downloadBytes)}) " +
                    "reqs=${snap.requestCount} >=1MB=${snap.largeTransferCount} " +
                    "peakUp=${NetworkTransferDiagnostics.formatByteSize(snap.maxRequestBytes)} " +
                    "peakDown=${NetworkTransferDiagnostics.formatByteSize(snap.maxResponseBytes)}",
            )
            if (snap.byChannel.isNotEmpty()) {
                val ch = snap.byChannel.joinToString(" | ") { b ->
                    "${b.key}: up=${NetworkTransferDiagnostics.formatByteSize(b.uploadBytes)} " +
                        "down=${NetworkTransferDiagnostics.formatByteSize(b.downloadBytes)} n=${b.requests}"
                }
                add("  By Channel: $ch")
            }
            if (snap.byCategory.isNotEmpty()) {
                val cat = snap.byCategory.joinToString(" | ") { b ->
                    "${b.key}: up=${NetworkTransferDiagnostics.formatByteSize(b.uploadBytes)} " +
                        "down=${NetworkTransferDiagnostics.formatByteSize(b.downloadBytes)} n=${b.requests}"
                }
                add("  By Category: $cat")
            }
        }
    }

    public companion object {
        public val shared: SessionTrafficStats = SessionTrafficStats()

        public fun classifyMethod(method: String): TrafficCategory {
            val base = method.substringBefore('(').trim()
            return when {
                base in PULL_METHODS -> TrafficCategory.PULL
                base in SYNC_METHODS -> TrafficCategory.SYNC
                base in SEND_METHODS -> TrafficCategory.SEND
                else -> TrafficCategory.OTHER
            }
        }

        private val PULL_METHODS = setOf(
            "GetCascadeTrajectorySteps",
            "GetCascadeTrajectory",
            "GetConversation",
            "StreamAgentStateUpdates",
            "LoadTrajectory",
        )

        private val SYNC_METHODS = setOf(
            "GetAllCascadeTrajectories",
            "ListConversations",
            "StreamCascadeReactiveUpdates",
            "JetboxSubscribeToSummaries",
            "GetWorkspaceInfos",
            "ListInstances",
            "ListProjects",
            "ListTriggers",
        )

        private val SEND_METHODS = setOf(
            "SendUserCascadeMessage",
            "StartCascade",
            "HandleCascadeUserInteraction",
            "CancelCascade",
        )
    }
}
