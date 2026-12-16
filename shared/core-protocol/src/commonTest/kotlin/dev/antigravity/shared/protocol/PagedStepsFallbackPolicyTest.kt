package dev.antigravity.shared.protocol

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PagedStepsFallbackPolicyTest {

    private fun canRecover(error: Throwable): Boolean =
        ProtocolCompatibilityEngine.canFullHistoryRecoverPagedStepsFailure(error)

    @Test
    fun testFailuresOfThePagedRequestItselfCanBeRecoveredByFullHistory() {
        for (status in listOf(406, 415, 501)) {
            assertTrue(canRecover(AntigravityRpcError.HttpError(status, "unsupported")), "status $status")
        }
        assertTrue(canRecover(AntigravityRpcError.HttpError(400, "unsupported media type application/proto")))
        assertTrue(canRecover(AntigravityRpcError.HttpError(404, "trajectory not found")))
        assertTrue(canRecover(AntigravityRpcError.DecodingError("truncated step frame")))
    }

    @Test
    fun testLinkAndRelayFailuresAreNotAnsweredWithFullHistory() {
        for (status in listOf(429, 500, 502, 503, 504)) {
            assertFalse(canRecover(AntigravityRpcError.HttpError(status, "upstream error")), "status $status")
        }
        assertFalse(
            canRecover(AntigravityRpcError.HttpError(504, "ProxyCommand/GetCascadeTrajectorySteps timed out")),
            "a deadline enforced on this device",
        )
        assertFalse(
            canRecover(AntigravityRpcError.HttpError(400, """[9,"tunnel not found"]""")),
            "the desktop tunnel is down",
        )
        assertFalse(canRecover(AntigravityRpcError.HttpError(413, "message too large")), "a page that is too large")
        assertFalse(canRecover(AntigravityRpcError.Unauthorized()))
        assertFalse(canRecover(IllegalStateException("Software caused connection abort")), "transport failure")
    }
}
