package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.Throws
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.random.Random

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
 * Per-host request-admission circuit breaker state, strictly separated from [DeviceHealthState].
 *
 * - [HEALTHY]: fresh target E2E success; admits normal interactive, sync, and budgeted preload traffic.
 * - [SHEDDING]: lightweight anomaly or backlog; admits active chat, coalesced probe, and bounded
 *   interactive reads while pausing auxiliary/speculative traffic for THIS host only.
 * - [CIRCUIT_OPEN]: >= 2 consecutive independent target E2E failures (duplicate callbacks/retries
 *   from one request never double-count) OR confirmed tunnel failure; local cache read/write +
 *   controlled reconnect only, pausing ALL non-essential/auxiliary traffic for THIS host only.
 * - [HALF_OPEN]: cooldown expiry, network change, or explicit user reconnect; admits ONLY 1
 *   coalesced real target E2E verification probe (siblings share it).
 */
public enum class HostCircuitState(public val label: String) {
    HEALTHY("healthy"),
    SHEDDING("shedding"),
    CIRCUIT_OPEN("circuit-open"),
    HALF_OPEN("half-open"),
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

public data class HostSignsOfLife(
    /** When the host last answered anything itself, or 0. */
    public val lastAnswerAtMs: Long,
    /** Changes when the network path does, which makes earlier silence say nothing any more. */
    public val connectionGeneration: Long,
)

public data class HostArbitrationSnapshot(
    public val hostTag: String,
    public val healthState: DeviceHealthState = DeviceHealthState.ONLINE,
    public val circuitState: HostCircuitState = HostCircuitState.HEALTHY,
    public val evidenceSeq: Long = 0L,
    public val lastRealTargetSuccessMs: Long = 0L,
    public val lastRealEvidenceKind: ConnectionEvidenceKind? = null,
    public val lastUnarySuccessMs: Long = 0L,
    public val lastUnaryTimeoutMs: Long = 0L,
    public val repeatedUnaryTimeout: Boolean = false,
    public val lastUnaryCheckMs: Long = 0L,
    public val lastValidFrameAtMs: Long = 0L,
    public val lastRelayListReportedReachable: Boolean? = null,
    public val lastRelayListObservedAtMs: Long = 0L,
    public val lastAnomalyAtMs: Long = 0L,
    public val lastAnomalyAtEvidenceSeq: Long = -1L,
    public val retryAfterUntilMs: Long = 0L,
    public val consecutiveTransientE2eFailures: Int = 0,
    public val consecutiveIndependentE2eFailures: Int = 0,
    public val circuitOpenedAtMs: Long = 0L,
    public val circuitOpenUntilMs: Long = 0L,
    public val circuitBackoffAttempt: Int = 0,
    public val halfOpenProbeInFlight: Boolean = false,
    public val halfOpenProbeTimeoutCount: Int = 0,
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
 * SmartHeartbeat engine + per-host 4-state circuit breaker.
 *
 * Thread-safe on JVM, Android, and iOS/Darwin via atomic [MutableStateFlow] state updates.
 * Accepts an injectable monotonic [clockMs] provider for deterministic virtual-clock testing.
 */
public class SmartHeartbeatCoordinator(
    private val clockMs: () -> Long = { currentTimeMillis() },
    private val adaptiveEnabledProvider: () -> Boolean = { ConnectionPowerPolicy.enableAdaptiveHeartbeat },
    probeScope: CoroutineScope? = null,
    private val jitterFactorProvider: () -> Double = { Random.nextDouble(0.85, 1.15) },
) {
    private val unaryWindowMs = ActivitySilenceProfile.ACTIVE_RUNNING_OR_WAITING.ceilingSec * 1_000L

    /** Frames prove the subscription works. Only a unary answer clears a stalled unary path. */
    internal fun recordUnaryTimeout(hostId: String, generation: Long, startedAtMs: Long) {
        val id = normalizeHostId(hostId) ?: return
        val now = clockMs()
        state.update { prev ->
            if (generation != prev.generation) return@update prev
            val host = prev.hostsById[id] ?: newHostEntry(id)
            if (host.lastUnarySuccessMs > startedAtMs) return@update prev
            val repeated = host.lastUnaryTimeoutMs > 0L && now - host.lastUnaryTimeoutMs in 0..unaryWindowMs
            prev.copy(hostsById = prev.hostsById + (id to host.copy(
                lastUnaryTimeoutMs = now,
                repeatedUnaryTimeout = repeated,
            )))
        }
    }

    public fun hasUnaryStall(hostId: String): Boolean = hostSnapshot(hostId).unaryStalled(clockMs())

    private fun HostArbitrationSnapshot.unaryStalled(now: Long): Boolean =
        repeatedUnaryTimeout && now - lastUnaryTimeoutMs in 0..unaryWindowMs

    private data class InternalState(
        val generation: Long = 1L,
        val lastGenerationReason: String = "init",
        val isDeviceNetworkReachable: Boolean = true,
        val isAuthExpired: Boolean = false,
        val isSuspended: Boolean = false,
        val lastResumedAtMs: Long = 0L,
        val isHostPickerOpen: Boolean = false,
        val lastRelayListSuccessMs: Long = 0L,
        val discoveryFailures: Int = 0,
        val discoveryRetryAtMs: Long = 0L,
        val relayControlRetryAfterUntilMs: Long = 0L,
        val directCloudHealthy: Boolean = false,
        val lastDirectCloudSuccessMs: Long = 0L,
        val directCloudRetryAfterUntilMs: Long = 0L,
        val hostsById: Map<String, HostArbitrationSnapshot> = emptyMap(),
        val countedFailureRequestIdsByHost: Map<String, List<String>> = emptyMap(),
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
        val allowCrossHostFallback: Boolean = false,
        val preserveLiveCacheOnOffline: Boolean = false,
        val accountContextHash: String = "",
        val channel: String = "",
    )

    private class InFlightProbeEntry<T>(
        val attemptId: Long,
        val deferred: CompletableDeferred<T>,
        val isHalfOpenProbe: Boolean = false,
        var activeWaiters: Int = 0,
        var job: Job? = null,
    )

    private fun removeInFlightEntryLocked(key: ProbeCoalesceKey, entry: InFlightProbeEntry<*>) {
        if (inFlightProbes[key] === entry) {
            inFlightProbes.remove(key)
            if (entry.isHalfOpenProbe) {
                setHalfOpenProbeInFlight(key.hostId, inFlight = false)
            }
        }
    }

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
                hostsById = prev.hostsById.mapValues { (_, host) ->
                    host.copy(lastUnarySuccessMs = 0L, lastUnaryTimeoutMs = 0L, repeatedUnaryTimeout = false, lastUnaryCheckMs = 0L)
                },
                lastGenerationReason = reason,
                discoveryFailures = 0,
                discoveryRetryAtMs = 0L,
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
                        if (entry.isHalfOpenProbe) {
                            setHalfOpenProbeInFlight(key.hostId, inFlight = false)
                        }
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

    /** A failed roster query has no Desktop evidence. Only pace automatic discovery.
     * Overlapping probe leaders may share the same failed list request; count one backoff window.
     */
    public fun recordDiscoveryFailure(generation: Long, startedAtMs: Long, nowMs: Long = clockMs()) {
        state.update { prev ->
            if (generation != prev.generation || prev.lastRelayListSuccessMs > startedAtMs ||
                prev.discoveryRetryAtMs > nowMs
            ) return@update prev
            val strikes = (prev.discoveryFailures + 1).coerceAtMost(3)
            prev.copy(discoveryFailures = strikes, discoveryRetryAtMs = nowMs + (3_000L shl (strikes - 1)))
        }
    }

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
            // On network recovery or interface handoff, transition CIRCUIT_OPEN hosts into HALF_OPEN
            // so a single coalesced E2E probe can re-verify each host without waiting out old backoff.
            val nextHosts = if (shouldAdvance && isReachable) {
                prev.hostsById.mapValues { (_, snap) ->
                    if (snap.circuitState == HostCircuitState.CIRCUIT_OPEN || snap.circuitState == HostCircuitState.HALF_OPEN) {
                        snap.copy(
                            circuitState = HostCircuitState.HALF_OPEN,
                            circuitOpenUntilMs = nowMs,
                            halfOpenProbeInFlight = false,
                        )
                    } else {
                        snap
                    }
                }
            } else {
                prev.hostsById
            }
            // Keep per-host health states intact on phone NoNetwork instead of misattributing Desktop offline.
            prev.copy(
                generation = gen,
                lastGenerationReason = if (shouldAdvance) "network-handoff" else prev.lastGenerationReason,
                discoveryFailures = if (shouldAdvance) 0 else prev.discoveryFailures,
                discoveryRetryAtMs = if (shouldAdvance) 0L else prev.discoveryRetryAtMs,
                isDeviceNetworkReachable = isReachable,
                lastResumedAtMs = if (shouldAdvance) nowMs else prev.lastResumedAtMs,
                hostsById = nextHosts,
            )
        }
        return gen
    }

