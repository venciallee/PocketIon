package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    public val lastRelayListReportedReachable: Boolean? = null,
    public val lastRelayListObservedAtMs: Long = 0L,
    public val lastAnomalyAtMs: Long = 0L,
    public val retryAfterUntilMs: Long = 0L,
    public val consecutiveTransientE2eFailures: Int = 0,
    public val confirmedOfflineAtMs: Long = 0L,
    public val offlineBackoffAttempt: Int = 0,
    public val lastPoolResetReason: String? = null,
    public val lastPoolResetScope: String? = null,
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
    private val ownsCoalescerScope = probeScope == null
    private val coalescerScope = probeScope ?: CoroutineScope(
        SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> },
    )
    private val coalescerMutex = Mutex()
    private val inFlightProbes = linkedMapOf<ProbeCoalesceKey, InFlightProbeEntry<*>>()

    private data class ProbeCoalesceKey(
        val hostId: String,
        val generation: Long,
        val strength: ProbeStrength,
        val variantKey: String = "",
    )

    private class InFlightProbeEntry<T>(
        val deferred: CompletableDeferred<T>,
        var activeWaiters: Int = 0,
        var job: kotlinx.coroutines.Job? = null,
    )

    public val currentGeneration: Long
        get() = state.value.generation

    public val isDeviceNetworkReachable: Boolean
        get() = state.value.isDeviceNetworkReachable

    public val isAuthExpired: Boolean
        get() = state.value.isAuthExpired

    public val isSuspended: Boolean
        get() = state.value.isSuspended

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
        // Cancel orphaned probes from superseded generations asynchronously.
        coalescerScope.launch {
            coalescerMutex.withLock {
                val iter = inFlightProbes.entries.iterator()
                while (iter.hasNext()) {
                    val (key, entry) = iter.next()
                    if (key.generation < nextGen) {
                        entry.job?.cancel()
                        iter.remove()
                    }
                }
            }
        }
        return nextGen
    }

    public fun close() {
        if (ownsCoalescerScope) {
            coalescerScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        }
    }

    public fun markTargetOffline(hostId: String, nowMs: Long = clockMs(), generation: Long = currentGeneration) {
        val cleanId = normalizeHostId(hostId) ?: return
        state.update { prev ->
            if (generation < prev.generation) {
                return@update prev.copy(staleRejectedCount = prev.staleRejectedCount + 1)
            }
            val current = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
            val updated = current.copy(
                healthState = DeviceHealthState.OFFLINE,
                consecutiveTransientE2eFailures = max(current.consecutiveTransientE2eFailures, 2),
                confirmedOfflineAtMs = max(current.confirmedOfflineAtMs, nowMs),
                lastAnomalyAtMs = max(current.lastAnomalyAtMs, nowMs),
            )
            prev.copy(hostsById = prev.hostsById + (cleanId to updated))
        }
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
                consecutiveTransientE2eFailures = 0,
                offlineBackoffAttempt = 0,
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
                return@update prev.copy(staleRejectedCount = prev.staleRejectedCount + 1)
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
                val updated = existing.copy(retryAfterUntilMs = nextRetryAfter)
                resultingState = updated.healthState
                return@update prev.copy(hostsById = prev.hostsById + (cleanId to updated))
            }

            val nextAnomalyMs = if (isStrongAnomaly || isConfirmedUnregistered) nowMs else existing.lastAnomalyAtMs
            val updated = when {
                isConfirmedUnregistered -> existing.copy(
                    healthState = DeviceHealthState.OFFLINE,
                    lastAnomalyAtMs = nextAnomalyMs,
                    retryAfterUntilMs = nextRetryAfter,
                    confirmedOfflineAtMs = nowMs,
                    consecutiveTransientE2eFailures = 0,
                )
                isStrongAnomaly -> existing.copy(
                    healthState = if (existing.healthState == DeviceHealthState.OFFLINE) {
                        DeviceHealthState.OFFLINE
                    } else {
                        DeviceHealthState.NOT_RESPONDING
                    },
                    lastAnomalyAtMs = nextAnomalyMs,
                    retryAfterUntilMs = nextRetryAfter,
                )
                else -> {
                    val strikes = existing.consecutiveTransientE2eFailures + 1
                    val nextHealth = if (strikes >= 2) {
                        DeviceHealthState.OFFLINE
                    } else {
                        DeviceHealthState.NOT_RESPONDING
                    }
                    existing.copy(
                        healthState = nextHealth,
                        retryAfterUntilMs = nextRetryAfter,
                        consecutiveTransientE2eFailures = strikes,
                        confirmedOfflineAtMs = if (nextHealth == DeviceHealthState.OFFLINE) nowMs else existing.confirmedOfflineAtMs,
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
        return snap.lastAnomalyAtMs > 0L && snap.lastAnomalyAtMs >= snap.lastRealTargetSuccessMs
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
     * Coalesces concurrent probes sharing the same `(hostId, generation, strength)`:
     * - Weak probes (`WEAK_LIST`) NEVER satisfy strong callers (`STRONG_E2E`).
     * - Cancelling one waiter never cancels the shared in-flight probe needed by other waiters.
     */
    public suspend fun <T> coalesceProbe(
        hostId: String,
        strength: ProbeStrength,
        generation: Long = currentGeneration,
        variantKey: String = "",
        block: suspend () -> T,
    ): T {
        val cleanId = normalizeHostId(hostId) ?: "default"
        val key = ProbeCoalesceKey(cleanId, generation, strength, variantKey)
        var joinedExisting = false
        val entry: InFlightProbeEntry<T> = coalescerMutex.withLock {
            @Suppress("UNCHECKED_CAST")
            val existing = inFlightProbes[key] as? InFlightProbeEntry<T>
            if (existing != null && !existing.deferred.isCompleted) {
                existing.activeWaiters += 1
                joinedExisting = true
                existing
            } else {
                val created = InFlightProbeEntry<T>(CompletableDeferred(), activeWaiters = 1)
                inFlightProbes[key] = created
                created.job = coalescerScope.launch {
                    try {
                        val result = block()
                        created.deferred.complete(result)
                    } catch (e: CancellationException) {
                        created.deferred.completeExceptionally(e)
                    } catch (e: Throwable) {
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
            state.update {
                it.copy(
                    coalescedProbeCount = it.coalescedProbeCount + 1,
                    lastProbeSource = ProbeSource.COALESCED,
                )
            }
        }
        return try {
            entry.deferred.await()
        } finally {
            coalescerMutex.withLock {
                entry.activeWaiters = (entry.activeWaiters - 1).coerceAtLeast(0)
            }
        }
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
            prev.copy(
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
                SmartHeartbeatDecision(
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
                SmartHeartbeatDecision(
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
                SmartHeartbeatDecision(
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
                SmartHeartbeatDecision(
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

        // Respect server-mandated Retry-After deadlines (429/503) before dispatching active probes.
        val activeRetryAfterUntilMs = maxOf(
            hostSnap.retryAfterUntilMs,
            if (channel == RemoteConnectionChannel.CLOUD_RELAY) snap.relayControlRetryAfterUntilMs else 0L,
        )
        if (activeRetryAfterUntilMs > nowMs) {
            val remainingRetryAfterMs = (activeRetryAfterUntilMs - nowMs).coerceAtLeast(1_000L)
            return recordDecision(
                SmartHeartbeatDecision(
                    kind = HeartbeatDecisionKind.SKIP_PASSIVE_FRESH,
                    nextDelayMs = remainingRetryAfterMs,
                    learnedIntervalSec = bucket.learnedIntervalSec,
                    effectiveIntervalSec = (remainingRetryAfterMs / 1_000L).toInt().coerceAtLeast(1),
                    triggerReason = "retry-after-cooldown",
                    probeSource = ProbeSource.SKIPPED,
                    generation = snap.generation,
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
                    SmartHeartbeatDecision(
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
                SmartHeartbeatDecision(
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
                    SmartHeartbeatDecision(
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
                    SmartHeartbeatDecision(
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
     * Renders an anonymized single-line diagnostics summary suitable for `connectionDiagnosticsReport()`.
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
        val resetReason = hostSnap.lastPoolResetReason ?: snap.lastPoolResetReason
        val resetScope = hostSnap.lastPoolResetScope ?: snap.lastPoolResetScope
        return "SmartHeartbeat: adaptive=$adaptiveLabel gen=${snap.generation} " +
            "host=${hostSnap.hostTag} state=${hostSnap.healthState.label} " +
            "src=${snap.lastProbeSource.label} lastEv=$evKind@$ageLabel " +
            "learned=${snap.lastLearnedIntervalSec}s eff=${snap.lastEffectiveIntervalSec}s " +
            "next=${snap.lastTriggerReason} learn=+$totalLearnOk/-$totalLearnFail " +
            "coalesced=${snap.coalescedProbeCount} skipped=${snap.skippedPassiveCount} " +
            "staleRej=${snap.staleRejectedCount} reset=$resetReason($resetScope)"
    }

    private fun recordDecision(
        decision: SmartHeartbeatDecision,
        incrementPassiveSkip: Boolean = false,
    ): SmartHeartbeatDecision {
        state.update { prev ->
            prev.copy(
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
