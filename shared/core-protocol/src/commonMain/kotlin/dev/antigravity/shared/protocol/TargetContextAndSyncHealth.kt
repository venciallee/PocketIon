package dev.antigravity.shared.protocol

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.math.max

/**
 * Coroutine-scoped semantic request context propagated from domain/coordinator calls
 * into [AntigravityKmpRpcClient] so every outbound HTTP attempt is scheduled with the
 * right [RequestPurpose] and validated against [TargetContext].
 */
public class RequestPurposeContext(
    public val purpose: RequestPurpose,
    public val targetContext: TargetContext? = null,
) : AbstractCoroutineContextElement(Key) {
    public companion object Key : CoroutineContext.Key<RequestPurposeContext>
}

/**
 * Semantic business purpose attached to every outbound RPC so the scheduler,
 * health tracker, and diagnostics can distinguish interactive/approval work
 * from background preloads or metadata.
 */
public enum class RequestPurpose {
    /** User send, approve, reject, or cancel (P0-Interactive). */
    INTERACTIVE_WRITE,
    /** Approval discovery or bounded running-session catch-up (P0-Sync). */
    APPROVAL_DISCOVERY,
    /** Pre-submit or stale approval verification (P0-Sync). */
    APPROVAL_VERIFY,
    /** Active chat first load and latest message catch-up (P1). */
    ACTIVE_CHAT_SYNC,
    /** Host status verification and summary refresh (P2). */
    SUMMARY_SYNC,
    /** User-initiated earlier history scroll (P3). */
    HISTORY_PAGE,
    /** Idle speculative preload (P4). */
    PRELOAD,
    /** Config, repo, workspace, and non-critical metadata (P5). */
    METADATA,
    /** Auth, tunnel recovery, and lightweight connectivity control. */
    CONNECTIVITY_CONTROL,
}

/**
 * Explicit target identity bound to every business request at creation time and
 * validated across scheduling, dispatch, response arrival, and state commit.
 */
public data class TargetContext(
    public val accountId: String = "default",
    public val hostId: String,
    public val generation: Long,
    public val cascadeId: String? = null,
    public val requestPurpose: RequestPurpose,
) {
    public fun matchesTarget(currentHostId: String?, currentGeneration: Long): Boolean {
        val normalizedHost = hostId.trim()
        val current = currentHostId?.trim().orEmpty()
        if (normalizedHost.isEmpty() || current.isEmpty()) return false
        return normalizedHost == current && generation == currentGeneration
    }

    public fun belongsToHost(candidateHostId: String?): Boolean {
        val normalizedHost = hostId.trim()
        val candidate = candidateHostId?.trim().orEmpty()
        return normalizedHost.isNotEmpty() && normalizedHost == candidate
    }
}

/** Transport-layer reachability state for a specific host. */
public enum class HostTransportState(public val label: String) {
    ONLINE("online"),
    DEGRADED("degraded"),
    HALF_OPEN("half-open"),
    OFFLINE("offline"),
    UNAVAILABLE("unavailable"),
}

/**
 * Business-data synchronization state for a specific host, strictly separated from
 * transport connectivity so list-online or heartbeat-ok never masks stale approvals.
 */
public enum class HostBusinessSyncState(public val label: String) {
    UNKNOWN("unknown"),
    SYNCING("syncing"),
    FRESH("fresh"),
    STALE("stale"),
    DEGRADED("degraded"),
    /** Display only: the tunnel dropped and the host is being checked. See [HostSyncHealth.reconnecting]. */
    RECONNECTING("reconnecting"),
    UNAVAILABLE("unavailable"),
    ;

    /** Nothing can be sent to the host right now. */
    public val isConnectionLost: Boolean get() = this == RECONNECTING || this == UNAVAILABLE
}

/**
 * Unified per-host connection + business-sync health snapshot.
 */
public data class HostSyncHealth(
    public val hostId: String,
    public val connectionGeneration: Long = 0L,
    public val transportState: HostTransportState = HostTransportState.OFFLINE,
    public val syncState: HostBusinessSyncState = HostBusinessSyncState.UNKNOWN,
    public val lastTargetRpcSuccessAt: Long? = null,
    public val lastStreamFrameAt: Long? = null,
    public val lastSummaryVerifiedAt: Long? = null,
    public val lastApprovalVerifiedAt: Long? = null,
    public val pendingCatchUpCount: Int = 0,
    public val staleConversationCount: Int = 0,
    public val consecutiveSyncFailures: Int = 0,
    public val authInvalidated: Boolean = false,
    public val streamHealthy: Boolean = false,
    public val lastFailureReason: String? = null,
    /** The tunnel to a host that was reachable dropped. Ends when the host answers or is confirmed offline. */
    public val reconnecting: Boolean = false,
) {
    /** When the computer last answered. `null` when it hasn't since the app started. */
    public val lastHeardAt: Long?
        get() = listOfNotNull(lastTargetRpcSuccessAt, lastStreamFrameAt, lastSummaryVerifiedAt, lastApprovalVerifiedAt).maxOrNull()
}