    /**
     * Evidence Class 2: Valid Relay `ListInstances` control-plane result.
     * Updates Relay topology freshness and registry status ONLY — never updates target Desktop
     * E2E proof (`lastRealTargetSuccessMs`), never clears per-host `Retry-After`, and never clears
     * a `NOT_RESPONDING` host without real target E2E proof. A host seen leaving and returning may
     * be tried once before its pause is over.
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
                // A host that was gone and has connected again earns one early attempt. This is no
                // proof that it answers, so only a real answer closes the circuit.
                val mayTryEarly = existing.lastRelayListReportedReachable == false &&
                    existing.circuitState == HostCircuitState.CIRCUIT_OPEN
                updatedHosts[id] = existing.copy(
                    lastRelayListReportedReachable = true,
                    lastRelayListObservedAtMs = nowMs,
                    circuitState = if (mayTryEarly) HostCircuitState.HALF_OPEN else existing.circuitState,
                    circuitOpenUntilMs = if (mayTryEarly) nowMs else existing.circuitOpenUntilMs,
                    halfOpenProbeInFlight = existing.halfOpenProbeInFlight && !mayTryEarly,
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
                discoveryFailures = 0,
                discoveryRetryAtMs = 0L,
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
            val stream = kind == ConnectionEvidenceKind.TARGET_STREAM_FRAME
            val updated = existing.copy(
                healthState = DeviceHealthState.ONLINE,
                circuitState = HostCircuitState.HEALTHY,
                evidenceSeq = seq,
                lastRealTargetSuccessMs = nowMs,
                lastRealEvidenceKind = kind,
                lastUnarySuccessMs = if (stream) existing.lastUnarySuccessMs else nowMs,
                lastUnaryTimeoutMs = if (stream) existing.lastUnaryTimeoutMs else 0L,
                repeatedUnaryTimeout = stream && existing.repeatedUnaryTimeout,
                lastValidFrameAtMs = if (kind == ConnectionEvidenceKind.TARGET_STREAM_FRAME) nowMs else existing.lastValidFrameAtMs,
                consecutiveTransientE2eFailures = 0,
                consecutiveIndependentE2eFailures = 0,
                circuitOpenedAtMs = 0L,
                circuitOpenUntilMs = 0L,
                circuitBackoffAttempt = 0,
                halfOpenProbeInFlight = false,
                halfOpenProbeTimeoutCount = 0,
                offlineBackoffAttempt = 0,
                healthReason = "verified-${kind.label}",
            )
            prev.copy(
                hostsById = prev.hostsById + (cleanId to updated),
                countedFailureRequestIdsByHost = prev.countedFailureRequestIdsByHost - cleanId,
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
     * Records a target failure with strict generation, sequence, timestamp, and request-id guarding:
     * - Rejects stale failures (`generation != currentGeneration`, `startedAtSeq < currentSeq`,
     *   or `failureStartedAtMs < lastRealTargetSuccessMs`) so an older probe timing out after a newer
     *   business success can NEVER downgrade a healthy host, trip its circuit, or trigger a pool reset.
     * - Deduplicates duplicate callbacks/retries from the same logical request (`requestId`) so one
     *   request with multiple retries/callbacks counts as at most 1 independent failure.
     * - Auth errors set `isAuthExpired` without marking Desktop `OFFLINE` or tripping its circuit.
     * - Bulk history / preload / 429 failures never falsely flip host `OFFLINE`; 429 enters `SHEDDING`.
     * - Strong anomalies (`INSTANCE_NOT_REGISTERED` / `TUNNEL_UNAVAILABLE`) record `lastAnomalyAtMs`
     *   and enter `SHEDDING` (or `CIRCUIT_OPEN` when confirmed tunnel failure / >= 2 independent failures).
     * - Half-open verification failure immediately re-opens `CIRCUIT_OPEN` with exponential backoff
     *   (`2/4/8/16/32/60s` jittered).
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
        requestId: String? = null,
        failureStartedAtMs: Long? = null,
        isConfirmedTunnelFailure: Boolean = false,
        applyCircuitJitter: Boolean = true,
        isHalfOpenProbeTimeout: Boolean = false,
    ): DeviceHealthState {
        val cleanId = normalizeHostId(hostId) ?: return DeviceHealthState.ONLINE
        val cleanRequestId = requestId?.trim()?.takeIf { it.isNotEmpty() }
        var resultingState = DeviceHealthState.ONLINE
        state.update { prev ->
            val rawExisting = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
            val existing = materializeCircuitStateLocked(rawExisting, nowMs)
            resultingState = existing.healthState
            val isStaleByTimestamp = failureStartedAtMs != null &&
                failureStartedAtMs > 0L &&
                existing.lastRealTargetSuccessMs > failureStartedAtMs
            if (generation != prev.generation || startedAtSeq < existing.evidenceSeq || isStaleByTimestamp) {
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
                val nextCircuit = if (isRateLimit429 && existing.circuitState == HostCircuitState.HEALTHY) {
                    HostCircuitState.SHEDDING
                } else {
                    existing.circuitState
                }
                val updated = existing.copy(
                    circuitState = nextCircuit,
                    retryAfterUntilMs = nextRetryAfter,
                    healthReason = if (isRateLimit429) "rate-limited-429" else existing.healthReason,
                )
                resultingState = updated.healthState
                return@update prev.copy(hostsById = prev.hostsById + (cleanId to updated))
            }

            val priorCountedIds = prev.countedFailureRequestIdsByHost[cleanId].orEmpty()
            val alreadyCountedRequest = cleanRequestId != null && cleanRequestId in priorCountedIds
            val nextCountedIds = if (cleanRequestId != null && !alreadyCountedRequest) {
                (priorCountedIds + cleanRequestId).takeLast(MAX_TRACKED_FAILURE_REQUEST_IDS)
            } else {
                priorCountedIds
            }
            val nextCountedMap = if (nextCountedIds === priorCountedIds) {
                prev.countedFailureRequestIdsByHost
            } else {
                prev.countedFailureRequestIdsByHost + (cleanId to nextCountedIds)
            }

            val nextAnomalyMs = if (isStrongAnomaly || isConfirmedUnregistered || isConfirmedTunnelFailure) {
                nowMs
            } else {
                existing.lastAnomalyAtMs
            }
            val nextAnomalySeq = if (isStrongAnomaly || isConfirmedUnregistered || isConfirmedTunnelFailure) {
                existing.evidenceSeq
            } else {
                existing.lastAnomalyAtEvidenceSeq
            }
            val wasHalfOpen = existing.circuitState == HostCircuitState.HALF_OPEN
            val confirmedTunnelDown = isConfirmedUnregistered || isConfirmedTunnelFailure

            val updated = when {
                confirmedTunnelDown -> {
                    val backoffAttempt = existing.circuitBackoffAttempt
                    val delayMs = circuitBackoffDelayMs(backoffAttempt, applyJitter = applyCircuitJitter)
                    val nextIndependent = if (alreadyCountedRequest) {
                        existing.consecutiveIndependentE2eFailures.coerceAtLeast(1)
                    } else {
                        existing.consecutiveIndependentE2eFailures + 1
                    }
                    existing.copy(
                        healthState = if (isConfirmedUnregistered) DeviceHealthState.OFFLINE else DeviceHealthState.NOT_RESPONDING,
                        circuitState = HostCircuitState.CIRCUIT_OPEN,
                        lastAnomalyAtMs = nextAnomalyMs,
                        lastAnomalyAtEvidenceSeq = nextAnomalySeq,
                        retryAfterUntilMs = nextRetryAfter,
                        confirmedOfflineAtMs = if (isConfirmedUnregistered) nowMs else existing.confirmedOfflineAtMs,
                        consecutiveTransientE2eFailures = if (isConfirmedUnregistered) 0 else existing.consecutiveTransientE2eFailures,
                        consecutiveIndependentE2eFailures = nextIndependent,
                        circuitOpenedAtMs = nowMs,
                        circuitOpenUntilMs = nowMs + delayMs,
                        circuitBackoffAttempt = (backoffAttempt + 1).coerceAtMost(CIRCUIT_OPEN_BACKOFF_SCHEDULE_SECONDS.lastIndex),
                        halfOpenProbeInFlight = false,
                        healthReason = if (isConfirmedUnregistered) "confirmed-unregistered" else "confirmed-tunnel-failure",
                    )
                }
                alreadyCountedRequest -> {
                    // Duplicate retry/callback for the same logical request: never double-count
                    // toward OFFLINE or CIRCUIT_OPEN!
                    existing.copy(
                        lastAnomalyAtMs = nextAnomalyMs,
                        lastAnomalyAtEvidenceSeq = nextAnomalySeq,
                        retryAfterUntilMs = nextRetryAfter,
                        circuitState = if (existing.circuitState == HostCircuitState.HEALTHY) {
                            HostCircuitState.SHEDDING
                        } else {
                            existing.circuitState
                        },
                    )
                }
                wasHalfOpen -> {
                    // Half-open verification probe failed -> immediately re-open circuit with next backoff.
                    val backoffAttempt = existing.circuitBackoffAttempt
                    val delayMs = circuitBackoffDelayMs(backoffAttempt, applyJitter = applyCircuitJitter)
                    val nextIndependent = existing.consecutiveIndependentE2eFailures + 1
                    val nextProbeTimeoutCount = if (isHalfOpenProbeTimeout) {
                        (existing.halfOpenProbeTimeoutCount + 1)
                            .coerceAtMost(HALF_OPEN_PROBE_BUDGET_SCHEDULE_MS.lastIndex)
                    } else {
                        existing.halfOpenProbeTimeoutCount
                    }
                    existing.copy(
                        healthState = if (existing.healthState == DeviceHealthState.OFFLINE) {
                            DeviceHealthState.OFFLINE
                        } else {
                            DeviceHealthState.NOT_RESPONDING
                        },
                        circuitState = HostCircuitState.CIRCUIT_OPEN,
                        lastAnomalyAtMs = nextAnomalyMs,
                        lastAnomalyAtEvidenceSeq = nextAnomalySeq,
                        retryAfterUntilMs = nextRetryAfter,
                        consecutiveIndependentE2eFailures = nextIndependent,
                        circuitOpenedAtMs = nowMs,
                        circuitOpenUntilMs = nowMs + delayMs,
                        circuitBackoffAttempt = (backoffAttempt + 1).coerceAtMost(CIRCUIT_OPEN_BACKOFF_SCHEDULE_SECONDS.lastIndex),
                        halfOpenProbeInFlight = false,
                        halfOpenProbeTimeoutCount = nextProbeTimeoutCount,
                        healthReason = "half-open-failed",
                    )
                }
                isStrongAnomaly -> {
                    val nextIndependent = existing.consecutiveIndependentE2eFailures + 1
                    val shouldOpenCircuit = nextIndependent >= CIRCUIT_OPEN_FAILURE_THRESHOLD
                    val backoffAttempt = existing.circuitBackoffAttempt
                    val delayMs = if (shouldOpenCircuit) {
                        circuitBackoffDelayMs(backoffAttempt, applyJitter = applyCircuitJitter)
                    } else {
                        0L
                    }
                    existing.copy(
                        healthState = if (existing.healthState == DeviceHealthState.OFFLINE) {
                            DeviceHealthState.OFFLINE
                        } else {
                            DeviceHealthState.NOT_RESPONDING
                        },
                        circuitState = if (shouldOpenCircuit) HostCircuitState.CIRCUIT_OPEN else HostCircuitState.SHEDDING,
                        lastAnomalyAtMs = nextAnomalyMs,
                        lastAnomalyAtEvidenceSeq = nextAnomalySeq,
                        retryAfterUntilMs = nextRetryAfter,
                        consecutiveIndependentE2eFailures = nextIndependent,
                        circuitOpenedAtMs = if (shouldOpenCircuit) nowMs else existing.circuitOpenedAtMs,
                        circuitOpenUntilMs = if (shouldOpenCircuit) nowMs + delayMs else existing.circuitOpenUntilMs,
                        circuitBackoffAttempt = if (shouldOpenCircuit) {
                            (backoffAttempt + 1).coerceAtMost(CIRCUIT_OPEN_BACKOFF_SCHEDULE_SECONDS.lastIndex)
                        } else {
                            backoffAttempt
                        },
                        halfOpenProbeInFlight = false,
                        healthReason = if (shouldOpenCircuit) "anomaly-circuit-open" else "anomaly-pending-confirm",
                    )
                }
                else -> {
                    val strikes = existing.consecutiveTransientE2eFailures + 1
                    val nextIndependent = existing.consecutiveIndependentE2eFailures + 1
                    val nextHealth = if (strikes >= 2) {
                        DeviceHealthState.OFFLINE
                    } else {
                        DeviceHealthState.NOT_RESPONDING
                    }
                    val shouldOpenCircuit = nextIndependent >= CIRCUIT_OPEN_FAILURE_THRESHOLD
                    val backoffAttempt = existing.circuitBackoffAttempt
                    val delayMs = if (shouldOpenCircuit) {
                        circuitBackoffDelayMs(backoffAttempt, applyJitter = applyCircuitJitter)
                    } else {
                        0L
                    }
                    existing.copy(
                        healthState = nextHealth,
                        circuitState = if (shouldOpenCircuit) HostCircuitState.CIRCUIT_OPEN else HostCircuitState.SHEDDING,
                        retryAfterUntilMs = nextRetryAfter,
                        consecutiveTransientE2eFailures = strikes,
                        consecutiveIndependentE2eFailures = nextIndependent,
                        confirmedOfflineAtMs = if (nextHealth == DeviceHealthState.OFFLINE) nowMs else existing.confirmedOfflineAtMs,
                        circuitOpenedAtMs = if (shouldOpenCircuit) nowMs else existing.circuitOpenedAtMs,
                        circuitOpenUntilMs = if (shouldOpenCircuit) nowMs + delayMs else existing.circuitOpenUntilMs,
                        circuitBackoffAttempt = if (shouldOpenCircuit) {
                            (backoffAttempt + 1).coerceAtMost(CIRCUIT_OPEN_BACKOFF_SCHEDULE_SECONDS.lastIndex)
                        } else {
                            backoffAttempt
                        },
                        halfOpenProbeInFlight = false,
                        healthReason = if (nextHealth == DeviceHealthState.OFFLINE) "e2e-strikes-$strikes" else "timeout-pending-confirm",
                    )
                }
            }
            resultingState = updated.healthState
            prev.copy(
                hostsById = prev.hostsById + (cleanId to updated),
                countedFailureRequestIdsByHost = nextCountedMap,
            )
        }
        return resultingState
    }

    /**
     * Marks lightweight anomaly or backlog pressure on [hostId], transitioning `HEALTHY -> SHEDDING`
     * (without opening the circuit or marking the host offline) so auxiliary/speculative traffic pauses
     * while interactive reads and active chat continue.
     */
    public fun recordHostSheddingPressure(
        hostId: String,
        isPressured: Boolean,
        nowMs: Long = clockMs(),
    ): HostCircuitState {
        val cleanId = normalizeHostId(hostId) ?: return HostCircuitState.HEALTHY
        var resulting = HostCircuitState.HEALTHY
        state.update { prev ->
            val raw = prev.hostsById[cleanId] ?: newHostEntry(cleanId)
            val existing = materializeCircuitStateLocked(raw, nowMs)
            val nextCircuit = when {
                isPressured && existing.circuitState == HostCircuitState.HEALTHY -> HostCircuitState.SHEDDING
                !isPressured && existing.circuitState == HostCircuitState.SHEDDING && existing.consecutiveIndependentE2eFailures == 0 -> HostCircuitState.HEALTHY
                else -> existing.circuitState
            }
            resulting = nextCircuit
            if (nextCircuit == existing.circuitState && existing == raw) {
                prev
            } else {
                prev.copy(hostsById = prev.hostsById + (cleanId to existing.copy(circuitState = nextCircuit)))
            }
        }
        return resulting
    }

