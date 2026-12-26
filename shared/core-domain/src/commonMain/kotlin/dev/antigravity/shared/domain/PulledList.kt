package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.FederatedWorkspaceSyncResult

/** A list of conversations that can be pulled to ask the computer again. */
public enum class PulledList { HOME, SIDEBAR }

/** Whether the one that was asked has answered. Swift twin: `targetReachable` in `executeScopedHostRefresh`. */
internal fun FederatedWorkspaceSyncResult.hasReached(
    hostScope: AgentsHostFilterScope,
    activeHost: RemoteHostInstance?,
): Boolean = when (hostScope) {
    is AgentsHostFilterScope.LocalHost -> succeededInstanceUuids.isNotEmpty()
    AgentsHostFilterScope.AntigravityCloud -> cloudSucceeded || cloudProjects.isNotEmpty()
    AgentsHostFilterScope.AllHosts ->
        activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY ||
            succeededInstanceUuids.isNotEmpty() ||
            (cloudSucceeded && !isMissingAComputer)
}

/** A computer is online and gave no answer. The cloud can't answer for it: its list on the phone is still the old one. */
private val FederatedWorkspaceSyncResult.isMissingAComputer: Boolean
    get() = availableRelayInstances.any { it.status.isReachable && it.uuid !in backgroundSyncInstanceUuids }
