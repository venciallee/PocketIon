package dev.antigravity.shared.protocol

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/** How one Cloud Relay HTTP attempt ended, as observed from this device. */
public enum class RelayRequestOutcome(public val label: String) {
    OK("ok"),
    SERVER_ERROR("server-error"),
    CLIENT_TIMEOUT("client-timeout"),
    TRANSPORT_ERROR("transport-error"),
}

/**
 * One measured Cloud Relay HTTP attempt.
 *
 * [httpStatus] is only set when the relay actually answered, so a deadline enforced on this device
 * ([RelayRequestOutcome.CLIENT_TIMEOUT]) is never confused with a gateway `504` the relay returned.
 */
public data class RelayRequestSample(
    public val method: String,
    public val startedAtEpochMs: Long,
    public val durationMs: Long,
    public val outcome: RelayRequestOutcome,
    public val httpStatus: Int? = null,
    public val requestBytes: Int = 0,
    public val responseBytes: Int = 0,
    public val inFlightAtStart: Int = 0,
    public val isHostTunnelUnavailable: Boolean = false,
    public val callerSource: String? = null,
    public val parentOperationId: Long? = null,
)

/** Which hop a slow or failed relay request should be attributed to. */
public enum class RelaySegmentVerdict(public val label: String, public val explanation: String) {
    PHONE_TO_RELAY_SLOW(
        "phone-relay-slow",
        "phone <-> Google is slow or unreachable",
    ),
    HOST_TUNNEL_DOWN(
        "host-tunnel-down",
        "Google answered, but the desktop tunnel is not connected",
    ),
    HOST_TUNNEL_SLOW(
        "host-tunnel-slow",
        "Google is fast; Google <-> desktop is slow or not answering",
    ),
    REQUEST_HEAVY_OR_QUEUED(
        "request-heavy-or-queued",
        "both hops are fast; the request itself was heavy or queued",
    ),
    INCONCLUSIVE(
        "inconclusive",
        "the relay refused the probe (sign-in, API key or relay error), so no hop can be blamed",
    ),
}

/**
 * Result of probing both hops right after a slow or failed request.
 *
 * [relayRttMs] times a control-plane call that never leaves Google. [hostRttMs] times the smallest
 * round trip through the desktop tunnel. Their difference approximates the Google <-> desktop hop.
 */
public data class RelaySegmentProbeResult(
    public val trigger: RelayRequestSample,
    public val probedAtEpochMs: Long,
    public val relayRttMs: Long?,
    public val relayHostStatus: RelayInstanceStatus?,
    public val hostRttMs: Long?,
    public val isHostTunnelUnavailable: Boolean,
    public val verdict: RelaySegmentVerdict,
    public val isProbeRejected: Boolean = false,
    public val poolResetsSinceTrigger: Int = 0,
)

/**
 * Bounded in-memory record of Cloud Relay request timings plus on-demand hop probes, so a slow or
 * failed request can be attributed to the phone <-> Google hop, the Google <-> desktop tunnel, or
 * the request itself instead of being reported as an undifferentiated "network problem".
 *
 * Recording is passive and always on. Active probing costs two extra small requests and stays off
 * unless [isSegmentProbeEnabled] is set by the host app.
 */
