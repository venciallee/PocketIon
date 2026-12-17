package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max
import kotlin.math.min

/**
 * Per-host connection health state arbitrated from isolated evidence classes.
 * Device-level `NoNetwork` and account-level `AuthExpired` are tracked separately so
 * phone offline or expired credentials never falsely mark Desktop hosts offline.
 */
public enum class DeviceHealthState(public val label: String) {
    ONLINE("online"),
    IDLE("idle"),
    NOT_RESPONDING("not-responding"),
    RECONNECTING("reconnecting"),
    OFFLINE("offline"),
}

/**
 * Strictly separated evidence classes. Evidence from one class must never cross-contaminate
 * another class or another Desktop host.
 */
public enum class ConnectionEvidenceKind(public val label: String) {
    NETWORK_PATH("net-path"),
    RELAY_LIST("relay-list"),
    TARGET_BUSINESS_RPC("target-rpc"),
    TARGET_STREAM_FRAME("target-stream"),
    TARGET_SEND_ACK("target-ack"),
    DIRECT_CLOUD("direct-cloud"),
}

/**
 * Network quality profile for Mars-inspired in-memory smart heartbeat interval learning.
 * Keyed strictly by network class + cost/metered + anonymized host tag (never SSID/BSSID/IP).
 */
public enum class HeartbeatNetworkProfile(
    public val initSec: Int,
    public val minSec: Int,
    public val maxSec: Int,
) {
    GOOD_WIFI(initSec = 30, minSec = 15, maxSec = 180),
    NORMAL_WIFI(initSec = 30, minSec = 15, maxSec = 120),
    CELLULAR(initSec = 45, minSec = 25, maxSec = 180);

    public companion object {
        public fun fromLink(
            isExpensiveOrConstrained: Boolean,
            ewmaRttMs: Long? = null,
        ): HeartbeatNetworkProfile = when {
            isExpensiveOrConstrained -> CELLULAR
            ewmaRttMs != null && ewmaRttMs in 1L..500L -> GOOD_WIFI
            else -> NORMAL_WIFI
        }
    }
}

/** Foreground activity silence ceiling for target Desktop liveness verification. */
public enum class ActivitySilenceProfile(public val ceilingSec: Int) {
    ACTIVE_RUNNING_OR_WAITING(30),
    STATIC_READING(75),
    GENERAL_IDLE(150),
}

/** Verification strength for in-flight probe coalescing. Weak probes never satisfy strong callers. */
public enum class ProbeStrength(public val label: String) {
    WEAK_LIST("weak-list"),
    STRONG_E2E("strong-e2e"),
}

/** Provenance of the most recent heartbeat scheduling action for diagnostics. */
public enum class ProbeSource(public val label: String) {
    ACTIVE("active"),
    PASSIVE("passive"),
    SKIPPED("skipped"),
    COALESCED("coalesced"),
    ANOMALY("anomaly"),
}

/** Ordered post-reconnect recovery stages. */
public enum class RecoveryPriorityStage(public val order: Int, public val label: String) {
    TARGET_AND_PENDING_APPROVALS(1, "target-and-approvals"),
    ACTIVE_CHAT(2, "active-chat"),
    SUMMARIES(3, "summaries"),
    PEER_HOSTS(4, "peer-hosts"),
    BACKGROUND_PRELOADS(5, "background-preloads"),
}

public enum class HeartbeatDecisionKind(public val label: String) {
    SKIP_PASSIVE_FRESH("skip-passive-fresh"),
    PROBE_TARGET_E2E("probe-target-e2e"),
    PROBE_RELAY_LIST_ONLY("probe-relay-list"),
    VERIFY_ACTIVE_SESSION_STALL("verify-session-stall"),
    WAIT_OFFLINE_BACKOFF("wait-offline-backoff"),
    PAUSED_SUSPENDED("paused-suspended"),
    PAUSED_NO_NETWORK("paused-no-network"),
    PAUSED_AUTH_EXPIRED("paused-auth-expired"),
}

/** Single-source-of-truth scheduling decision consumed by Android KMP and iOS Swift schedulers. */
public data class SmartHeartbeatDecision(
    public val kind: HeartbeatDecisionKind,
    public val nextDelayMs: Long,
    public val learnedIntervalSec: Int,
    public val effectiveIntervalSec: Int,
    public val triggerReason: String,
    public val probeSource: ProbeSource,
    public val generation: Long,
    public val shouldRefreshRelayList: Boolean = false,
    public val shouldProbeTargetLiveness: Boolean = false,
    public val shouldVerifySessionSync: Boolean = false,
    public val requiredIdleWindowMs: Long = 0L,
    public val elapsedSinceLastRealEvidenceMs: Long = 0L,
)

/** In-memory only learning bucket key. Never contains SSID, BSSID, IP, or user identity. */
public data class HeartbeatLearningBucketKey(
    public val profile: HeartbeatNetworkProfile,
    public val isMeteredOrConstrained: Boolean,
    public val hostTag: String,
)

public data class HeartbeatLearningBucketState(
    public val learnedIntervalSec: Int,
    public val lastStableIntervalSec: Int,
    public val consecutiveValidIdleSuccesses: Int = 0,
    public val consecutiveValidIdleFailures: Int = 0,
    public val totalLearningSuccesses: Int = 0,
    public val totalLearningFailures: Int = 0,
)

public data class HostArbitrationSnapshot(
    public val hostTag: String,
    public val healthState: DeviceHealthState = DeviceHealthState.ONLINE,
    public val evidenceSeq: Long = 0L,
    public val lastRealTargetSuccessMs: Long = 0L,
    public val lastRealEvidenceKind: ConnectionEvidenceKind? = null,
    public val lastValidFrameAtMs: Long = 0L,
    public val lastRelayListReportedReachable: Boolean? = null,
    public val lastRelayListObservedAtMs: Long = 0L,
    public val lastAnomalyAtMs: Long = 0L,
    public val lastAnomalyAtEvidenceSeq: Long = -1L,
    public val retryAfterUntilMs: Long = 0L,
    public val consecutiveTransientE2eFailures: Int = 0,
    public val confirmedOfflineAtMs: Long = 0L,
    public val offlineBackoffAttempt: Int = 0,
    public val lastPoolResetReason: String? = null,
    public val lastPoolResetScope: String? = null,
    public val lastProbeSource: ProbeSource = ProbeSource.PASSIVE,
    public val lastTriggerReason: String = "init",
    public val lastEffectiveIntervalSec: Int = HeartbeatNetworkProfile.NORMAL_WIFI.initSec,
    public val lastLearnedIntervalSec: Int = HeartbeatNetworkProfile.NORMAL_WIFI.initSec,
    public val healthReason: String = "init",
    public val realProbeAttemptCount: Int = 0,
    public val coalescedProbeCount: Int = 0,
    public val skippedPassiveCount: Int = 0,
    public val staleRejectedCount: Int = 0,
    public val cacheHitCount: Int = 0,
    public val circuitBreakerOpenUntilMs: Long = 0L,
    public val halfOpenProbeInFlight: Boolean = false,
)

/**
 * Single monotonic total deadline budget shared across all retries, backoff delays, page shrinks,
 * and fallbacks of one logical user or recovery operation.
 */
public data class MonotonicOperationDeadline(
    public val operationId: String,
    public val startedAtMs: Long,
    public val totalBudgetMs: Long,
) {
    public val deadlineAtMs: Long
        get() = startedAtMs + totalBudgetMs.coerceAtLeast(0L)

    public fun elapsedMs(nowMs: Long = currentTimeMillis()): Long =
        (nowMs - startedAtMs).coerceAtLeast(0L)

    public fun remainingMs(nowMs: Long = currentTimeMillis()): Long =
        (deadlineAtMs - nowMs).coerceAtLeast(0L)

    public fun isExpired(nowMs: Long = currentTimeMillis()): Boolean =
        remainingMs(nowMs) <= 0L

    /**
     * Clamps [requestedTimeoutMs] to the remaining budget of this operation, returning `null`
     * when less than [minRequiredMs] remains so callers stop cleanly instead of resetting the timer.
     */
    public fun clampTimeoutMs(
        requestedTimeoutMs: Long,
        minRequiredMs: Long = 250L,
        nowMs: Long = currentTimeMillis(),
    ): Long? {
        val rem = remainingMs(nowMs)
        if (rem < minRequiredMs) return null
        return min(requestedTimeoutMs.coerceAtLeast(minRequiredMs), rem)
    }

    public companion object {
        public const val FOREGROUND_VERIFY_BUDGET_MS: Long = 4_500L
        public const val ACTIVE_RECOVERY_BUDGET_MS: Long = 7_500L
        public const val BOUNDED_HISTORY_PAGE_BUDGET_MS: Long = 9_500L
    }
}

