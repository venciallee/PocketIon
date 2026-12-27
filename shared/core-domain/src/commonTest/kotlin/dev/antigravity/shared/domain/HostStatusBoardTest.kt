package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.ConversationPlace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Swift twin: `HostStatusBoardTests.swift`. */
class HostStatusBoardTest {
    private val a = RemoteHostInstance(
        instanceId = "a", hostname = "Studio", channel = RemoteConnectionChannel.CLOUD_RELAY,
        endpointUrl = "https://example.invalid/r/a", isOnline = true,
    )
    private val b = a.copy(instanceId = "b", hostname = "Laptop")
    private val scopeA = AgentsHostFilterScope.LocalHost("a", "Studio")
    private val scopeB = AgentsHostFilterScope.LocalHost("b", "Laptop")
    private val connected = ConnectionState(
        hasPairedBackend = true, isConnected = true, activeHost = a, knownHosts = listOf(a, b), selectedHostScope = scopeA, isCloudOnline = true,
        availableRelayInstances = listOf(a, b).map { RelayInstanceInfo(uuid = it.instanceId, name = it.hostname, status = RelayInstanceStatus.CONNECTED) },
    )

    private fun health(vararg states: Pair<String, HostBusinessSyncState>) =
        states.associate { (id, state) -> id to HostSyncHealth(id, syncState = state, lastFailureReason = "test") }

    @Test
    fun everyKnownStateIsAFact() {
        val facts = mapOf(
            HostBusinessSyncState.FRESH to HostFact.ONLINE,
            HostBusinessSyncState.UNKNOWN to HostFact.BEHIND,
            HostBusinessSyncState.SYNCING to HostFact.BEHIND,
            HostBusinessSyncState.STALE to HostFact.LATE,
            HostBusinessSyncState.DEGRADED to HostFact.LATE,
            HostBusinessSyncState.UNAVAILABLE to HostFact.OFFLINE,
        )
        for ((state, fact) in facts) assertEquals(HostStatusInput(fact), connected.hostStatusInput(scopeA, health("a" to state)), state.label)
        val lost = mapOf("a" to HostSyncHealth("a", syncState = HostBusinessSyncState.UNAVAILABLE, reconnecting = true))
        assertEquals(HostStatusInput(HostFact.TRYING, HostStatusReason.RECONNECTING), connected.hostStatusInput(scopeA, lost))
    }

    @Test
    fun connectingWinsOverSyncingForTheSelectedComputerOnly() {
        val syncing = health("a" to HostBusinessSyncState.SYNCING, "b" to HostBusinessSyncState.FRESH)
        val trying = listOf(
            connected.copy(isConnected = false, isConnecting = true) to false,
            connected.copy(isConnected = false, lifecyclePhase = ConnectionLifecyclePhase.Connecting) to false,
            connected.copy(isSwitchingHost = true) to true,
            connected.copy(verifyingTargetHostId = "a") to true,
        )
        for ((state, isPicked) in trying) {
            assertEquals(HostStatusInput(HostFact.TRYING, isPicked = isPicked), state.hostStatusInput(scopeA, syncing))
            assertEquals(HostStatusInput(HostFact.ONLINE), state.hostStatusInput(scopeB, syncing))
        }
        // A connection that is there already is no reason for a ring.
        assertEquals(HostFact.BEHIND, connected.copy(isConnecting = true).hostStatusInput(scopeA, syncing).fact)
    }

    @Test
    fun theCloudDoesNotWaitForAComputer() {
        val cloud = connected.copy(isConnected = false, isConnecting = true, selectedHostScope = AgentsHostFilterScope.AntigravityCloud)
        assertEquals(HostFact.ONLINE, cloud.hostStatusInput(AgentsHostFilterScope.AntigravityCloud, emptyMap()).fact)
        assertEquals(HostFact.TRYING, cloud.copy(isCloudOnline = false).hostStatusInput(AgentsHostFilterScope.AntigravityCloud, emptyMap()).fact)
        // Without the relay nothing else carries the cloud.
        val direct = cloud.copy(activeHost = a.copy(channel = RemoteConnectionChannel.DIRECT_HOST))
        assertEquals(HostFact.TRYING, direct.hostStatusInput(AgentsHostFilterScope.AntigravityCloud, emptyMap()).fact)
    }