    /**
     * Explicit user reconnect trigger: transitions `CIRCUIT_OPEN` for [hostId] (or all open hosts
     * when [hostId] is null) into `HALF_OPEN` so 1 coalesced E2E verification probe is admitted immediately.
     */
    public fun notifyExplicitUserReconnect(
        hostId: String? = null,
        nowMs: Long = clockMs(),
    ) {
        val cleanId = normalizeHostId(hostId)
        state.update { prev ->
            val updated = prev.hostsById.mapValues { (id, snap) ->
                if (cleanId == null || id == cleanId) {
                    if (snap.circuitState == HostCircuitState.CIRCUIT_OPEN || snap.circuitState == HostCircuitState.HALF_OPEN) {
                        snap.copy(
                            circuitState = HostCircuitState.HALF_OPEN,
                            circuitOpenUntilMs = nowMs,
                            halfOpenProbeInFlight = false,
                            halfOpenProbeTimeoutCount = 0,
                        )
                    } else if (snap.halfOpenProbeTimeoutCount != 0) {
                        snap.copy(halfOpenProbeTimeoutCount = 0)
                    } else {
                        snap
                    }
                } else {
                    snap
                }
            }
            prev.copy(hostsById = updated)
        }
    }

    /** Returns the effective [HostCircuitState] for [hostId] at [nowMs], advancing expired `CIRCUIT_OPEN -> HALF_OPEN`. */
    public fun effectiveCircuitState(
        hostId: String?,
        nowMs: Long = clockMs(),
    ): HostCircuitState {
        val cleanId = normalizeHostId(hostId) ?: return HostCircuitState.HEALTHY
        var resolved = HostCircuitState.HEALTHY
        state.update { prev ->
            val raw = prev.hostsById[cleanId] ?: return@update prev
            val materialized = materializeCircuitStateLocked(raw, nowMs)
            resolved = materialized.circuitState
            if (materialized == raw) prev else prev.copy(hostsById = prev.hostsById + (cleanId to materialized))
        }
        return resolved
    }