/** Result of a coalesced probe call distinguishing real network attempts from joined waiters. */
public data class CoalescedProbeOutcome<T>(
    public val value: T,
    public val joinedExisting: Boolean,
    public val attemptId: Long,
)

/**
 * Unified 4-evidence connection state arbiter + generation isolation + Mars-inspired 3-clock
 * SmartHeartbeat engine.
 *
 * Thread-safe on JVM, Android, and iOS/Darwin via atomic [MutableStateFlow] state updates.
 * Accepts an injectable monotonic [clockMs] provider for deterministic virtual-clock testing.
 */
public class SmartHeartbeatCoordinator(
    private val clockMs: () -> Long = { currentTimeMillis() },
    private val adaptiveEnabledProvider: () -> Boolean = { ConnectionPowerPolicy.enableAdaptiveHeartbeat },
    probeScope: CoroutineScope? = null,
) {
    private data class InternalState(
        val generation: Long = 1L,
        val lastGenerationReason: String = "init",
        val isDeviceNetworkReachable: Boolean = true,
        val isAuthExpired: Boolean = false,
        val isSuspended: Boolean = false,
        val lastResumedAtMs: Long = 0L,
        val isHostPickerOpen: Boolean = false,
        val lastRelayListSuccessMs: Long = 0L,
        val relayControlRetryAfterUntilMs: Long = 0L,
        val directCloudHealthy: Boolean = false,
        val lastDirectCloudSuccessMs: Long = 0L,
        val directCloudRetryAfterUntilMs: Long = 0L,
        val hostsById: Map<String, HostArbitrationSnapshot> = emptyMap(),
        val learningBuckets: Map<HeartbeatLearningBucketKey, HeartbeatLearningBucketState> = emptyMap(),
        val activeChatProgressMsByCid: Map<String, Long> = emptyMap(),
        val lastSummaryProgressMs: Long = 0L,
        val lastProbeSource: ProbeSource = ProbeSource.PASSIVE,
        val lastTriggerReason: String = "init",
        val lastEffectiveIntervalSec: Int = HeartbeatNetworkProfile.NORMAL_WIFI.initSec,
        val lastLearnedIntervalSec: Int = HeartbeatNetworkProfile.NORMAL_WIFI.initSec,
        val coalescedProbeCount: Int = 0,
        val skippedPassiveCount: Int = 0,
        val staleRejectedCount: Int = 0,
        val lastPoolResetReason: String = "none",
        val lastPoolResetScope: String = "none",
    )

    private val state = MutableStateFlow(InternalState())
    private val coalescerScope = probeScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val coalescerMutex = Mutex()
    private val inFlightProbes = linkedMapOf<ProbeCoalesceKey, InFlightProbeEntry<*>>()

    private data class ProbeCoalesceKey(
        val hostId: String,
        val generation: Long,
        val strength: ProbeStrength,
        val allowCrossHostFallback: Boolean = false,
        val preserveLiveCacheOnOffline: Boolean = false,
        val accountContextHash: String = "",
        val channel: String = "",
    )

    private class InFlightProbeEntry<T>(
        val attemptId: Long,
        val deferred: CompletableDeferred<T>,
        var activeWaiters: Int = 0,
        var job: Job? = null,
    )

    private var nextProbeAttemptId: Long = 0L

    public val currentGeneration: Long
        get() = state.value.generation

    public val isDeviceNetworkReachable: Boolean
        get() = state.value.isDeviceNetworkReachable

    public val isAuthExpired: Boolean
        get() = state.value.isAuthExpired

    public val isSuspended: Boolean
        get() = state.value.isSuspended

    public val isHostPickerOpen: Boolean
        get() = state.value.isHostPickerOpen

    public val coalescedProbeCount: Int
        get() = state.value.coalescedProbeCount

    public val skippedPassiveCount: Int
        get() = state.value.skippedPassiveCount

    public val staleRejectedCount: Int
        get() = state.value.staleRejectedCount

    /**
     * Advances the connection generation on account switch, channel/host switch, network handoff,
     * reconnect, or full pool reset so in-flight probes from an older generation can never
     * overwrite newer state.
     */
    public fun advanceGeneration(reason: String, clearAuthExpired: Boolean = false): Long {
        var nextGen = 1L
        state.update { prev ->
            nextGen = prev.generation + 1L
            prev.copy(
                generation = nextGen,
                lastGenerationReason = reason,
                isAuthExpired = if (clearAuthExpired) false else prev.isAuthExpired,
            )
        }
        return nextGen
    }

    public fun setHostPickerOpen(isOpen: Boolean) {
        state.update { it.copy(isHostPickerOpen = isOpen) }
    }

    public fun setSuspended(suspended: Boolean, nowMs: Long = clockMs()) {
        state.update { prev ->
            if (suspended) {
                prev.copy(isSuspended = true, lastTriggerReason = "suspended")
            } else {
                prev.copy(
                    isSuspended = false,
                    lastResumedAtMs = nowMs,
                    lastTriggerReason = "foreground-resume",
                )
            }
        }
    }

    public fun setAuthExpired(expired: Boolean) {
        state.update { it.copy(isAuthExpired = expired) }
    }

    // -------------------------------------------------------------------------
    // 4 Strictly Separated Evidence Classes
    // -------------------------------------------------------------------------

    /** Evidence Class 1: Device OS network path only (never proves Google or Desktop). */
    public fun recordNetworkPath(
        isReachable: Boolean,
        interfaceChanged: Boolean = false,
        nowMs: Long = clockMs(),
    ): Long {
        var gen = state.value.generation
        state.update { prev ->
            val shouldAdvance = interfaceChanged || (isReachable && !prev.isDeviceNetworkReachable)
            gen = if (shouldAdvance) prev.generation + 1L else prev.generation
            // Keep per-host health states intact on phone NoNetwork instead of misattributing Desktop offline.
            prev.copy(
                generation = gen,
                lastGenerationReason = if (shouldAdvance) "network-handoff" else prev.lastGenerationReason,
                isDeviceNetworkReachable = isReachable,
                lastResumedAtMs = if (shouldAdvance) nowMs else prev.lastResumedAtMs,
            )
        }
        return gen
    }

    /**
     * Evidence Class 2: Valid Relay `ListInstances` control-plane result.
     * Updates Relay topology freshness and registry status ONLY — never updates target Desktop
     * E2E proof (`lastRealTargetSuccessMs`), never clears per-host `Retry-After`, and never clears
     * a `NOT_RESPONDING` host without real target E2E proof.
     */
    public fun recordRelayListEvidence(
        generation: Long = currentGeneration,
        reachableHostIds: Set<String> = emptySet(),
        unreachableHostIds: Set<String> = emptySet(),
        nowMs: Long = clockMs(),
    ): Boolean {
        var accepted = false
        state.update { prev ->
            if (generation != prev.generation) {
                return@update prev.copy(staleRejectedCount = prev.staleRejectedCount + 1)
            }
            accepted = true
            val updatedHosts = prev.hostsById.toMutableMap()
            for (rawId in reachableHostIds) {
                val id = normalizeHostId(rawId) ?: continue
                val existing = updatedHosts[id] ?: newHostEntry(id)
                updatedHosts[id] = existing.copy(
                    lastRelayListReportedReachable = true,
                    lastRelayListObservedAtMs = nowMs,
                )
            }
            for (rawId in unreachableHostIds) {
                val id = normalizeHostId(rawId) ?: continue
                val existing = updatedHosts[id] ?: newHostEntry(id)
                updatedHosts[id] = existing.copy(
                    lastRelayListReportedReachable = false,
                    lastRelayListObservedAtMs = nowMs,
                )
            }
            prev.copy(
                lastRelayListSuccessMs = nowMs,
                hostsById = updatedHosts,
            )
        }
        return accepted
    }

    /**
     * Evidence Class 3: Real target-attributed business RPC, valid summary/detail stream frame,
     * or explicit send ACK from [hostId].
     *
     * Strictly rejects cache hits, stream-headers-only responses, wrong generation, and non-target
     * evidence kinds. Updates ONLY [hostId] — never touches peer hosts, Direct Cloud, or any
     * server-mandated `Retry-After` cooldown.
     */
    public fun recordTargetBusinessEvidence(
        hostId: String,
        generation: Long = currentGeneration,
        kind: ConnectionEvidenceKind = ConnectionEvidenceKind.TARGET_BUSINESS_RPC,
        isCacheHit: Boolean = false,
        isHeadersOnly: Boolean = false,
        nowMs: Long = clockMs(),
    ): Long? {
        if (isCacheHit || isHeadersOnly) return null
        if (kind != ConnectionEvidenceKind.TARGET_BUSINESS_RPC &&
            kind != ConnectionEvidenceKind.TARGET_STREAM_FRAME &&
            kind != ConnectionEvidenceKind.TARGET_SEND_ACK
        ) {
            return null
        }
        val cleanId = normalizeHostId(hostId) ?: return null
        var nextSeq: Long? = null
        state.update { prev ->
            if (generation != prev.generation) {
                return@update prev.copy(staleRejectedCount = prev.staleRejectedCount + 1)
            }
            val existing = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
            val seq = existing.evidenceSeq + 1L
            nextSeq = seq
            val updated = existing.copy(
                healthState = DeviceHealthState.ONLINE,
                evidenceSeq = seq,
                lastRealTargetSuccessMs = nowMs,
                lastRealEvidenceKind = kind,
                lastValidFrameAtMs = if (kind == ConnectionEvidenceKind.TARGET_STREAM_FRAME) nowMs else existing.lastValidFrameAtMs,
                consecutiveTransientE2eFailures = 0,
                offlineBackoffAttempt = 0,
                circuitBreakerOpenUntilMs = 0L,
                halfOpenProbeInFlight = false,
                healthReason = "verified-${kind.label}",
            )
            prev.copy(
                hostsById = prev.hostsById + (cleanId to updated),
            )
        }
        return nextSeq
    }

    /**
     * Evidence Class 4: Direct OnePlatform Cloud service result.
     * Isolated strictly to Direct Cloud — never recovers, marks healthy, or clears `Retry-After`
     * on any local Desktop host.
     */
    public fun recordDirectCloudEvidence(
        generation: Long = currentGeneration,
        success: Boolean,
        retryAfterMs: Long? = null,
        nowMs: Long = clockMs(),
    ): Boolean {
        var accepted = false
        state.update { prev ->
            if (generation != prev.generation) {
                return@update prev.copy(staleRejectedCount = prev.staleRejectedCount + 1)
            }
            accepted = true
            val nextRetryAfter = if (retryAfterMs != null && retryAfterMs > 0L) {
                max(prev.directCloudRetryAfterUntilMs, nowMs + retryAfterMs)
            } else {
                prev.directCloudRetryAfterUntilMs
            }
            prev.copy(
                directCloudHealthy = success,
                lastDirectCloudSuccessMs = if (success) nowMs else prev.lastDirectCloudSuccessMs,
                directCloudRetryAfterUntilMs = nextRetryAfter,
            )
        }
        return accepted
    }

    /** Records an isolated `Retry-After` deadline for a specific host or the Relay control plane. */
    public fun recordRetryAfter(
        hostId: String? = null,
        retryAfterMs: Long,
        isDirectCloud: Boolean = false,
        nowMs: Long = clockMs(),
    ) {
        if (retryAfterMs <= 0L) return
        val deadline = nowMs + retryAfterMs
        state.update { prev ->
            when {
                isDirectCloud -> prev.copy(
                    directCloudRetryAfterUntilMs = max(prev.directCloudRetryAfterUntilMs, deadline),
                )
                !hostId.isNullOrBlank() -> {
                    val cleanId = normalizeHostId(hostId) ?: return@update prev
                    val existing = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
                    prev.copy(
                        hostsById = prev.hostsById + (cleanId to existing.copy(
                            retryAfterUntilMs = max(existing.retryAfterUntilMs, deadline),
                        )),
                    )
                }
                else -> prev.copy(
                    relayControlRetryAfterUntilMs = max(prev.relayControlRetryAfterUntilMs, deadline),
                )
            }
        }
    }

    public fun retryAfterUntilMs(hostId: String? = null, isDirectCloud: Boolean = false): Long {
        val snap = state.value
        return when {
            isDirectCloud -> snap.directCloudRetryAfterUntilMs
            !hostId.isNullOrBlank() -> snap.hostsById[normalizeHostId(hostId)]?.retryAfterUntilMs ?: 0L
            else -> snap.relayControlRetryAfterUntilMs
        }
    }

    /**
     * Records a target failure with strict generation & sequence guarding:
     * - Rejects stale failures (`generation != currentGeneration` or `startedAtSeq < currentSeq`)
     *   so an older probe timing out after a newer business success can NEVER downgrade a healthy
     *   host or trigger a healthy pool reset.
     * - Auth errors set `isAuthExpired` without marking Desktop `OFFLINE`.
     * - Bulk history / preload / 429 failures never falsely flip host `OFFLINE`.
     * - Strong anomalies (`INSTANCE_NOT_REGISTERED` / `TUNNEL_UNAVAILABLE`) record `lastAnomalyAtMs`
     *   to bypass the 120s fresh-evidence reuse window; first transient failure enters `NOT_RESPONDING`,
     *   and 2 independent E2E failures enter `OFFLINE`.
     */
    public fun recordTargetFailure(
        hostId: String,
        generation: Long = currentGeneration,
        startedAtSeq: Long = currentEvidenceSeq(hostId),
        isStrongAnomaly: Boolean = false,
        isConfirmedUnregistered: Boolean = false,
        isBulkOrPreload: Boolean = false,
        isAuthError: Boolean = false,
        isRateLimit429: Boolean = false,
        retryAfterMs: Long? = null,
        nowMs: Long = clockMs(),
    ): DeviceHealthState {
        val cleanId = normalizeHostId(hostId) ?: return DeviceHealthState.ONLINE
        var resultingState = DeviceHealthState.ONLINE
        state.update { prev ->
            val existing = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
            resultingState = existing.healthState
            if (generation != prev.generation || startedAtSeq < existing.evidenceSeq) {
                val rejectedHost = existing.copy(
                    staleRejectedCount = existing.staleRejectedCount + 1,
                )
                return@update prev.copy(
                    hostsById = prev.hostsById + (cleanId to rejectedHost),
                    staleRejectedCount = prev.staleRejectedCount + 1,
                )
            }
            if (isAuthError) {
                return@update prev.copy(isAuthExpired = true)
            }
            val nextRetryAfter = if (retryAfterMs != null && retryAfterMs > 0L) {
                max(existing.retryAfterUntilMs, nowMs + retryAfterMs)
            } else {
                existing.retryAfterUntilMs
            }
            if (isBulkOrPreload || isRateLimit429) {
                val updated = existing.copy(
                    retryAfterUntilMs = nextRetryAfter,
                    healthReason = if (isRateLimit429) "rate-limited-429" else existing.healthReason,
                )
                resultingState = updated.healthState
                return@update prev.copy(hostsById = prev.hostsById + (cleanId to updated))
            }

            val nextAnomalyMs = if (isStrongAnomaly || isConfirmedUnregistered) nowMs else existing.lastAnomalyAtMs
            val nextAnomalySeq = if (isStrongAnomaly || isConfirmedUnregistered) existing.evidenceSeq else existing.lastAnomalyAtEvidenceSeq
            val updated = when {
                isConfirmedUnregistered -> {
                    val nextAttempt = (existing.offlineBackoffAttempt + 1)
                        .coerceAtMost(ConnectionPowerPolicy.offlineBackoffScheduleSeconds.size)
                    val breakerDelayMs = (ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(nextAttempt - 1, isLowPowerMode = false) * 1_000.0)
                        .toLong()
                        .coerceAtLeast(2_000L)
                    existing.copy(
                        healthState = DeviceHealthState.OFFLINE,
                        lastAnomalyAtMs = nextAnomalyMs,
                        lastAnomalyAtEvidenceSeq = nextAnomalySeq,
                        retryAfterUntilMs = nextRetryAfter,
                        confirmedOfflineAtMs = nowMs,
                        consecutiveTransientE2eFailures = max(existing.consecutiveTransientE2eFailures + 1, 2),
                        circuitBreakerOpenUntilMs = max(existing.circuitBreakerOpenUntilMs, nowMs + breakerDelayMs),
                        halfOpenProbeInFlight = false,
                        healthReason = "confirmed-unregistered",
                    )
                }
                isStrongAnomaly -> {
                    val strikes = existing.consecutiveTransientE2eFailures + 1
                    val nextHealth = if (existing.healthState == DeviceHealthState.OFFLINE || strikes >= 2) {
                        DeviceHealthState.OFFLINE
                    } else {
                        DeviceHealthState.NOT_RESPONDING
                    }
                    val breakerOpenUntil = if (nextHealth == DeviceHealthState.OFFLINE) {
                        val breakerDelayMs = (ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(existing.offlineBackoffAttempt, isLowPowerMode = false) * 1_000.0)
                            .toLong()
                            .coerceAtLeast(2_000L)
                        max(existing.circuitBreakerOpenUntilMs, nowMs + breakerDelayMs)
                    } else {
                        existing.circuitBreakerOpenUntilMs
                    }
                    existing.copy(
                        healthState = nextHealth,
                        lastAnomalyAtMs = nextAnomalyMs,
                        lastAnomalyAtEvidenceSeq = nextAnomalySeq,
                        retryAfterUntilMs = nextRetryAfter,
                        consecutiveTransientE2eFailures = strikes,
                        confirmedOfflineAtMs = if (nextHealth == DeviceHealthState.OFFLINE) nowMs else existing.confirmedOfflineAtMs,
                        circuitBreakerOpenUntilMs = breakerOpenUntil,
                        halfOpenProbeInFlight = false,
                        healthReason = if (nextHealth == DeviceHealthState.OFFLINE) "anomaly-offline" else "anomaly-pending-confirm",
                    )
                }
                else -> {
                    val strikes = existing.consecutiveTransientE2eFailures + 1
                    val nextHealth = if (strikes >= 2) {
                        DeviceHealthState.OFFLINE
                    } else {
                        DeviceHealthState.NOT_RESPONDING
                    }
                    val breakerOpenUntil = if (nextHealth == DeviceHealthState.OFFLINE) {
                        val breakerDelayMs = (ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(existing.offlineBackoffAttempt, isLowPowerMode = false) * 1_000.0)
                            .toLong()
                            .coerceAtLeast(2_000L)
                        max(existing.circuitBreakerOpenUntilMs, nowMs + breakerDelayMs)
                    } else {
                        existing.circuitBreakerOpenUntilMs
                    }
                    existing.copy(
                        healthState = nextHealth,
                        retryAfterUntilMs = nextRetryAfter,
                        consecutiveTransientE2eFailures = strikes,
                        confirmedOfflineAtMs = if (nextHealth == DeviceHealthState.OFFLINE) nowMs else existing.confirmedOfflineAtMs,
                        circuitBreakerOpenUntilMs = breakerOpenUntil,
                        halfOpenProbeInFlight = false,
                        healthReason = if (nextHealth == DeviceHealthState.OFFLINE) "e2e-strikes-$strikes" else "timeout-pending-confirm",
                    )
                }
            }
            resultingState = updated.healthState
            prev.copy(hostsById = prev.hostsById + (cleanId to updated))
        }
        return resultingState
    }

    /** Returns `true` when [startedAtGen]/[startedAtSeq] is still current (not superseded by newer evidence). */
    public fun isEvidenceFailureCurrent(
        hostId: String,
        startedAtGen: Long,
        startedAtSeq: Long,
    ): Boolean {
        val snap = state.value
        if (startedAtGen != snap.generation) return false
        val cleanId = normalizeHostId(hostId) ?: return true
        val currentSeq = snap.hostsById[cleanId]?.evidenceSeq ?: 0L
        return startedAtSeq >= currentSeq
    }

    public fun currentEvidenceSeq(hostId: String): Long {
        val cleanId = normalizeHostId(hostId) ?: return 0L
        return state.value.hostsById[cleanId]?.evidenceSeq ?: 0L
    }

    public fun hostSnapshot(hostId: String): HostArbitrationSnapshot {
        val cleanId = normalizeHostId(hostId) ?: return newHostEntry("default")
        return state.value.hostsById[cleanId] ?: newHostEntry(cleanId)
    }

    /**
     * Strong anomalies (`INSTANCE_NOT_REGISTERED` / `TUNNEL_UNAVAILABLE`) or `NOT_RESPONDING` /
     * `OFFLINE` states bypass the 120s fresh-evidence reuse window so active probes verify target
     * liveness immediately instead of trusting stale cache.
     */
    public fun shouldBypassFreshEvidenceReuse(hostId: String): Boolean {
        val snap = hostSnapshot(hostId)
        if (snap.healthState == DeviceHealthState.NOT_RESPONDING ||
            snap.healthState == DeviceHealthState.OFFLINE ||
            snap.healthState == DeviceHealthState.RECONNECTING
        ) {
            return true
        }
        if (snap.lastAnomalyAtEvidenceSeq >= 0L && snap.lastAnomalyAtEvidenceSeq >= snap.evidenceSeq) {
            return true
        }
        return snap.lastAnomalyAtMs > 0L && snap.lastAnomalyAtMs > snap.lastRealTargetSuccessMs
    }

    /** Returns `true` when per-host circuit breaker is actively open (only pauses non-essential work for [hostId]). */
    public fun isCircuitBreakerOpen(hostId: String, nowMs: Long = clockMs()): Boolean {
        val snap = hostSnapshot(hostId)
        return snap.circuitBreakerOpenUntilMs > nowMs
    }

    /**
     * Acquires the single half-open verification probe slot for [hostId] when its circuit breaker
     * cooldown has elapsed. Returns `false` if another half-open verification is already in flight
     * or the breaker cooldown has not yet expired.
     */
    public fun tryAcquireHalfOpenProbe(hostId: String, nowMs: Long = clockMs()): Boolean {
        val cleanId = normalizeHostId(hostId) ?: return true
        var acquired = false
        state.update { prev ->
            val existing = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
            if (existing.circuitBreakerOpenUntilMs > nowMs || existing.halfOpenProbeInFlight) {
                acquired = false
                return@update prev
            }
            acquired = true
            prev.copy(
                hostsById = prev.hostsById + (cleanId to existing.copy(
                    halfOpenProbeInFlight = true,
                    healthState = if (existing.healthState == DeviceHealthState.OFFLINE) {
                        DeviceHealthState.RECONNECTING
                    } else {
                        existing.healthState
                    },
                    healthReason = "half-open-probe",
                )),
            )
        }
        return acquired
    }

    public fun releaseHalfOpenProbe(hostId: String, succeeded: Boolean, nowMs: Long = clockMs()) {
        val cleanId = normalizeHostId(hostId) ?: return
        state.update { prev ->
            val existing = prev.hostsById[cleanId] ?: return@update prev
            val updated = if (succeeded) {
                existing.copy(
                    halfOpenProbeInFlight = false,
                    circuitBreakerOpenUntilMs = 0L,
                )
            } else {
                val backoffMs = (ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(existing.offlineBackoffAttempt, isLowPowerMode = false) * 1_000.0)
                    .toLong()
                    .coerceAtLeast(2_000L)
                existing.copy(
                    halfOpenProbeInFlight = false,
                    circuitBreakerOpenUntilMs = max(existing.circuitBreakerOpenUntilMs, nowMs + backoffMs),
                )
            }
            prev.copy(hostsById = prev.hostsById + (cleanId to updated))
        }
    }

    public fun recordCacheHit(hostId: String) {
        val cleanId = normalizeHostId(hostId) ?: return
        state.update { prev ->
            val existing = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
            prev.copy(
                hostsById = prev.hostsById + (cleanId to existing.copy(
                    cacheHitCount = existing.cacheHitCount + 1,
                )),
            )
        }
    }

    public fun recordPoolReset(reason: String, includeUnary: Boolean, includeStreaming: Boolean, hostId: String? = null) {
        val scope = when {
            includeUnary && includeStreaming -> "all"
            includeStreaming -> "stream"
            includeUnary -> "unary"
            else -> "none"
        }
        state.update { prev ->
            val updatedHosts = if (!hostId.isNullOrBlank()) {
                val cleanId = normalizeHostId(hostId)
                if (cleanId != null) {
                    val existing = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
                    prev.hostsById + (cleanId to existing.copy(
                        lastPoolResetReason = reason,
                        lastPoolResetScope = scope,
                    ))
                } else {
                    prev.hostsById
                }
            } else {
                prev.hostsById
            }
            prev.copy(
                hostsById = updatedHosts,
                lastPoolResetReason = reason,
                lastPoolResetScope = scope,
            )
        }
    }

    // -------------------------------------------------------------------------
    // Clock 3: Independent Session Sync Watchdog Progress
    // -------------------------------------------------------------------------

    public fun recordSummaryProgress(nowMs: Long = clockMs()) {
        state.update { it.copy(lastSummaryProgressMs = nowMs) }
    }

    public fun recordActiveChatProgress(cascadeId: String, nowMs: Long = clockMs()) {
        val cleanCid = cascadeId.trim()
        if (cleanCid.isEmpty()) return
        state.update { prev ->
            prev.copy(activeChatProgressMsByCid = prev.activeChatProgressMsByCid + (cleanCid to nowMs))
        }
    }

    // -------------------------------------------------------------------------
    // In-Flight Probe Coalescing (per host + generation + verificationStrength)
    // -------------------------------------------------------------------------

    /**
     * Coalesces concurrent probes sharing compatible verification semantics:
     * `(hostId, generation, strength, allowCrossHostFallback, preserveLiveCacheOnOffline, accountContextHash, channel)`.
     * - Weak probes (`WEAK_LIST`) NEVER satisfy strong callers (`STRONG_E2E`).
     * - Incompatible fallback/cache-preservation/account/channel contexts NEVER share results.
     * - Cancelling one waiter never cancels the shared in-flight probe needed by peer waiters;
     *   only when the last waiter leaves (`activeWaiters == 0`) is an orphaned job cancelled.
     * - [onLeaderFailure] runs AT MOST ONCE per underlying failed network attempt (never once per waiter).
     */
    public suspend fun <T> coalesceProbe(
        hostId: String,
        strength: ProbeStrength,
        generation: Long = currentGeneration,
        allowCrossHostFallback: Boolean = false,
        preserveLiveCacheOnOffline: Boolean = false,
        accountContextHash: String = "",
        channel: String = "",
        onLeaderFailure: ((Throwable) -> Unit)? = null,
        block: suspend () -> T,
    ): T = coalesceProbeDetailed(
        hostId = hostId,
        strength = strength,
        generation = generation,
        allowCrossHostFallback = allowCrossHostFallback,
        preserveLiveCacheOnOffline = preserveLiveCacheOnOffline,
        accountContextHash = accountContextHash,
        channel = channel,
        onLeaderFailure = onLeaderFailure,
        block = block,
    ).value

    public suspend fun <T> coalesceProbeDetailed(
        hostId: String,
        strength: ProbeStrength,
        generation: Long = currentGeneration,
        allowCrossHostFallback: Boolean = false,
        preserveLiveCacheOnOffline: Boolean = false,
        accountContextHash: String = "",
        channel: String = "",
        onLeaderFailure: ((Throwable) -> Unit)? = null,
        block: suspend () -> T,
    ): CoalescedProbeOutcome<T> {
        val cleanId = normalizeHostId(hostId) ?: "default"
        val key = ProbeCoalesceKey(
            hostId = cleanId,
            generation = generation,
            strength = strength,
            allowCrossHostFallback = allowCrossHostFallback,
            preserveLiveCacheOnOffline = preserveLiveCacheOnOffline,
            accountContextHash = accountContextHash,
            channel = channel,
        )
        var joinedExisting = false
        val entry: InFlightProbeEntry<T> = coalescerMutex.withLock {
            @Suppress("UNCHECKED_CAST")
            val existing = inFlightProbes[key] as? InFlightProbeEntry<T>
            if (existing != null && !existing.deferred.isCompleted) {
                existing.activeWaiters += 1
                joinedExisting = true
                existing
            } else {
                nextProbeAttemptId += 1L
                val attemptId = nextProbeAttemptId
                val created = InFlightProbeEntry<T>(
                    attemptId = attemptId,
                    deferred = CompletableDeferred(),
                    activeWaiters = 1,
                )
                inFlightProbes[key] = created
                created.job = coalescerScope.launch {
                    try {
                        val result = block()
                        created.deferred.complete(result)
                    } catch (e: CancellationException) {
                        created.deferred.completeExceptionally(e)
                    } catch (e: Throwable) {
                        runCatching { onLeaderFailure?.invoke(e) }
                        created.deferred.completeExceptionally(e)
                    } finally {
                        coalescerMutex.withLock {
                            if (inFlightProbes[key] === created) {
                                inFlightProbes.remove(key)
                            }
                        }
                    }
                }
                created
            }
        }
        if (joinedExisting) {
            state.update { prev ->
                val existingHost = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
                prev.copy(
                    hostsById = prev.hostsById + (cleanId to existingHost.copy(
                        coalescedProbeCount = existingHost.coalescedProbeCount + 1,
                        lastProbeSource = ProbeSource.COALESCED,
                    )),
                    coalescedProbeCount = prev.coalescedProbeCount + 1,
                    lastProbeSource = ProbeSource.COALESCED,
                )
            }
        } else {
            state.update { prev ->
                val existingHost = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
                prev.copy(
                    hostsById = prev.hostsById + (cleanId to existingHost.copy(
                        realProbeAttemptCount = existingHost.realProbeAttemptCount + 1,
                    )),
                )
            }
        }
        val value = try {
            entry.deferred.await()
        } finally {
            coalescerMutex.withLock {
                entry.activeWaiters = (entry.activeWaiters - 1).coerceAtLeast(0)
                if (entry.activeWaiters == 0 && !entry.deferred.isCompleted) {
                    entry.job?.cancel()
                    if (inFlightProbes[key] === entry) {
                        inFlightProbes.remove(key)
                    }
                }
            }
        }
        return CoalescedProbeOutcome(
            value = value,
            joinedExisting = joinedExisting,
            attemptId = entry.attemptId,
        )
    }

    // -------------------------------------------------------------------------
    // Mars-Inspired SmartHeartbeat Interval Learning & 3-Clock Scheduling
    // -------------------------------------------------------------------------

    public fun learningBucketKey(
        hostId: String,
        profile: HeartbeatNetworkProfile,
        isMeteredOrConstrained: Boolean,
    ): HeartbeatLearningBucketKey = HeartbeatLearningBucketKey(
        profile = profile,
        isMeteredOrConstrained = isMeteredOrConstrained,
        hostTag = anonymizeHostTag(hostId),
    )

    public fun learningBucket(key: HeartbeatLearningBucketKey): HeartbeatLearningBucketState =
        state.value.learningBuckets[key] ?: HeartbeatLearningBucketState(
            learnedIntervalSec = key.profile.initSec,
            lastStableIntervalSec = key.profile.initSec,
        )

    /**
     * Updates self-learning interval from an active idle probe outcome:
     * - Stopped immediately while host is confirmed `OFFLINE`.
     * - Ignores heavy history fetches, preloads, cancellations, auth errors, and 429 rate limits.
     * - Success counts ONLY when the probe ran after surviving a full idle window
     *   (`elapsedSinceLastRealEvidenceMs >= requiredIdleWindowMs`), preventing passive traffic
     *   from falsely inflating learning success counts.
     * - 3 consecutive valid idle-probe successes -> `+15s` (capped at `profile.maxSec`).
     * - 2 consecutive valid idle-probe failures -> revert to `lastStable` or halve (clamped >= `profile.minSec`).
     */
    public fun recordIdleProbeOutcome(
        hostId: String,
        profile: HeartbeatNetworkProfile,
        isMeteredOrConstrained: Boolean,
        isSuccess: Boolean,
        elapsedSinceLastRealEvidenceMs: Long,
        requiredIdleWindowMs: Long,
        isExcludedSample: Boolean = false,
    ): HeartbeatLearningBucketState {
        val key = learningBucketKey(hostId, profile, isMeteredOrConstrained)
        val cleanId = normalizeHostId(hostId) ?: "default"
        var updatedBucket = learningBucket(key)
        state.update { prev ->
            val hostSnap = prev.hostsById[cleanId]
            val current = prev.learningBuckets[key] ?: HeartbeatLearningBucketState(
                learnedIntervalSec = profile.initSec,
                lastStableIntervalSec = profile.initSec,
            )
            if (isExcludedSample || hostSnap?.healthState == DeviceHealthState.OFFLINE) {
                updatedBucket = current
                return@update prev
            }
            if (isSuccess) {
                if (requiredIdleWindowMs <= 0L || elapsedSinceLastRealEvidenceMs < requiredIdleWindowMs) {
                    updatedBucket = current
                    return@update prev
                }
                val nextConsecutive = current.consecutiveValidIdleSuccesses + 1
                val nextTotal = current.totalLearningSuccesses + 1
                updatedBucket = if (nextConsecutive >= LEARNING_SUCCESS_STEP_THRESHOLD) {
                    val nextInterval = (current.learnedIntervalSec + LEARNING_STEP_UP_SECONDS)
                        .coerceAtMost(profile.maxSec)
                    val nextLastStable = if (nextInterval > current.learnedIntervalSec) {
                        current.learnedIntervalSec
                    } else {
                        current.lastStableIntervalSec
                    }
                    current.copy(
                        learnedIntervalSec = nextInterval,
                        lastStableIntervalSec = nextLastStable,
                        consecutiveValidIdleSuccesses = 0,
                        consecutiveValidIdleFailures = 0,
                        totalLearningSuccesses = nextTotal,
                    )
                } else {
                    current.copy(
                        consecutiveValidIdleSuccesses = nextConsecutive,
                        consecutiveValidIdleFailures = 0,
                        totalLearningSuccesses = nextTotal,
                    )
                }
            } else {
                val nextFailStreak = current.consecutiveValidIdleFailures + 1
                val nextTotalFail = current.totalLearningFailures + 1
                updatedBucket = if (nextFailStreak >= LEARNING_FAILURE_BACKOFF_THRESHOLD) {
                    val halved = (current.learnedIntervalSec / 2).coerceAtLeast(profile.minSec)
                    val reverted = if (current.lastStableIntervalSec < current.learnedIntervalSec) {
                        current.lastStableIntervalSec
                    } else {
                        halved
                    }.coerceIn(profile.minSec, profile.maxSec)
                    current.copy(
                        learnedIntervalSec = reverted,
                        lastStableIntervalSec = min(current.lastStableIntervalSec, reverted),
                        consecutiveValidIdleSuccesses = 0,
                        consecutiveValidIdleFailures = 0,
                        totalLearningFailures = nextTotalFail,
                    )
                } else {
                    current.copy(
                        consecutiveValidIdleSuccesses = 0,
                        consecutiveValidIdleFailures = nextFailStreak,
                        totalLearningFailures = nextTotalFail,
                    )
                }
            }
            val updatedHost = (prev.hostsById[cleanId] ?: newHostEntry(cleanId)).copy(
                lastLearnedIntervalSec = updatedBucket.learnedIntervalSec,
            )
            prev.copy(
                hostsById = prev.hostsById + (cleanId to updatedHost),
                learningBuckets = prev.learningBuckets + (key to updatedBucket),
                lastLearnedIntervalSec = updatedBucket.learnedIntervalSec,
            )
        }
        return updatedBucket
    }

    /**
     * Evaluates all 3 independent clocks (Relay list, Target Desktop liveness, Session sync watchdog)
     * and returns the next unified scheduling decision.
     *
     * Respects `ConnectionPowerPolicy.enableAdaptiveHeartbeat`: when `false`, reverts ONLY the
     * learned interval to the fixed baseline while preserving passive deferral, 4-evidence isolation,
     * generation isolation, and coalescing.
     */
    public fun evaluateNextSchedule(
        hostId: String,
        channel: RemoteConnectionChannel,
        networkProfile: HeartbeatNetworkProfile,
        isMeteredOrConstrained: Boolean,
        isLowPowerMode: Boolean,
        isStreamHealthy: Boolean,
        activityProfile: ActivitySilenceProfile = ActivitySilenceProfile.GENERAL_IDLE,
        isHostPickerOpen: Boolean = state.value.isHostPickerOpen,
        hasActiveRunningChat: Boolean = false,
        activeChatId: String? = null,
        nowMs: Long = clockMs(),
    ): SmartHeartbeatDecision {
        val snap = state.value
        val cleanId = normalizeHostId(hostId) ?: "default"
        val hostSnap = snap.hostsById[cleanId] ?: newHostEntry(cleanId)
        val bucketKey = learningBucketKey(cleanId, networkProfile, isMeteredOrConstrained)
        val bucket = snap.learningBuckets[bucketKey] ?: HeartbeatLearningBucketState(
            learnedIntervalSec = networkProfile.initSec,
            lastStableIntervalSec = networkProfile.initSec,
        )
        val adaptiveOn = adaptiveEnabledProvider()
        val fixedBaselineSec = ConnectionPowerPolicy.onlineHeartbeatIntervalSeconds(
            channel = channel,
            isLowPowerMode = isLowPowerMode,
            isExpensiveNetwork = isMeteredOrConstrained,
            isStreamHealthy = isStreamHealthy,
        ).toInt().coerceAtLeast(5)
        val learnedScaledSec = if (isLowPowerMode) {
            min(bucket.learnedIntervalSec * 2, networkProfile.maxSec * 2)
        } else {
            bucket.learnedIntervalSec
        }
        val candidateTargetSec = if (adaptiveOn) learnedScaledSec else fixedBaselineSec
        val effectiveTargetSec = min(candidateTargetSec, activityProfile.ceilingSec).coerceAtLeast(5)
        val effectiveTargetMs = effectiveTargetSec * 1_000L

        if (snap.isSuspended) {
            return recordDecision(
                cleanId = cleanId,
                decision = SmartHeartbeatDecision(
                    kind = HeartbeatDecisionKind.PAUSED_SUSPENDED,
                    nextDelayMs = Long.MAX_VALUE,
                    learnedIntervalSec = bucket.learnedIntervalSec,
                    effectiveIntervalSec = effectiveTargetSec,
                    triggerReason = "suspended",
                    probeSource = ProbeSource.SKIPPED,
                    generation = snap.generation,
                ),
            )
        }
        if (!snap.isDeviceNetworkReachable) {
            return recordDecision(
                cleanId = cleanId,
                decision = SmartHeartbeatDecision(
                    kind = HeartbeatDecisionKind.PAUSED_NO_NETWORK,
                    nextDelayMs = Long.MAX_VALUE,
                    learnedIntervalSec = bucket.learnedIntervalSec,
                    effectiveIntervalSec = effectiveTargetSec,
                    triggerReason = "no-network",
                    probeSource = ProbeSource.SKIPPED,
                    generation = snap.generation,
                ),
            )
        }
        if (snap.isAuthExpired && channel == RemoteConnectionChannel.CLOUD_RELAY) {
            return recordDecision(
                cleanId = cleanId,
                decision = SmartHeartbeatDecision(
                    kind = HeartbeatDecisionKind.PAUSED_AUTH_EXPIRED,
                    nextDelayMs = Long.MAX_VALUE,
                    learnedIntervalSec = bucket.learnedIntervalSec,
                    effectiveIntervalSec = effectiveTargetSec,
                    triggerReason = "auth-expired",
                    probeSource = ProbeSource.SKIPPED,
                    generation = snap.generation,
                ),
            )
        }
        if (hostSnap.healthState == DeviceHealthState.OFFLINE) {
            val backoffSec = ConnectionPowerPolicy.offlineBackoffDelaySeconds(
                attempt = hostSnap.offlineBackoffAttempt,
                isLowPowerMode = isLowPowerMode,
                applyJitter = true,
            )
            return recordDecision(
                cleanId = cleanId,
                decision = SmartHeartbeatDecision(
                    kind = HeartbeatDecisionKind.WAIT_OFFLINE_BACKOFF,
                    nextDelayMs = (backoffSec * 1_000.0).toLong().coerceAtLeast(1_000L),
                    learnedIntervalSec = bucket.learnedIntervalSec,
                    effectiveIntervalSec = backoffSec.toInt().coerceAtLeast(1),
                    triggerReason = "offline-backoff-${hostSnap.offlineBackoffAttempt}",
                    probeSource = ProbeSource.ACTIVE,
                    generation = snap.generation,
                    shouldProbeTargetLiveness = true,
                ),
            )
        }

        // Clock 1: Relay topology ListInstances (independent of Desktop business traffic).
        val isRelay = channel == RemoteConnectionChannel.CLOUD_RELAY
        val relayListIntervalMs = if (isRelay) {
            (ConnectionPowerPolicy.relayTopologyHeartbeatIntervalSeconds(
                isLowPowerMode = isLowPowerMode,
                isExpensiveNetwork = isMeteredOrConstrained,
                isHostPickerOpen = isHostPickerOpen,
            ) * 1_000.0).toLong().coerceAtLeast(5_000L)
        } else {
            Long.MAX_VALUE
        }
        val elapsedSinceRelayListMs = if (snap.lastRelayListSuccessMs > 0L) {
            (nowMs - snap.lastRelayListSuccessMs).coerceAtLeast(0L)
        } else {
            relayListIntervalMs
        }
        val relayListRemainingMs = if (isRelay) (relayListIntervalMs - elapsedSinceRelayListMs).coerceAtLeast(0L) else Long.MAX_VALUE
        val relayListDue = isRelay && relayListRemainingMs == 0L

        // Clock 2: Target Desktop liveness (passive heartbeat defers active probe while fresh).
        val anomalyBypass = shouldBypassFreshEvidenceReuse(cleanId)
        val referenceTargetMs = max(hostSnap.lastRealTargetSuccessMs, snap.lastResumedAtMs)
        val elapsedSinceTargetMs = if (referenceTargetMs > 0L) {
            (nowMs - referenceTargetMs).coerceAtLeast(0L)
        } else {
            effectiveTargetMs
        }
        val targetRemainingMs = if (anomalyBypass) {
            0L
        } else {
            (effectiveTargetMs - elapsedSinceTargetMs).coerceAtLeast(0L)
        }
        val targetDue = anomalyBypass || targetRemainingMs == 0L

        // Clock 3: Active session sync watchdog (independent of other host RPCs).
        val cleanChatId = activeChatId?.trim().orEmpty()
        val sessionCeilingMs = ActivitySilenceProfile.ACTIVE_RUNNING_OR_WAITING.ceilingSec * 1_000L
        val lastChatProgressMs = if (cleanChatId.isNotEmpty()) {
            max(snap.activeChatProgressMsByCid[cleanChatId] ?: 0L, snap.lastResumedAtMs)
        } else {
            0L
        }
        val sessionStallRemainingMs = if (hasActiveRunningChat && cleanChatId.isNotEmpty() && lastChatProgressMs > 0L) {
            (sessionCeilingMs - (nowMs - lastChatProgressMs).coerceAtLeast(0L)).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val sessionStallDue = hasActiveRunningChat && cleanChatId.isNotEmpty() && sessionStallRemainingMs == 0L

        return when {
            anomalyBypass || targetDue -> {
                val reason = if (anomalyBypass) "anomaly-verify" else "target-idle-due"
                recordDecision(
                    cleanId = cleanId,
                    decision = SmartHeartbeatDecision(
                        kind = HeartbeatDecisionKind.PROBE_TARGET_E2E,
                        nextDelayMs = 0L,
                        learnedIntervalSec = bucket.learnedIntervalSec,
                        effectiveIntervalSec = effectiveTargetSec,
                        triggerReason = reason,
                        probeSource = if (anomalyBypass) ProbeSource.ANOMALY else ProbeSource.ACTIVE,
                        generation = snap.generation,
                        shouldRefreshRelayList = relayListDue,
                        shouldProbeTargetLiveness = true,
                        shouldVerifySessionSync = sessionStallDue,
                        requiredIdleWindowMs = effectiveTargetMs,
                        elapsedSinceLastRealEvidenceMs = if (hostSnap.lastRealTargetSuccessMs > 0L) {
                            (nowMs - hostSnap.lastRealTargetSuccessMs).coerceAtLeast(0L)
                        } else {
                            0L
                        },
                    ),
                )
            }
            sessionStallDue -> recordDecision(
                cleanId = cleanId,
                decision = SmartHeartbeatDecision(
                    kind = HeartbeatDecisionKind.VERIFY_ACTIVE_SESSION_STALL,
                    nextDelayMs = 0L,
                    learnedIntervalSec = bucket.learnedIntervalSec,
                    effectiveIntervalSec = effectiveTargetSec,
                    triggerReason = "session-sync-stall",
                    probeSource = ProbeSource.ACTIVE,
                    generation = snap.generation,
                    shouldRefreshRelayList = relayListDue,
                    shouldProbeTargetLiveness = false,
                    shouldVerifySessionSync = true,
                ),
            )
            relayListDue -> {
                // Desktop target liveness is skipped passively, while Relay list still updates on its own clock.
                recordDecision(
                    cleanId = cleanId,
                    decision = SmartHeartbeatDecision(
                        kind = HeartbeatDecisionKind.PROBE_RELAY_LIST_ONLY,
                        nextDelayMs = 0L,
                        learnedIntervalSec = bucket.learnedIntervalSec,
                        effectiveIntervalSec = effectiveTargetSec,
                        triggerReason = "relay-list-clock",
                        probeSource = ProbeSource.PASSIVE,
                        generation = snap.generation,
                        shouldRefreshRelayList = true,
                        shouldProbeTargetLiveness = false,
                        shouldVerifySessionSync = false,
                    ),
                    incrementPassiveSkip = hostSnap.lastRealTargetSuccessMs > 0L,
                )
            }
            else -> {
                val nextWakeMs = min(targetRemainingMs, min(relayListRemainingMs, sessionStallRemainingMs))
                    .coerceAtLeast(1_000L)
                recordDecision(
                    cleanId = cleanId,
                    decision = SmartHeartbeatDecision(
                        kind = HeartbeatDecisionKind.SKIP_PASSIVE_FRESH,
                        nextDelayMs = nextWakeMs,
                        learnedIntervalSec = bucket.learnedIntervalSec,
                        effectiveIntervalSec = effectiveTargetSec,
                        triggerReason = "passive-fresh",
                        probeSource = ProbeSource.SKIPPED,
                        generation = snap.generation,
                        shouldRefreshRelayList = false,
                        shouldProbeTargetLiveness = false,
                        shouldVerifySessionSync = false,
                    ),
                    incrementPassiveSkip = true,
                )
            }
        }
    }

    public fun incrementOfflineBackoffAttempt(hostId: String): Int {
        val cleanId = normalizeHostId(hostId) ?: return 0
        var nextAttempt = 0
        state.update { prev ->
            val existing = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
            nextAttempt = (existing.offlineBackoffAttempt + 1)
                .coerceAtMost(ConnectionPowerPolicy.offlineBackoffScheduleSeconds.size)
            prev.copy(
                hostsById = prev.hostsById + (cleanId to existing.copy(
                    offlineBackoffAttempt = nextAttempt,
                )),
            )
        }
        return nextAttempt
    }

    /**
     * Renders an anonymized single-line diagnostics summary strictly scoped to [hostId] (never
     * leaking a peer host's scheduling decision or backoff state into this host's row).
     * Contains zero raw hostnames, UUIDs, SSIDs, BSSIDs, IPs, or session content.
     */
    public fun formatDiagnosticsLine(
        hostId: String?,
        nowMs: Long = clockMs(),
    ): String {
        val snap = state.value
        val cleanId = normalizeHostId(hostId) ?: "default"
        val hostSnap = snap.hostsById[cleanId] ?: newHostEntry(cleanId)
        val ageLabel = if (hostSnap.lastRealTargetSuccessMs > 0L) {
            "${((nowMs - hostSnap.lastRealTargetSuccessMs).coerceAtLeast(0L)) / 1_000L}s"
        } else {
            "none"
        }
        val listLabel = when (hostSnap.lastRelayListReportedReachable) {
            true -> "online@${((nowMs - hostSnap.lastRelayListObservedAtMs).coerceAtLeast(0L)) / 1_000L}s"
            false -> "offline@${((nowMs - hostSnap.lastRelayListObservedAtMs).coerceAtLeast(0L)) / 1_000L}s"
            null -> "unknown"
        }
        val frameLabel = if (hostSnap.lastValidFrameAtMs > 0L) {
            "${((nowMs - hostSnap.lastValidFrameAtMs).coerceAtLeast(0L)) / 1_000L}s"
        } else {
            "none"
        }
        val evKind = hostSnap.lastRealEvidenceKind?.label ?: "none"
        val adaptiveLabel = if (adaptiveEnabledProvider()) "on" else "off"
        var totalLearnOk = 0
        var totalLearnFail = 0
        for ((bucketKey, bucket) in snap.learningBuckets) {
            if (bucketKey.hostTag == hostSnap.hostTag) {
                totalLearnOk += bucket.totalLearningSuccesses
                totalLearnFail += bucket.totalLearningFailures
            }
        }
        val resetReason = hostSnap.lastPoolResetReason ?: "none"
        val resetScope = hostSnap.lastPoolResetScope ?: "none"
        val breakerLabel = when {
            hostSnap.halfOpenProbeInFlight -> "half-open"
            hostSnap.circuitBreakerOpenUntilMs > nowMs -> "open(${((hostSnap.circuitBreakerOpenUntilMs - nowMs) / 1_000L).coerceAtLeast(1L)}s)"
            else -> "closed"
        }
        return "SmartHeartbeat: adaptive=$adaptiveLabel gen=${snap.generation} " +
            "host=${hostSnap.hostTag} state=${hostSnap.healthState.label} reason=${hostSnap.healthReason} " +
            "src=${hostSnap.lastProbeSource.label} lastEv=$evKind@$ageLabel list=$listLabel frame=$frameLabel " +
            "learned=${hostSnap.lastLearnedIntervalSec}s eff=${hostSnap.lastEffectiveIntervalSec}s " +
            "next=${hostSnap.lastTriggerReason} learn=+$totalLearnOk/-$totalLearnFail " +
            "probes=${hostSnap.realProbeAttemptCount} coalesced=${hostSnap.coalescedProbeCount} " +
            "cacheHits=${hostSnap.cacheHitCount} skipped=${hostSnap.skippedPassiveCount} " +
            "staleRej=${hostSnap.staleRejectedCount} breaker=$breakerLabel reset=$resetReason($resetScope)"
    }

    /**
     * Renders a multi-host anonymized diagnostics block with explicit target-identity separation
     * (`selected`, `active`, `origin`, `resolved`, `probe`, `stream`) and the selected target host
     * listed FIRST, followed by all other known/tracked devices and an explicit global summary row.
     */
    public fun formatMultiHostDiagnosticsLines(
        selectedHostId: String? = null,
        activeHostId: String? = null,
        originHostId: String? = null,
        resolvedHostId: String? = null,
        probeHostId: String? = null,
        streamHostId: String? = null,
        additionalHostIds: Collection<String> = emptyList(),
        selectionMode: String = "user",
        nowMs: Long = clockMs(),
    ): List<String> {
        val snap = state.value
        val tagOrNone: (String?) -> String = { raw ->
            normalizeHostId(raw)?.let { anonymizeHostTag(it) } ?: "none"
        }
        val orderedIds = linkedSetOf<String>()
        normalizeHostId(selectedHostId)?.let { orderedIds.add(it) }
        normalizeHostId(activeHostId)?.let { orderedIds.add(it) }
        normalizeHostId(originHostId)?.let { orderedIds.add(it) }
        normalizeHostId(resolvedHostId)?.let { orderedIds.add(it) }
        normalizeHostId(probeHostId)?.let { orderedIds.add(it) }
        normalizeHostId(streamHostId)?.let { orderedIds.add(it) }
        for (raw in additionalHostIds) {
            normalizeHostId(raw)?.let { orderedIds.add(it) }
        }
        for (knownId in snap.hostsById.keys) {
            orderedIds.add(knownId)
        }
        return buildList {
            add(
                "TargetIdentity: gen=${snap.generation}(${snap.lastGenerationReason}) mode=$selectionMode " +
                    "selected=${tagOrNone(selectedHostId)} active=${tagOrNone(activeHostId)} " +
                    "origin=${tagOrNone(originHostId)} resolved=${tagOrNone(resolvedHostId)} " +
                    "probe=${tagOrNone(probeHostId)} stream=${tagOrNone(streamHostId)}",
            )
            if (orderedIds.isEmpty()) {
                add(formatDiagnosticsLine(null, nowMs))
            } else {
                val primaryId = normalizeHostId(selectedHostId) ?: normalizeHostId(activeHostId)
                for (id in orderedIds) {
                    val rolePrefix = when {
                        id == normalizeHostId(selectedHostId) && id == normalizeHostId(activeHostId) -> "[selected+active] "
                        id == normalizeHostId(selectedHostId) -> "[selected] "
                        id == normalizeHostId(activeHostId) -> "[active] "
                        id == primaryId -> "[primary] "
                        else -> "[peer] "
                    }
                    add(rolePrefix + formatDiagnosticsLine(id, nowMs))
                }
            }
            val directCloudAge = if (snap.lastDirectCloudSuccessMs > 0L) {
                "${((nowMs - snap.lastDirectCloudSuccessMs).coerceAtLeast(0L)) / 1_000L}s"
            } else {
                "none"
            }
            add(
                "SmartHeartbeatGlobal: net=${if (snap.isDeviceNetworkReachable) "up" else "down"} " +
                    "authExpired=${snap.isAuthExpired} suspended=${snap.isSuspended} " +
                    "directCloud=${if (snap.directCloudHealthy) "ok" else "unknown"}@$directCloudAge " +
                    "coalesced=${snap.coalescedProbeCount} skipped=${snap.skippedPassiveCount} " +
                    "staleRej=${snap.staleRejectedCount} reset=${snap.lastPoolResetReason}(${snap.lastPoolResetScope})",
            )
        }
    }

    private fun recordDecision(
        cleanId: String,
        decision: SmartHeartbeatDecision,
        incrementPassiveSkip: Boolean = false,
    ): SmartHeartbeatDecision {
        state.update { prev ->
            val existingHost = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
            val updatedHost = existingHost.copy(
                lastProbeSource = decision.probeSource,
                lastTriggerReason = decision.triggerReason,
                lastLearnedIntervalSec = decision.learnedIntervalSec,
                lastEffectiveIntervalSec = decision.effectiveIntervalSec,
                skippedPassiveCount = if (incrementPassiveSkip) existingHost.skippedPassiveCount + 1 else existingHost.skippedPassiveCount,
            )
            prev.copy(
                hostsById = prev.hostsById + (cleanId to updatedHost),
                lastProbeSource = decision.probeSource,
                lastTriggerReason = decision.triggerReason,
                lastLearnedIntervalSec = decision.learnedIntervalSec,
                lastEffectiveIntervalSec = decision.effectiveIntervalSec,
                skippedPassiveCount = if (incrementPassiveSkip) prev.skippedPassiveCount + 1 else prev.skippedPassiveCount,
            )
        }
        return decision
    }

    private fun newHostEntry(cleanHostId: String): HostArbitrationSnapshot =
        HostArbitrationSnapshot(hostTag = anonymizeHostTag(cleanHostId))

    public companion object {
        public const val LEARNING_STEP_UP_SECONDS: Int = 15
        public const val LEARNING_SUCCESS_STEP_THRESHOLD: Int = 3
        public const val LEARNING_FAILURE_BACKOFF_THRESHOLD: Int = 2

        public fun recoveryPriorityOrder(): List<RecoveryPriorityStage> =
            RecoveryPriorityStage.entries.sortedBy { it.order }

        internal fun normalizeHostId(raw: String?): String? =
            raw?.trim()?.takeIf { it.isNotEmpty() }

        /** Deterministic anonymized host tag (`h#<8-hex>`) using FNV-1a 32-bit hash. */
        public fun anonymizeHostTag(rawHostId: String?): String {
            val clean = rawHostId?.trim().orEmpty()
            if (clean.isEmpty()) return "h#00000000"
            var hash = 0x811C9DC5u
            for (ch in clean) {
                hash = hash xor ch.code.toUInt()
                hash *= 0x01000193u
            }
            val hex = hash.toString(16).padStart(8, '0').takeLast(8)
            return "h#$hex"
        }
    }
}
