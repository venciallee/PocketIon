package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudRelayWebNavigationPolicyTest {

    @Test
    fun blocksCustomAppSchemesAndStoreRedirects() {
        val blocked = listOf(
            "antigravity://r/host-123",
            "googleantigravity://open?id=host-123",
            "com.google.antigravity://r/host-123",
            "market://details?id=com.google.antigravity",
            "itms-apps://apps.apple.com/app/id1234567890",
            "tel:+15551234567",
            "mailto:support@example.com",
            "https://play.google.com/store/apps/details?id=com.google.antigravity",
            "https://market.android.com/details?id=com.google.antigravity",
            "https://apps.apple.com/us/app/google-antigravity/id1234567890",
            "https://itunes.apple.com/app/id1234567890",
        )
        for (url in blocked) {
            assertEquals(
                CloudRelayWebNavigationPolicy.Decision.Block,
                CloudRelayWebNavigationPolicy.decide(url, isMainFrame = true),
                "Main-frame URL should be blocked: $url",
            )
            assertEquals(
                CloudRelayWebNavigationPolicy.Decision.Block,
                CloudRelayWebNavigationPolicy.decide(url, isMainFrame = false),
                "Subframe URL should be blocked: $url",
            )
        }
    }

    @Test
    fun allowsNormalGoogleAndAntigravityHttpNavigations() {
        val allowed = listOf(
            "https://antigravity.google.com/r/host-123",
            "https://antigravity.google/r/host-123",
            "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fantigravity.google.com%2Fr%2Fhost-123",
            "http://127.0.0.1:8787/r/local-host",
            "about:blank",
            "about:srcdoc",
        )
        for (url in allowed) {
            assertEquals(
                CloudRelayWebNavigationPolicy.Decision.Allow,
                CloudRelayWebNavigationPolicy.decide(url, isMainFrame = true),
                "Expected allow for $url",
            )
        }
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Allow,
            CloudRelayWebNavigationPolicy.decide("data:text/html,ok", isMainFrame = false),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Block,
            CloudRelayWebNavigationPolicy.decide("data:text/html,ok", isMainFrame = true),
        )
    }

    @Test
    fun redirectsAndroidIntentUriOnlyToTrustedAntigravityOrGoogleFallbackUrl() {
        val intentWithSafeFallback =
            "intent://antigravity.google.com/r/host-123#Intent;scheme=https;package=com.google.antigravity;" +
                "S.browser_fallback_url=https%3A%2F%2Fantigravity.google.com%2Fr%2Fhost-123%3Fauthuser%3D1;end"
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.LoadFallbackUrl(
                "https://antigravity.google.com/r/host-123?authuser=1",
            ),
            CloudRelayWebNavigationPolicy.decide(intentWithSafeFallback, isMainFrame = true),
        )
        // Subframe intent:// handoffs are blocked outright rather than hijacking main navigation
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Block,
            CloudRelayWebNavigationPolicy.decide(intentWithSafeFallback, isMainFrame = false),
        )

        // Intent with arbitrary third-party fallback must be blocked (no open redirect)
        val intentToUntrustedHost =
            "intent://evil.example/phish#Intent;scheme=https;package=com.evil.app;" +
                "S.browser_fallback_url=https%3A%2F%2Fevil.example%2Fphish;end"
        assertNull(CloudRelayWebNavigationPolicy.extractSafeIntentBrowserFallbackUrl(intentToUntrustedHost))
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Block,
            CloudRelayWebNavigationPolicy.decide(intentToUntrustedHost, isMainFrame = true),
        )

        // Intent with Play Store fallback or no fallback must be blocked
        val intentToPlayStore =
            "intent://antigravity.google.com/r/host-123#Intent;scheme=https;package=com.google.antigravity;" +
                "S.browser_fallback_url=https%3A%2F%2Fplay.google.com%2Fstore%2Fapps%2Fdetails%3Fid%3Dcom.google.antigravity;end"
        assertNull(CloudRelayWebNavigationPolicy.extractSafeIntentBrowserFallbackUrl(intentToPlayStore))
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Block,
            CloudRelayWebNavigationPolicy.decide(intentToPlayStore, isMainFrame = true),
        )

        val intentWithoutFallback =
            "intent://antigravity.google.com/r/host-123#Intent;scheme=https;package=com.google.antigravity;end"
        assertEquals(
            CloudRelayWebNavigationPolicy.Decision.Block,
            CloudRelayWebNavigationPolicy.decide(intentWithoutFallback, isMainFrame = true),
        )
    }

    @Test
    fun enforcesRelayBridgeOriginAndSandboxedEmbedCookieAndNavigationBoundaries() {
        // 1. JS bridge origin allowlist
        assertTrue(CloudRelayWebNavigationPolicy.isTrustedRelayBridgeUrl("https://antigravity.google.com/r/host-1"))
        assertTrue(CloudRelayWebNavigationPolicy.isTrustedRelayBridgeUrl("http://127.0.0.1:8787/r/local"))
        assertFalse(CloudRelayWebNavigationPolicy.isTrustedRelayBridgeUrl("https://accounts.google.com/ServiceLogin"))
        assertFalse(CloudRelayWebNavigationPolicy.isTrustedRelayBridgeUrl("https://antigravity.google.com.evil.example/"))
        assertFalse(CloudRelayWebNavigationPolicy.isTrustedRelayBridgeUrl("file:///data/local/tmp/x.html"))
        assertFalse(CloudRelayWebNavigationPolicy.isTrustedRelayBridgeUrl(null))

        // 2. Android sandboxed embed subresource blocking against shared Google/Antigravity CookieManager domains
        assertTrue(
            CloudRelayWebNavigationPolicy.shouldBlockSandboxedSubresource(
                requestUrl = "https://antigravity.google.com/\$rpc/list",
                allowedRemoteUrl = null,
            ),
        )
        assertTrue(
            CloudRelayWebNavigationPolicy.shouldBlockSandboxedSubresource(
                requestUrl = "https://accounts.google.com/ListAccounts",
                allowedRemoteUrl = null,
            ),
        )
        assertTrue(
            CloudRelayWebNavigationPolicy.shouldBlockSandboxedSubresource(
                requestUrl = "https://www.youtube.com/pixel",
                allowedRemoteUrl = null,
            ),
        )
        assertFalse(
            CloudRelayWebNavigationPolicy.shouldBlockSandboxedSubresource(
                requestUrl = "https://cdn.jsdelivr.net/npm/chart.js",
                allowedRemoteUrl = null,
            ),
        )
        assertFalse(
            CloudRelayWebNavigationPolicy.shouldBlockSandboxedSubresource(
                requestUrl = "https://antigravity.local/app.js",
                allowedRemoteUrl = null,
            ),
        )

        // 3. Sandboxed HTML widget navigation requires user gesture for external links and rejects prefix spoofing
        assertEquals(
            CloudRelayWebNavigationPolicy.EmbedNavigationDecision.ALLOW_IN_WEBVIEW,
            CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                rawUrl = "https://antigravity.local/#section",
                isMainFrame = true,
                isUserLinkTap = false,
                allowedRemoteUrl = null,
            ),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.EmbedNavigationDecision.BLOCK,
            CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                rawUrl = "https://antigravity.local.evil.example/",
                isMainFrame = true,
                isUserLinkTap = false,
                allowedRemoteUrl = null,
            ),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.EmbedNavigationDecision.BLOCK,
            CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                rawUrl = "https://evil.example/auto-redirect",
                isMainFrame = true,
                isUserLinkTap = false,
                allowedRemoteUrl = null,
            ),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.EmbedNavigationDecision.OPEN_EXTERNALLY,
            CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                rawUrl = "https://example.com/docs",
                isMainFrame = true,
                isUserLinkTap = true,
                allowedRemoteUrl = null,
            ),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.EmbedNavigationDecision.BLOCK,
            CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                rawUrl = "antigravity://r/host-1",
                isMainFrame = true,
                isUserLinkTap = true,
                allowedRemoteUrl = null,
            ),
        )
    }
}