public class RelayNetworkTrace(
    private val maxSamples: Int = DEFAULT_MAX_SAMPLES,
    private val maxProbes: Int = DEFAULT_MAX_PROBES,
) {
    private data class TraceState(
        val samples: List<RelayRequestSample> = emptyList(),
        val probes: List<RelaySegmentProbeResult> = emptyList(),
        val inFlight: Int = 0,
        val lastProbeStartedAtMs: Long = NEVER_PROBED,
        val activeProbeClaim: Long? = null,
        val nextProbeClaim: Long = 1L,
        val isSegmentProbeEnabled: Boolean = false,
        val diagnosticProbeExtraRequests: Long = 0L,
    )

    private val state = MutableStateFlow(TraceState())

    public var isSegmentProbeEnabled: Boolean
        get() = state.value.isSegmentProbeEnabled
        set(value) {
            state.update { it.copy(isSegmentProbeEnabled = value) }
        }

    public val inFlightCount: Int
        get() = state.value.inFlight

    public val diagnosticProbeExtraRequests: Long
        get() = state.value.diagnosticProbeExtraRequests

    public fun recordDiagnosticProbeRequests(count: Int = 1) {
        if (count <= 0) return
        state.update { it.copy(diagnosticProbeExtraRequests = it.diagnosticProbeExtraRequests + count) }
    }

    public fun samplesSnapshot(): List<RelayRequestSample> = state.value.samples

    public fun probesSnapshot(): List<RelaySegmentProbeResult> = state.value.probes

    /** Marks an attempt as started and returns how many other attempts were already in flight. */
    public fun onAttemptStarted(): Int =
        state.getAndUpdate { it.copy(inFlight = it.inFlight + 1) }.inFlight

    public fun onAttemptFinished(sample: RelayRequestSample) {
        state.update { prev ->
            prev.copy(
                samples = (prev.samples + sample).takeLast(maxSamples),
                inFlight = (prev.inFlight - 1).coerceAtLeast(0),
            )
        }
    }

    /** Releases the in-flight slot of an attempt that was cancelled before it produced a result. */
    public fun onAttemptAbandoned() {
        state.update { it.copy(inFlight = (it.inFlight - 1).coerceAtLeast(0)) }
    }

    /**
     * Claims the single probe slot when [sample] warrants a probe and returns the claim to hand
     * back to [finishProbe], or `null` when no probe should run now. A claim that is never
     * released expires after [PROBE_STALE_AFTER_MS].
     */
    public fun tryBeginProbe(sample: RelayRequestSample, nowMs: Long): Long? {
        if (!shouldProbe(sample)) return null
        val previous = state.getAndUpdate { prev ->
            if (canClaimProbe(prev, nowMs)) {
                prev.copy(
                    activeProbeClaim = prev.nextProbeClaim,
                    nextProbeClaim = prev.nextProbeClaim + 1L,
                    lastProbeStartedAtMs = nowMs,
                )
            } else {
                prev
            }
        }
        return if (canClaimProbe(previous, nowMs)) previous.nextProbeClaim else null
    }

    /**
     * Records [result] when the probe completed and releases the slot only if [claim] still owns
     * it, so a probe that finishes after its claim expired cannot free a newer probe's slot.
     */
    public fun finishProbe(claim: Long, result: RelaySegmentProbeResult?) {
        state.update { prev ->
            prev.copy(
                activeProbeClaim = if (prev.activeProbeClaim == claim) null else prev.activeProbeClaim,
                probes = if (result == null) prev.probes else (prev.probes + result).takeLast(maxProbes),
            )
        }
    }

    /** Human-readable lines for the diagnostics report; empty until something has been recorded. */
    public fun formatReportLines(nowMs: Long): List<String> {
        val snapshot = state.value
        if (snapshot.samples.isEmpty() && snapshot.probes.isEmpty()) return emptyList()
        return buildList {
            add(
                "Relay Requests (${snapshot.samples.size} recent, slow>=${SLOW_REQUEST_THRESHOLD_MS}ms, " +
                    "in-flight=${snapshot.inFlight}):",
            )
            addAll(formatMethodLines(snapshot.samples))
            val probeState = if (snapshot.isSegmentProbeEnabled) "on" else "off"
            add(
                "Relay Segment Probes (${snapshot.probes.size}, probe=$probeState, " +
                    "extraProbeReqs=${snapshot.diagnosticProbeExtraRequests}):",
            )
            for (probe in snapshot.probes.asReversed()) {
                add("  ${formatProbeLine(probe, nowMs)}")
            }
            if (snapshot.probes.isNotEmpty()) {
                add("  Verdicts: ${formatVerdictTally(snapshot.probes)}")
            }
        }
    }

    private fun canClaimProbe(snapshot: TraceState, nowMs: Long): Boolean {
        if (!snapshot.isSegmentProbeEnabled) return false
        if (snapshot.lastProbeStartedAtMs == NEVER_PROBED) return true
        val sinceLastMs = nowMs - snapshot.lastProbeStartedAtMs
        // The wall clock stepped backwards: the spacing can no longer be measured, so allow a probe.
        if (sinceLastMs < 0L) return true
        if (snapshot.activeProbeClaim != null && sinceLastMs < PROBE_STALE_AFTER_MS) return false
        return sinceLastMs >= MIN_PROBE_SPACING_MS
    }

    private fun formatMethodLines(samples: List<RelayRequestSample>): List<String> =
        samples.groupBy { sample ->
            val src = sample.callerSource?.trim()?.takeIf { it.isNotEmpty() }
            if (src != null) "${sample.method}[$src]" else sample.method
        }
            .map { (method, group) -> MethodStats.of(method, group) }
            .sortedWith(compareByDescending<MethodStats> { it.problemCount }.thenByDescending { it.maxMs })
            .take(MAX_REPORTED_METHODS)
            .map { "  ${it.format()}" }

    private fun formatProbeLine(probe: RelaySegmentProbeResult, nowMs: Long): String {
        val ageSec = (nowMs - probe.probedAtEpochMs).coerceAtLeast(0L) / 1_000L
        val trigger = probe.trigger
        val triggerStatus = trigger.httpStatus?.let { "http-$it" } ?: trigger.outcome.label
        val relayLeg = probe.relayRttMs?.let { "${it}ms" } ?: "no-answer"
        val resets = if (probe.poolResetsSinceTrigger > 0) " pool-resets=+${probe.poolResetsSinceTrigger}" else ""
        val hostStatus = probe.relayHostStatus?.name ?: "UNLISTED"
        val hostLeg = when {
            probe.isHostTunnelUnavailable -> "tunnel-unavailable"
            probe.hostRttMs == null -> "no-answer"
            probe.relayRttMs == null -> "${probe.hostRttMs}ms"
            else -> "${probe.hostRttMs}ms (hop~${(probe.hostRttMs - probe.relayRttMs).coerceAtLeast(0L)}ms)"
        }
        val coFacts = buildString {
            if (probe.verdict == RelaySegmentVerdict.HOST_TUNNEL_DOWN &&
                probe.relayRttMs != null && probe.relayRttMs >= SLOW_SEGMENT_THRESHOLD_MS
            ) {
                append(" [+phone-relay-slow]")
            }
        }
        val methodLabel = trigger.callerSource?.takeIf { it.isNotBlank() }?.let { "${trigger.method}[$it]" } ?: trigger.method
        return "[-${ageSec}s] $methodLabel ${trigger.durationMs}ms $triggerStatus " +
            "inflight=${trigger.inFlightAtStart} | phone-relay=$relayLeg host=$hostStatus | " +
            "via-tunnel=$hostLeg$resets => ${probe.verdict.label}$coFacts: ${probe.verdict.explanation}"
    }

    private fun formatVerdictTally(probes: List<RelaySegmentProbeResult>): String =
        RelaySegmentVerdict.entries.joinToString(" ") { verdict ->
            val count = when (verdict) {
                RelaySegmentVerdict.HOST_TUNNEL_DOWN -> probes.count {
                    it.verdict == verdict || it.isHostTunnelUnavailable
                }
                RelaySegmentVerdict.PHONE_TO_RELAY_SLOW -> probes.count {
                    it.verdict == verdict ||
                        (!it.isProbeRejected && it.relayRttMs != null && it.relayRttMs >= SLOW_SEGMENT_THRESHOLD_MS)
                }
                else -> probes.count { it.verdict == verdict }
            }
            "${verdict.label}=$count"
        }

    private data class MethodStats(
        val method: String,
        val count: Int,
        val p50Ms: Long,
        val p95Ms: Long,
        val maxMs: Long,
        val slowCount: Int,
        val clientTimeoutCount: Int,
        val transportErrorCount: Int,
        val serverErrorCount: Int,
        val tunnelUnavailableCount: Int,
        val averageResponseBytes: Long,
    ) {
        val problemCount: Int
            get() = slowCount + clientTimeoutCount + transportErrorCount + serverErrorCount

        fun format(): String = buildString {
            append("$method n=$count p50=${p50Ms}ms p95=${p95Ms}ms max=${maxMs}ms")
            if (slowCount > 0) append(" slow=$slowCount")
            if (clientTimeoutCount > 0) append(" client-timeout=$clientTimeoutCount")
            if (transportErrorCount > 0) append(" transport=$transportErrorCount")
            if (serverErrorCount > 0) append(" http-error=$serverErrorCount")
            if (tunnelUnavailableCount > 0) append(" tunnel-unavailable=$tunnelUnavailableCount")
            append(" resp~${averageResponseBytes / BYTES_PER_KB}KB")
        }

        companion object {
            fun of(method: String, group: List<RelayRequestSample>): MethodStats {
                val sortedDurations = group.map { it.durationMs }.sorted()
                return MethodStats(
                    method = method,
                    count = group.size,
                    p50Ms = percentile(sortedDurations, 50),
                    p95Ms = percentile(sortedDurations, 95),
                    maxMs = sortedDurations.last(),
                    slowCount = group.count { it.durationMs >= SLOW_REQUEST_THRESHOLD_MS },
                    clientTimeoutCount = group.count { it.outcome == RelayRequestOutcome.CLIENT_TIMEOUT },
                    transportErrorCount = group.count { it.outcome == RelayRequestOutcome.TRANSPORT_ERROR },
                    serverErrorCount = group.count { it.outcome == RelayRequestOutcome.SERVER_ERROR },
                    tunnelUnavailableCount = group.count { it.isHostTunnelUnavailable },
                    averageResponseBytes = group.sumOf { it.responseBytes.toLong() } / group.size,
                )
            }
        }
    }

    public companion object {
        /** Process-wide trace that survives client rebuilds on reconnect or host switch. */
        public val shared: RelayNetworkTrace = RelayNetworkTrace()

        public const val SLOW_REQUEST_THRESHOLD_MS: Long = 1_000L
        public const val SLOW_SEGMENT_THRESHOLD_MS: Long = 1_000L
        public const val MIN_PROBE_SPACING_MS: Long = 10_000L
        public const val PROBE_STALE_AFTER_MS: Long = 30_000L
        public const val DEFAULT_MAX_SAMPLES: Int = 120
        public const val DEFAULT_MAX_PROBES: Int = 12
        private const val MAX_REPORTED_METHODS: Int = 8
        private val GATEWAY_FAULT_STATUSES: IntRange = 502..504
        private const val BYTES_PER_KB: Long = 1_024L
        private const val NEVER_PROBED: Long = Long.MIN_VALUE

        /**
         * A probe is worthwhile when the request was slow or failed in a way that could be a hop
         * problem. A fast, definite answer from the desktop (for example a `404` or `500`) is not.
         */
        public fun shouldProbe(sample: RelayRequestSample): Boolean = when (sample.outcome) {
            RelayRequestOutcome.CLIENT_TIMEOUT, RelayRequestOutcome.TRANSPORT_ERROR -> true
            RelayRequestOutcome.SERVER_ERROR ->
                sample.isHostTunnelUnavailable ||
                    sample.httpStatus in GATEWAY_FAULT_STATUSES ||
                    sample.durationMs >= SLOW_REQUEST_THRESHOLD_MS
            RelayRequestOutcome.OK -> sample.durationMs >= SLOW_REQUEST_THRESHOLD_MS
        }

        /**
         * Attributes a slow or failed request to one hop. Direct evidence from the tunnel round
         * trip outranks the relay's instance list, which can lag behind a reconnect.
         */
        public fun classify(
            relayRttMs: Long?,
            relayHostStatus: RelayInstanceStatus?,
            hostRttMs: Long?,
            isHostTunnelUnavailable: Boolean,
            isProbeRejected: Boolean = false,
        ): RelaySegmentVerdict = when {
            isProbeRejected -> RelaySegmentVerdict.INCONCLUSIVE
            isHostTunnelUnavailable -> RelaySegmentVerdict.HOST_TUNNEL_DOWN
            relayRttMs == null || relayRttMs >= SLOW_SEGMENT_THRESHOLD_MS ->
                RelaySegmentVerdict.PHONE_TO_RELAY_SLOW
            hostRttMs == null && relayHostStatus == RelayInstanceStatus.DISCONNECTED ->
                RelaySegmentVerdict.HOST_TUNNEL_DOWN
            hostRttMs == null || (hostRttMs - relayRttMs) >= SLOW_SEGMENT_THRESHOLD_MS ->
                RelaySegmentVerdict.HOST_TUNNEL_SLOW
            else -> RelaySegmentVerdict.REQUEST_HEAVY_OR_QUEUED
        }

        internal fun percentile(sortedAscending: List<Long>, percent: Int): Long {
            if (sortedAscending.isEmpty()) return 0L
            val rank = ((percent * sortedAscending.size) + 99) / 100
            return sortedAscending[(rank - 1).coerceIn(0, sortedAscending.lastIndex)]
        }
    }
}
