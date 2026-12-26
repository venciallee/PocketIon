package dev.antigravity.android

import dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer
import dev.antigravity.android.ui.pairing.CloudRelayAndroidAutoRetryGate
import dev.antigravity.android.ui.pairing.NAVIGATION_STALL_TIMEOUT_MS
import dev.antigravity.shared.model.CloudRelayWebNavigationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudRelaySignInUxTest {

    @Test
    fun androidAutoRetryGateCoalescesRecoveryAndCapsRetries() {
        val gate = CloudRelayAndroidAutoRetryGate()
        val t0 = 1_700_000_000_000L

        // Initial network snapshot is recorded without triggering an immediate duplicate retry
        assertFalse(
            gate.shouldAutoRetryOnNetworkSignature(
                isSatisfied = false,
                signature = "net0:false:false:false:false",
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0,
            ),
        )

        // Network recovery + immediate ON_RESUME within cooldown coalesces into 1 retry
        gate.recordOnPause()
        assertTrue(
            gate.shouldAutoRetryOnNetworkSignature(
                isSatisfied = true,
                signature = "net1:true:true:true:false",
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 400L,
            ),
        )
        assertFalse(
            gate.shouldAutoRetryOnResume(
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 500L,
            ),
        )
        assertEquals(1, gate.consecutiveAutoRetries)

        // When no error is active (e.g. returning from 2FA Authenticator), never auto-reload
        gate.recordOnPause()
        assertFalse(
            gate.shouldAutoRetryOnResume(
                hasActiveError = false,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 4_000L,
            ),
        )

        // Caps at 3 consecutive automatic retries until manual Retry resets the budget
        gate.recordOnPause()
        assertTrue(
            gate.shouldAutoRetryOnResume(
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 6_000L,
            ),
        )
        gate.recordOnPause()
        assertTrue(
            gate.shouldAutoRetryOnResume(
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 8_000L,
            ),
        )
        assertEquals(3, gate.consecutiveAutoRetries)

        gate.recordOnPause()
        assertFalse(
            gate.shouldAutoRetryOnResume(
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 10_000L,
            ),
        )

        gate.resetAfterManualActionOrSuccess()
        assertEquals(0, gate.consecutiveAutoRetries)
    }

    @Test
    fun interactiveSignInGuardsSuppressHeadlessRenewalAndUseBoundedStallTimeout() {
        assertEquals(15_000L, NAVIGATION_STALL_TIMEOUT_MS)
        assertFalse(AndroidHeadlessCookieRenewer.isInteractiveSignInActive())

        AndroidHeadlessCookieRenewer.beginInteractiveSignIn()
        try {
            assertTrue(AndroidHeadlessCookieRenewer.isInteractiveSignInActive())
        } finally {
            AndroidHeadlessCookieRenewer.endInteractiveSignIn()
        }
        assertFalse(AndroidHeadlessCookieRenewer.isInteractiveSignInActive())

        // Extra end calls clamp cleanly at zero without going negative
        AndroidHeadlessCookieRenewer.endInteractiveSignIn()
        assertFalse(AndroidHeadlessCookieRenewer.isInteractiveSignInActive())
    }

    @Test
    fun androidAutoRetryGateRestartsStalledPreVpnLoadAndPreservesCommittedForm() {
        val gate = CloudRelayAndroidAutoRetryGate()
        val t0 = 1_700_000_000_000L

        // Initial Wi-Fi snapshot without VPN while provisional load is stalled
        assertFalse(
            gate.shouldAutoRetryOnNetworkSignature(
                isSatisfied = true,
                signature = "100:true:false:true:false",
                hasActiveError = false,
                isLoading = true,
                isStalledProvisionalLoad = true,
                didCompleteCapture = false,
                nowMs = t0,
            ),
        )

        // VPN connects while initial load is still hanging (no error banner yet) -> immediate restart
        gate.recordOnPause()
        assertTrue(
            gate.shouldAutoRetryOnNetworkSignature(
                isSatisfied = true,
                signature = "101:true:true:true:false",
                hasActiveError = false,
                isLoading = true,
                isStalledProvisionalLoad = true,
                didCompleteCapture = false,
                nowMs = t0 + 500L,
            ),
        )
        // Simultaneous ON_RESUME within cooldown is coalesced
        assertFalse(
            gate.shouldAutoRetryOnResume(
                hasActiveError = false,
                isLoading = true,
                isStalledProvisionalLoad = true,
                didCompleteCapture = false,
                nowMs = t0 + 700L,
            ),
        )

        // Returning from a proxy-only VPN app (same network signature) restarts stalled initial load
        gate.recordOnPause()
        assertTrue(
            gate.shouldAutoRetryOnResume(
                hasActiveError = false,
                isLoading = true,
                isStalledProvisionalLoad = true,
                didCompleteCapture = false,
                nowMs = t0 + 3_000L,
            ),
        )

        // Once a page has committed (e.g. Google login / 2FA form), never auto-reload
        gate.recordOnPause()
        assertFalse(
            gate.shouldAutoRetryOnNetworkSignature(
                isSatisfied = true,
                signature = "102:true:true:false:true",
                hasActiveError = false,
                isLoading = true,
                isStalledProvisionalLoad = false,
                didCompleteCapture = false,
                nowMs = t0 + 6_000L,
            ),
        )
        assertFalse(
            gate.shouldAutoRetryOnResume(
                hasActiveError = false,
                isLoading = false,
                isStalledProvisionalLoad = false,
                didCompleteCapture = false,
                nowMs = t0 + 6_200L,
            ),
        )
    }

    @Test
    fun webViewNavigationPolicyBlocksOfficialAntigravityAppHandoffsAndUnwrapsIntentFallback() {
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Allow,
            CloudRelayWebNavigationPolicy.decide("https://antigravity.google.com/r/host-42", isMainFrame = true),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Block,
            CloudRelayWebNavigationPolicy.decide("antigravity://r/host-42", isMainFrame = true),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Block,
            CloudRelayWebNavigationPolicy.decide(
                "https://play.google.com/store/apps/details?id=com.google.antigravity",
                isMainFrame = true,
            ),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.LoadFallbackUrl("https://antigravity.google.com/r/host-42"),
            CloudRelayWebNavigationPolicy.decide(
                "intent://antigravity.google.com/r/host-42#Intent;scheme=https;package=com.google.antigravity;S.browser_fallback_url=https%3A%2F%2Fantigravity.google.com%2Fr%2Fhost-42;end",
                isMainFrame = true,
            ),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Block,
            CloudRelayWebNavigationPolicy.decide(
                "intent://evil.example/phish#Intent;scheme=https;S.browser_fallback_url=https%3A%2F%2Fevil.example%2Fphish;end",
                isMainFrame = true,
            ),
        )
    }
}