    @Test
    fun aComputerThatConnectsSaysNothingAboutTheOthers() {
        val fresh = health("a" to HostBusinessSyncState.FRESH, "b" to HostBusinessSyncState.FRESH)
        val connecting = connected.copy(isConnected = false, isConnecting = true)
        assertEquals(HostBusinessSyncState.SYNCING, connecting.displaySyncState(AgentsHostFilterScope.AllHosts, fresh))
        assertEquals(HostStatusInput(HostFact.ONLINE), connecting.hostStatusInput(AgentsHostFilterScope.AllHosts, fresh))
    }

    @Test
    fun offlineKeepsItsReason() {
        val fresh = health("a" to HostBusinessSyncState.FRESH)
        assertEquals(
            HostStatusInput(HostFact.OFFLINE, HostStatusReason.NO_NETWORK),
            connected.copy(isDeviceNetworkReachable = false, isConnecting = true, isConnected = false).hostStatusInput(scopeA, fresh),
        )
        assertEquals(
            HostStatusInput(HostFact.OFFLINE, HostStatusReason.SIGN_IN),
            connected.copy(requiresCloudSignIn = true).hostStatusInput(scopeA, fresh),
        )
        val refused = mapOf("a" to HostSyncHealth("a", syncState = HostBusinessSyncState.FRESH, authInvalidated = true))
        assertEquals(HostStatusInput(HostFact.OFFLINE, HostStatusReason.SIGN_IN), connected.hostStatusInput(scopeA, refused))
    }

    @Test
    fun withoutAComputerNothingIsWrong() {
        assertEquals(HostStatusInput(HostFact.ONLINE), ConnectionState().hostStatusInput(scopeA, emptyMap()))
        assertEquals(HostStatusInput(HostFact.ONLINE), connected.copy(isDeviceNetworkReachable = false).hostStatusInput(scopeA, emptyMap(), verification = true))
    }

    @Test
    fun allComputersAreDelayedOnlyIfOneOfThemIs() {
        fun all(first: HostBusinessSyncState, second: HostBusinessSyncState) =
            connected.displaySyncState(AgentsHostFilterScope.AllHosts, health("a" to first, "b" to second))
        assertEquals(HostBusinessSyncState.FRESH, all(HostBusinessSyncState.FRESH, HostBusinessSyncState.FRESH))
        assertEquals(HostBusinessSyncState.SYNCING, all(HostBusinessSyncState.FRESH, HostBusinessSyncState.SYNCING))
        assertEquals(HostBusinessSyncState.SYNCING, all(HostBusinessSyncState.UNKNOWN, HostBusinessSyncState.FRESH))
        val lost = mapOf("b" to HostSyncHealth("b", syncState = HostBusinessSyncState.UNAVAILABLE, reconnecting = true))
        assertEquals(
            HostBusinessSyncState.SYNCING,
            connected.displaySyncState(AgentsHostFilterScope.AllHosts, health("a" to HostBusinessSyncState.FRESH) + lost),
        )
        assertEquals(HostBusinessSyncState.DEGRADED, all(HostBusinessSyncState.FRESH, HostBusinessSyncState.DEGRADED))
        assertEquals(HostBusinessSyncState.DEGRADED, all(HostBusinessSyncState.STALE, HostBusinessSyncState.SYNCING))
        assertEquals(HostBusinessSyncState.STALE, all(HostBusinessSyncState.STALE, HostBusinessSyncState.STALE))
        // One that refuses the app stays visible.
        assertEquals(HostBusinessSyncState.DEGRADED, all(HostBusinessSyncState.FRESH, HostBusinessSyncState.UNAVAILABLE))
    }

    @Test
    fun oneFreshAndOneSyncingComputerAreNeverDelayed() {
        val inputs = connected.hostStatusInputs(health("a" to HostBusinessSyncState.FRESH, "b" to HostBusinessSyncState.SYNCING))
        var board = HostStatusBoard().next(inputs, 0)
        while (true) {
            assertFalse(board.shown.values.any { it.state == HostShown.DELAYED })
            board = board.next(inputs, board.wakeAtMs ?: break)
        }
        assertEquals(HostShown.SYNCING, board.shown["all"]?.state)
        assertEquals(HostShown.ONLINE, board.shown["host:a"]?.state)
        assertEquals(HostShown.SYNCING, board.shown["host:b"]?.state)
    }

