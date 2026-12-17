package dev.antigravity.android

import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DeviceSwitchCacheLayer
import dev.antigravity.shared.domain.DeviceSwitchEntryPoint
import dev.antigravity.shared.domain.HostTargetVerificationState
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastDeviceSwitchUiTest {

    @Test
    fun switchScopeUpdatesSelectionAndIsolatesHostProjectsSummariesAndApprovalsImmediately() = runBlocking {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val hostA = RemoteHostInstance(
            instanceId = "android-host-a",
            hostname = "Studio-Alpha",
            version = "2.40.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/android-host-a",
            isOnline = true,
        )
        val hostB = RemoteHostInstance(
            instanceId = "android-host-b",
            hostname = "Studio-Beta",
            version = "2.40.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/android-host-b",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = hostA,
            knownHosts = listOf(hostA, hostB),
            statusText = "Connected · Studio-Alpha",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        coordinator.connectionStore.syncRelayInstances(
            instances = listOf(
                RelayInstanceInfo(uuid = hostA.instanceId, name = hostA.hostname, version = "2.40.0", status = RelayInstanceStatus.CONNECTED),
                RelayInstanceInfo(uuid = hostB.instanceId, name = hostB.hostname, version = "2.40.0", status = RelayInstanceStatus.DISCONNECTED),
            ),
            latencyMs = 18,
            succeededInstanceUuids = listOf(hostA.instanceId),
        )
        val projA = ProjectWorkspace(
            id = "local:alpha",
            name = "alpha-app",
            pathDisplay = "~/alpha-app",
            workspaceUri = "file:///Users/dev/alpha-app",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = hostA.hostname,
            originInstanceUuid = hostA.instanceId,
        )
        val projB = ProjectWorkspace(
            id = "local:beta",
            name = "beta-app",
            pathDisplay = "~/beta-app",
            workspaceUri = "file:///Users/dev/beta-app",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = hostB.hostname,
            originInstanceUuid = hostB.instanceId,
        )
        val waitingA = CascadeSummary(
            cascadeId = "cas-a-approval",
            title = "Alpha Pending Approval",
            status = CortexStepStatus.WAITING,
            stepCount = 4,
            workspaceUri = projA.workspaceUri,
            originInstanceUuid = hostA.instanceId,
            originHostName = hostA.hostname,
        )
        val cachedB = CascadeSummary(
            cascadeId = "cas-b-cached",
            title = "Beta Cached Task",
            status = CortexStepStatus.DONE,
            stepCount = 2,
            workspaceUri = projB.workspaceUri,
            originInstanceUuid = hostB.instanceId,
            originHostName = hostB.hostname,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(projA, projB),
            summaries = listOf(waitingA, cachedB),
        )

        val scopeB = AgentsHostFilterScope.LocalHost(hostB.instanceId, hostB.hostname)
        val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
        coordinator.selectHostScope(
            targetScope = scopeB,
            entryPoint = DeviceSwitchEntryPoint.HOME_MENU,
            clickedAtMonotonicMs = clickedAt,
        )

        // Frame-0 local handover: non-blocking, target aligned, Host A projects/approvals isolated from Host B
        assertEquals(scopeB, coordinator.connectionState.value.selectedHostScope)
        assertEquals(hostB.instanceId, coordinator.connectionState.value.activeHost?.instanceId)
        assertFalse(coordinator.connectionState.value.isSwitchingHost)
        assertTrue(coordinator.connectionState.value.targetVerificationState is HostTargetVerificationState.UnverifiedOffline)
        assertFalse(coordinator.verifyMutationTargetBinding(expectedInstanceUuid = hostB.instanceId))

        val scopedProjectsB = coordinator.syncState.value.projects.filter {
            coordinator.projectMatchesHostScope(it, scopeB)
        }
        val scopedSummariesB = coordinator.syncState.value.summaries.filter {
            coordinator.summaryMatchesHostScope(it, scopeB)
        }
        assertEquals(listOf("local:beta"), scopedProjectsB.map { it.id })
        assertEquals(listOf("cas-b-cached"), scopedSummariesB.map { it.cascadeId })

        val rec = coordinator.deviceSwitchTelemetry.latestRecord()
        assertNotNull(rec)
        assertEquals(DeviceSwitchEntryPoint.HOME_MENU, rec!!.entryPoint)
        assertEquals(DeviceSwitchCacheLayer.MEMORY, rec.cacheLayer)
        assertNotNull(rec.selectionVisibleMs)
        assertNotNull(rec.firstContentMs)
        assertNotNull(rec.interactiveReadyMs)
        assertTrue(rec.firstContentMs!! < 200L)
        assertTrue(rec.interactiveReadyMs!! < 300L)
    }
}
