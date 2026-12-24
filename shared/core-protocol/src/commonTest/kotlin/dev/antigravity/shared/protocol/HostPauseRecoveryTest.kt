package dev.antigravity.shared.protocol

import kotlin.test.Test
import kotlin.test.assertEquals

/** A paused host must be tried again as soon as there is a reason to believe it is back. */
class HostPauseRecoveryTest {
    private var nowMs = 1_000_000L
    private val arbiter = SmartHeartbeatCoordinator(clockMs = { nowMs }, jitterFactorProvider = { 1.0 })

    @Test
    fun aHostTheRelayReportsConnectedAgainMayBeTriedAtOnce() {
        pauseHost()
        arbiter.recordRelayListEvidence(unreachableHostIds = setOf(HOST), nowMs = nowMs)
        assertEquals(HostCircuitState.CIRCUIT_OPEN, arbiter.effectiveCircuitState(HOST, nowMs))

        arbiter.recordRelayListEvidence(reachableHostIds = setOf(HOST), nowMs = nowMs)

        assertEquals(HostCircuitState.HALF_OPEN, arbiter.effectiveCircuitState(HOST, nowMs))
    }

    @Test
    fun aHostTheRelayAlwaysCalledConnectedKeepsItsPause() {
        arbiter.recordRelayListEvidence(reachableHostIds = setOf(HOST), nowMs = nowMs)
        pauseHost()

        arbiter.recordRelayListEvidence(reachableHostIds = setOf(HOST), nowMs = nowMs)

        assertEquals(HostCircuitState.CIRCUIT_OPEN, arbiter.effectiveCircuitState(HOST, nowMs))
    }

    private fun pauseHost() {
        repeat(5) {
            arbiter.recordTargetFailure(hostId = HOST, isConfirmedUnregistered = true, isConfirmedTunnelFailure = true, nowMs = nowMs)
        }
    }

    private companion object {
        const val HOST = "demo-mac-paused"
    }
}