    @Test
    fun theWaitBelongsToTheComputer() {
        val syncing = health("a" to HostBusinessSyncState.FRESH, "b" to HostBusinessSyncState.SYNCING)
        val waited = HostStatusBoard().next(connected.hostStatusInputs(syncing), 0).next(connected.hostStatusInputs(syncing), 2_000)
        // Picking the other one doesn't start its wait again.
        val other = waited.next(connected.copy(selectedHostScope = scopeB).hostStatusInputs(syncing), 2_100)
        assertEquals(HostShown.SYNCING, other.shown[scopeB.statusKey]?.state)
        assertEquals(HostShown.ONLINE, other.shown[scopeA.statusKey]?.state)
    }

    @Test
    fun aRingThatIsHeldKeepsItsReason() {
        fun inputs(fact: HostFact, reason: HostStatusReason = HostStatusReason.NONE) = mapOf("host:a" to HostStatusInput(fact, reason))
        val ring = HostStatusBoard().next(inputs(HostFact.TRYING, HostStatusReason.RECONNECTING), 0)
        val held = ring.next(inputs(HostFact.ONLINE), 100)
        assertEquals(HostStatusShown(HostShown.TRYING, HostStatusReason.RECONNECTING), held.shown["host:a"])
        assertEquals(500L, held.wakeAtMs)
        val online = held.next(inputs(HostFact.ONLINE), 500)
        assertEquals(HostStatusShown(HostShown.ONLINE), online.shown["host:a"])
        assertNull(online.wakeAtMs)
        // A network that is gone for less than the wait leaves no trace of its reason.
        val blip = online.next(inputs(HostFact.OFFLINE, HostStatusReason.NO_NETWORK), 1_000)
        assertEquals(HostStatusShown(HostShown.ONLINE), blip.shown["host:a"])
    }

    /** Connecting is for the first time and for a computer that was picked. Any other computer was there before. */
    @Test
    fun aTriedComputerIsReconnectingUnlessItIsNew() {
        fun said(vararg facts: HostStatusInput): List<HostStatusReason> {
            var board = HostStatusBoard()
            return facts.mapIndexed { index, fact ->
                board = board.next(mapOf("host:a" to fact), index * 400L).next(mapOf("host:a" to fact), index * 400L + 300)
                board.shown.getValue("host:a").reason
            }
        }
        val none = HostStatusReason.NONE
        val again = HostStatusReason.RECONNECTING
        val trying = HostStatusInput(HostFact.TRYING)
        val picked = HostStatusInput(HostFact.TRYING, isPicked = true)
        val online = HostStatusInput(HostFact.ONLINE)
        val noNetwork = HostStatusInput(HostFact.OFFLINE, HostStatusReason.NO_NETWORK)
        assertEquals(listOf(none, none), said(trying, trying))
        assertEquals(listOf(none, again, again), said(online, trying, trying))
        assertEquals(listOf(none, again), said(HostStatusInput(HostFact.OFFLINE), trying))
        assertEquals(listOf(HostStatusReason.NO_NETWORK, again), said(noNetwork, trying))
        assertEquals(listOf(none, none, none), said(online, picked, trying))
        assertEquals(listOf(again, none), said(HostStatusInput(HostFact.TRYING, again), picked))
    }

    /** Offline, ring, halo, Online: each once. */
    @Test
    fun aNetworkThatGoesAndComesBackShowsEachStateOnce() {
        val fresh = health("a" to HostBusinessSyncState.FRESH, "b" to HostBusinessSyncState.FRESH)
        val syncing = health("a" to HostBusinessSyncState.SYNCING, "b" to HostBusinessSyncState.FRESH)
        val gone = connected.copy(isDeviceNetworkReachable = false, isConnected = false)
        val course = listOf(
            0L to connected.hostStatusInputs(fresh),
            1_000L to gone.hostStatusInputs(fresh),
            1_300L to gone.hostStatusInputs(fresh),
            20_000L to connected.copy(isConnected = false, isConnecting = true).hostStatusInputs(fresh),
            21_000L to connected.hostStatusInputs(syncing),
            22_000L to connected.hostStatusInputs(fresh),
        )
        var board = HostStatusBoard()
        val shown = mutableListOf<HostStatusShown>()
        for ((now, inputs) in course) {
            board = board.next(inputs, now)
            val state = board.shown.getValue(scopeA.statusKey)
            if (shown.lastOrNull() != state) shown += state
        }
        assertEquals(
            listOf(
                HostStatusShown(HostShown.ONLINE), HostStatusShown(HostShown.OFFLINE, HostStatusReason.NO_NETWORK),
                HostStatusShown(HostShown.TRYING, HostStatusReason.RECONNECTING), HostStatusShown(HostShown.CATCHING_UP),
                HostStatusShown(HostShown.ONLINE),
            ),
            shown,
        )
        assertNull(board.wakeAtMs)
    }

