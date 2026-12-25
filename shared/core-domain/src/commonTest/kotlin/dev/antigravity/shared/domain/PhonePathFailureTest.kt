package dev.antigravity.shared.domain

import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.AntigravityRpcError.HttpError
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A failure on the phone's own network must not be blamed on the Desktop host. */
class PhonePathFailureTest {
    private val silentPath = HttpError(504, "ProxyCommand/GetWorkspaceInfos timed out (no answer on the phone network path)")
    private val notSent = HttpError(504, "Not sent: no answer on the phone network path")
    private val store = CascadeChatDomainStore(InMemoryProjectionStorage(), preferencesStore = InMemoryPreferencesStore())

    @Test
    fun `only real host evidence marks a host offline`() {
        val localCircuit = HttpError(503, "CIRCUIT_OPEN: target host circuit breaker is open [GetWorkspaceInfos]")
        listOf(silentPath, notSent, localCircuit).forEach { assertFalse(ConnectionDomainStore.isBackendOfflineError(it), it.body) }
        assertTrue(ConnectionDomainStore.isBackendOfflineError(HttpError(504, "ProxyCommand/GetWorkspaceInfos timed out")))
    }

    @Test
    fun `a message that never left the phone is queued`() {
        assertTrue(store.shouldQueueSendFailureInOutbox(notSent, isDeviceNetworkReachable = true))
        assertTrue(store.shouldQueueOptimisticDraftStartFailureInOutbox(notSent, isDeviceNetworkReachable = true))
        assertFalse(store.isAmbiguousMidFlightSendError(notSent, isDeviceNetworkReachable = true))
    }

    @Test
    fun `a message lost after dispatch is never resent blindly`() {
        assertFalse(store.shouldQueueSendFailureInOutbox(silentPath, isDeviceNetworkReachable = true))
        assertTrue(store.isAmbiguousMidFlightSendError(silentPath, isDeviceNetworkReachable = true))
    }

    @Test
    fun `an approval that never left the phone can be tapped again`() {
        assertFalse(notSent.isUncertainApproval())
        assertTrue(silentPath.isUncertainApproval())
    }
}