    /**
     * Per-host request admission gate governed by the 4-state [HostCircuitState]:
     * - [HostCircuitState.HEALTHY]: admits both essential/interactive and auxiliary requests.
     * - [HostCircuitState.SHEDDING]: admits interactive/essential requests ONLY; sheds auxiliary/speculative traffic.
     * - [HostCircuitState.CIRCUIT_OPEN]: denies traffic for THIS host while cooldown is active (local cache +
     *   controlled reconnect only); transitions automatically to [HostCircuitState.HALF_OPEN] once cooldown expires.
     * - [HostCircuitState.HALF_OPEN]: denies all auxiliary traffic; admits ONLY 1 coalesced E2E verification probe
     *   when no half-open probe is currently in flight (siblings join via [coalesceProbe]).
     */
    public fun shouldAdmitRequest(
        hostId: String?,
        isInteractiveOrEssential: Boolean,
        nowMs: Long = clockMs(),
    ): Boolean {
        val cleanId = normalizeHostId(hostId) ?: return true
        val circuit = effectiveCircuitState(cleanId, nowMs)
        return when (circuit) {
            HostCircuitState.HEALTHY -> true
            HostCircuitState.SHEDDING -> isInteractiveOrEssential
            HostCircuitState.CIRCUIT_OPEN -> false
            HostCircuitState.HALF_OPEN -> {
                if (!isInteractiveOrEssential) {
                    false
                } else {
                    val snap = state.value.hostsById[cleanId]
                    snap?.halfOpenProbeInFlight != true
                }
            }
        }
    }

