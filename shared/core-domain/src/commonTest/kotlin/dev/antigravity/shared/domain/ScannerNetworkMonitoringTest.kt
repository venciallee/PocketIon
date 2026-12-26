package dev.antigravity.shared.domain

import dev.antigravity.shared.platform.NetworkReachabilityMonitoring
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** With nothing paired the scanner has to know whether there is a network. Twin of `RemoteControlPairingTests`. */
class ScannerNetworkMonitoringTest {

    private class NoNetwork : NetworkReachabilityMonitoring {
        var starts = 0
        override fun start(onChange: (NetworkReachabilityStatus) -> Unit) {
            starts++
            onChange(NetworkReachabilityStatus.Unsatisfied)
        }
        override fun stop() = Unit
    }

    @Test
    fun afterSigningOutTheScannerCanAskAgain() = runTest {
        val monitor = NoNetwork()
        val coordinator = AntigravityCoreCoordinator(networkMonitor = monitor, enableForegroundHeartbeatLoop = false)
        try {
            coordinator.startNetworkMonitoring()
            assertFalse(coordinator.connectionState.value.isDeviceNetworkReachable)

            coordinator.disconnectAndClearCredentials()
            assertTrue(coordinator.connectionState.value.isDeviceNetworkReachable, "nobody watches any more")

            coordinator.startNetworkMonitoring()
            coordinator.startNetworkMonitoring()
            assertFalse(coordinator.connectionState.value.isDeviceNetworkReachable)
            assertEquals(2, monitor.starts, "a monitor that runs is left alone")
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun theDemoAndABackgroundedAppDoNotWatch() = runTest {
        val monitor = NoNetwork()
        val coordinator = AntigravityCoreCoordinator(networkMonitor = monitor, enableForegroundHeartbeatLoop = false)
        try {
            coordinator.enterInteractiveDemoMode()
            coordinator.startNetworkMonitoring()
            assertEquals(0, monitor.starts)

            coordinator.exitInteractiveDemoMode()
            coordinator.connectionStore.onBackground()
            coordinator.startNetworkMonitoring()
            assertEquals(0, monitor.starts)
        } finally {
            coordinator.close()
        }
    }
}
