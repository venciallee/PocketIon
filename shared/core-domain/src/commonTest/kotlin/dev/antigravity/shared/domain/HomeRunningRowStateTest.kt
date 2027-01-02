package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeRunningRowStateTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    @Test
    fun aComputerThatAnswersShowsTheRunItself() {
        for (host in listOf(HostBusinessSyncState.FRESH, HostBusinessSyncState.SYNCING, HostBusinessSyncState.UNKNOWN)) {
            val row = host.homeRunningRowState()
            assertEquals(HomeRunningRowState.LIVE, row, host.label)
            assertTrue(row.showsRing)
            assertTrue(row.isAnimated)
            assertTrue(row.showsElapsedTime)
            assertNull(row.subtitle("5m ago", en))
        }
    }

    @Test
    fun aLateSyncStopsTheTimeButNotTheRing() {
        for (host in listOf(HostBusinessSyncState.STALE, HostBusinessSyncState.DEGRADED)) {
            val row = host.homeRunningRowState()
            assertEquals(HomeRunningRowState.SYNCING, row, host.label)
            assertTrue(row.showsRing)
            assertTrue(row.isAnimated)
            assertFalse(row.showsElapsedTime)
        }
    }

    @Test
    fun reconnectingKeepsTheRingTurningWithoutElapsedTime() {
        val row = HostBusinessSyncState.RECONNECTING.homeRunningRowState()
        assertEquals(HomeRunningRowState.RECONNECTING, row)
        assertTrue(row.showsRing)
        assertTrue(row.isAnimated)
        assertFalse(row.showsElapsedTime)
    }

    @Test
    fun offlineShowsDotInsteadOfRingAndStopsElapsedTime() {
        val row = HostBusinessSyncState.UNAVAILABLE.homeRunningRowState()
        assertEquals(HomeRunningRowState.OFFLINE, row)
        assertFalse(row.showsRing)
        assertFalse(row.isAnimated)
        assertFalse(row.showsElapsedTime)
    }

    @Test
    fun everyHostStateShowsEitherATurningRingOrTheDotNeverAStoppedRing() {
        for (host in HostBusinessSyncState.entries) {
            val row = host.homeRunningRowState()
            if (row.showsRing) {
                assertTrue(row.isAnimated, "${host.label} must never show a ring with isAnimated == false")
            } else {
                assertFalse(row.isAnimated, "${host.label} shows the offline dot")
                assertEquals(HostBusinessSyncState.UNAVAILABLE, host, host.label)
            }
        }
    }

    @Test
    fun saysWhatIsKnownAboutTheRun() {
        val reconnecting = HostBusinessSyncState.RECONNECTING.homeRunningRowState()
        assertEquals("Updated 5m ago · Syncing", reconnecting.subtitle("5m ago", en))
        assertEquals("上次更新 5 分钟前 · 正在恢复同步", reconnecting.subtitle("5 分钟前", zh))
        assertEquals("Syncing latest status", reconnecting.subtitle("", en))
        assertEquals("正在恢复同步", reconnecting.subtitle(" ", zh))
        assertEquals("上次更新 5 分钟前 · 正在恢复同步", HomeRunningRowState.SYNCING.subtitle("5 分钟前", zh))

        val offline = HostBusinessSyncState.UNAVAILABLE.homeRunningRowState()
        assertEquals("Last synced while running", offline.subtitle("5m ago", en))
        assertEquals("上次同步时任务正在运行", offline.subtitle("5 分钟前", zh))
    }

    @Test
    fun eachRowFollowsItsOwnComputer() {
        val connection = ConnectionState(
            hasPairedBackend = true,
            isConnected = true,
            activeHost = host("demo-a"),
            knownHosts = listOf(host("demo-a"), host("demo-b").copy(isOnline = false)),
            availableRelayInstances = listOf(
                RelayInstanceInfo(uuid = "demo-a", name = "demo-a", status = RelayInstanceStatus.CONNECTED),
                RelayInstanceInfo(uuid = "demo-b", name = "demo-b", status = RelayInstanceStatus.DISCONNECTED),
            ),
        )
        val fresh = mapOf("demo-a" to HostSyncHealth("demo-a", syncState = HostBusinessSyncState.FRESH))

        fun row(origin: String, state: ConnectionState = connection, health: Map<String, HostSyncHealth> = fresh) =
            state.displaySyncState(running(origin), health).homeRunningRowState()

        assertEquals(HomeRunningRowState.LIVE, row("demo-a"))
        assertEquals(HomeRunningRowState.OFFLINE, row("demo-b"))
        assertEquals(
            HomeRunningRowState.RECONNECTING,
            row("demo-a", health = mapOf("demo-a" to HostSyncHealth("demo-a", reconnecting = true))),
        )
        assertEquals(HomeRunningRowState.OFFLINE, row("demo-a", state = connection.copy(isDeviceNetworkReachable = false)))
    }

    /** Conversations of a computer connected without the relay carry its name, but not its id. */
    @Test
    fun aComputerConnectedDirectlyIsFoundByItsName() {
        val direct = host("direct-demo").copy(hostname = "Dev Mac", channel = RemoteConnectionChannel.DIRECT_HOST)
        val connection = ConnectionState(hasPairedBackend = true, activeHost = direct, knownHosts = listOf(direct.copy(isOnline = false)))
        val untagged = running("Dev Mac").copy(originInstanceUuid = null)

        fun row(health: HostSyncHealth) =
            connection.displaySyncState(untagged, mapOf("direct-demo" to health)).homeRunningRowState()

        assertEquals(HomeRunningRowState.RECONNECTING, row(HostSyncHealth("direct-demo", reconnecting = true)))
        assertEquals(HomeRunningRowState.OFFLINE, row(HostSyncHealth("direct-demo")))
    }

    private fun running(origin: String) = CascadeSummary(
        cascadeId = "chat-$origin",
        title = "Demo",
        workspaceUri = "file:///Users/dev/sample-svc",
        status = CortexStepStatus.IN_PROGRESS,
        stepCount = 3,
        originInstanceUuid = origin,
        originHostName = origin,
    )

    private fun host(id: String) = RemoteHostInstance(
        instanceId = id,
        hostname = id,
        endpointUrl = "https://example.invalid/r/$id",
        channel = RemoteConnectionChannel.CLOUD_RELAY,
        isOnline = true,
    )
}
