package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

class CloudOnlinePreservationTest {
    private fun newStore(): ConnectionDomainStore = ConnectionDomainStore(
        secretStore = InMemorySecretStore(),
        networkMonitor = NoopNetworkReachabilityMonitor(),
        powerStateProvider = StaticPowerStateProvider(),
        preferencesStore = InMemoryPreferencesStore(),
        projectionStorage = InMemoryProjectionStorage(),
    )

    @Test
    fun markCloudOnlineHealsCloudRelayWithoutClaimingLocalHostOnline() = runTest {
        withContext(Dispatchers.Default) {
            val store = newStore()
            val macHost = RemoteHostInstance(
                instanceId = "demo-mac-1",
                hostname = "Demo Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/demo-mac-1",
                isOnline = false,
            )
            store.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                isCloudOnline = false,
            )
            store.markAllChannelHostsOffline(
                error = AntigravityRpcError.HttpError(504, "local timeout"),
                preserveCloudOnline = false,
            )
            assertFalse(store.state.value.isCloudOnline)
            assertFalse(store.state.value.isConnected)

            store.markCloudOnline()

            val after = store.state.value
            assertTrue(after.isCloudOnline, "Verified Direct Cloud RPC must heal isCloudOnline")
            assertFalse(after.isConnected, "Healing Direct Cloud must not mark an offline local Mac online")
            assertFalse(after.requiresCloudSignIn)
            assertEquals("Cloud Online · Local hosts offline", after.statusText)
        }
    }

    @Test
    fun markCloudOnlineRespectsNoNetworkAndDirectHostChannel() = runTest {
        withContext(Dispatchers.Default) {
            val relayStore = newStore()
            val relayHost = RemoteHostInstance(
                instanceId = "demo-mac-relay",
                hostname = "Demo Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/demo-mac-relay",
                isOnline = false,
            )
            relayStore.seedVerificationConnection(
                activeHost = relayHost,
                knownHosts = listOf(relayHost),
                isCloudOnline = false,
            )
            relayStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            relayStore.markCloudOnline()
            assertFalse(relayStore.state.value.isCloudOnline, "Must not mark Cloud online while device has no network")

            val directStore = newStore()
            val directHost = RemoteHostInstance(
                instanceId = "direct-192.168.1.50",
                hostname = "Direct Mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "https://192.168.1.50:42100",
                isOnline = false,
            )
            directStore.seedVerificationConnection(
                activeHost = directHost,
                knownHosts = listOf(directHost),
                isCloudOnline = false,
            )
            directStore.markCloudOnline()
            assertFalse(directStore.state.value.isCloudOnline, "Direct LAN host has no independent Direct Cloud channel")
        }
    }

    @Test
    fun markAllChannelHostsOfflinePreservesCloudOnlineOnLocalTimeoutButClearsOnUnauthorized() = runTest {
        withContext(Dispatchers.Default) {
            val store = newStore()
            val macHost = RemoteHostInstance(
                instanceId = "demo-mac-2",
                hostname = "Demo Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/demo-mac-2",
                isOnline = true,
            )
            store.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                isCloudOnline = true,
            )
            store.syncRelayInstances(
                instances = listOf(
                    RelayInstanceInfo("demo-mac-2", "Demo Mac", "2.40.0", status = RelayInstanceStatus.CONNECTED),
                ),
            )
            store.selectHostScope(AgentsHostFilterScope.AllHosts)

            // Non-auth local timeout with preserveCloudOnline = true marks local host offline while keeping Cloud online.
            store.markAllChannelHostsOffline(
                error = AntigravityRpcError.HttpError(504, "Cloud Relay host probe timed out transiently"),
                preserveCloudOnline = true,
            )
            assertFalse(store.state.value.isConnected)
            assertTrue(store.state.value.isCloudOnline, "Local Mac timeout must preserve Direct Cloud online state")

            // Auth expiration MUST clear isCloudOnline even if preserveCloudOnline = true is passed.
            store.markAllChannelHostsOffline(
                error = AntigravityRpcError.Unauthorized("Session expired"),
                preserveCloudOnline = true,
            )
            assertFalse(store.state.value.isCloudOnline, "401 Unauthorized must always clear isCloudOnline")
            assertTrue(store.state.value.requiresCloudSignIn)
            assertTrue(store.state.value.needsGoogleSignIn)
        }
    }

    @Test
    fun chatOfflinePresentationForSummaryMatchesCloudRelayConnectingAndAuthStates() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            val macHost = RemoteHostInstance(
                instanceId = "demo-mac-3",
                hostname = "Demo Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/demo-mac-3",
                isOnline = false,
            )
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                isCloudOnline = false,
                isConnecting = false,
            )
            coordinator.isVerificationMode = false
            val cloudSummary = dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "v1/default/jetski_remote_agents/cloud-summary-1",
                title = "Cloud Review",
                workspaceUri = "cloud://demo/PocketIon",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 6,
                isCloud = true,
                originHostName = "Antigravity",
            )
            val localSummary = dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "local-summary-1",
                title = "Local Review",
                workspaceUri = "file:///demo/PocketIon",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 6,
                isCloud = false,
                originInstanceUuid = macHost.instanceId,
                originHostName = macHost.hostname,
            )

            val cloudUnprobed = coordinator.chatOfflinePresentationForSummary(cloudSummary)
            assertFalse(cloudUnprobed.isOfflineShown, "Unprobed Cloud Relay with internet must not mark sheets/paging offline")
            assertFalse(cloudUnprobed.isNoInternet)

            val localOffline = coordinator.chatOfflinePresentationForSummary(localSummary)
            assertTrue(localOffline.isOfflineShown, "Settled offline local host must report offline")

            coordinator.connectionStore.markAllChannelHostsOffline(
                error = AntigravityRpcError.Unauthorized("Session expired"),
                preserveCloudOnline = false,
            )
            val cloudExpired = coordinator.chatOfflinePresentationForSummary(cloudSummary)
            assertTrue(cloudExpired.isGoogleSignInExpired)
            assertTrue(cloudExpired.isOfflineShown)

            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            val cloudNoNet = coordinator.chatOfflinePresentationForSummary(cloudSummary)
            assertTrue(cloudNoNet.isNoInternet)
            assertTrue(cloudNoNet.isOfflineShown)
        }
    }
}
