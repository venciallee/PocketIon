package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.ConversationPlace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth

/** Why a computer is being tried or can't be reached, for the word next to its name. */
public enum class HostStatusReason { NONE, RECONNECTING, NO_NETWORK, SIGN_IN }

public data class HostStatusInput(
    public val fact: HostFact,
    public val reason: HostStatusReason = HostStatusReason.NONE,
    /** Another computer was picked: its first answer is on the way, whatever was shown of it before. */
    public val isPicked: Boolean = false,
) {
    /** For a computer that was found just now, before its settler has seen it. */
    public fun shownAtOnce(): HostStatusShown = HostStatusBoard().next(mapOf("" to this), now = 0).shown.getValue("")
}

public data class HostStatusShown(
    public val state: HostShown,
    public val reason: HostStatusReason = HostStatusReason.NONE,
) {
    /** It is lost or tried again, but not for long enough to show it. Whatever explains that waits as well. */
    public fun isLossTooShortToShow(known: HostStatusInput): Boolean =
        (known.fact == HostFact.OFFLINE || known.fact == HostFact.TRYING) && state != HostShown.OFFLINE && state != HostShown.TRYING

    /** The same for "Where it runs", which only says whether the computer can be reached. */
    public val place: ConversationPlace.State
        get() = when (state) {
            HostShown.ONLINE, HostShown.CATCHING_UP, HostShown.SYNCING, HostShown.DELAYED -> ConversationPlace.State.ONLINE
            HostShown.TRYING -> ConversationPlace.State.RECONNECTING
            HostShown.OFFLINE -> ConversationPlace.State.OFFLINE
        }

    /**
     * On a page that wasn't sent yet. Send follows the fact, the words wait like the capsule does: a loss that is over in a
     * moment is not worth another page. Whenever they say that the computer is gone, Send is off as well.
     */
    public fun forUnsentPage(isSendBlocked: Boolean, isTooShortToShow: Boolean, hasInternet: Boolean): HostStatusShown = when {
        !isSendBlocked -> if (state == HostShown.OFFLINE) HostStatusShown(HostShown.ONLINE) else this
        isTooShortToShow -> this
        !hasInternet -> HostStatusShown(HostShown.OFFLINE, HostStatusReason.NO_NETWORK)
        else -> HostStatusShown(HostShown.OFFLINE, if (state == HostShown.OFFLINE) reason else HostStatusReason.NONE)
    }
}

/**
 * One [HostStatusSettler] for each computer, one for the cloud and one for all of them, by [statusKey].
 * The waits belong to the computer: picking another one shows that one as it stands.
 * Swift twin: `HostStatusBoard.swift`, same cases.
 */
public data class HostStatusBoard(
    private val settlers: Map<String, HostStatusSettler> = emptyMap(),
    public val shown: Map<String, HostStatusShown> = emptyMap(),
) {
    /** When to ask again without a new fact, or null. */
    public val wakeAtMs: Long?
        get() = settlers.values.mapNotNull { it.wakeAtMs }.minOrNull()

    /** A computer that isn't among [inputs] any more is forgotten. */
    public fun next(inputs: Map<String, HostStatusInput>, now: Long): HostStatusBoard {
        val nextSettlers = inputs.mapValues { (key, input) -> (settlers[key] ?: HostStatusSettler()).next(input.fact, now) }
        val nextShown = inputs.mapNotNull { (key, input) ->
            nextSettlers.getValue(key).shown?.let { key to HostStatusShown(it, reasonFor(it, input, shown[key])) }
        }.toMap()
        return HostStatusBoard(nextSettlers, nextShown)
    }

    /** For the way back into the app: everything stays as it is shown, and every wait starts anew. */
    public fun withoutWaits(): HostStatusBoard = copy(settlers = settlers.mapValues { (_, settler) -> HostStatusSettler(settler.shown) })

    /** The reason belongs to what is shown, not to what is known: a ring that is held keeps its own. */
    private fun reasonFor(state: HostShown, input: HostStatusInput, before: HostStatusShown?): HostStatusReason = when {
        state == HostShown.TRYING && input.fact == HostFact.TRYING -> when {
            input.isPicked || input.reason != HostStatusReason.NONE -> input.reason
            // The first ring turns, or goes on turning. After any other state the computer is tried again.
            before == null || before == HostStatusShown(HostShown.TRYING) -> HostStatusReason.NONE
            else -> HostStatusReason.RECONNECTING
        }
        state == HostShown.OFFLINE && input.fact == HostFact.OFFLINE -> input.reason
        state == before?.state -> before.reason
        else -> HostStatusReason.NONE
    }
}

