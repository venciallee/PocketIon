package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.protocol.HostBusinessSyncState

/**
 * Whether the conversations shown for [scope] are known to be old or missing. A computer that is
 * offline ([scopeState]), or a sign-in that has expired, already has its own notice.
 */
public fun ConversationSyncState.isListMissing(
    scope: AgentsHostFilterScope,
    scopeState: HostBusinessSyncState,
    connection: ConnectionState,
): Boolean {
    if (connection.isDemoMode || !connection.hasPairedBackend || connection.requiresCloudSignIn) return false
    if (scopeState == HostBusinessSyncState.UNAVAILABLE) return false
    return when (scope) {
        is AgentsHostFilterScope.LocalHost -> "host:${scope.id}" in failedListStartedAtByHostKey
        AgentsHostFilterScope.AllHosts -> connection.connectedHostIds().any { "host:$it" in failedListStartedAtByHostKey }
        AgentsHostFilterScope.AntigravityCloud -> false
    }
}

/** A computer that is connected directly is not among the relay instances. */
private fun ConnectionState.connectedHostIds(): List<String> {
    val direct = activeHost?.takeIf { it.channel != RemoteConnectionChannel.CLOUD_RELAY }
    return availableRelayInstances.filter { it.status.isReachable }.map { it.uuid } + listOfNotNull(direct?.instanceId)
}

/** Whether the lists of [scope] are being asked for right now, by the user or by the app itself. */
public fun ConversationSyncState.isReloadingLists(scope: AgentsHostFilterScope): Boolean =
    DeviceSwitchTelemetryRecorder.scopeHostKey(scope) in refreshingScopeKeys

/**
 * Books which lists a refresh brought and which it did not. Refreshes overlap, so one that failed late
 * says nothing about a list that another one has brought since it started.
 */
internal fun ConversationSyncState.withListOutcome(
    arrived: Set<String>,
    missing: Set<String>,
    startedAtMs: Long,
    nowMs: Long,
): ConversationSyncState {
    val stillMissing = (missing - arrived)
        .filter { (confirmedSyncedAtByHostKey[it] ?: 0L) <= startedAtMs }
        .associateWith { maxOf(failedListStartedAtByHostKey[it] ?: 0L, startedAtMs) }
    return copy(
        confirmedSyncedAtByHostKey = confirmedSyncedAtByHostKey + arrived.associateWith { nowMs },
        failedListStartedAtByHostKey = failedListStartedAtByHostKey - arrived + stillMissing,
    )
}