    /** Returns the per-host half-open probe timeout budget (5s -> 10s -> 20s cap after consecutive probe timeouts). */
    public fun halfOpenProbeBudgetMs(hostId: String?): Long {
        val cleanId = normalizeHostId(hostId) ?: return HALF_OPEN_PROBE_BUDGET_INITIAL_MS
        val step = state.value.hostsById[cleanId]?.halfOpenProbeTimeoutCount ?: 0
        return HALF_OPEN_PROBE_BUDGET_SCHEDULE_MS[
            step.coerceIn(0, HALF_OPEN_PROBE_BUDGET_SCHEDULE_MS.lastIndex),
        ]
    }

    /**
     * Runs a single coalesced real target E2E verification probe while in [HostCircuitState.HALF_OPEN]
     * (or any state needing `STRONG_E2E` coalescing). Concurrent sibling callers share the exact same
     * in-flight probe without firing duplicate wire requests.
     */
    @Throws(Throwable::class)
    public suspend fun <T> coalesceHalfOpenProbe(
        hostId: String,
        generation: Long = currentGeneration,
        nowMs: Long = clockMs(),
        block: suspend () -> T,
    ): T {
        val cleanId = normalizeHostId(hostId) ?: "default"
        // Ensure expired CIRCUIT_OPEN transitions to HALF_OPEN before marking in-flight.
        effectiveCircuitState(cleanId, nowMs)
        return coalesceProbeDetailedInternal(
            hostId = cleanId,
            strength = ProbeStrength.STRONG_E2E,
            generation = generation,
            isHalfOpenProbe = true,
            block = block,
        ).value
    }

