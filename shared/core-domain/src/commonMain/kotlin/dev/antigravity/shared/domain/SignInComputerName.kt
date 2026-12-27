package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CloudRelaySignInWords
import dev.antigravity.shared.model.RemoteHostInstance

/**
 * The computer that a sign-in at [relayUrl] leads to, by the name the app has for it. `null` when it has none, as right
 * after the QR code of another computer was scanned: a wrong name is worse than none.
 * Swift twin: `AntigravitySessionStore+SignIn.swift`.
 */
public fun ConnectionState.signInComputerName(relayUrl: String): String? {
    val target = RemoteHostInstance.parseRemoteControlTarget(relayUrl)
    // A short link names its computer only when it has been followed.
    if (target?.requiresRedirectResolution == true) return null
    val id = target?.instanceId.orEmpty()
    if (id.isNotEmpty()) return nameOf(id)
    // Without a paired computer none is open: `activeHost` is then what an earlier attempt has left behind.
    return if (hasPairedBackend) CloudRelaySignInWords.computerName(activeHost?.hostname) else null
}

/** The computer it connects to now, else the open one. `null` while the app has no name for it. */
public val ConnectionState.connectingComputerName: String?
    get() {
        val target = connectingHost.takeIf { isConnecting } ?: activeHost ?: return null
        return CloudRelaySignInWords.computerName(target.hostname) ?: nameOf(target.instanceId)
    }

internal fun ConnectionState.nameOf(id: String): String? = listOf(
    activeHost?.takeIf { it.instanceId == id }?.hostname,
    availableRelayInstances.firstOrNull { it.uuid == id }?.name,
    knownHosts.firstOrNull { it.instanceId == id }?.hostname,
).firstNotNullOfOrNull(CloudRelaySignInWords::computerName)