/** A computer that was paired without an id is known by its name. */
public val AgentsHostFilterScope.statusKey: String
    get() = when (this) {
        AgentsHostFilterScope.AllHosts -> "all"
        AgentsHostFilterScope.AntigravityCloud -> "cloud"
        is AgentsHostFilterScope.LocalHost -> "host:" + id.ifBlank { name }
    }

/** What is known about [scope] right now. Connecting wins over syncing. */
public fun ConnectionState.hostStatusInput(
    scope: AgentsHostFilterScope,
    health: Map<String, HostSyncHealth>,
    verification: Boolean = false,
): HostStatusInput {
    if (verification || !hasPairedBackend) return HostStatusInput(HostFact.ONLINE)
    if (!isDeviceNetworkReachable) return HostStatusInput(HostFact.OFFLINE, HostStatusReason.NO_NETWORK)
    if (scope.statusKey == selectedHostScope.statusKey) {
        if (isSwitchingHost || verifyingTargetHostId != null) return HostStatusInput(HostFact.TRYING, isPicked = true)
        if (isConnectingSelectedHost) return HostStatusInput(HostFact.TRYING)
    }
    // Whether the selected host is still connecting was answered above, and the cloud doesn't wait for a computer.
    return when (copy(isConnecting = false).displaySyncState(scope, health)) {
        HostBusinessSyncState.FRESH -> HostStatusInput(HostFact.ONLINE)
        HostBusinessSyncState.UNKNOWN, HostBusinessSyncState.SYNCING -> HostStatusInput(HostFact.BEHIND)
        HostBusinessSyncState.STALE, HostBusinessSyncState.DEGRADED -> HostStatusInput(HostFact.LATE)
        HostBusinessSyncState.RECONNECTING -> HostStatusInput(HostFact.TRYING, HostStatusReason.RECONNECTING)
        HostBusinessSyncState.UNAVAILABLE -> HostStatusInput(
            HostFact.OFFLINE,
            if (isSignInNeeded(scope, health)) HostStatusReason.SIGN_IN else HostStatusReason.NONE,
        )
    }
}

/** What is known about every computer the app can show, by [statusKey]. Nothing before the first one is paired. */
public fun ConnectionState.hostStatusInputs(
    health: Map<String, HostSyncHealth>,
    verification: Boolean = false,
): Map<String, HostStatusInput> {
    if (!hasPairedBackend) return emptyMap()
    val scopes = listOf(AgentsHostFilterScope.AllHosts, AgentsHostFilterScope.AntigravityCloud) +
        availableRelayInstances.map { AgentsHostFilterScope.LocalHost(it.uuid, it.name) } +
        (knownHosts + listOfNotNull(activeHost)).map { AgentsHostFilterScope.LocalHost(it.instanceId, it.hostname) } +
        selectedHostScope
    return scopes.associate { it.statusKey to hostStatusInput(it, health, verification) }
}

private val ConnectionState.isConnectingSelectedHost: Boolean
    get() {
        // The cloud answers over the relay on its own, so it doesn't wait for a computer to connect.
        val cloudAnswers = selectedHostScope == AgentsHostFilterScope.AntigravityCloud &&
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && isCloudOnline && !requiresCloudSignIn
        return !isConnected && !cloudAnswers && (isConnecting || lifecyclePhase is ConnectionLifecyclePhase.Connecting)
    }

/** The sign-in belongs to the relay: a computer on the local network is reached without it. */
private fun ConnectionState.isSignInNeeded(scope: AgentsHostFilterScope, health: Map<String, HostSyncHealth>): Boolean {
    if (requiresCloudSignIn && activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) return true
    val host = scope as? AgentsHostFilterScope.LocalHost ?: return false
    val key = resolveReachableRelayInstance(host.id, host.name)?.uuid ?: host.id
    return health[key]?.authInvalidated == true
}
