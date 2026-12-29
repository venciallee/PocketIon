package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmbedSubresourceProxyPolicyTest {

    @Test
    fun derivesStandardDirectoryJailAndResolvesSiblingAssets() {
        val jail = EmbedSubresourceProxyPolicy.deriveJail("file:///Users/alice/rpg-demo/index.html")
        assertNotNull(jail)
        assertEquals("/Users/alice/rpg-demo", jail.jailRoot)
        assertEquals("", jail.entryRelativeDir)
        assertEquals("index.html", jail.entryFileName)
        assertEquals("/index.html", EmbedSubresourceProxyPolicy.buildEntryPath(jail))

        val css = EmbedSubresourceProxyPolicy.resolveRequest(jail, "/styles.css?v=42#top")
        assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Allowed>(css)
        assertEquals("file:///Users/alice/rpg-demo/styles.css", css.hostUri)
        assertEquals("styles.css", css.relativePath)
        assertEquals("text/css; charset=utf-8", css.mimeType)
        assertTrue(css.isText)

        val js = EmbedSubresourceProxyPolicy.resolveRequest(jail, "/app.js")
        assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Allowed>(js)
        assertEquals("application/javascript; charset=utf-8", js.mimeType)

        val img = EmbedSubresourceProxyPolicy.resolveRequest(jail, "/assets/sword%20icon.png")
        assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Allowed>(img)
        assertEquals("file:///Users/alice/rpg-demo/assets/sword icon.png", img.hostUri)
        assertEquals("image/png", img.mimeType)
        assertFalse(img.isText)

        val font = EmbedSubresourceProxyPolicy.resolveRequest(jail, "/fonts/rune.woff2")
        assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Allowed>(font)
        assertEquals("font/woff2", font.mimeType)
        assertFalse(font.isText)
    }

    @Test
    fun widensDesignPreviewsJailByExactlyOneLevel() {
        val jail = EmbedSubresourceProxyPolicy.deriveJail(
            "file:///Users/alice/demo/.design/previews/01-dark-rpg.html",
        )
        assertNotNull(jail)
        assertEquals("/Users/alice/demo/.design", jail.jailRoot)
        assertEquals("previews", jail.entryRelativeDir)
        assertEquals("01-dark-rpg.html", jail.entryFileName)
        assertEquals("/previews/01-dark-rpg.html", EmbedSubresourceProxyPolicy.buildEntryPath(jail))

        val tokens = EmbedSubresourceProxyPolicy.resolveRequest(jail, "/tokens.css")
        assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Allowed>(tokens)
        assertEquals("file:///Users/alice/demo/.design/tokens.css", tokens.hostUri)

        val asset = EmbedSubresourceProxyPolicy.resolveRequest(jail, "/assets/hero.png")
        assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Allowed>(asset)
        assertEquals("file:///Users/alice/demo/.design/assets/hero.png", asset.hostUri)
    }

    @Test
    fun rejectsNonHostAndRootEntryUris() {
        assertNull(EmbedSubresourceProxyPolicy.deriveJail(null))
        assertNull(EmbedSubresourceProxyPolicy.deriveJail(""))
        assertNull(EmbedSubresourceProxyPolicy.deriveJail("data:text/html,<h1>Hi</h1>"))
        assertNull(EmbedSubresourceProxyPolicy.deriveJail("https://example.com/index.html"))
        assertNull(EmbedSubresourceProxyPolicy.deriveJail("/index.html"))
        assertNull(EmbedSubresourceProxyPolicy.deriveJail("C:/index.html"))
        assertNull(EmbedSubresourceProxyPolicy.deriveJail("/Users/alice/../etc/index.html"))
    }

    @Test
    fun blocksPathTraversalHiddenFilesAndDisallowedExtensions() {
        val jail = assertNotNull(EmbedSubresourceProxyPolicy.deriveJail("/Users/alice/rpg/index.html"))

        val traversalCases = listOf(
            "/../secret.js",
            "/assets/../../secret.js",
            "/%2e%2e/secret.js",
            "/%252e%252e/secret.js",
            "/..%2fsecret.js",
            "/./app.js",
        )
        for (path in traversalCases) {
            val res = EmbedSubresourceProxyPolicy.resolveRequest(jail, path)
            assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Blocked>(res, "Expected block for $path")
            assertEquals(403, res.httpStatus, "Expected 403 for $path")
        }

        val invalidCases = listOf(
            "/",
            "",
            "/assets/",
            "/..\\secret.js",
            "/app.js%00.png",
            "/C:/Windows/win.ini",
            "/%ZZ/app.js",
        )
        for (path in invalidCases) {
            val res = EmbedSubresourceProxyPolicy.resolveRequest(jail, path)
            assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Blocked>(res, "Expected block for $path")
        }

        val hiddenCases = listOf("/.env", "/.git/config", "/.ssh/id_rsa", "/assets/.DS_Store")
        for (path in hiddenCases) {
            val res = EmbedSubresourceProxyPolicy.resolveRequest(jail, path)
            assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Blocked>(res, "Expected block for $path")
            assertEquals(EmbedSubresourceProxyPolicy.BlockReason.HIDDEN_FILE, res.reason)
            assertEquals(403, res.httpStatus)
        }

        val disallowedExtCases = listOf(
            "/server.key",
            "/cert.pem",
            "/notes.md",
            "/nested.html",
            "/db.sqlite",
            "/id_rsa",
            "/run.sh",
        )
        for (path in disallowedExtCases) {
            val res = EmbedSubresourceProxyPolicy.resolveRequest(jail, path)
            assertIs<EmbedSubresourceProxyPolicy.SubresourceResolution.Blocked>(res, "Expected block for $path")
            assertEquals(EmbedSubresourceProxyPolicy.BlockReason.DISALLOWED_EXTENSION, res.reason)
            assertEquals(403, res.httpStatus)
        }
    }

    @Test
    fun navigationPolicyAllowsValidVirtualOriginsAndBlocksSpoofedOrExternalCustomSchemes() {
        val sessionId = "a".repeat(32)
        val iosUrl = "pocketion-embed://$sessionId/index.html"
        val androidUrl = "https://$sessionId.embed.pocketion.invalid/index.html"

        assertEquals(
            CloudRelayWebNavigationPolicy.EmbedNavigationDecision.ALLOW_IN_WEBVIEW,
            CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                rawUrl = iosUrl,
                isMainFrame = true,
                isUserLinkTap = false,
                allowedRemoteUrl = null,
            ),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.EmbedNavigationDecision.ALLOW_IN_WEBVIEW,
            CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                rawUrl = androidUrl,
                isMainFrame = true,
                isUserLinkTap = false,
                allowedRemoteUrl = null,
            ),
        )
        // Spoofed/short token must be rejected
        assertEquals(
            CloudRelayWebNavigationPolicy.EmbedNavigationDecision.BLOCK,
            CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                rawUrl = "pocketion-embed://short/index.html",
                isMainFrame = true,
                isUserLinkTap = true,
                allowedRemoteUrl = null,
            ),
        )
        assertEquals(
            CloudRelayWebNavigationPolicy.EmbedNavigationDecision.BLOCK,
            CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                rawUrl = "https://sub.$sessionId.embed.pocketion.invalid/index.html",
                isMainFrame = true,
                isUserLinkTap = false,
                allowedRemoteUrl = null,
            ),
        )
    }

    @Test
    fun sandboxCspLocksExfiltrationChannels() {
        val origin = "https://0123456789abcdef0123456789abcdef.embed.pocketion.invalid"
        val csp = EmbedSubresourceProxyPolicy.buildSandboxCsp(origin)
        assertTrue(csp.contains("connect-src 'self' $origin data: blob:"))
        assertTrue(csp.contains("img-src 'self' $origin data: blob:"))
        assertTrue(csp.contains("base-uri 'none'"))
        assertTrue(csp.contains("form-action 'none'"))
        assertTrue(csp.contains("object-src 'none'"))
    }
}
