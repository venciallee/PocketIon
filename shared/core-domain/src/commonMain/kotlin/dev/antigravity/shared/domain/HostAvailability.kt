package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel

// Which computers can take work, and which can be removed.
// Swift twin: `AntigravitySessionStore+HostAvailability.swift`.

private val ConnectionState.isCloudReachable: Boolean
    get() = when {
        !hasPairedBackend -> true
        !isDeviceNetworkReachable -> false
        activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY -> isCloudOnline && !requiresCloudSignIn
        else -> isConnected && activeHost?.isOnline == true
    }

/** Whether the computer (or Cloud) that owns [project] can take work right now. */
public fun ConnectionState.isProjectHostReachable(project: ProjectWorkspace): Boolean =
    if (project.runtime == ProjectRuntimeTarget.CLOUD) {
        isCloudReachable
    } else {
        isLocalHostOnline(project.originInstanceUuid, project.hostName)
    }

/**
 * `true` when All Hosts has somewhere online to send work, so a project cached from an offline
 * computer must not become the default.
 */
private fun ConnectionState.hasReachableHostInAllHostsScope(scope: AgentsHostFilterScope): Boolean =
    scope is AgentsHostFilterScope.AllHosts && (hasAnyOnlineLocalHost || isCloudReachable)

/** The project the composer targets until the user picks one. `null` means No Project. */
public fun ConnectionState.defaultProject(
    scopedProjects: List<ProjectWorkspace>,
    scope: AgentsHostFilterScope = selectedHostScope,
): ProjectWorkspace? =
    if (hasReachableHostInAllHostsScope(scope)) {
        scopedProjects.firstOrNull(::isProjectHostReachable)
    } else {
        scopedProjects.firstOrNull()
    }

/** Whether an automatically chosen [project] should give way to one on an online host. */
internal fun ConnectionState.isStrandedDefaultProject(
    project: ProjectWorkspace,
    scope: AgentsHostFilterScope,
): Boolean = hasReachableHostInAllHostsScope(scope) && !isProjectHostReachable(project)

/**
 * Whether the account's relay has a record of this host to delete. Direct (LAN / Tailscale)
 * computers exist only on this device.
 */
internal fun ConnectionState.isAccountRelayHost(instanceId: String): Boolean {
    if (availableRelayInstances.any { it.uuid == instanceId }) return true
    val known = knownHosts.firstOrNull { it.instanceId == instanceId }
    val channel = when {
        known != null -> known.channel
        instanceId.startsWith("direct-", ignoreCase = true) -> RemoteConnectionChannel.DIRECT_HOST
        else -> activeHost?.channel
    }
    return channel == RemoteConnectionChannel.CLOUD_RELAY
}

/** The direct computer in use is the saved session itself: leaving it is "Sign Out & Disconnect", not removal. */
public fun ConnectionState.canRemoveOfflineHost(instanceId: String): Boolean =
    activeHost?.instanceId != instanceId || activeHost.channel != RemoteConnectionChannel.DIRECT_HOST

/** Identity of a direct (LAN / Tailscale) computer, derived from the address it was paired with. */
internal fun directHostInstanceId(endpointUrl: String): String {
    val address = endpointUrl.trim().substringAfter("://").substringBefore('/').substringBefore(':')
    return "direct-${address.ifEmpty { "mac" }}"
}
