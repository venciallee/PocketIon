package dev.antigravity.shared.domain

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

/** The sidebar shows no mark for what ran or waited on a computer that is gone. Twin of `NotLiveConversationsTests.swift`. */
class NotLiveConversationsTest {
    private val hosts = listOf("demo-a", "demo-b")

    private val connection = ConnectionState(
        hasPairedBackend = true,
        isConnected = true,
        activeHost = host("demo-a"),
        knownHosts = hosts.map(::host),
        availableRelayInstances = hosts.map { RelayInstanceInfo(uuid = it, name = it, status = RelayInstanceStatus.CONNECTED) },
    )
    private val fresh = hosts.associateWith { HostSyncHealth(it, syncState = HostBusinessSyncState.FRESH) }

    private val rows = listOf(
        row("a-running", "demo-a", CortexStepStatus.IN_PROGRESS),
        row("a-waiting", "demo-a", CortexStepStatus.WAITING),
        row("a-unread", "demo-a", CortexStepStatus.DONE, isUnread = true),
        row("b-running", "demo-b", CortexStepStatus.IN_PROGRESS),
    )

    @Test
    fun nothingIsOldWhileTheComputersAnswer() {
        assertEquals(emptySet(), connection.notLiveConversationIds(rows, fresh))
    }

    @Test
    fun onlyWhatRanOrWaitedOnTheLostComputer() {
        val reconnecting = fresh + ("demo-a" to HostSyncHealth("demo-a", reconnecting = true))
        assertEquals(setOf("a-running", "a-waiting"), connection.notLiveConversationIds(rows, reconnecting))

        val offline = connection.copy(
            knownHosts = connection.knownHosts.map { if (it.instanceId == "demo-a") it.copy(isOnline = false) else it },
            availableRelayInstances = connection.availableRelayInstances.map {
                if (it.uuid == "demo-a") it.copy(status = RelayInstanceStatus.DISCONNECTED) else it
            },
        )
        assertEquals(setOf("a-running", "a-waiting"), offline.notLiveConversationIds(rows, fresh))
    }

    @Test
    fun noNetworkMakesAllOfThemOld() {
        val noNetwork = connection.copy(isDeviceNetworkReachable = false)
        assertEquals(setOf("a-running", "a-waiting", "b-running"), noNetwork.notLiveConversationIds(rows, fresh))
        assertEquals(emptySet(), noNetwork.notLiveConversationIds(rows, fresh, verification = true))
    }

    private fun host(id: String) = RemoteHostInstance(
        instanceId = id,
        hostname = id,
        channel = RemoteConnectionChannel.CLOUD_RELAY,
        endpointUrl = "http://127.0.0.1:42100",
        isOnline = true,
    )

    private fun row(id: String, host: String, status: CortexStepStatus, isUnread: Boolean = false) = CascadeSummary(
        cascadeId = id,
        title = id,
        workspaceUri = "file:///Users/dev/sample-svc",
        status = status,
        stepCount = 1,
        isUnread = isUnread,
        originInstanceUuid = host,
        originHostName = host,
    )
}