    private fun setHalfOpenProbeInFlight(cleanHostId: String, inFlight: Boolean) {
        state.update { prev ->
            val existing = prev.hostsById[cleanHostId] ?: return@update prev
            if (existing.circuitState != HostCircuitState.HALF_OPEN && inFlight) {
                return@update prev
            }
            if (existing.halfOpenProbeInFlight == inFlight) return@update prev
            prev.copy(hostsById = prev.hostsById + (cleanHostId to existing.copy(halfOpenProbeInFlight = inFlight)))
        }
    }

    private fun materializeCircuitStateLocked(
        snap: HostArbitrationSnapshot,
        nowMs: Long,
    ): HostArbitrationSnapshot {
        if (snap.circuitState == HostCircuitState.CIRCUIT_OPEN &&
            snap.circuitOpenUntilMs > 0L &&
            nowMs >= snap.circuitOpenUntilMs
        ) {
            return snap.copy(
                circuitState = HostCircuitState.HALF_OPEN,
                halfOpenProbeInFlight = false,
            )
        }
        return snap
    }

    public fun circuitBackoffDelayMs(attempt: Int, applyJitter: Boolean = true): Long {
        val idx = attempt.coerceIn(0, CIRCUIT_OPEN_BACKOFF_SCHEDULE_SECONDS.lastIndex)
        val baseMs = CIRCUIT_OPEN_BACKOFF_SCHEDULE_SECONDS[idx] * 1_000L
        if (!applyJitter) return baseMs
        val factor = jitterFactorProvider().coerceIn(0.85, 1.15)
        return (baseMs.toDouble() * factor).roundToLong().coerceAtLeast(1_000L)
    }

    /** Returns `true` when [startedAtGen]/[startedAtSeq]/[failureStartedAtMs] is still current (not superseded by newer evidence). */
    public fun isEvidenceFailureCurrent(
        hostId: String,
        startedAtGen: Long,
        startedAtSeq: Long,
        failureStartedAtMs: Long? = null,
    ): Boolean {
        val snap = state.value
        if (startedAtGen != snap.generation) return false
        val cleanId = normalizeHostId(hostId) ?: return true
        val hostSnap = snap.hostsById[cleanId]
        val currentSeq = hostSnap?.evidenceSeq ?: 0L
        if (startedAtSeq < currentSeq) return false
        if (failureStartedAtMs != null && failureStartedAtMs > 0L) {
            val lastSuccessMs = hostSnap?.lastRealTargetSuccessMs ?: 0L
            if (lastSuccessMs > failureStartedAtMs) return false
        }
        return true
    }

    /** Emits whenever [hostId] really answers, and whenever the phone starts over on a fresh connection. */
    public fun signsOfLife(hostId: String): Flow<HostSignsOfLife> {
        val cleanId = normalizeHostId(hostId)
        return state.map { snapshot ->
            HostSignsOfLife(
                lastAnswerAtMs = cleanId?.let { snapshot.hostsById[it]?.lastRealTargetSuccessMs } ?: 0L,
                connectionGeneration = snapshot.generation,
            )
        }.distinctUntilChanged()
    }

