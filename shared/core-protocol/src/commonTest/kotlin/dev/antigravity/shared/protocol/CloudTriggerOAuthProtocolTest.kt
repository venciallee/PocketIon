package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.CloudTriggerOAuthValidator
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.TriggerCredentialExpiryStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudTriggerOAuthProtocolTest {

    private fun pbVarint(v: Long): ByteArray = ProtobufStepCodec.encodeVarint(v.toULong())
    private fun pbTag(field: Int, wire: Int): ByteArray = pbVarint(((field shl 3) or wire).toLong())
    private fun pbStr(field: Int, value: String): ByteArray {
        val b = value.encodeToByteArray()
        return pbTag(field, 2) + pbVarint(b.size.toLong()) + b
    }
    private fun pbLen(field: Int, payload: ByteArray): ByteArray =
        pbTag(field, 2) + pbVarint(payload.size.toLong()) + payload
    private fun pbInt(field: Int, value: Long): ByteArray = pbTag(field, 0) + pbVarint(value)
    private fun pbBool(field: Int, value: Boolean): ByteArray = pbTag(field, 0) + byteArrayOf(if (value) 1 else 0)
    private fun pbTimestamp(field: Int, epochSec: Long): ByteArray = pbLen(field, pbInt(1, epochSec))

    @Test
    fun testOAuthAuthorizeUriStrictValidator() {
        val valid = "https://accounts.google.com/o/oauth2/v2/auth?client_id=demo&state=secret_state"
        assertEquals(valid, CloudTriggerOAuthValidator.validateAuthorizeUri(valid))
        assertEquals(
            "https://accounts.google.com/o/oauth2/v2/auth",
            CloudTriggerOAuthValidator.redactedForLogs(valid),
        )
        assertNotNull(CloudTriggerOAuthValidator.validateAuthorizeUri("https://accounts.google.com:443/o/oauth2/auth"))

        // Reject insecure, spoofed, userinfo, non-443, and malformed URIs
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri(null))
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri(""))
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri("http://accounts.google.com/o/oauth2/auth"))
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri("https://evil.example.com/o/oauth2/auth"))
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri("https://accounts.google.com.evil.example/auth"))
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri("https://accounts.google.com@evil.example/auth"))
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri("https://user:pass@accounts.google.com/auth"))
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri("https://accounts.google.com:8443/auth"))
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri("javascript:alert(1)"))
        assertNull(CloudTriggerOAuthValidator.validateAuthorizeUri("https://accounts.google.com/auth\nX-Inject: 1"))
    }

    @Test
    fun testDirectOnePlatformListTriggerOptionsAndRenewCredentialsCodec() {
        val cronOption = pbStr(1, "cron") +
            pbStr(2, "Schedule") +
            pbStr(3, "Run on a schedule") +
            pbInt(4, 1) +
            pbBool(6, false)
        val webhookOption = pbStr(1, "github_pr") +
            pbStr(2, "GitHub Pull Request") +
            pbInt(4, 2) +
            pbBool(6, true) +
            pbStr(7, "https://accounts.google.com/o/oauth2/v2/auth?scope=gh")
        val responseBytes = pbLen(1, cronOption) +
            pbLen(1, webhookOption) +
            pbBool(2, true) +
            pbStr(3, "https://accounts.google.com/o/oauth2/v2/auth?state=global_123")

        val decoded = DirectOnePlatformCodec.decodeListTriggerOptionsResponse(responseBytes)
        assertEquals(2, decoded.options.size)
        assertEquals("cron", decoded.options[0].id)
        assertEquals("Schedule", decoded.options[0].displayName)
        assertEquals("github_pr", decoded.options[1].id)
        assertTrue(decoded.options[1].oauthConsentRequired)
        assertTrue(decoded.oauthConsentRequired)
        assertTrue(decoded.isGlobalOAuthConsentRequired)
        assertEquals(
            "https://accounts.google.com/o/oauth2/v2/auth?state=global_123",
            decoded.oauthAuthorizeUri,
        )

        // Scrubbing one-time authorize URI leaves consent flag intact while removing URL from memory
        val scrubbed = decoded.clearingOneTimeAuthorizeUri()
        assertTrue(scrubbed.oauthConsentRequired)
        assertNull(scrubbed.oauthAuthorizeUri)
        assertTrue(scrubbed.options.all { it.oauthAuthorizeUri == null })

        // RenewTriggerCredentials encode + decode
        val renewReq = DirectOnePlatformCodec.encodeRenewTriggerCredentialsRequest(
            triggerIds = listOf("cloud:trig-1", "trig-2"),
            agentId = "agent-demo",
        )
        assertTrue(renewReq.isNotEmpty())
        val renewRespBytes = pbInt(1, 2) + pbInt(2, 3) + pbTimestamp(3, 1_800_000_000L) + pbBool(4, false)
        val renewResp = DirectOnePlatformCodec.decodeRenewTriggerCredentialsResponse(renewRespBytes)
        assertEquals(2, renewResp.renewedCount)
        assertEquals(3, renewResp.triggerCount)
        assertEquals(1_800_000_000_000L, renewResp.agentCredentialExpireTimeEpochMs)
        assertFalse(renewResp.agentCredentialRefreshRequired)

        // RemoteTrigger field 14 credential_expiration_time + field 11 option_id decoding
        val nowMs = 1_750_000_000_000L
        val expiringIn2DaysSec = (nowMs + 2L * 86_400_000L) / 1000L
        val trigProto = pbStr(1, "trig-nightly") +
            pbInt(3, 1) +
            pbStr(4, "Nightly Review") +
            pbStr(5, "Review open bugs") +
            pbStr(11, "cron") +
            pbTimestamp(14, expiringIn2DaysSec)
        val triggersPage = DirectOnePlatformCodec.decodeListTriggersResponse(
            data = pbLen(1, trigProto),
        )
        assertEquals(1, triggersPage.automations.size)
        val item = triggersPage.automations.first()
        assertEquals("cron", item.optionId)
        assertEquals(expiringIn2DaysSec * 1000L, item.credentialExpirationTimeEpochMs)
        assertEquals(
            TriggerCredentialExpiryStatus.EXPIRING_SOON,
            CloudTriggerAuthState.credentialExpiryStatus(triggersPage.automations, nowEpochMs = nowMs),
        )
        assertEquals(
            TriggerCredentialExpiryStatus.EXPIRED,
            CloudTriggerAuthState.credentialExpiryStatus(
                triggersPage.automations,
                nowEpochMs = (expiringIn2DaysSec + 60L) * 1000L,
            ),
        )
    }

    @Test
    fun testDirectCloudAndDesktopFallbackListTriggerOptionsAndRenewCredentials() = runTest {
        withContext(Dispatchers.Default) {
            val seenDirectMethods = mutableListOf<String>()
            val optResp = pbLen(1, pbStr(1, "cron") + pbStr(2, "Schedule") + pbInt(4, 1)) +
                pbBool(2, true) +
                pbStr(3, "https://accounts.google.com/o/oauth2/v2/auth?state=direct_cloud")
            val renewResp = pbInt(1, 1) + pbInt(2, 1)

            val engine = MockEngine { req ->
                val method = req.url.encodedPath.substringAfterLast('/')
                if (req.url.host == "aicode.clients6.google.com") {
                    seenDirectMethods.add(method)
                    when (method) {
                        "ListTriggerOptions" -> respond(
                            content = optResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                        "RenewTriggerCredentials" -> respond(
                            content = renewResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                        else -> respond(ByteArray(0), HttpStatusCode.NotFound)
                    }
                } else {
                    respond("Desktop offline", HttpStatusCode.ServiceUnavailable)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "mac-offline-01",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/mac-offline-01",
                isOnline = false,
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            // Works 1-hop direct even when Desktop is offline
            val options = client.listCloudTriggerOptions()
            assertTrue(options.isGlobalOAuthConsentRequired)
            assertEquals("https://accounts.google.com/o/oauth2/v2/auth?state=direct_cloud", options.oauthAuthorizeUri)

            val renewed = client.renewCloudTriggerCredentials(triggerIds = listOf("trig-1"))
            assertEquals(1, renewed.renewedCount)
            assertEquals(listOf("ListTriggerOptions", "RenewTriggerCredentials"), seenDirectMethods)

            // Direct LAN Desktop fallback JSON decoding
            val desktopMethods = mutableListOf<String>()
            val lanEngine = MockEngine { req ->
                val method = req.url.encodedPath.substringAfterLast('/')
                desktopMethods.add(method)
                when (method) {
                    "ListTriggerOptions" -> respond(
                        content = """{"options":[{"id":"cron","displayName":"Schedule","category":1}],"oauthConsentRequired":true,"oauthAuthorizeUri":"https://accounts.google.com/o/oauth2/v2/auth?state=lan"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    "RenewTriggerCredentials" -> respond(
                        content = """{"renewedCount":2,"triggerCount":2}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val lanClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "lan-01",
                    hostname = "dev-mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42424",
                    isOnline = true,
                ),
                csrfToken = "demo-csrf",
                httpClientOverride = HttpClient(lanEngine),
            )
            val lanOptions = lanClient.listCloudTriggerOptions()
            assertTrue(lanOptions.isGlobalOAuthConsentRequired)
            assertEquals("https://accounts.google.com/o/oauth2/v2/auth?state=lan", lanOptions.oauthAuthorizeUri)
            val lanRenew = lanClient.renewCloudTriggerCredentials()
            assertEquals(2, lanRenew.renewedCount)
            assertEquals(listOf("ListTriggerOptions", "RenewTriggerCredentials"), desktopMethods)
        }
    }

    @Test
    fun testDesktopListTriggersAndCrudFallbackWhenDirectCloudUnavailableOrLan() = runTest {
        withContext(Dispatchers.Default) {
            val desktopMethods = mutableListOf<String>()
            val desktopBodies = mutableMapOf<String, String>()

            val listTriggersJson = """
                {
                  "triggers": [
                    {
                      "triggerId": "trig-remote-1",
                      "state": "TRIGGER_STATE_ACTIVE",
                      "displayName": "Morning Summary",
                      "prompt": "Summarize yesterday's changes",
                      "optionId": "cron",
                      "fields": {
                        "expression": { "values": ["0 9 * * *"] },
                        "time_zone": { "values": ["UTC"] }
                      },
                      "summary": "Daily at 9:00 AM",
                      "lastFiredTime": "2026-12-15T09:00:00Z",
                      "recentRuns": [
                        {
                          "runId": "run-101",
                          "status": "TRIGGER_RUN_STATUS_DELIVERED",
                          "startTime": "2026-12-15T09:00:00Z",
                          "finishTime": "2026-12-15T09:01:00Z",
                          "conversationId": "conv-run-101"
                        }
                      ]
                    },
                    {
                      "triggerId": "trig-remote-paused",
                      "state": "TRIGGER_STATE_PAUSED",
                      "displayName": "Evening Reminder",
                      "prompt": "Send reminder",
                      "optionId": "cron",
                      "fields": {
                        "expression": { "values": ["0 21 * * *"] }
                      }
                    }
                  ]
                }
            """.trimIndent()

            val getSidecarsJson = """
                {
                  "sidecars": [
                    {
                      "sidecarId": "demo-a7ade3",
                      "status": "SIDECAR_STATUS_RUNNING",
                      "config": {
                        "builtin": "schedule",
                        "displayName": "Local Check",
                        "args": ["CRON_TZ=UTC 0 19 * * *", "agentapi", "new-conversation", "--", "say hello"],
                        "agentPermissions": {
                          "workspaceUris": ["file:///Users/dev/.gemini/config/sidecars/demo-a7ade3"]
                        }
                      },
                      "userConfig": { "enabled": true }
                    }
                  ]
                }
            """.trimIndent()

            // 1. Direct LAN client gets BOTH local sidecars AND Desktop LanguageServerService/ListTriggers
            val lanEngine = MockEngine { req ->
                val method = req.url.encodedPath.substringAfterLast('/')
                desktopMethods.add(method)
                val body = (req.body as? io.ktor.http.content.TextContent)?.text
                    ?: (req.body as? io.ktor.http.content.ByteArrayContent)?.bytes()?.decodeToString()
                    ?: ""
                desktopBodies[method] = body
                when (method) {
                    "ListTriggers" -> respond(listTriggersJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    "GetSidecars" -> respond(getSidecarsJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    "GetSidecarEvents" -> respond("""{"events":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    "ListProjects" -> respond("""{"projects":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val lanClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "lan-01",
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42424",
                    isOnline = true,
                ),
                csrfToken = "demo-csrf",
                httpClientOverride = HttpClient(lanEngine),
            )
            val automations = lanClient.listAutomations()
            assertEquals(3, automations.size, "Must merge Desktop Remote Triggers (2) and local sidecars (1)")
            val remote1 = automations.first { it.id == "trig-remote-1" }
            assertEquals("Morning Summary", remote1.title)
            assertEquals(dev.antigravity.shared.model.AutomationSectionKind.SCHEDULED, remote1.section)
            assertEquals(1, remote1.recentRuns.size)
            assertEquals("conv-run-101", remote1.recentRuns.first().cascadeId)
            val remotePaused = automations.first { it.id == "trig-remote-paused" }
            assertEquals(dev.antigravity.shared.model.AutomationSectionKind.PAUSED, remotePaused.section)

            // Local sidecar must not leak its own sidecarId (`demo-a7ade3`) as projectSlug
            val localItem = automations.first { it.id == "demo-a7ade3" }
            assertEquals("This Computer", localItem.projectSlug)
            assertFalse(localItem.scheduleSummary.contains("demo-a7ade3"))

            // Cloud Trigger CRUD over LAN must call Desktop UpdateTrigger / RunTrigger / DeleteTrigger (never ManageSidecar)
            desktopMethods.clear()
            lanClient.setAutomationPaused("trig-remote-1", paused = true, instanceUuidOverride = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID)
            lanClient.triggerAutomationNow("trig-remote-1", instanceUuidOverride = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID)
            lanClient.deleteAutomation("trig-remote-paused", instanceUuidOverride = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID)
            assertTrue("UpdateTrigger" in desktopMethods)
            assertTrue("RunTrigger" in desktopMethods)
            assertTrue("DeleteTrigger" in desktopMethods)
            assertFalse("ManageSidecar" in desktopMethods)
            assertTrue(desktopBodies["UpdateTrigger"].orEmpty().contains("BACKEND_TYPE_REMOTE_AICODE"))
            assertTrue(desktopBodies["RunTrigger"].orEmpty().contains("trig-remote-1"))
            assertTrue(desktopBodies["DeleteTrigger"].orEmpty().contains("trig-remote-paused"))

            // 2. Cloud Relay falls back to Desktop ListTriggers & ListTriggerOptions when Direct OnePlatform returns empty/403
            val instanceUuid = "a1b2c3d4-0088-4000-8000-000000000088"
            var desktopProxyListTriggers = 0
            var desktopProxyListOptions = 0
            val relayEngine = MockEngine { req ->
                val path = req.url.encodedPath
                val rawBody = (req.body as? io.ktor.http.content.ByteArrayContent)?.bytes()?.decodeToString() ?: ""
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    req.url.host == "aicode.clients6.google.com" && path.endsWith("/ListTriggers") -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    req.url.host == "aicode.clients6.google.com" && path.endsWith("/ListTriggerOptions") -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val b64Payload = when {
                            rawBody.contains("/ListTriggers") -> {
                                desktopProxyListTriggers += 1
                                listTriggersJson.encodeToByteArray().toByteString().base64()
                            }
                            rawBody.contains("/ListTriggerOptions") -> {
                                desktopProxyListOptions += 1
                                val optJson = """{"options":[],"oauthConsentRequired":true,"oauthAuthorizeUri":"https://accounts.google.com/o/oauth2/v2/auth?state=desktop_fallback"}"""
                                optJson.encodeToByteArray().toByteString().base64()
                            }
                            rawBody.contains("/GetSidecars") -> {
                                getSidecarsJson.encodeToByteArray().toByteString().base64()
                            }
                            else -> "{}".encodeToByteArray().toByteString().base64()
                        }
                        respond(
                            content = """["$b64Payload",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val relayClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = instanceUuid,
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(relayEngine),
            )
            relayClient.listRelayInstances()

            val relayAutos = relayClient.listAutomations(includeAllOnlineLocalHosts = true)
            assertEquals(1, desktopProxyListTriggers, "Cloud Relay must fall back to Desktop ListTriggers when Direct OnePlatform returns 0 triggers")
            assertEquals(3, relayAutos.size)
            assertTrue(relayAutos.any { it.id == "trig-remote-1" })
            assertTrue(relayAutos.any { it.id == "trig-remote-paused" })

            val relayOpts = relayClient.listCloudTriggerOptions()
            assertEquals(1, desktopProxyListOptions, "Cloud Relay must fall back to Desktop ListTriggerOptions when Direct OnePlatform returns empty state")
            assertTrue(relayOpts.isGlobalOAuthConsentRequired, "Global OAuth consent must be true when oauthConsentRequired=true with authorize URI")
            assertTrue(relayOpts.needsOAuthConsent(relayAutos))
        }
    }

    @Test
    fun testDecodeTriggerProtoField30RecentRuns() {
        val runProto = pbStr(1, "run-pb-1") +
            pbInt(2, 2) + // TRIGGER_RUN_STATUS_DELIVERED
            pbTimestamp(3, 1_750_000_000L) +
            pbTimestamp(4, 1_750_000_060L) +
            pbStr(5, "conv-pb-1")
        val trigProto = pbStr(1, "trig-with-runs") +
            pbInt(3, 1) +
            pbStr(4, "Daily Digest") +
            pbStr(5, "Summarize daily activity") +
            pbStr(11, "cron") +
            pbLen(30, runProto)
        val page = DirectOnePlatformCodec.decodeListTriggersResponse(
            data = pbLen(1, trigProto),
        )
        assertEquals(1, page.automations.size)
        val item = page.automations.first()
        assertEquals(1, item.recentRuns.size)
        assertEquals("run-pb-1", item.recentRuns.first().id)
        assertEquals("conv-pb-1", item.recentRuns.first().cascadeId)
        assertEquals(dev.antigravity.shared.model.AutomationRunStatus.SUCCEEDED, item.recentRuns.first().status)
        assertEquals(1_750_000_060_000L, item.recentRuns.first().atEpochMs)
        assertEquals("Ran", item.lastRunText)
        assertEquals(1_750_000_060_000L, item.lastRunAtEpochMs)
    }
}
