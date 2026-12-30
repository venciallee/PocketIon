package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudRemotePluginsTest {

    // Minimal protobuf wire builder matching upstream remote_agent_proxy.proto & language_server.proto
    private class Wire {
        private val out = ArrayList<Byte>()

        private fun varint(v: Long) {
            var x = v.toULong()
            while (true) {
                if ((x and 0x7FUL.inv()) == 0UL) {
                    out.add(x.toByte())
                    return
                }
                out.add(((x and 0x7FUL) or 0x80UL).toByte())
                x = x shr 7
            }
        }

        fun str(field: Int, value: String) {
            val bytes = value.encodeToByteArray()
            varint(((field shl 3) or 2).toLong())
            varint(bytes.size.toLong())
            for (b in bytes) out.add(b)
        }

        fun bool(field: Int, value: Boolean) {
            varint(((field shl 3) or 0).toLong())
            varint(if (value) 1L else 0L)
        }

        fun enumVal(field: Int, value: Int) {
            varint(((field shl 3) or 0).toLong())
            varint(value.toLong())
        }

        fun msg(field: Int, block: Wire.() -> Unit) {
            val sub = Wire().apply(block).bytes()
            varint(((field shl 3) or 2).toLong())
            varint(sub.size.toLong())
            for (b in sub) out.add(b)
        }

        fun bytes(): ByteArray = out.toByteArray()
    }

    private fun sampleListPluginsResponse(): ByteArray = Wire().apply {
        // 1. GitHub (OAuth connected, remote_installed = true)
        msg(1) {
            str(1, "github")
            str(2, "GitHub")
            str(3, "1.2.0")
            str(4, "Access and clone GitHub repositories in remote sessions.")
            bool(6, true)
            msg(7) {
                str(1, "conn-gh-1")
                enumVal(2, 1) // CONNECTED
                str(4, "octocat")
                bool(5, true)
            }
            str(8, "https://accounts.example.com/oauth/github")
            msg(13) { str(1, "GitHub") }
            msg(16) {
                str(1, "github")
                str(2, "Work with GitHub via gh CLI")
            }
            bool(21, true)
        }
        // 2. Google Cloud: Antigravity Apps (OAuth required, not yet connected, remote_installed = true)
        msg(1) {
            str(1, "google-cloud-agy-remote-beta")
            str(2, "Google Cloud: Antigravity Apps")
            str(4, "Build, deploy, and operate on Google Cloud.")
            bool(6, true)
            str(8, "https://accounts.example.com/oauth/gcp")
            bool(21, true)
        }
        // 3. Android CLI (non-OAuth, remote_installed = true)
        msg(1) {
            str(1, "android-cli-plugin")
            str(2, "Android CLI")
            str(4, "Core tools and knowledge required to develop for Android.")
            bool(6, false)
            bool(21, true)
        }
        // 4. Calendar (OAuth expired, remote_installed = true)
        msg(1) {
            str(1, "gcalendar")
            str(2, "Google Calendar")
            str(4, "Read and create calendar events.")
            bool(6, true)
            msg(7) {
                str(1, "conn-cal-1")
                enumVal(2, 2) // EXPIRED
                str(4, "user@example.com")
                bool(5, true)
            }
            str(8, "https://accounts.example.com/oauth/calendar")
            bool(21, true)
        }
        // 5. Browse-only plugin (remote_installed = false, non-https URL must be rejected)
        msg(1) {
            str(1, "slack-browse")
            str(2, "Slack")
            str(4, "Send messages in Slack.")
            bool(6, true)
            str(8, "javascript:alert(1)")
            bool(21, false)
        }
    }.bytes()

    private fun sampleListInstalledPluginsResponse(): ByteArray = Wire().apply {
        // Installed MCP plugin present only in ListInstalledPlugins
        msg(1) {
            str(1, "chrome-devtools-plugin")
            msg(6) { str(1, "chrome-devtools") }
            bool(9, false)
            str(10, "Reliable automation and debugging in Chrome.")
            str(18, "Chrome DevTools")
            bool(19, false)
        }
        // Also enriches Android CLI with a skill & hooks
        msg(1) {
            str(1, "android-cli-plugin")
            msg(4) { str(1, "android-cli") }
            str(8, "{\"preToolUse\":[]}")
            str(18, "Android CLI")
        }
    }.bytes()

    @Test
    fun decodesAndMergesListPluginsAndListInstalledPlugins() {
        val remote = DirectOnePlatformCodec.decodeListPluginsResponse(sampleListPluginsResponse())
        val installed = DirectOnePlatformCodec.decodeListInstalledPluginsResponse(sampleListInstalledPluginsResponse())
        val catalog = DirectOnePlatformCodec.mergeCloudPluginCatalog(remote, installed)

        assertTrue(catalog.isCloudCatalog)
        assertFalse(catalog.supportsPluginToggle)
        assertEquals(6, catalog.plugins.size)

        val gh = catalog.plugins.first { it.id == "github" }
        assertEquals("GitHub", gh.name)
        assertTrue(gh.isInstalled)
        assertTrue(gh.authRequired)
        assertTrue(gh.accountSignedIn)
        assertFalse(gh.isAuthExpired)
        assertEquals("octocat", gh.connectedAccount)
        assertEquals("https://accounts.example.com/oauth/github", gh.authorizeUri)
        assertEquals(1, gh.skillCount)

        val gcp = catalog.plugins.first { it.id == "google-cloud-agy-remote-beta" }
        assertTrue(gcp.isInstalled)
        assertTrue(gcp.authRequired)
        assertFalse(gcp.accountSignedIn)
        assertFalse(gcp.isAuthExpired)
        assertEquals("https://accounts.example.com/oauth/gcp", gcp.authorizeUri)

        val androidCli = catalog.plugins.first { it.id == "android-cli-plugin" }
        assertTrue(androidCli.isInstalled)
        assertFalse(androidCli.authRequired)
        assertTrue(androidCli.isEnabled)
        assertEquals(1, androidCli.skillCount)
        assertTrue(androidCli.hasHooks)

        val cal = catalog.plugins.first { it.id == "gcalendar" }
        assertTrue(cal.isInstalled)
        assertTrue(cal.authRequired)
        assertFalse(cal.accountSignedIn)
        assertTrue(cal.isAuthExpired)
        assertEquals("user@example.com", cal.connectedAccount)

        val slack = catalog.plugins.first { it.id == "slack-browse" }
        assertFalse(slack.isInstalled)
        assertNull(slack.authorizeUri, "Non-HTTPS authorizeUri must be rejected")

        val chrome = catalog.plugins.first { it.id == "chrome-devtools-plugin" }
        assertEquals("Chrome DevTools", chrome.name)
        assertTrue(chrome.isInstalled)
        assertEquals(1, chrome.mcpServerCount)
        assertEquals("Cloud", chrome.scope)
    }

    @Test
    fun fetchCloudCustomizationsCatalogCallsDirectOnePlatformAndNeverSwallows401() = runTest {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val requestedUrls = mutableListOf<String>()
            val mockEngine = MockEngine { request ->
                val url = request.url.toString()
                requestedUrls.add(url)
                when {
                    url.endsWith("JetskiRemoteAgentProxyService/ListPlugins") -> respond(
                        content = sampleListPluginsResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    url.endsWith("JetskiRemoteAgentProxyService/ListInstalledPlugins") -> respond(
                        content = sampleListInstalledPluginsResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    else -> respond(
                        content = "Unexpected URL: $url",
                        status = HttpStatusCode.NotFound,
                    )
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "cloud-relay",
                    hostname = "Cloud",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/",
                    isOnline = true,
                ),
                httpClientOverride = HttpClient(mockEngine),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "test-api-key",
            )
            val catalog = client.fetchCloudCustomizationsCatalog()
            assertTrue(catalog.isCloudCatalog)
            assertEquals(6, catalog.plugins.size)
            assertTrue(requestedUrls.any { it.endsWith("JetskiRemoteAgentProxyService/ListPlugins") })
            assertTrue(requestedUrls.any { it.endsWith("JetskiRemoteAgentProxyService/ListInstalledPlugins") })
            assertTrue(requestedUrls.none { it.contains("GetAllPlugins") })
            client.close()

            // 401 from ListPlugins must throw Unauthorized even if ListInstalledPlugins returns 200
            val authEngine = MockEngine { request ->
                val url = request.url.toString()
                if (url.endsWith("/ListPlugins")) {
                    respond(content = "Unauthorized", status = HttpStatusCode.Unauthorized)
                } else {
                    respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                }
            }
            val authClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "cloud-relay",
                    hostname = "Cloud",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/",
                    isOnline = true,
                ),
                httpClientOverride = HttpClient(authEngine),
                sessionCookie = "SAPISID=expired; SID=expired",
                relayApiKey = "test-api-key",
            )
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                authClient.fetchCloudCustomizationsCatalog()
            }
            authClient.close()
        }
    }
}