    public fun currentEvidenceSeq(hostId: String): Long {
        val cleanId = normalizeHostId(hostId) ?: return 0L
        return state.value.hostsById[cleanId]?.evidenceSeq ?: 0L
    }

    public fun hostSnapshot(hostId: String, nowMs: Long = clockMs()): HostArbitrationSnapshot {
        val cleanId = normalizeHostId(hostId) ?: return newHostEntry("default")
        val raw = state.value.hostsById[cleanId] ?: return newHostEntry(cleanId)
        return materializeCircuitStateLocked(raw, nowMs)
    }

    /**
     * Strong anomalies (`INSTANCE_NOT_REGISTERED` / `TUNNEL_UNAVAILABLE`) or `NOT_RESPONDING` /
     * `OFFLINE` states bypass the 120s fresh-evidence reuse window so active probes verify target
     * liveness immediately instead of trusting stale cache.
     */
    public fun shouldBypassFreshEvidenceReuse(hostId: String, nowMs: Long = clockMs()): Boolean {
        val snap = materializeCircuitStateLocked(hostSnapshot(hostId), nowMs)
        if (snap.healthState == DeviceHealthState.NOT_RESPONDING ||
            snap.healthState == DeviceHealthState.OFFLINE ||
            snap.healthState == DeviceHealthState.RECONNECTING ||
            snap.circuitState == HostCircuitState.CIRCUIT_OPEN ||
            snap.circuitState == HostCircuitState.HALF_OPEN
        ) {
            return true
        }
        val now = clockMs()
        if (snap.unaryStalled(now) && (snap.lastUnaryCheckMs == 0L || now - snap.lastUnaryCheckMs >= unaryWindowMs)) {
            return true
        }
        if (snap.lastAnomalyAtEvidenceSeq >= 0L && snap.lastAnomalyAtEvidenceSeq >= snap.evidenceSeq) {
            return true
        }
        return snap.lastAnomalyAtMs > 0L && snap.lastAnomalyAtMs > snap.lastRealTargetSuccessMs
    }

    /** Returns `true` when [hostId] is already marked offline or its circuit breaker is open. */
    public fun isHostOfflineOrCircuitOpen(hostId: String, nowMs: Long = clockMs()): Boolean {
        val snap = materializeCircuitStateLocked(hostSnapshot(hostId), nowMs)
        return snap.healthState == DeviceHealthState.OFFLINE ||
            snap.circuitState == HostCircuitState.CIRCUIT_OPEN
    }