/**
 * Thread-safe per-host tracker separating transport reachability from verified
 * business-data freshness.
 *
 * Hard invariants:
 * - Heartbeat/probe success NEVER resets [HostSyncHealth.lastApprovalVerifiedAt] or [HostSyncHealth.lastSummaryVerifiedAt].
 * - Host-list refresh NEVER marks [HostBusinessSyncState.FRESH] or updates verification timestamps.
 * - Host B's events NEVER mutate Host A's [HostSyncHealth].
 * - Stream open without a real business frame NEVER marks catch-up complete.
 * - Local cache hits NEVER count as server verification.
 */
public class HostSyncHealthTracker(
    private val clockMs: () -> Long = { currentTimeMillis() },
    private val runningStaleThresholdMs: Long = DEFAULT_RUNNING_STALE_THRESHOLD_MS,
    private val streamSilenceThresholdMs: Long = DEFAULT_STREAM_SILENCE_THRESHOLD_MS,
) {
    private val _hosts = MutableStateFlow<Map<String, HostSyncHealth>>(emptyMap())
    public val hostsFlow: StateFlow<Map<String, HostSyncHealth>> = _hosts.asStateFlow()

    /** Called once when a reachable host loses its tunnel. The receiver must end it by probing the host. */
    @kotlin.concurrent.Volatile
    public var onReconnectStarted: ((hostId: String) -> Unit)? = null

    /** Called when a host that was not known to be reachable gives real evidence that it is. */
    @kotlin.concurrent.Volatile
    public var onHostReachable: ((hostId: String) -> Unit)? = null

    public fun snapshot(hostId: String): HostSyncHealth {
        val key = normalizeHostKey(hostId)
        return _hosts.value[key] ?: HostSyncHealth(hostId = key)
    }

    public fun allSnapshots(): Map<String, HostSyncHealth> = _hosts.value

    public fun currentGeneration(hostId: String): Long = snapshot(hostId).connectionGeneration

    /**
     * Advances a host's connection generation (on explicit host switch or re-registration).
     * Resets stream health and moves [HostBusinessSyncState] out of FRESH so the new
     * generation must re-verify summaries and approvals before claiming freshness.
     */
    public fun advanceGeneration(hostId: String, markSyncing: Boolean = true): Long {
        val key = normalizeHostKey(hostId)
        var nextGen = 1L
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            nextGen = current.connectionGeneration + 1L
            val nextSync = when {
                current.authInvalidated -> HostBusinessSyncState.UNAVAILABLE
                markSyncing -> HostBusinessSyncState.SYNCING
                else -> HostBusinessSyncState.UNKNOWN
            }
            prev + (
                key to current.copy(
                    connectionGeneration = nextGen,
                    syncState = nextSync,
                    streamHealthy = false,
                    lastStreamFrameAt = null,
                )
            )
        }
        return nextGen
    }

    /**
     * Updates transport state ONLY. Never marks business data fresh or updates verification timestamps.
     */
    public fun recordTransportState(
        hostId: String,
        transportState: HostTransportState,
        generation: Long? = null,
    ) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            val nextSync = when {
                current.authInvalidated -> HostBusinessSyncState.UNAVAILABLE
                transportState == HostTransportState.OFFLINE || transportState == HostTransportState.UNAVAILABLE ->
                    HostBusinessSyncState.UNAVAILABLE
                transportState == HostTransportState.DEGRADED || transportState == HostTransportState.HALF_OPEN ->
                    if (current.syncState == HostBusinessSyncState.FRESH) HostBusinessSyncState.DEGRADED else current.syncState
                else -> current.syncState
            }
            val nextStreamHealthy = if (transportState == HostTransportState.ONLINE) current.streamHealthy else false
            prev + (
                key to current.copy(
                    transportState = transportState,
                    syncState = nextSync,
                    streamHealthy = nextStreamHealthy,
                )
            )
        }
    }

    /**
     * Records that a host list or handshake reported [hostId] offline. A tunnel that just dropped looks the
     * same there, so a host that is being checked stays [HostSyncHealth.reconnecting] until the check ends.
     */
    public fun recordHostListOfflineHint(hostId: String) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (current.reconnecting) return@updateHosts prev
            val isDrop = !current.authInvalidated && wasReachable(current)
            prev + (
                key to current.copy(
                    transportState = if (isDrop) HostTransportState.UNAVAILABLE else HostTransportState.OFFLINE,
                    syncState = HostBusinessSyncState.UNAVAILABLE,
                    streamHealthy = false,
                    lastFailureReason = if (isDrop) "host-list-offline" else current.lastFailureReason,
                    reconnecting = isDrop,
                )
            )
        }
    }

    /** Ends [HostSyncHealth.reconnecting] as offline. Does nothing when the host answered in the meantime. */
    public fun confirmOffline(hostId: String) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key]?.takeIf { it.reconnecting } ?: return@updateHosts prev
            prev + (
                key to current.copy(
                    transportState = HostTransportState.OFFLINE,
                    syncState = HostBusinessSyncState.UNAVAILABLE,
                    streamHealthy = false,
                )
            )
        }
    }

    /**
     * Records weak list-online evidence (`ListInstances`). Never upgrades [syncState] to FRESH
     * and never updates `lastSummaryVerifiedAt` or `lastApprovalVerifiedAt`.
     */
    public fun recordHostListOnlineHint(hostId: String, generation: Long? = null) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            if (current.authInvalidated) return@updateHosts prev
            val nextTransport = if (current.transportState == HostTransportState.OFFLINE ||
                current.transportState == HostTransportState.UNAVAILABLE
            ) {
                HostTransportState.HALF_OPEN
            } else {
                current.transportState
            }
            val nextSync = if (current.syncState == HostBusinessSyncState.UNAVAILABLE) {
                HostBusinessSyncState.STALE
            } else {
                current.syncState
            }
            prev + (
                key to current.copy(
                    transportState = nextTransport,
                    syncState = nextSync,
                )
            )
        }
    }

    /**
     * Records a lightweight connectivity probe or heartbeat success for [hostId].
     * Explicitly forbidden from resetting `lastSummaryVerifiedAt` or `lastApprovalVerifiedAt`.
     */
    public fun recordHeartbeatProbeSuccess(
        hostId: String,
        nowMs: Long = clockMs(),
        generation: Long? = null,
    ) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            val nextSync = when {
                current.authInvalidated -> HostBusinessSyncState.UNAVAILABLE
                current.syncState == HostBusinessSyncState.UNAVAILABLE -> HostBusinessSyncState.STALE
                else -> current.syncState
            }
            prev + (
                key to current.copy(
                    transportState = HostTransportState.ONLINE,
                    syncState = nextSync,
                    lastTargetRpcSuccessAt = max(current.lastTargetRpcSuccessAt ?: 0L, nowMs),
                )
            )
        }
    }

    /**
     * Records an actual business RPC success strictly for [context.hostId] if generation matches.
     */
    public fun recordTargetRpcSuccess(
        context: TargetContext,
        nowMs: Long = clockMs(),
    ) {
        val key = normalizeHostKey(context.hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key, connectionGeneration = context.generation)
            if (context.generation > 0L && current.connectionGeneration > 0L &&
                context.generation < current.connectionGeneration
            ) {
                return@updateHosts prev
            }
            val nextSync = when {
                current.authInvalidated -> HostBusinessSyncState.UNAVAILABLE
                current.syncState == HostBusinessSyncState.UNAVAILABLE -> HostBusinessSyncState.SYNCING
                else -> current.syncState
            }
            prev + (
                key to current.copy(
                    transportState = HostTransportState.ONLINE,
                    syncState = nextSync,
                    lastTargetRpcSuccessAt = max(current.lastTargetRpcSuccessAt ?: 0L, nowMs),
                    consecutiveSyncFailures = 0,
                    lastFailureReason = null,
                )
            )
        }
    }

    /**
     * Records that a stream socket opened. Does NOT mark catch-up complete or FRESH
     * until valid business frames arrive.
     */
    public fun recordStreamConnected(hostId: String, generation: Long? = null) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            val nextSync = when {
                current.authInvalidated -> HostBusinessSyncState.UNAVAILABLE
                current.syncState == HostBusinessSyncState.FRESH -> HostBusinessSyncState.FRESH
                else -> HostBusinessSyncState.SYNCING
            }
            prev + (
                key to current.copy(
                    syncState = nextSync,
                )
            )
        }
    }

    /**
     * Records a live stream frame strictly for [hostId].
     */
    public fun recordStreamFrame(
        hostId: String,
        hasBusinessPayload: Boolean = true,
        nowMs: Long = clockMs(),
        generation: Long? = null,
    ) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            val nextSummaryVerified = if (hasBusinessPayload) {
                max(current.lastSummaryVerifiedAt ?: 0L, nowMs)
            } else {
                current.lastSummaryVerifiedAt
            }
            val nextSync = when {
                current.authInvalidated -> HostBusinessSyncState.UNAVAILABLE
                current.pendingCatchUpCount > 0 || current.staleConversationCount > 0 -> HostBusinessSyncState.SYNCING
                hasBusinessPayload -> HostBusinessSyncState.FRESH
                else -> current.syncState
            }
            prev + (
                key to current.copy(
                    transportState = HostTransportState.ONLINE,
                    streamHealthy = true,
                    lastStreamFrameAt = max(current.lastStreamFrameAt ?: 0L, nowMs),
                    lastSummaryVerifiedAt = nextSummaryVerified,
                    consecutiveSyncFailures = 0,
                    lastFailureReason = null,
                    syncState = nextSync,
                )
            )
        }
    }

    public fun recordStreamDisconnected(
        hostId: String,
        reason: String? = null,
        generation: Long? = null,
    ) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            val nextSync = when {
                current.authInvalidated -> HostBusinessSyncState.UNAVAILABLE
                current.transportState == HostTransportState.OFFLINE ||
                    current.transportState == HostTransportState.UNAVAILABLE -> HostBusinessSyncState.UNAVAILABLE
                else -> HostBusinessSyncState.DEGRADED
            }
            prev + (
                key to current.copy(
                    streamHealthy = false,
                    syncState = nextSync,
                    lastFailureReason = reason ?: current.lastFailureReason,
                )
            )
        }
    }

    public fun recordSyncStarted(hostId: String, generation: Long? = null) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            if (current.authInvalidated) return@updateHosts prev
            prev + (key to current.copy(syncState = HostBusinessSyncState.SYNCING))
        }
    }

    /**
     * Records summary reconciliation. Cache hits (`fromCache == true`) are strictly ignored.
     */
    public fun recordSummaryVerified(
        hostId: String,
        fromCache: Boolean = false,
        nowMs: Long = clockMs(),
        generation: Long? = null,
    ) {
        if (fromCache) return
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            val updated = current.copy(
                transportState = HostTransportState.ONLINE,
                lastTargetRpcSuccessAt = max(current.lastTargetRpcSuccessAt ?: 0L, nowMs),
                lastSummaryVerifiedAt = max(current.lastSummaryVerifiedAt ?: 0L, nowMs),
                consecutiveSyncFailures = 0,
                authInvalidated = false,
                lastFailureReason = null,
            )
            prev + (key to updated.copy(syncState = computeSyncState(updated, nowMs, hasRunningConversations = updated.staleConversationCount > 0 || updated.pendingCatchUpCount > 0)))
        }
    }

    /**
     * Records approval verification (from live steps or authoritative summary/stream confirmation).
     * Cache hits (`fromCache == true`) are strictly ignored.
     */
    public fun recordApprovalVerified(
        hostId: String,
        fromCache: Boolean = false,
        pendingCatchUpCount: Int? = null,
        staleConversationCount: Int? = null,
        nowMs: Long = clockMs(),
        generation: Long? = null,
    ) {
        if (fromCache) return
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            val nextPending = pendingCatchUpCount ?: current.pendingCatchUpCount
            val nextStale = staleConversationCount ?: current.staleConversationCount
            val updated = current.copy(
                transportState = HostTransportState.ONLINE,
                lastTargetRpcSuccessAt = max(current.lastTargetRpcSuccessAt ?: 0L, nowMs),
                lastApprovalVerifiedAt = max(current.lastApprovalVerifiedAt ?: 0L, nowMs),
                pendingCatchUpCount = nextPending.coerceAtLeast(0),
                staleConversationCount = nextStale.coerceAtLeast(0),
                consecutiveSyncFailures = 0,
                authInvalidated = false,
                lastFailureReason = null,
            )
            prev + (key to updated.copy(syncState = computeSyncState(updated, nowMs, hasRunningConversations = nextPending > 0 || nextStale > 0)))
        }
    }

    public fun recordSyncFailure(
        hostId: String,
        reason: String,
        isTunnelUnavailable: Boolean = false,
        isAuthInvalidated: Boolean = false,
        nowMs: Long = clockMs(),
        generation: Long? = null,
    ) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            if (isStaleGeneration(current, generation)) return@updateHosts prev
            val nextFailures = current.consecutiveSyncFailures + 1
            val nextAuthInvalid = current.authInvalidated || isAuthInvalidated
            val nextTransport = when {
                nextAuthInvalid -> HostTransportState.UNAVAILABLE
                isTunnelUnavailable -> HostTransportState.UNAVAILABLE
                nextFailures >= 2 -> HostTransportState.DEGRADED
                else -> current.transportState
            }
            val nextSync = when {
                nextAuthInvalid || isTunnelUnavailable -> HostBusinessSyncState.UNAVAILABLE
                nextFailures < 2 -> syncStateAfterFirstFailure(current, nowMs)
                !current.streamHealthy -> HostBusinessSyncState.DEGRADED
                else -> HostBusinessSyncState.STALE
            }
            prev + (
                key to current.copy(
                    transportState = nextTransport,
                    syncState = nextSync,
                    consecutiveSyncFailures = nextFailures,
                    authInvalidated = nextAuthInvalid,
                    streamHealthy = if (isTunnelUnavailable || nextAuthInvalid) false else current.streamHealthy,
                    lastFailureReason = reason,
                    reconnecting = current.reconnecting || (isTunnelUnavailable && wasReachable(current)),
                )
            )
        }
    }

    public fun clearAuthInvalidated(hostId: String) {
        val key = normalizeHostKey(hostId)
        updateHosts(key) { prev ->
            val current = prev[key] ?: return@updateHosts prev
            if (!current.authInvalidated) return@updateHosts prev
            prev + (
                key to current.copy(
                    authInvalidated = false,
                    syncState = HostBusinessSyncState.UNKNOWN,
                )
            )
        }
    }

    public fun updateConversationCounts(
        hostId: String,
        pendingCatchUpCount: Int,
        staleConversationCount: Int,
        hasRunningConversations: Boolean,
        nowMs: Long = clockMs(),
    ): HostSyncHealth {
        val key = normalizeHostKey(hostId)
        var result = HostSyncHealth(hostId = key)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            val updated = current.copy(
                pendingCatchUpCount = pendingCatchUpCount.coerceAtLeast(0),
                staleConversationCount = staleConversationCount.coerceAtLeast(0),
            )
            result = updated.copy(syncState = computeSyncState(updated, nowMs, hasRunningConversations))
            prev + (key to result)
        }
        return result
    }

    public fun evaluateStaleness(
        hostId: String,
        hasRunningConversations: Boolean,
        nowMs: Long = clockMs(),
    ): HostSyncHealth {
        val key = normalizeHostKey(hostId)
        var result = HostSyncHealth(hostId = key)
        updateHosts(key) { prev ->
            val current = prev[key] ?: HostSyncHealth(hostId = key)
            val computed = computeSyncState(current, nowMs, hasRunningConversations)
            result = if (computed == current.syncState) current else current.copy(syncState = computed)
            prev + (key to result)
        }
        return result
    }

    /**
     * One failed background read says little about the host, so keep judging it by its other evidence.
     * A second failure in a row marks it delayed.
     */
    private fun syncStateAfterFirstFailure(health: HostSyncHealth, nowMs: Long): HostBusinessSyncState = when {
        health.lastStreamFrameAt != null && !health.streamHealthy -> HostBusinessSyncState.DEGRADED
        health.lastSummaryVerifiedAt == null && health.lastApprovalVerifiedAt == null -> HostBusinessSyncState.UNKNOWN
        // The sync attempt is over, so never report SYNCING from here.
        else -> computeSyncState(
            health.copy(syncState = HostBusinessSyncState.STALE),
            nowMs,
            hasRunningConversations = true,
        )
    }

    private fun computeSyncState(
        health: HostSyncHealth,
        nowMs: Long,
        hasRunningConversations: Boolean,
    ): HostBusinessSyncState {
        if (health.authInvalidated) return HostBusinessSyncState.UNAVAILABLE
        if (health.transportState == HostTransportState.OFFLINE ||
            health.transportState == HostTransportState.UNAVAILABLE
        ) {
            return HostBusinessSyncState.UNAVAILABLE
        }
        if (health.consecutiveSyncFailures >= 2 && !health.streamHealthy) {
            return HostBusinessSyncState.DEGRADED
        }
        val lastSummary = health.lastSummaryVerifiedAt
        val lastApproval = health.lastApprovalVerifiedAt
        val lastStream = health.lastStreamFrameAt
        val summaryAge = if (lastSummary != null) (nowMs - lastSummary).coerceAtLeast(0L) else Long.MAX_VALUE
        val approvalAge = if (lastApproval != null) (nowMs - lastApproval).coerceAtLeast(0L) else Long.MAX_VALUE
        val streamAge = if (lastStream != null) (nowMs - lastStream).coerceAtLeast(0L) else Long.MAX_VALUE

        if (!health.streamHealthy && (health.pendingCatchUpCount > 0 || health.staleConversationCount > 0)) {
            return HostBusinessSyncState.DEGRADED
        }
        if (health.staleConversationCount > 0 || health.pendingCatchUpCount > 0) {
            return if (health.syncState == HostBusinessSyncState.SYNCING) {
                HostBusinessSyncState.SYNCING
            } else {
                HostBusinessSyncState.STALE
            }
        }
        if (hasRunningConversations) {
            val latestBusinessAge = minOf(approvalAge, summaryAge)
            if (latestBusinessAge > runningStaleThresholdMs) {
                return if (!health.streamHealthy || streamAge > streamSilenceThresholdMs) {
                    HostBusinessSyncState.DEGRADED
                } else {
                    HostBusinessSyncState.STALE
                }
            }
        }
        if (health.streamHealthy && streamAge > streamSilenceThresholdMs && summaryAge > streamSilenceThresholdMs) {
            return HostBusinessSyncState.STALE
        }
        if (lastSummary == null && lastApproval == null) {
            return if (health.syncState == HostBusinessSyncState.SYNCING) {
                HostBusinessSyncState.SYNCING
            } else {
                HostBusinessSyncState.UNKNOWN
            }
        }
        if (health.transportState == HostTransportState.HALF_OPEN || health.transportState == HostTransportState.DEGRADED) {
            return HostBusinessSyncState.DEGRADED
        }
        return HostBusinessSyncState.FRESH
    }

    /** Applies [transform], keeps [HostSyncHealth.reconnecting] in line with the transport and reports its changes. */
    private inline fun updateHosts(
        key: String,
        transform: (Map<String, HostSyncHealth>) -> Map<String, HostSyncHealth>,
    ) {
        var before: HostSyncHealth? = null
        var after: HostSyncHealth? = null
        _hosts.update { prev ->
            val next = transform(prev)
            val health = next[key]
            val isSettled = health != null && health.reconnecting && (
                health.authInvalidated ||
                    health.transportState == HostTransportState.ONLINE ||
                    health.transportState == HostTransportState.OFFLINE
                )
            val settled = if (health != null && isSettled) health.copy(reconnecting = false) else health
            before = prev[key]
            after = settled
            if (health != null && settled != null && isSettled) next + (key to settled) else next
        }
        if (after?.reconnecting == true && before?.reconnecting != true) onReconnectStarted?.invoke(key)
        if (after?.transportState == HostTransportState.ONLINE && before?.transportState != HostTransportState.ONLINE) {
            onHostReachable?.invoke(key)
        }
    }

    /** Only a host that has answered before can be reconnecting; any other one is simply unavailable. */
    private fun wasReachable(health: HostSyncHealth): Boolean = when (health.transportState) {
        HostTransportState.ONLINE -> true
        HostTransportState.DEGRADED -> health.lastTargetRpcSuccessAt != null || health.lastStreamFrameAt != null
        HostTransportState.HALF_OPEN, HostTransportState.OFFLINE, HostTransportState.UNAVAILABLE -> false
    }

    private fun isStaleGeneration(current: HostSyncHealth, generation: Long?): Boolean {
        return generation != null && generation > 0L &&
            current.connectionGeneration > 0L &&
            generation < current.connectionGeneration
    }

    private fun normalizeHostKey(hostId: String): String =
        hostId.trim().ifEmpty { "default-host" }

    public companion object {
        public const val DEFAULT_RUNNING_STALE_THRESHOLD_MS: Long = 30_000L
        public const val DEFAULT_STREAM_SILENCE_THRESHOLD_MS: Long = 45_000L
    }
}