    @Test
    fun aLossIsTooShortToShowWhileSomethingElseIsShown() {
        val online = HostStatusShown(HostShown.ONLINE)
        for (fact in listOf(HostFact.OFFLINE, HostFact.TRYING)) assertTrue(online.isLossTooShortToShow(HostStatusInput(fact)), "$fact")
        assertFalse(online.isLossTooShortToShow(HostStatusInput(HostFact.LATE)))
        for (state in listOf(HostShown.OFFLINE, HostShown.TRYING)) {
            assertFalse(HostStatusShown(state).isLossTooShortToShow(HostStatusInput(HostFact.OFFLINE)), "$state")
        }
    }

    /** The words, the pill and Send are about the same computer: they never contradict each other. */
    @Test
    fun aPageThatWasNotSentSaysOfflineOnlyWhileSendIsOff() {
        val online = HostStatusShown(HostShown.ONLINE)
        val trying = HostStatusShown(HostShown.TRYING, HostStatusReason.RECONNECTING)
        val signedOut = HostStatusShown(HostShown.OFFLINE, HostStatusReason.SIGN_IN)
        val offline = HostStatusShown(HostShown.OFFLINE)
        val noNetwork = HostStatusShown(HostShown.OFFLINE, HostStatusReason.NO_NETWORK)

        fun HostStatusShown.page(isSendBlocked: Boolean, isTooShort: Boolean = false, hasInternet: Boolean = true) =
            forUnsentPage(isSendBlocked = isSendBlocked, isTooShortToShow = isTooShort, hasInternet = hasInternet)
        assertEquals(online, online.page(isSendBlocked = false))
        assertEquals(trying, trying.page(isSendBlocked = false))
        assertEquals(online, noNetwork.page(isSendBlocked = false), "it is back, and still shown as gone")
        assertEquals(online, online.page(isSendBlocked = true, isTooShort = true, hasInternet = false), "over in a moment")
        assertEquals(offline, online.page(isSendBlocked = true))
        assertEquals(offline, trying.page(isSendBlocked = true))
        assertEquals(signedOut, signedOut.page(isSendBlocked = true))
        assertEquals(noNetwork, signedOut.page(isSendBlocked = true, hasInternet = false))
    }

    @Test
    fun whereItRunsOnlySaysWhetherItCanBeReached() {
        val online = setOf(HostShown.ONLINE, HostShown.CATCHING_UP, HostShown.SYNCING, HostShown.DELAYED)
        for (state in HostShown.entries) {
            val place = when (state) {
                in online -> ConversationPlace.State.ONLINE
                HostShown.TRYING -> ConversationPlace.State.RECONNECTING
                else -> ConversationPlace.State.OFFLINE
            }
            assertEquals(place, HostStatusShown(state).place, state.name)
        }
        // Another computer that connects says nothing about this one, and a short loss of this one isn't shown yet.
        val lost = connected.copy(isConnected = false, isConnecting = true)
        val inputs = lost.hostStatusInputs(health("b" to HostBusinessSyncState.UNAVAILABLE))
        val board = HostStatusBoard().next(connected.hostStatusInputs(health("b" to HostBusinessSyncState.UNAVAILABLE)), 0).next(inputs, 100)
        assertEquals(ConversationPlace.State.OFFLINE, board.shown.getValue("host:b").place)
        assertEquals(ConversationPlace.State.ONLINE, board.shown.getValue("host:a").place)
    }

    @Test
    fun aRemovedComputerIsForgotten() {
        val inputs = connected.hostStatusInputs(health("b" to HostBusinessSyncState.SYNCING))
        val alone = connected.copy(knownHosts = listOf(a), availableRelayInstances = connected.availableRelayInstances.take(1))
        val board = HostStatusBoard().next(inputs, 0).next(alone.hostStatusInputs(emptyMap()), 100)
        assertEquals(setOf("all", "cloud", "host:a"), board.shown.keys)
    }

    @Test
    fun aComputerWithoutAnIdIsKnownByItsName() {
        assertEquals("host:Studio", AgentsHostFilterScope.LocalHost("", "Studio").statusKey)
    }
}