    /** Returns `true` when per-host circuit breaker is actively open (only pauses non-essential work for [hostId]). */
    public fun isCircuitBreakerOpen(hostId: String, nowMs: Long = clockMs()): Boolean {
        val snap = materializeCircuitStateLocked(hostSnapshot(hostId), nowMs)
        return snap.circuitState == HostCircuitState.CIRCUIT_OPEN && snap.circuitOpenUntilMs > nowMs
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
            val existing = materializeCircuitStateLocked(prev.hostsById[cleanId] ?: newHostEntry(cleanId), nowMs)
            if ((existing.circuitState == HostCircuitState.CIRCUIT_OPEN && existing.circuitOpenUntilMs > nowMs) ||
                existing.halfOpenProbeInFlight
            ) {
                acquired = false
                return@update prev
            }
            acquired = true
            prev.copy(
                hostsById = prev.hostsById + (cleanId to existing.copy(
                    circuitState = if (existing.circuitState == HostCircuitState.CIRCUIT_OPEN || existing.circuitState == HostCircuitState.HALF_OPEN) {
                        HostCircuitState.HALF_OPEN
                    } else {
                        existing.circuitState
                    },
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
                    circuitState = HostCircuitState.HEALTHY,
                    halfOpenProbeInFlight = false,
                    circuitOpenUntilMs = 0L,
                    circuitOpenedAtMs = 0L,
                    circuitBackoffAttempt = 0,
                    halfOpenProbeTimeoutCount = 0,
                )
            } else {
                val backoffAttempt = existing.circuitBackoffAttempt
                val backoffMs = circuitBackoffDelayMs(backoffAttempt, applyJitter = false)
                existing.copy(
                    circuitState = HostCircuitState.CIRCUIT_OPEN,
                    halfOpenProbeInFlight = false,
                    circuitOpenedAtMs = nowMs,
                    circuitOpenUntilMs = max(existing.circuitOpenUntilMs, nowMs + backoffMs),
                    circuitBackoffAttempt = (backoffAttempt + 1).coerceAtMost(CIRCUIT_OPEN_BACKOFF_SCHEDULE_SECONDS.lastIndex),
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
    ): CoalescedProbeOutcome<T> = coalesceProbeDetailedInternal(
        hostId = hostId,
        strength = strength,
        generation = generation,
        allowCrossHostFallback = allowCrossHostFallback,
        preserveLiveCacheOnOffline = preserveLiveCacheOnOffline,
        accountContextHash = accountContextHash,
        channel = channel,
        onLeaderFailure = onLeaderFailure,
        isHalfOpenProbe = false,
        block = block,
    )

    private suspend fun <T> coalesceProbeDetailedInternal(
        hostId: String,
        strength: ProbeStrength,
        generation: Long = currentGeneration,
        allowCrossHostFallback: Boolean = false,
        preserveLiveCacheOnOffline: Boolean = false,
        accountContextHash: String = "",
        channel: String = "",
        onLeaderFailure: ((Throwable) -> Unit)? = null,
        isHalfOpenProbe: Boolean = false,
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
                    isHalfOpenProbe = isHalfOpenProbe,
                    activeWaiters = 1,
                )
                inFlightProbes[key] = created
                if (isHalfOpenProbe) {
                    setHalfOpenProbeInFlight(cleanId, inFlight = true)
                }
                created.job = coalescerScope.launch {
                    val outcome = try {
                        Result.success(block())
                    } catch (e: CancellationException) {
                        Result.failure(e)
                    } catch (e: Throwable) {
                        runCatching { onLeaderFailure?.invoke(e) }
                        Result.failure(e)
                    } finally {
                        withContext(NonCancellable) {
                            coalescerMutex.withLock {
                                removeInFlightEntryLocked(key, created)
                            }
                        }
                    }
                    outcome.fold(
                        onSuccess = { created.deferred.complete(it) },
                        onFailure = { created.deferred.completeExceptionally(it) },
                    )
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
                        lastUnaryCheckMs = if (generation == prev.generation && strength == ProbeStrength.STRONG_E2E &&
                            existingHost.unaryStalled(clockMs())
                        ) clockMs() else existingHost.lastUnaryCheckMs,
                        realProbeAttemptCount = existingHost.realProbeAttemptCount + 1,
                    )),
                )
            }
        }
        val value = try {
            entry.deferred.await()
        } finally {
            withContext(NonCancellable) {
                coalescerMutex.withLock {
                    entry.activeWaiters = (entry.activeWaiters - 1).coerceAtLeast(0)
                    // A half-open probe is owned by coalescerScope and runs to its own budget
                    // even if all waiters leave; ordinary coalesced probes still cancel on last waiter.
                    if (!entry.isHalfOpenProbe && entry.activeWaiters == 0 && !entry.deferred.isCompleted) {
                        entry.job?.cancel()
                        removeInFlightEntryLocked(key, entry)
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
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && snap.discoveryRetryAtMs > nowMs) {
            return recordDecision(
                cleanId = cleanId,
                decision = SmartHeartbeatDecision(
                    kind = HeartbeatDecisionKind.SKIP_PASSIVE_FRESH,
                    nextDelayMs = (snap.discoveryRetryAtMs - nowMs).coerceAtLeast(1_000L),
                    learnedIntervalSec = bucket.learnedIntervalSec,
                    effectiveIntervalSec = effectiveTargetSec,
                    triggerReason = "discovery-backoff",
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

        // Respect server-mandated Retry-After deadlines (429/503) before dispatching active probes.
        val activeRetryAfterUntilMs = maxOf(
            hostSnap.retryAfterUntilMs,
            if (channel == RemoteConnectionChannel.CLOUD_RELAY) snap.relayControlRetryAfterUntilMs else 0L,
        )
        if (activeRetryAfterUntilMs > nowMs) {
            val remainingRetryAfterMs = (activeRetryAfterUntilMs - nowMs).coerceAtLeast(1_000L)
            return recordDecision(
                cleanId = cleanId,
                decision = SmartHeartbeatDecision(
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
        val sessionStallRemainingMs = if (hasActiveRunningChat && cleanChatId.isNotEmpty() &&
            lastChatProgressMs > 0L && !hostSnap.unaryStalled(nowMs)
        ) {
            (sessionCeilingMs - (nowMs - lastChatProgressMs).coerceAtLeast(0L)).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val sessionStallDue = sessionStallRemainingMs == 0L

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
        val materialized = materializeCircuitStateLocked(hostSnap, nowMs)
        val resetReason = materialized.lastPoolResetReason ?: "none"
        val resetScope = materialized.lastPoolResetScope ?: "none"
        return "SmartHeartbeat: adaptive=$adaptiveLabel gen=${snap.generation} " +
            "host=${materialized.hostTag} state=${materialized.healthState.label} " +
            "circuit=${materialized.circuitState.label} reason=${materialized.healthReason} " +
            "src=${materialized.lastProbeSource.label} lastEv=$evKind@$ageLabel list=$listLabel frame=$frameLabel " +
            "learned=${materialized.lastLearnedIntervalSec}s eff=${materialized.lastEffectiveIntervalSec}s " +
            "next=${materialized.lastTriggerReason} learn=+$totalLearnOk/-$totalLearnFail " +
            "probes=${materialized.realProbeAttemptCount} coalesced=${materialized.coalescedProbeCount} " +
            "cacheHits=${materialized.cacheHitCount} skipped=${materialized.skippedPassiveCount} " +
            "unaryStall=${materialized.unaryStalled(nowMs)} staleRej=${materialized.staleRejectedCount} reset=$resetReason($resetScope)"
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
                    "discoveryFailures=${snap.discoveryFailures} discoveryWaitMs=${(snap.discoveryRetryAtMs - nowMs).coerceAtLeast(0L)} " +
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
        public const val CIRCUIT_OPEN_FAILURE_THRESHOLD: Int = 2
        private const val MAX_TRACKED_FAILURE_REQUEST_IDS: Int = 32
        public val CIRCUIT_OPEN_BACKOFF_SCHEDULE_SECONDS: IntArray = intArrayOf(2, 4, 8, 16, 32, 60)
        public const val HALF_OPEN_PROBE_BUDGET_INITIAL_MS: Long = 5_000L
        public const val HALF_OPEN_PROBE_BUDGET_EXTENDED_MS: Long = 10_000L
        public const val HALF_OPEN_PROBE_BUDGET_MAX_MS: Long = 20_000L
        public val HALF_OPEN_PROBE_BUDGET_SCHEDULE_MS: LongArray = longArrayOf(
            HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
            HALF_OPEN_PROBE_BUDGET_EXTENDED_MS,
            HALF_OPEN_PROBE_BUDGET_MAX_MS,
        )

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
