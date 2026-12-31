package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okio.ByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudRelayAuthAndSyncRegressionTest {

    @Test
    fun testDiscoverRelayApiKeyFromBootstrapScriptAndRetryOnInvalidKey() = runTest {
        withContext(Dispatchers.Default) {
            val discoveredKey = "AI" + "zaSyA1B2C3D4E5F6G7H8I9J0K1L2M3N4O5P6Q"
            val staleKey = "AI" + "zaSySTALEKEY0000000000000000000000000"
            var listInstancesCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/r/a1b2c3d4-0001-4000-8000-000000000001-v2" -> {
                        respond(
                            content = """<html><head><script src="/_/boq/antigravity_main.js"></script></head></html>""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    path == "/_/boq/antigravity_main.js" -> {
                        respond(
                            content = """window.__cfg = {"apiKey": "$discoveredKey"};""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                        )
                    }
                    path.endsWith("/ListInstances") -> {
                        listInstancesCalls += 1
                        val sentKey = request.headers["X-Goog-Api-Key"]
                        if (sentKey != discoveredKey) {
                            respond(
                                content = """{"error":{"message":"API_KEY_INVALID: x-goog-api-key rejected"}}""",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = """[[["a1b2c3d4-0001-4000-8000-000000000001-v2",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            )
            // Seed a stale key to verify 403 API_KEY_INVALID triggers bootstrap JS rediscovery + automatic retry.
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = staleKey,
                httpClientOverride = HttpClient(engine),
            )

            val instances = client.listRelayInstances(authUserOverride = "0")
            assertEquals(2, listInstancesCalls, "ListInstances must retry once after refreshing invalid API key")
            assertEquals(1, instances.size)
            assertEquals("MacBook Pro", instances.first().name)
            assertEquals(discoveredKey, client.currentRelayApiKey())
        }
    }

    @Test
    fun testResolveCloudRelayInstanceThrowsUnauthorizedInsteadOfFabricatingUuidHost() = runTest {
        withContext(Dispatchers.Default) {
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/ListInstances")) {
                    respond(
                        content = """{"error":{"code":401,"message":"Google session expired"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond("<html></html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html"))
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = rawUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=expired_cookie; SID=expired_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.resolveCloudRelayInstance(preferredIdentifier = rawUuid, allowCrossHostFallback = true)
            }
        }
    }

    @Test
    fun testFetchFederatedPropagatesUnauthorizedInsteadOfReturningEmpty() = runTest {
        withContext(Dispatchers.Default) {
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$rawUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand") -> {
                        respond(
                            content = """{"error":{"code":401,"message":"Session expired"}}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond("", HttpStatusCode.OK)
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = "MacBook Pro",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=expired_cookie; SID=expired_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.fetchFederatedWorkspacesAndSummaries(skipRelayListRefresh = false)
            }
        }
    }

    @Test
    fun testDecodeListInstancesSupportsProtojsonObjectAndDeviceNameKeys() {
        val protojson = """
            {
              "instances": [
                {
                  "uuid": "uuid-mac-studio-v2",
                  "metadata": {
                    "deviceName": "Mac Studio M4",
                    "appVersion": "2.33.0",
                    "supportsChunking": true
                  },
                  "status": "CONNECTED"
                }
              ]
            }
        """.trimIndent().encodeToByteArray()

        val decoded = CloudRelayJspbCodec.decodeListInstancesResponse(protojson)
        assertEquals(1, decoded.size)
        assertEquals("uuid-mac-studio-v2", decoded[0].uuid)
        assertEquals("Mac Studio M4", decoded[0].name)
        assertEquals("2.33.0", decoded[0].version)
        assertEquals(RelayInstanceStatus.CONNECTED, decoded[0].status)
        assertTrue(decoded[0].supportsChunking)
    }

    @Test
    fun testRotatesPastBlockedOneGoogleApiKeyToModulePreloadApiServiceKey() = runTest {
        withContext(Dispatchers.Default) {
            val blockedOgsKey = "AI" + "zaSyOGSBLOCKED00000000000000000000000"
            val validApiServiceKey = "AI" + "zaSyREALAPISERVICE1111111111111111111"
            val attemptedKeys = mutableListOf<String?>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/r/a1b2c3d4-0001-4000-8000-000000000001-v2" -> {
                        respond(
                            content = """
                                <html><head>
                                <script>window.WIZ_global_data = {"ogsKey":"$blockedOgsKey"};</script>
                                <link rel="modulepreload" href="/_/boq/antigravity_app.mjs">
                                </head></html>
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    path == "/_/boq/antigravity_app.mjs" -> {
                        respond(
                            content = """export const cfg = {"x-goog-api-key": "$validApiServiceKey"};""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                        )
                    }
                    path.endsWith("/ListInstances") -> {
                        val sentKey = request.headers["X-Goog-Api-Key"]
                        attemptedKeys.add(sentKey)
                        if (sentKey == validApiServiceKey) {
                            respond(
                                content = """[[["a1b2c3d4-0001-4000-8000-000000000001-v2",["Studio Mac","2.33.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[7,"Requests to this API devtools_jetski_boq_api_proto.ApiService method ListInstances are blocked."]""",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            )
            // Start with no explicit key: HTML returns blockedOgsKey first, then modulepreload JS provides validApiServiceKey.
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = null,
                httpClientOverride = HttpClient(engine),
            )

            val instances = client.listRelayInstances(authUserOverride = "0")
            assertEquals(1, instances.size)
            assertEquals("Studio Mac", instances[0].name)
            assertEquals(validApiServiceKey, client.currentRelayApiKey())
            assertTrue(attemptedKeys.contains(blockedOgsKey))
            assertTrue(attemptedKeys.contains(validApiServiceKey))
        }
    }

    @Test
    fun testUnauthorizedDiagnosticIncludesHttpStatusAndSafeCookieSummaryWithoutLeakingSecretValues() = runTest {
        withContext(Dispatchers.Default) {
            val secretCookieVal = "SUPER_SECRET_COOKIE_VALUE_DO_NOT_LEAK"
            val engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/ListInstances")) {
                    respond(
                        content = """{"error":{"code":401,"message":"UNAUTHENTICATED: SAPISIDHASH mismatch"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond("<html></html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html"))
                }
            }

            val host = RemoteHostInstance(
                instanceId = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                hostname = "Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=$secretCookieVal; SID=sid_val; OSID=osid_val",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            val err = assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.listRelayInstances(authUserOverride = "0")
            }
            assertTrue(err.detail.contains("HTTP 401"), "Expected HTTP 401 in diagnostic: ${err.detail}")
            assertTrue(err.detail.contains("SAPISID"), "Expected cookie key name in diagnostic: ${err.detail}")
            assertTrue(err.detail.contains("OSID"), "Expected OSID cookie key name in diagnostic: ${err.detail}")
            assertTrue(err.detail.contains("SAPISIDHASH mismatch"), "Expected server error snippet: ${err.detail}")
            assertTrue(!err.detail.contains(secretCookieVal), "Diagnostic must NEVER leak raw cookie values")
        }
    }

    @Test
    fun testOriginApiKeyDiscoveryRunsAtMostOnceAcrossAuthUsers() = runTest {
        withContext(Dispatchers.Default) {
            val badKey1 = "AI" + "zaSyBADKEYONE000000000000000000000000"
            val badKey2 = "AI" + "zaSyBADKEYTWO000000000000000000000000"
            var htmlFetchCount = 0
            var jsFetchCount = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/r/a1b2c3d4-0001-4000-8000-000000000001-v2" || path == "/" -> {
                        htmlFetchCount += 1
                        respond(
                            content = """<html><script>window.__k="$badKey1";</script><script src="/_/boq/app.js"></script></html>""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    path == "/_/boq/app.js" -> {
                        jsFetchCount += 1
                        respond(
                            content = """const k = "$badKey2";""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                        )
                    }
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """{"error":{"code":403,"message":"API_KEY_SERVICE_BLOCKED: Requests to this API are blocked"}}""",
                            status = HttpStatusCode.Forbidden,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                hostname = "Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = null,
                httpClientOverride = HttpClient(engine),
            )

            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.resolveCloudRelayInstance(preferredIdentifier = host.instanceId, allowCrossHostFallback = true)
            }
            assertEquals(1, htmlFetchCount, "Origin HTML must be crawled at most once per client even across 5 authUsers")
            assertEquals(1, jsFetchCount, "Origin bootstrap JS must be crawled at most once per client")
        }
    }

    @Test
    fun testVerifyConnectionSkipsJetboxStreamAndUsesUnencodedRpcPath() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyHANDSHAKEKEY000000000000000000000"
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val recordLock = Mutex()
            var streamCalls = 0
            val observedUrls = mutableListOf<String>()
            val engine = MockEngine { request ->
                val fullUrl = request.url.toString()
                recordLock.withLock { observedUrls.add(fullUrl) }
                val path = request.url.encodedPath
                when {
                    path.endsWith("/StreamProxyCommand") -> {
                        recordLock.withLock { streamCalls += 1 }
                        respond("", HttpStatusCode.OK)
                    }
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$rawUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val b64Json = okio.ByteString.Companion.run {
                            """{"workspaces":[],"trajectorySummaries":{}}""".encodeToByteArray().let { bytes ->
                                okio.ByteString.of(*bytes).base64()
                            }
                        }
                        respond(
                            content = """["$b64Json",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            val (recordedStreams, recordedUrls) = recordLock.withLock { streamCalls to observedUrls.toList() }
            assertEquals("MacBook Pro", handshake.resolvedHostname)
            assertEquals(rawUuid, handshake.resolvedInstanceUuid)
            assertEquals(0, recordedStreams, "verifyConnection must not open/cancel StreamProxyCommand during handshake")
            assertTrue(
                recordedUrls.any { it.contains("/\$rpc/devtools_jetski_boq_api_proto.ApiService/ListInstances") },
                "ListInstances must preserve unencoded /\$rpc/ path; saw $recordedUrls",
            )
            assertTrue(
                recordedUrls.any { it.contains("/\$rpc/devtools_jetski_boq_api_proto.ApiService/ProxyCommand?\$unique=") },
                "ProxyCommand must preserve unencoded /\$rpc/ and ?\$unique= query; saw $recordedUrls",
            )
        }
    }

    @Test
    fun testApiServiceHeadersIncludeMobileSafariUserAgentAndNormalizeVanityOrigin() {
        assertEquals(
            "https://antigravity.google.com",
            SapisidHashGenerator.normalizeOrigin("https://antigravity.google/r/abc-123"),
        )
        assertEquals(
            "https://antigravity.google.com",
            SapisidHashGenerator.normalizeOrigin("https://ANTIGRAVITY.GOOGLE"),
        )

        val headers = SapisidHashGenerator.buildApiServiceHeaders(
            cookieHeader = "SAPISID=test_val; SID=test_sid",
            origin = "https://antigravity.google/r/abc-123",
            apiKey = "AI" + "zaSyUAHEADER0000000000000000000000000",
            authUser = "0",
            timestampSeconds = 1_750_000_000L,
        )
        assertEquals(SapisidHashGenerator.MOBILE_REMOTE_USER_AGENT, headers["User-Agent"])
        assertEquals("https://antigravity.google.com", headers["Origin"])
        assertEquals("https://antigravity.google.com/", headers["Referer"])
        assertTrue(headers["Authorization"]?.startsWith("SAPISIDHASH ") == true)
    }

    @Test
    fun testVerifyConnectionDefersSlowInitialTrajectorySyncInsteadOfTimingOut504() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFASTHANDSHAKE00000000000000000000"
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val secretCookie = "SUPER_SECRET_SAPISID_VALUE_999"
            var observedUserAgent: String? = null

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        observedUserAgent = request.headers["User-Agent"]
                        respond(
                            content = """[[["$rawUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        // Simulate a slow VPN / large trajectory list stalling beyond the initial sync soft cap
                        kotlinx.coroutines.delay(15_000L)
                        respond("", HttpStatusCode.OK)
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=$secretCookie; SID=sid_token",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val startedMs = currentTimeMillis()
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            val elapsedMs = currentTimeMillis() - startedMs

            assertEquals("MacBook Pro", handshake.resolvedHostname)
            assertEquals(rawUuid, handshake.resolvedInstanceUuid)
            assertEquals(validKey, handshake.resolvedRelayApiKey)
            assertFalse(handshake.isSelectedHostOnline, "P0-1: ListInstances CONNECTED alone must NEVER mark unresponsive Desktop online")
            assertFalse(handshake.targetVerified, "P0-1: Target must remain unverified when all target RPCs stall")
            assertEquals("unverified", handshake.targetVerificationSource)
            assertTrue(handshake.summaries.isEmpty(), "Stalled initial sync must be deferred rather than blocking handshake")
            assertTrue(elapsedMs < 12_000L, "Handshake must complete well before 22s hard cap even when initial sync stalls; took ${elapsedMs}ms")
            assertEquals(SapisidHashGenerator.MOBILE_REMOTE_USER_AGENT, observedUserAgent)

            val diag = client.currentHandshakeDiagnostic()
            assertTrue(diag.contains("engine=${platformTransportEngineName()}"), "Expected engine in diagnostic: $diag")
            assertTrue(diag.contains("origin=antigravity.google.com"), "Expected canonical origin in diagnostic: $diag")
            assertTrue(diag.contains("sync:unverified"), "Expected sync:unverified breadcrumb in diagnostic: $diag")
            assertTrue(!diag.contains(secretCookie), "Diagnostic must never leak raw cookie values: $diag")
            assertTrue(!diag.contains(validKey), "Diagnostic must never leak full API key: $diag")
        }
    }

    @Test
    fun testResolveCloudRelayInstanceFailsFastOnPrimary504WithoutProbingFallbackAuthUsers() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFAILFAST5040000000000000000000000"
            val secretCookie = "SECRET_SAPISID_SHOULD_NOT_LEAK_504"
            val probedAuthUsers = mutableListOf<String?>()

            val engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/ListInstances")) {
                    probedAuthUsers.add(request.headers["X-Goog-AuthUser"])
                    respond(
                        content = "Gateway Timeout",
                        status = HttpStatusCode.GatewayTimeout,
                        headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                    )
                } else {
                    respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "mac09x8y7z-golden-star",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/mac09x8y7z-golden-star",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=$secretCookie; SID=sid_504",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                client.resolveCloudRelayInstance(allowCrossHostFallback = true)
            }
            assertEquals(504, err.statusCode)
            assertEquals(
                listOf<String?>("0"),
                probedAuthUsers,
                "Primary HTTP 504 must fail fast instead of burning timeout probing authUser=1..4",
            )
            val diag = client.currentHandshakeDiagnostic()
            assertTrue(diag.contains("resolve:failFast"), "Expected resolve:failFast trace in diagnostic: $diag")
            assertTrue(!diag.contains(secretCookie), "Diagnostic must never leak secret cookie value: $diag")
            assertTrue(!diag.contains(validKey), "Diagnostic must never leak API key value: $diag")
        }
    }

    @Test
    fun testResolveCloudRelayInstanceThrows404NotUnauthorizedWhenHttp200ReturnsEmptyInstances() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyEMPTY200KEY0000000000000000000000"

            val engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/ListInstances")) {
                    respond(
                        content = ")]}'\n[[],5]",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                } else {
                    respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "golden-star",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/golden-star",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                client.resolveCloudRelayInstance(allowCrossHostFallback = true)
            }
            assertEquals(
                404,
                err.statusCode,
                "Empty HTTP 200 ListInstances must throw actionable 404 instead of Unauthorized login loop",
            )
        }
    }

    @Test
    fun testVerifyConnectionCompletesEvenWhenInitialProxyCommandFailsWith504() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyPROXY504OK00000000000000000000000"
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$rawUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond(
                            content = "Gateway Timeout",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertEquals("MacBook Pro", handshake.resolvedHostname)
            assertEquals(rawUuid, handshake.resolvedInstanceUuid)
            assertFalse(handshake.isSelectedHostOnline, "P0-1: Initial 504 with zero target proof must NOT report online")
            assertFalse(handshake.targetVerified)
            assertFalse(handshake.initialSyncCompleted)
            assertTrue(handshake.succeededInstanceUuids.isEmpty())
            assertTrue(handshake.summaries.isEmpty())
        }
    }

    @Test
    fun testInstanceNotRegisteredBoq400ClassificationAndUserFacingFormat() {
        val boqBody = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
        assertTrue(ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(400, boqBody))
        assertFalse(ProtocolCompatibilityEngine.isMethodUnimplementedResponse(400, boqBody))
        assertTrue(ProtocolCompatibilityEngine.isInstanceNotRegisteredError(AntigravityRpcError.HttpError(400, boqBody)))

        val formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(
            AntigravityRpcError.HttpError(400, boqBody),
        )
        assertTrue(formatted.contains("offline", ignoreCase = true), "Expected clean offline guidance, got: $formatted")
        assertFalse(formatted.contains("type.googleapis.com"), "Raw protobuf @type must not leak: $formatted")
        assertFalse(formatted.contains("[9,"), "Raw Boq JSON must not leak: $formatted")
    }

    @Test
    fun testCloudRelayFailoverOnHttp400InstanceNotRegisteredToSameMacSiblingWindow() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFAILOVER4000000000000000000000000"
            val deadUuid = "devstation-mac-mini-local-swift-vapor"
            val liveUuid = "devstation-mac-mini-local-game-loop"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        // Relay still reports both windows as status=1 CONNECTED even though swift-vapor died
                        respond(
                            content = """[[["$deadUuid",["$deadUuid","2.33.0",true],1,[1740000000,0]],["$liveUuid",["$liveUuid","2.33.0",true],1,[1740000005,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        if (bodyText.contains(deadUuid)) {
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val payload = """{"workspaces":[{"workspaceUri":"file:///Users/mini/PocketAntigravity","displayName":"PocketAntigravity"}]}"""
                            val b64 = ByteString.of(*payload.encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = deadUuid,
                hostname = deadUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$deadUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val workspaces = client.getWorkspaceInfos()
            assertEquals(1, workspaces.size)
            assertEquals("PocketAntigravity", workspaces.first().displayName)
            assertEquals(liveUuid, client.currentResolvedInstanceUuid())
            val deadInstance = client.currentCachedRelayInstances().firstOrNull { it.uuid == deadUuid }
            assertEquals(RelayInstanceStatus.DISCONNECTED, deadInstance?.status)
        }
    }

    @Test
    fun testVerifyConnectionDirectUuidFallbackProbesLivenessAndMarksUnregisteredOffline() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyDIRECTUUID00000000000000000000000"
            val deadUuid = "devstation-mac-mini-local-swift-vapor"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = "[]",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond(
                            content = boqUnregistered,
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = deadUuid,
                hostname = deadUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$deadUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val handshake = client.verifyConnection(allowCrossHostFallback = false)
            assertFalse(handshake.isSelectedHostOnline, "Unregistered 39-char UUID must NOT be fabricated as online")
            assertFalse(handshake.initialSyncCompleted)
            assertTrue(handshake.succeededInstanceUuids.isEmpty())
            val reported = handshake.availableRelayInstances.firstOrNull { it.uuid == deadUuid }
            assertEquals(RelayInstanceStatus.DISCONNECTED, reported?.status)
        }
    }

    @Test
    fun testProbeHostReachabilityVerifyEndToEndDowngradesZombieConnectedInstance() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyZOMBIEPROBE0000000000000000000000"
            val zombieUuid = "devstation-mac-mini-local-swift-vapor"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$zombieUuid",["$zombieUuid","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond(
                            content = boqUnregistered,
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = zombieUuid,
                hostname = zombieUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$zombieUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val probe = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
            assertFalse(probe.isSelectedHostOnline, "End-to-end probe must detect zombie CONNECTED instance returning HTTP 400")
            val reported = probe.availableRelayInstances.firstOrNull { it.uuid == zombieUuid }
            assertEquals(RelayInstanceStatus.DISCONNECTED, reported?.status)
        }
    }

    @Test
    fun testHeartbeatProbeAutoVerifiesUnverifiedZombieAndSkipsFreshVerifiedOnlineHost() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSySTALEHEARTBEAT0000000000000000000"
            val liveUuid = "11111111-live-macbook-v2"
            val zombieUuid = "22222222-sleeping-imac-v2"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            var liveProxyProbeCount = 0
            var zombieProxyProbeCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$liveUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]],["$zombieUuid",["Office iMac","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        if (bodyText.contains(zombieUuid)) {
                            zombieProxyProbeCount += 1
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            liveProxyProbeCount += 1
                            // Base64 of "{}" is "e30="
                            respond(
                                content = """["e30=",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = liveUuid,
                hostname = "MacBook Pro",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$liveUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = liveUuid,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Even with verifyEndToEnd = false, unverified instances reported CONNECTED in ListInstances
            //    are probed end-to-end so the sleeping zombie iMac is truthfully downgraded to DISCONNECTED.
            val firstProbe = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertTrue(firstProbe.isSelectedHostOnline)
            assertEquals(1, liveProxyProbeCount)
            assertEquals(1, zombieProxyProbeCount)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                firstProbe.availableRelayInstances.first { it.uuid == liveUuid }.status,
            )
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                firstProbe.availableRelayInstances.first { it.uuid == zombieUuid }.status,
            )

            // 2. Immediately running a second lightweight heartbeat skips redundant ProxyCommand for the
            //    freshly verified live MacBook while still re-checking the previously disconnected zombie iMac.
            val secondProbe = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertTrue(secondProbe.isSelectedHostOnline)
            assertEquals(1, liveProxyProbeCount, "Freshly verified live host must not incur redundant ProxyCommand probes within freshness window")
            assertEquals(2, zombieProxyProbeCount, "Previously disconnected host reappearing as CONNECTED must still be verified")
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                secondProbe.availableRelayInstances.first { it.uuid == zombieUuid }.status,
            )
        }
    }

    @Test
    fun testEmptyBodyProxyCommandTupleDecodesWithoutFalse502AndListInstancesOnlineAliases() {
        // 1. Valid empty-body JSPB header tuples must decode as empty payload (NOT throw HTTP 502)
        val emptyWithHeaders = ")]}'\n" + """[null,[["content-type","application/json"],["x-test","ok"]]]"""
        val decoded = CloudRelayJspbCodec.decodeProxyCommandResponse(emptyWithHeaders.encodeToByteArray())
        assertTrue(decoded.payload.isEmpty())
        assertEquals("application/json", decoded.headers["content-type"])
        assertEquals("ok", decoded.headers["x-test"])

        val emptyNoHeaders = ")]}'\n[null,[]]"
        val decodedEmpty = CloudRelayJspbCodec.decodeProxyCommandResponse(emptyNoHeaders.encodeToByteArray())
        assertTrue(decodedEmpty.payload.isEmpty())
        assertTrue(decodedEmpty.headers.isEmpty())

        // 2. Genuine Boq error trailer `[null, [9, "instance not registered"]]` must still throw HTTP 502
        val boqError = ")]}'\n" + """[null,[9,"instance not registered"]]"""
        var threw502 = false
        try {
            CloudRelayJspbCodec.decodeProxyCommandResponse(boqError.encodeToByteArray())
        } catch (e: AntigravityRpcError.HttpError) {
            threw502 = (e.statusCode == 502)
        }
        assertTrue(threw502, "Boq error trailer must still throw HTTP 502")

        // 3. Forward-compatible ListInstances online status strings, string-form metadata, and omitted JsonObject status
        val aliasList = ")]}'\n" + """[[["uuid-online","Venciallee","ONLINE",null,"2.34.0"],["uuid-active",["dark-ray","2.34.0",true],"ACTIVE",null],["uuid-offline",["old-mac","2.34.0",true],"OFFLINE",null]],5]"""
        val instances = CloudRelayJspbCodec.decodeListInstancesResponse(aliasList.encodeToByteArray())
        assertEquals(3, instances.size)
        assertEquals("Venciallee", instances[0].name)
        assertEquals("2.34.0", instances[0].version)
        assertEquals(RelayInstanceStatus.CONNECTED, instances[0].status)
        assertEquals(RelayInstanceStatus.CONNECTED, instances[1].status)
        assertEquals(RelayInstanceStatus.DISCONNECTED, instances[2].status)

        val omittedObjStatus = """{"instances":[{"uuid":"uuid-obj-v2","name":"Venciallee"}]}"""
        val objInstances = CloudRelayJspbCodec.decodeListInstancesResponse(omittedObjStatus.encodeToByteArray())
        assertEquals(1, objInstances.size)
        assertEquals(RelayInstanceStatus.CONNECTED, objInstances[0].status)
    }

    @Test
    fun testRelayProbeToleratesTransient504EmptyBodyDesktop501AndPropagates401() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyTRANSIENTPROBE0000000000000000000"
            val miniUuid = "11111111-mac-mini-v2"
            val vencialleeUuid = "22222222-venciallee-v2"
            val darkRayUuid = "33333333-dark-ray-v2"
            var darkRayMode = "504"
            var darkRayAttempts = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$miniUuid",["mac-mini","2.34.0",true],1,[1740000000,0]],["$vencialleeUuid",["Venciallee","2.34.0",true],1,[1740000000,0]],["$darkRayUuid",["dark-ray","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        when {
                            bodyText.contains(vencialleeUuid) -> respond(
                                content = """)]}'\n[null,[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            bodyText.contains(darkRayUuid) -> {
                                darkRayAttempts += 1
                                when {
                                    darkRayMode == "401" -> respond(
                                        content = "UNAUTHENTICATED",
                                        status = HttpStatusCode.Unauthorized,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    darkRayMode == "501" -> respond(
                                        content = "unimplemented",
                                        status = HttpStatusCode.NotImplemented,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    darkRayMode == "flaky-then-ok" && darkRayAttempts % 2 == 0 -> respond(
                                        content = """["e30=",[["content-type","application/json"]]]""",
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    else -> respond(
                                        content = "gateway timeout",
                                        status = HttpStatusCode.GatewayTimeout,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            else -> respond(
                                content = """["e30=",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = miniUuid,
                hostname = "mac-mini",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$miniUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = miniUuid,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Strike 1 lightweight heartbeat: empty-body venciallee is CONNECTED; single 504 dark-ray stays CONNECTED
            val strike1 = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertEquals(RelayInstanceStatus.CONNECTED, strike1.availableRelayInstances.first { it.uuid == miniUuid }.status)
            assertEquals(RelayInstanceStatus.CONNECTED, strike1.availableRelayInstances.first { it.uuid == vencialleeUuid }.status)
            assertEquals(RelayInstanceStatus.CONNECTED, strike1.availableRelayInstances.first { it.uuid == darkRayUuid }.status)

            // 2. Strike 2 lightweight heartbeat: 2nd consecutive 504 downgrades silent dark-ray to DISCONNECTED
            val strike2 = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertEquals(RelayInstanceStatus.DISCONNECTED, strike2.availableRelayInstances.first { it.uuid == darkRayUuid }.status)

            // 3. Desktop HTTP 501 proves tunnel liveness and brings dark-ray back to CONNECTED
            darkRayMode = "501"
            val recovered = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertEquals(RelayInstanceStatus.CONNECTED, recovered.availableRelayInstances.first { it.uuid == darkRayUuid }.status)

            // 4. Explicit verifyEndToEnd = true retries once on transient 504 and keeps dark-ray CONNECTED when retry succeeds
            darkRayMode = "flaky-then-ok"
            if (darkRayAttempts % 2 == 1) {
                darkRayAttempts += 1
            }
            val verifiedAfterRetry = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
            assertEquals(RelayInstanceStatus.CONNECTED, verifiedAfterRetry.availableRelayInstances.first { it.uuid == darkRayUuid }.status)

            // 5. HTTP 401 Unauthorized propagates instead of silently downgrading host to DISCONNECTED
            darkRayMode = "401"
            var threwUnauthorized = false
            try {
                client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
            } catch (_: AntigravityRpcError.Unauthorized) {
                threwUnauthorized = true
            }
            assertTrue(threwUnauthorized, "HTTP 401 must propagate as AntigravityRpcError.Unauthorized")
        }
    }

    @Test
    fun testFederatedSyncAndVerifyConnectionPreserveOnlinePeerOnTransient504() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFEDTIMEOUT00000000000000000000000"
            val miniUuid = "11111111-fed-mini-v2"
            val slowPeerUuid = "22222222-fed-slow-v2"
            val unregPeerUuid = "33333333-fed-unreg-v2"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$miniUuid",["mac-mini","2.34.0",true],1,[1740000000,0]],["$slowPeerUuid",["Venciallee","2.34.0",true],1,[1740000000,0]],["$unregPeerUuid",["dead-mac","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        when {
                            bodyText.contains(slowPeerUuid) -> respond(
                                content = "upstream timeout",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            bodyText.contains(unregPeerUuid) -> respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            else -> {
                                val payload = """{"workspaces":[],"trajectorySummaries":{}}"""
                                val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                                respond(
                                    content = """["$b64",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = miniUuid,
                hostname = "mac-mini",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$miniUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = miniUuid,
                httpClientOverride = HttpClient(engine),
            )

            // P0-1: verifyConnection confirms the primary target immediately without blocking on slow/dead peer hosts,
            // leaving initialSyncCompleted=false so post-connect federated sync hydrates & reconciles peer statuses.
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertTrue(handshake.isSelectedHostOnline)
            assertTrue(handshake.targetVerified)
            assertTrue(miniUuid in handshake.succeededInstanceUuids)
            assertFalse(handshake.initialSyncCompleted, "Peer hosts not yet hydrated must leave initialSyncCompleted=false")

            // Post-connect federated sync preserves slow peer as CONNECTED on transient 504 while downgrading
            // definitively unregistered peer to DISCONNECTED.
            val federated = client.fetchFederatedWorkspacesAndSummaries(skipRelayListRefresh = true)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                federated.availableRelayInstances.first { it.uuid == slowPeerUuid }.status,
            )
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                federated.availableRelayInstances.first { it.uuid == unregPeerUuid }.status,
            )
        }
    }

    @Test
    fun testTransientExplicitProbeNeverPoisonsCacheOrSnapsBackToStaleOfflineHost() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSySETTINGS503FIX0000000000000000000"
            val staleMiniUuid = "11111111-devstation-mini-v2"
            val darkRayUuid = "22222222-demo-mac-studio-v2"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            var darkRayStatus = "ok"
            var miniOnlineInList = false
            var allDisconnectedInList = false
            var darkRayProbeCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        val miniCode = if (miniOnlineInList && !allDisconnectedInList) 1 else 2
                        val darkRayCode = if (allDisconnectedInList) 2 else 1
                        respond(
                            content = """[[["$staleMiniUuid",["devstation-mac-mini-local-swift-vapor","2.36.0-2",true],$miniCode,[1740000000,0]],["$darkRayUuid",["mbp01a2b3c-dark-ray","2.36.0-2",true],$darkRayCode,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        when {
                            bodyText.contains(staleMiniUuid) -> respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            bodyText.contains(darkRayUuid) -> {
                                darkRayProbeCount += 1
                                if (darkRayStatus == "504") {
                                    respond(
                                        content = "gateway timeout",
                                        status = HttpStatusCode.GatewayTimeout,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                } else {
                                    val payload = """{"workspaces":[],"trajectorySummaries":{}}"""
                                    val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                                    respond(
                                        content = """["$b64",[["content-type","application/json"]]]""",
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            else -> respond("", HttpStatusCode.NotFound)
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            // Client was originally saved pointing at the now-offline Mac mini, but cross-host handshake promotes dark-ray
            val savedMiniHost = RemoteHostInstance(
                instanceId = staleMiniUuid,
                hostname = "devstation-mac-mini-local-swift-vapor",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$staleMiniUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = savedMiniHost,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = staleMiniUuid,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Handshake cross-host promotes dark-ray and verifies it live
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertTrue(handshake.isSelectedHostOnline)
            assertEquals(darkRayUuid, handshake.resolvedInstanceUuid)
            val probesAfterHandshake = darkRayProbeCount

            // 2. Passive Settings entry (verifyEndToEnd = false) skips redundant ProxyCommand on freshly verified dark-ray
            darkRayStatus = "504"
            val passiveProbe = client.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = false)
            assertTrue(passiveProbe.isSelectedHostOnline)
            assertEquals(darkRayUuid, passiveProbe.activeRelayInstance?.uuid)
            assertEquals(probesAfterHandshake, darkRayProbeCount, "Passive probe must respect 120s freshness window")

            // 3. Explicit Refresh (verifyEndToEnd = true) hitting transient 504 on freshly verified dark-ray keeps it CONNECTED on strike 1
            val explicitStrike1 = client.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            assertTrue(explicitStrike1.isSelectedHostOnline, "Freshly verified host must not flip offline on strike 1 transient 504")
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                explicitStrike1.availableRelayInstances.first { it.uuid == darkRayUuid }.status,
            )

            // 4. Unverified client hitting mixed zombie (DEFINITELY_OFFLINE) + transient 504 on sole live host throws HTTP 504
            //    (NOT fake 503 No reachable) and prunes only the confirmed-dead zombie without poisoning dark-ray in cache.
            miniOnlineInList = true
            val coldClient = AntigravityKmpRpcClient(
                host = savedMiniHost,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = staleMiniUuid,
                httpClientOverride = HttpClient(engine),
            )
            var thrownError: AntigravityRpcError.HttpError? = null
            try {
                coldClient.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            } catch (e: AntigravityRpcError.HttpError) {
                thrownError = e
            }
            assertEquals(504, thrownError?.statusCode, "Transient-only probe failure must throw HTTP 504 instead of downgrading all hosts")
            val cachedAfterTransient = coldClient.currentCachedRelayInstances()
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                cachedAfterTransient.first { it.uuid == staleMiniUuid }.status,
                "Confirmed-dead zombie must still be downgraded in cache",
            )
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                cachedAfterTransient.first { it.uuid == darkRayUuid }.status,
                "Transiently timed-out live host must not be poisoned to DISCONNECTED in cache",
            )

            // 5. When all instances genuinely go offline in ListInstances, promoted client stays anchored on dark-ray
            //    instead of snapping back to stale initial targetInstanceIdentifier (staleMiniUuid).
            allDisconnectedInList = true
            val allOfflineProbe = client.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = false)
            assertFalse(allOfflineProbe.isSelectedHostOnline)
            assertEquals(
                darkRayUuid,
                allOfflineProbe.activeRelayInstance?.uuid,
                "probeHostReachability must keep resolved active host instead of snapping back to stale targetInstanceIdentifier",
            )
        }
    }

    @Test
    fun testCookieAllowlistOAuthRejectionSetCookieRotationAndAntiBanNoBruteForce() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Cookie allowlist drops analytics/ad cookies & rejects OAuth Bearer / ya29.* / 1//* tokens
            val mixedRawCookie =
                "_ga=GA1.1.123; SAPISID=sap_val; NID=511=ad_track; __Secure-1PSID=psid_1; SIDCC=sidcc_v1; OTZ=analytics; __Secure-1PSIDTS=ts_v1"
            val sanitized = SapisidHashGenerator.sanitizeGoogleRelayCookieHeader(mixedRawCookie)
            assertEquals(
                "SAPISID=sap_val; __Secure-1PSID=psid_1; SIDCC=sidcc_v1; __Secure-1PSIDTS=ts_v1",
                sanitized,
            )
            assertEquals("", SapisidHashGenerator.sanitizeGoogleRelayCookieHeader("Bearer ya29.a0AfH6SM"))
            assertEquals("", SapisidHashGenerator.sanitizeGoogleRelayCookieHeader("ya29.a0AfH6SM"))
            assertEquals("", SapisidHashGenerator.sanitizeGoogleRelayCookieHeader("1//0gRefreshToken"))
            assertFalse(SapisidHashGenerator.hasRequiredGoogleAuthCookies("Bearer ya29.a0AfH6SM"))
            assertFalse(SapisidHashGenerator.hasRequiredGoogleAuthCookies("ya29.a0AfH6SM"))
            assertEquals(null, SapisidHashGenerator.computeAuthorizationHeader("Bearer ya29.a0AfH6SM", timestampSeconds = 1700000000L))

            // 2. Set-Cookie rotation updates rolling SIDCC / __Secure-1PSIDTS and deletes Max-Age=0 cookies
            val rotated = SapisidHashGenerator.applySetCookieHeaders(
                currentCookieHeader = sanitized,
                setCookieHeaders = listOf(
                    "SIDCC=sidcc_v2; Path=/; Domain=.google.com; Secure; HttpOnly",
                    "__Secure-1PSIDTS=ts_v2; Path=/; Domain=.google.com; Secure; HttpOnly",
                    "NID=ignored_ad_cookie; Path=/; Domain=.google.com",
                    "__Secure-1PSID=deleted; Max-Age=0; Path=/",
                ),
            )
            assertEquals("SAPISID=sap_val; SIDCC=sidcc_v2; __Secure-1PSIDTS=ts_v2", rotated)

            // 3. PlatformRelayUserAgentRegistry overrides User-Agent across ApiService, OnePlatform, and ProxyCommand
            val customAndroidUa =
                "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            try {
                PlatformRelayUserAgentRegistry.overrideUserAgent = customAndroidUa
                val apiHeaders = SapisidHashGenerator.buildApiServiceHeaders(
                    cookieHeader = sanitized,
                    timestampSeconds = 1700000000L,
                )
                val opHeaders = SapisidHashGenerator.buildRemoteAgentOnePlatformHeaders(
                    cookieHeader = sanitized,
                    timestampSeconds = 1700000000L,
                )
                val proxyBody = CloudRelayJspbCodec.encodeProxyCommandRequest(
                    targetInstanceUuid = "inst-1",
                    rpcPath = "/exa.language_server_pb.LanguageServerService/GetWorkspaceInfos",
                    payload = "{}".encodeToByteArray(),
                ).decodeToString()
                assertEquals(customAndroidUa, apiHeaders["User-Agent"])
                assertEquals(customAndroidUa, opHeaders["User-Agent"])
                assertTrue(proxyBody.contains(customAndroidUa))
            } finally {
                PlatformRelayUserAgentRegistry.overrideUserAgent = null
            }

            // 4. Live Set-Cookie rotation in AntigravityKmpRpcClient + ZERO authUser=1..4 brute-force on offline Macs
            val validKey = "AI" + "zaSyANTIBANKEY00000000000000000000000"
            val offlineUuid = "mbp01a2b3c-dark-ray"
            val observedCookies = mutableListOf<String>()
            val observedAuthUsers = mutableListOf<String>()
            val forwardedSetCookies = mutableListOf<Pair<String, List<String>>>()
            var htmlScrapeCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/" || path.startsWith("/r/") || path.endsWith(".js") -> {
                        htmlScrapeCount += 1
                        respond("", HttpStatusCode.NotFound)
                    }
                    path.endsWith("/ListInstances") -> {
                        observedCookies.add(request.headers["Cookie"].orEmpty())
                        observedAuthUsers.add(request.headers["X-Goog-AuthUser"].orEmpty())
                        if (observedCookies.size == 1) {
                            // First ListInstances returns an OFFLINE instance (status 2 = DISCONNECTED) + Set-Cookie rotation
                            respond(
                                content = """[[["$offlineUuid",["dark-ray","2.33.0",true],2,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(
                                    HttpHeaders.ContentType to listOf("application/json+protobuf"),
                                    HttpHeaders.SetCookie to listOf(
                                        "SIDCC=rotated_sidcc_live_2; Path=/; Domain=.google.com; Secure; HttpOnly",
                                        "_ga=GA1.1.999999; Path=/",
                                    ),
                                ),
                            )
                        } else {
                            // Second call returns generic 403 PERMISSION_DENIED (NOT an invalid API key!)
                            respond(
                                content = """{"error":{"code":403,"status":"PERMISSION_DENIED","message":"The caller does not have permission"}}""",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = offlineUuid,
                hostname = "dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$offlineUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live; SIDCC=sidcc_initial; _ga=drop_me",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
                onSetCookieReceived = { origin, hdrs -> forwardedSetCookies.add(origin to hdrs) },
            )

            val pagingAccount = client.readAccountContextHash()
            val resolution = client.resolveCloudRelayInstance(preferredIdentifier = offlineUuid, allowCrossHostFallback = true)
            assertEquals(RelayInstanceStatus.DISCONNECTED, resolution.selected.status)
            assertEquals(pagingAccount, client.readAccountContextHash(), "Rolling SIDCC must not invalidate an in-flight history page")
            assertEquals(
                listOf("0"),
                observedAuthUsers,
                "Offline primary ListInstances must NEVER brute-force authUser=1..4",
            )
            assertEquals(
                "SAPISID=sap_live; SID=sid_live; SIDCC=sidcc_initial",
                observedCookies.first(),
                "Analytics cookies must be stripped from outbound Cookie header",
            )
            assertEquals(1, forwardedSetCookies.size)

            // Subsequent call MUST send the rotated SIDCC=rotated_sidcc_live_2 AND generic 403 must NOT scrape HTML/JS
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.listRelayInstances(authUserOverride = "0")
            }
            assertEquals(
                "SAPISID=sap_live; SID=sid_live; SIDCC=rotated_sidcc_live_2",
                observedCookies.last(),
                "Subsequent RPCs must use rotated SIDCC from Set-Cookie instead of replaying stale SIDCC",
            )
            assertEquals(
                0,
                htmlScrapeCount,
                "Generic 403 PERMISSION_DENIED must never trigger HTML/JS scraping or API key rotation",
            )
            assertTrue(client.applyRenewedSession("SAPISID=sap_other; SID=sid_other; SIDCC=rotated_sidcc_live_2"))
            assertTrue(pagingAccount != client.readAccountContextHash(), "A different session must invalidate the page")
        }
    }

    @Test
    fun testCloudOnlyDecoupledReachabilityWhenAllMacsOfflineOrEmptyAnd401Propagates() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyDECOUPLEDCLOUDKEY00000000000000000"
            val offlineUuid = "offline-mac-decoupled-1"
            var listInstancesMode = "all_offline" // "all_offline", "empty"
            var cloudStatus = HttpStatusCode.OK

            val engine = MockEngine { req ->
                val url = req.url.toString()
                when {
                    url.contains("ApiService/ListInstances") -> {
                        val body = if (listInstancesMode == "empty") {
                            "[[]]"
                        } else {
                            """[[["$offlineUuid",["devstation-mac-mini","2.36.0",true],2,[1740000000,0]]],5]"""
                        }
                        respond(
                            content = body,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    url.contains("aicode.clients6.google.com") && url.contains("/ListProjects") -> {
                        if (cloudStatus == HttpStatusCode.Unauthorized) {
                            respond(
                                content = """{"error":{"code":401,"message":"UNAUTHENTICATED"}}""",
                                status = HttpStatusCode.Unauthorized,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = ByteArray(0),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        }
                    }
                    url.contains("aicode.clients6.google.com") && url.contains("/ListConversations") -> {
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            // 1. All local Macs DISCONNECTED + Direct OnePlatform Cloud 200 OK
            val host = RemoteHostInstance(
                instanceId = offlineUuid,
                hostname = "devstation-mac-mini",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$offlineUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertFalse(handshake.isSelectedHostOnline, "Offline local Mac must remain offline")
            assertTrue(handshake.isCloudReachable, "Direct OnePlatform Cloud must report reachable independently of local Macs")

            val probe = client.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            assertFalse(probe.isSelectedHostOnline)
            assertTrue(probe.isCloudReachable)

            // 2. Empty ListInstances ([[]]) + Direct OnePlatform Cloud 200 OK -> succeeds in Cloud-only mode
            listInstancesMode = "empty"
            val emptyHost = RemoteHostInstance(
                instanceId = "auto",
                hostname = "Antigravity Cloud",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/auto",
            )
            val emptyClient = AntigravityKmpRpcClient(
                host = emptyHost,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val emptyHandshake = emptyClient.verifyConnection(allowCrossHostFallback = true)
            assertEquals("antigravity-cloud", emptyHandshake.resolvedInstanceUuid)
            assertFalse(emptyHandshake.isSelectedHostOnline)
            assertTrue(emptyHandshake.isCloudReachable)
            val emptyProbe = emptyClient.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            assertFalse(emptyProbe.isSelectedHostOnline)
            assertTrue(emptyProbe.isCloudReachable)

            // 3. Direct OnePlatform HTTP 401 must propagate Unauthorized (never look online)
            cloudStatus = HttpStatusCode.Unauthorized
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                emptyClient.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            }
            client.close()
            emptyClient.close()
        }
    }

    @Test
    fun testExtractAllWebApiKeysPrioritizesConfigServiceAndExcludesFeedbackAndFirebase() {
        val feedbackKey = "AI" + "zaSyFEEDBACKKEY0000000000000000000000"
        val firebaseKey = "AI" + "zaSyFIREBASEKEY1111111111111111111111"
        val configKey = "AI" + "zaSyREALCONFIGKEY22222222222222222222"
        // Place Feedback & Firebase BEFORE ConfigService.API_KEY to verify strict prioritization & exclusion.
        val bundleJs = """
            Kh.FEEDBACK_ONEPLATFORM_API_KEY="$feedbackKey";
            uSb={apiKey:"$firebaseKey",authDomain:"antigravity-2.firebaseapp.com",messagingSenderId:"12345"};
            _.Zg.ConfigService.API_KEY="$configKey";
        """.trimIndent()

        val extracted = SapisidHashGenerator.extractAllWebApiKeys(bundleJs)
        assertEquals(listOf(configKey), extracted, "Must pick ConfigService.API_KEY and exclude Feedback/Firebase keys")

        val headers = SapisidHashGenerator.buildApiServiceHeaders(
            cookieHeader = "SAPISID=sap_hdr; SID=sid_hdr",
            origin = "https://antigravity.google.com",
            authUser = "0",
            apiKey = configKey,
            timestampSeconds = 1_740_000_000L,
        )
        assertEquals("https://antigravity.google.com", headers["X-Origin"])
        assertEquals("https://antigravity.google.com", headers["X-Referer"])
        assertEquals("https://antigravity.google.com/", headers["Referer"])
    }

    @Test
    fun testVerifyConnectionWithBlockedFirebaseKeyCoalescesSingleDiscoveryRotatesAndInvalidatesPrewarm() = runTest {
        withContext(Dispatchers.Default) {
            val firebaseKey = "AI" + "zaSyFIREBASEKEY1111111111111111111111"
            val feedbackKey = "AI" + "zaSyFEEDBACKKEY0000000000000000000000"
            val realKey = "AI" + "zaSyREALCONFIGKEY22222222222222222222"
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            var htmlFetchCount = 0
            var jsFetchCount = 0
            var cloudProjectsSuccessCount = 0
            var cloudConversationsSuccessCount = 0

            val engine = MockEngine { request ->
                val urlStr = request.url.toString()
                val path = request.url.encodedPath
                val sentKey = request.headers["X-Goog-Api-Key"]
                when {
                    path == "/r/$hostUuid" -> {
                        htmlFetchCount += 1
                        respond(
                            content = """
                                <html><head>
                                <script src="https://www.gstatic.com/_/mss/boq-jetski/_/js/k=boq-jetski.GoogleAntigravity/m=_b"></script>
                                </head></html>
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    urlStr.contains("boq-jetski") -> {
                        jsFetchCount += 1
                        delay(40)
                        respond(
                            content = """
                                Kh.FEEDBACK_ONEPLATFORM_API_KEY="$feedbackKey";
                                uSb={apiKey:"$firebaseKey",authDomain:"antigravity.firebaseapp.com"};
                                _.Zg.ConfigService.API_KEY="$realKey";
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                        )
                    }
                    path.endsWith("/ListInstances") -> {
                        if (sentKey == realKey) {
                            respond(
                                content = """[[["$hostUuid",["Studio Mac","2.33.0",true],2,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[7,"Requests to this API cloudcode-pa.googleapis.com method devtools_jetski_boq_api_proto.ApiService.ListInstances are blocked."]""",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ListProjects") -> {
                        if (sentKey == realKey) {
                            cloudProjectsSuccessCount += 1
                            respond(
                                content = ByteArray(0),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        } else {
                            respond(
                                content = "Requests to this API aicode.googleapis.com method ListProjects are blocked.",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        }
                    }
                    path.endsWith("/ListConversations") -> {
                        if (sentKey == realKey) {
                            cloudConversationsSuccessCount += 1
                            respond(
                                content = ByteArray(0),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        } else {
                            respond(
                                content = "Requests to this API aicode.googleapis.com method ListConversations are blocked.",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Studio Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = firebaseKey,
                httpClientOverride = HttpClient(engine),
            )
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertEquals(1, htmlFetchCount, "HTML must be fetched exactly once (no prewarm/concurrent discovery storm)")
            assertEquals(1, jsFetchCount, "boq-jetski JS bundle must be fetched exactly once")
            assertEquals(realKey, handshake.resolvedRelayApiKey)
            assertEquals(realKey, client.currentRelayApiKey())
            assertTrue(handshake.isCloudReachable, "Fresh Cloud sync after key rotation must succeed")
            // Direct Cloud must have been verified with the rotated key, and that happened before
            // verifyConnection returned: `isCloudReachable` is only true after a Direct Cloud 2xx, and the
            // mock answers 2xx only to the rotated key. Which RPC carried it depends on scheduling: a
            // prewarm coroutine that reads the key after the 403-triggered rotation verifies Cloud with
            // ListConversations or ListProjects; otherwise the post-rotation ListProjects liveness probe does.
            // Counting only ListProjects (and polling for it) failed whenever ListConversations won.
            assertTrue(
                cloudProjectsSuccessCount + cloudConversationsSuccessCount >= 1,
                "Prewarm failed with bad key must be cancelled and Direct Cloud re-verified with the rotated key",
            )
            client.close()
        }
    }

    @Test
    fun testDiscoveryWallClockTimeoutBoundsSlowJsBundleAndFailsFastWith403() = runTest {
        withContext(Dispatchers.Default) {
            val badKey = "AI" + "zaSySTALEBADKEY0000000000000000000000"
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/r/$hostUuid" -> {
                        respond(
                            content = """<html><head><script src="https://www.gstatic.com/_/mss/boq-jetski/_/js/m=_b"></script></head></html>""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    request.url.toString().contains("boq-jetski") -> {
                        delay(5_000L)
                        respond("/* too slow */", HttpStatusCode.OK)
                    }
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[7,"Requests to this API devtools_jetski_boq_api_proto.ApiService method ListInstances are blocked."]""",
                            status = HttpStatusCode.Forbidden,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = badKey,
                httpClientOverride = HttpClient(engine),
            )
            client.apiKeyDiscoveryTimeoutMs = 350L
            val startedMs = currentTimeMillis()
            val err = assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.listRelayInstances(authUserOverride = "0")
            }
            val elapsedMs = currentTimeMillis() - startedMs
            assertTrue(elapsedMs < 2_500L, "Wall-clock timeout must abort stalled JS bundle quickly, took ${elapsedMs}ms")
            assertTrue(err.detail.contains("HTTP 403"), "Must surface real HTTP 403 instead of hanging into 504: ${err.detail}")
            client.close()
        }
    }

    @Test
    fun testProgressiveDeadCooldownFreshTimestampBypassAndExplicitVerifyRecovery() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyCOOLDOWNTEST000000000000000000000"
            val hostUuid = "mbp01a2b3c-dark-ray"
            var instanceUpdatedSec = 1740000000L
            var proxyAlive = false
            var proxyProbeCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["mbp01a2b3c-dark-ray","2.36.0",true],1,[$instanceUpdatedSec,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        proxyProbeCount += 1
                        if (proxyAlive) {
                            val payload = """{"workspaceInfos":[]}"""
                            val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[9,"instance not registered"]""",
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "mbp01a2b3c-dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = false

            // 1. Seed initial ListInstances + mark disconnected (enters strike-1 8s cooldown with observed ts)
            val initial = client.resolveCloudRelayInstance(preferredIdentifier = hostUuid, allowCrossHostFallback = false)
            assertEquals(RelayInstanceStatus.CONNECTED, initial.selected.status)
            client.markRelayInstancesDisconnected(setOf(hostUuid))
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                client.currentCachedRelayInstances().first().status,
            )

            // 2. Desktop tunnel re-registers with a NEWER updatedAt timestamp -> federated sync must NOT suppress it!
            instanceUpdatedSec = 1740000120L
            proxyAlive = true
            val events = kotlinx.coroutines.flow.MutableStateFlow(emptyList<String>())
            val trace = ScopedRefreshTrace { event -> events.update { it + event } }
            val synced = kotlinx.coroutines.withContext(trace) {
                client.fetchFederatedWorkspacesAndSummaries(
                    skipRelayListRefresh = false,
                    targetInstanceUuid = null,
                    includeLocal = true,
                    includeCloud = false,
                )
            }
            val tag = SmartHeartbeatCoordinator.anonymizeHostTag(hostUuid)
            assertTrue(events.value.contains("summaries $tag post-start"), events.value.toString())
            assertTrue(events.value.contains("summaries $tag http=200"), events.value.toString())
            assertTrue(events.value.none { hostUuid in it })
            assertTrue(
                synced.succeededInstanceUuids.contains(hostUuid),
                "Newer ListInstances updatedAt must bypass stale dead cooldown immediately; succeeded=${synced.succeededInstanceUuids}",
            )

            // 3. Even if updatedAt stays identical, explicit verifyEndToEnd=true probe must bypass dead cooldown & heal!
            client.markRelayInstancesDisconnected(setOf(hostUuid))
            val probeCallsBefore = proxyProbeCount
            val verifiedProbe = client.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = true,
            )
            assertTrue(verifiedProbe.isSelectedHostOnline, "Explicit verifyEndToEnd probe must re-test & recover host")
            assertTrue(proxyProbeCount > probeCallsBefore, "Explicit probe must issue live ProxyCommand check")
            client.close()
        }
    }

    @Test
    fun testSetTargetRelayInstanceUpdatesMutableHostNameForSameHostFamilyRotation() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFAMILYROTATE000000000000000000000"
            val oldUuid = "uuid-devmac-old-v2"
            val newUuid = "uuid-devmac-new-v2"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$oldUuid",["devmac01a2-dark-ray","2.36.0",true],2,[1740000000,0]],["$newUuid",["devmac01a2-bright-sky","2.36.0",true],1,[1740000090,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            // Initial host had a generic placeholder hostname ("Antigravity Desktop")
            val host = RemoteHostInstance(
                instanceId = "auto",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/auto",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.setTargetRelayInstance(oldUuid, "devmac01a2-dark-ray")
            val resolved = client.resolveCloudRelayInstance(
                preferredIdentifier = oldUuid,
                allowCrossHostFallback = false,
            )
            assertEquals(newUuid, resolved.selected.uuid, "Must resolve rotated same-host-family online UUID")
            assertEquals("devmac01a2-bright-sky", resolved.selected.name)
            assertEquals(RelayInstanceStatus.CONNECTED, resolved.selected.status)
            client.close()
        }
    }

    @Test
    fun testConciseOfflineReasonAndRetryCountdownFormatting() {
        assertEquals(
            "No internet connection",
            ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable = false,
                requiresCloudSignIn = false,
                errorText = null,
                isChinese = false,
            ),
        )
        assertEquals(
            "Google 登录已过期，需重新登录",
            ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable = true,
                requiresCloudSignIn = true,
                errorText = "HTTP 401",
                isChinese = true,
            ),
        )
        assertEquals(
            "Computer offline or Remote Control off",
            ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable = true,
                requiresCloudSignIn = false,
                errorText = "HTTP 400: instance not registered",
                isChinese = false,
            ),
        )
        assertEquals(
            "Connection timed out",
            ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable = true,
                requiresCloudSignIn = false,
                errorText = "Cloud Relay handshake timed out after 28s",
                isChinese = false,
            ),
        )
        assertEquals("Auto-retrying in 12s", ConnectionPowerPolicy.formatRetryCountdownLabel(12, isChinese = false))
        assertEquals("12 秒后自动重连", ConnectionPowerPolicy.formatRetryCountdownLabel(12, isChinese = true))
        assertEquals("Retrying now…", ConnectionPowerPolicy.formatRetryCountdownLabel(0, isChinese = false))
    }

    @Test
    fun testNonCriticalMetadataRpcTimeoutDoesNotPoisonOnlineHostAndPoolResetDebounces() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyMETATIMEOUT000000000000000000000"
            val hostUuid = "uuid-meta-timeout-v2"
            var userStatusTimeouts = 0
            var workspaceSuccesses = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val unique = request.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["devmac01a2-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && unique == "GetUserStatus" -> {
                        userStatusTimeouts += 1
                        respond(
                            content = """{"error":{"message":"Gateway timeout"}}""",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        workspaceSuccesses += 1
                        val payload = if (unique == "GetAllCascadeTrajectories") {
                            """{"trajectorySummaries":{}}"""
                        } else {
                            """{"workspaceInfos":[]}"""
                        }
                        val b64 = ByteString.of(*payload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "devmac01a2-dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = false

            // 1. Seed online host via ListInstances
            val resolved = client.resolveCloudRelayInstance(preferredIdentifier = hostUuid, allowCrossHostFallback = false)
            assertEquals(RelayInstanceStatus.CONNECTED, resolved.selected.status)

            // 2. Repeated GetUserStatus 504 timeouts must NOT poison the online host into DISCONNECTED / cooldown
            repeat(3) {
                assertNull(client.fetchUserProfile(instanceUuidOverride = hostUuid))
            }
            assertEquals(3, userStatusTimeouts)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().first().status,
                "Non-critical GetUserStatus timeout must never downgrade online host to DISCONNECTED",
            )

            // 3. Subsequent core sync must succeed immediately without being suppressed by timeout cooldown
            val synced = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = false,
                targetInstanceUuid = null,
                includeLocal = true,
                includeCloud = false,
            )
            assertTrue(
                synced.succeededInstanceUuids.contains(hostUuid),
                "Online host must stay reachable after GetUserStatus timeouts; succeeded=${synced.succeededInstanceUuids}",
            )
            assertTrue(workspaceSuccesses > 0)

            // 4. Transport connection pool reset debounces rapid non-forced calls and honors force=true
            assertEquals(0, client.transportPoolResetCount)
            client.resetTransportConnectionPool(reason = "foreground", force = false)
            assertEquals(1, client.transportPoolResetCount)
            client.resetTransportConnectionPool(reason = "duplicate_within_3s", force = false)
            assertEquals(1, client.transportPoolResetCount, "Non-forced pool reset within 3s must debounce")
            client.resetTransportConnectionPool(reason = "reconnectNow", force = true)
            assertEquals(2, client.transportPoolResetCount, "Forced pool reset must execute immediately")
            client.close()
        }
    }

    @Test
    fun testFoldedDarwinSetCookieSplittingAndSingleFlightSilentHeadlessRenewalOn401() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Comma-folded Set-Cookie header from Ktor Darwin / NSHTTPURLResponse.allHeaderFields
            //    must split cleanly without breaking on `Expires=Sat, 04-Dec-2027 08:00:00 GMT`.
            val foldedHeader =
                "SIDCC=sidcc_v2; expires=Sat, 04-Dec-2027 08:00:00 GMT; path=/; domain=.google.com; priority=high, " +
                    "__Secure-1PSIDCC=psidcc1_v2; expires=Sat, 04-Dec-2027 08:00:00 GMT; path=/; domain=.google.com; Secure; HttpOnly, " +
                    "__Secure-3PSIDCC=psidcc3_v2; expires=Sat, 04-Dec-2027 08:00:00 GMT; path=/; domain=.google.com; Secure; HttpOnly; SameSite=none, " +
                    "__Secure-1PSIDTS=; Max-Age=0; path=/"
            val split = SapisidHashGenerator.splitFoldedSetCookieHeader(foldedHeader)
            assertEquals(4, split.size, "Folded header must split into 4 individual Set-Cookie directives: $split")

            val rotated = SapisidHashGenerator.applySetCookieHeaders(
                currentCookieHeader = "SAPISID=sap_1; SID=sid_1; SIDCC=sidcc_v1; __Secure-1PSIDCC=psidcc1_v1; __Secure-1PSIDTS=old_ts",
                setCookieHeaders = listOf(foldedHeader),
            )
            assertEquals(
                "SAPISID=sap_1; SID=sid_1; SIDCC=sidcc_v2; __Secure-1PSIDCC=psidcc1_v2; __Secure-3PSIDCC=psidcc3_v2",
                rotated,
                "All folded rotating cookies must update and Max-Age=0 deletions must apply",
            )

            // 2. Reactive 401 on ListInstances triggers single-flight silent headless renewal & retries cleanly
            val validKey = "AI" + "zaSySILENTRENEW000000000000000000000"
            val refreshedKey = "AI" + "zaSySILENTRENEWNEWKEY000000000000000"
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000009-v2"
            var renewCalls = 0
            val observedCookies = mutableListOf<String>()

            val engine = MockEngine { request ->
                val cookie = request.headers["Cookie"].orEmpty()
                observedCookies.add(cookie)
                if (cookie.contains("psidts_fresh")) {
                    respond(
                        content = """[[["$hostUuid",["Mac Studio","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf("application/json+protobuf"),
                            HttpHeaders.SetCookie to listOf(
                                "SIDCC=sidcc_post_renew; expires=Sat, 04-Dec-2027 08:00:00 GMT; path=/, __Secure-1PSIDCC=p1_post_renew; path=/",
                            ),
                        ),
                    )
                } else {
                    respond(
                        content = """{"error":{"code":401,"message":"UNAUTHENTICATED"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Mac Studio",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                isOnline = true,
            )
            val forwardedSetCookies = mutableListOf<String>()
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live; __Secure-1PSIDTS=psidts_stale",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
                onSetCookieReceived = { _, hdrs -> forwardedSetCookies.addAll(hdrs) },
                onSilentSessionRenew = { _, _ ->
                    renewCalls += 1
                    delay(40)
                    dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        cookieHeader = "SAPISID=sap_live; SID=sid_live; __Secure-1PSIDTS=psidts_fresh; SIDCC=sidcc_fresh",
                        relayApiKey = refreshedKey,
                        requiresInteractiveSignIn = false,
                    )
                },
            )

            // Two concurrent ListInstances hitting 401 must coalesce into ONE headless WebView renewal
            val (firstRes, secondRes) = coroutineScope {
                val a = async { client.listRelayInstances() }
                val b = async { client.listRelayInstances() }
                a.await() to b.await()
            }
            assertEquals(1, firstRes.size)
            assertEquals(1, secondRes.size)
            assertEquals(1, renewCalls, "Concurrent 401s must coalesce into a single headless renewal call")
            assertEquals(refreshedKey, client.currentRelayApiKey())
            assertTrue(
                client.currentSessionCookieHeader().orEmpty().contains("__Secure-1PSIDCC=p1_post_renew"),
                "Folded Set-Cookie response after retry must update both SIDCC and __Secure-1PSIDCC",
            )
            assertTrue(
                forwardedSetCookies.any { it.startsWith("__Secure-1PSIDCC=p1_post_renew") },
                "Expanded individual Set-Cookie directives must be forwarded to live cookie store",
            )
            client.close()

            // 3. When headless renewal reports requiresInteractiveSignIn=true, 401 propagates cleanly
            val interactiveEngine = MockEngine {
                respond(
                    content = """{"error":{"code":401,"message":"UNAUTHENTICATED"}}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val interactiveClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_dead; SID=sid_dead",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(interactiveEngine),
                onSilentSessionRenew = { _, _ ->
                    dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        requiresInteractiveSignIn = true,
                        failureReason = "interactive-signin-required",
                    )
                },
            )
            var threwUnauthorized = false
            try {
                interactiveClient.listRelayInstances()
            } catch (_: AntigravityRpcError.Unauthorized) {
                threwUnauthorized = true
            }
            assertTrue(threwUnauthorized, "Interactive sign-in requirement must propagate AntigravityRpcError.Unauthorized")
            interactiveClient.close()

            // 4. RFC 6265 cookie expiry parsing (Expires + Max-Age precedence + deletion skip) & HTTP 403 silent renewal
            assertEquals(
                1_827_907_200_000L,
                SapisidHashGenerator.parseHttpCookieDateEpochMs("Sat, 04-Dec-2027 08:00:00 GMT"),
            )
            val refNowMs = 1_764_800_000_000L
            assertEquals(
                refNowMs + 1_800_000L,
                SapisidHashGenerator.earliestAuthCookieExpiryEpochMs(
                    setCookieHeaders = listOf(
                        "SIDCC=v1; Max-Age=7200; path=/, __Secure-1PSIDTS=v2; Max-Age=1800; path=/, __Secure-3PSIDTS=; Max-Age=0; path=/",
                    ),
                    nowEpochMs = refNowMs,
                ),
            )

            var forbiddenRenewCalls = 0
            val forbiddenEngine = MockEngine { request ->
                val cookie = request.headers[HttpHeaders.Cookie].orEmpty()
                if (cookie.contains("psidts_after_403")) {
                    respond(
                        content = """[[["$hostUuid",["Mac Studio","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                } else {
                    respond(
                        content = """{"error":{"code":403,"message":"PERMISSION_DENIED"}}""",
                        status = HttpStatusCode.Forbidden,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val forbiddenClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live; __Secure-1PSIDTS=psidts_expired_403",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(forbiddenEngine),
                onSilentSessionRenew = { _, _ ->
                    forbiddenRenewCalls += 1
                    dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        cookieHeader = "SAPISID=sap_live; SID=sid_live; __Secure-1PSIDTS=psidts_after_403",
                        requiresInteractiveSignIn = false,
                    )
                },
            )
            val recoveredAfter403 = forbiddenClient.listRelayInstances()
            assertEquals(1, recoveredAfter403.size)
            assertEquals(1, forbiddenRenewCalls, "HTTP 403 must also trigger headless silent renewal and retry once")
            forbiddenClient.close()
        }
    }

    @Test
    fun testVerifyConnectionEmitsResolvedHostImmediatelyPreservesPrimaryOnSlowPeerAndSkipsDuplicateEmptyCloudProjects() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyPERFHANDSHAKE00000000000000000000"
            val primaryUuid = "11111111-1111-4111-8111-111111111111"
            val slowPeerUuid = "22222222-2222-4222-8222-222222222222"
            val listProjectsCalls = kotlinx.coroutines.flow.MutableStateFlow(0)
            val listConversationsCalls = kotlinx.coroutines.flow.MutableStateFlow(0)
            val listProjectsHit = CompletableDeferred<Unit>()
            val listConversationsHit = CompletableDeferred<Unit>()
            var resolvedCallbackHost: String? = null

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$primaryUuid",["Studio-Mac","2.36.0",true],1,[1740000000,0]],["$slowPeerUuid",["Sleeping-Mini","2.36.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ListProjects") -> {
                        listProjectsCalls.update { it + 1 }
                        listProjectsHit.complete(Unit)
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    path.endsWith("/ListConversations") -> {
                        listConversationsCalls.update { it + 1 }
                        listConversationsHit.complete(Unit)
                        respond(
                            content = "service unavailable",
                            status = HttpStatusCode.ServiceUnavailable,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        if (bodyText.contains(slowPeerUuid)) {
                            // Simulate a sleeping secondary peer stalling past the secondary handshake cap
                            kotlinx.coroutines.delay(6_000L)
                            respond("gateway timeout", HttpStatusCode.GatewayTimeout)
                        } else {
                            // Allow background Direct Cloud prewarm coroutines to dispatch before
                            // verifyConnection()'s finally block cancels unfinished prewarms.
                            kotlinx.coroutines.withTimeoutOrNull(500L) {
                                listProjectsHit.await()
                                listConversationsHit.await()
                            }
                            if (request.url.toString().contains("GetWorkspaceInfos")) {
                                val payload = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc","activeBranch":"main"}]}"""
                                val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                                respond(
                                    content = """["$b64",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            } else {
                                val payload = """{"trajectorySummaries":{"cas-fast-1":{"summary":"Fast primary chat","stepCount":4,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                                val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                                respond(
                                    content = """["$b64",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = primaryUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$primaryUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val startMs = currentTimeMillis()
            val handshake = client.verifyConnection(
                allowCrossHostFallback = true,
                onRelayResolved = { resolution ->
                    resolvedCallbackHost = resolution.selected.name
                },
            )
            val elapsedMs = currentTimeMillis() - startMs
            val diag = "${client.currentHandshakeDiagnostic()} elapsed=${elapsedMs}ms " +
                "ws=${handshake.workspaces.size} sum=${handshake.summaries.size}"

            assertEquals("Studio-Mac", resolvedCallbackHost, "onRelayResolved must emit resolved hostname before federated sync ($diag)")
            assertEquals("Studio-Mac", handshake.resolvedHostname, diag)
            assertTrue(primaryUuid in handshake.succeededInstanceUuids, "Fast primary Mac must remain succeeded despite slow peer ($diag)")
            // The handshake races GetWorkspaceInfos against GetAllCascadeTrajectories and only waits a
            // short harvest window for the losing branch (25ms for a non-loopback origin). Under
            // Kotlin/Native simulator load the losing branch can land after that window, so the
            // winner's payload is the only one the handshake itself guarantees. The loser must still
            // reach the primary Mac's data through the coalesced in-flight call that the deferred
            // background hydration uses, instead of being dropped because of the slow peer.
            val handshakeHasWorkspace = handshake.workspaces.any { it.workspaceUri == "file:///Users/dev/sample-svc" }
            val handshakeHasSummary = handshake.summaries.any { it.cascadeId == "cas-fast-1" }
            assertTrue(
                handshakeHasWorkspace || handshakeHasSummary,
                "The winning primary Mac branch must land in the handshake result ($diag)",
            )
            assertTrue(elapsedMs < 5_000L, "Secondary peer stall must be capped well under 5s ($diag)")
            assertFalse(handshake.initialSyncCompleted, "Timed-out secondary peer must still schedule deferred background hydration ($diag)")
            // Wait briefly for any unexpected retries to surface, then verify each Direct Cloud prewarm ran once.
            kotlinx.coroutines.delay(250L)
            val projectsCount = listProjectsCalls.value
            val conversationsCount = listConversationsCalls.value
            assertTrue(projectsCount + conversationsCount >= 1, "Direct Cloud prewarm must run ($diag)")
            assertTrue(projectsCount <= 1, "Empty 200 Direct Cloud ListProjects must not be called redundantly a second time (calls=$projectsCount, $diag)")
            assertTrue(conversationsCount <= 1, "Direct Cloud ListConversations must fail fast with maxRetries=0 during initial handshake (calls=$conversationsCount, $diag)")
            val primaryWorkspaces = if (handshakeHasWorkspace) {
                handshake.workspaces
            } else {
                client.getWorkspaceInfos(instanceUuidOverride = primaryUuid, perCallTimeoutMs = 3_000L)
            }
            assertTrue(
                primaryWorkspaces.any { it.workspaceUri == "file:///Users/dev/sample-svc" },
                "Primary Mac workspace must NOT be discarded when secondary peer times out ($diag)",
            )
            val primarySummaries = if (handshakeHasSummary) {
                handshake.summaries
            } else {
                client.getAllCascadeTrajectories(instanceUuidOverride = primaryUuid, perCallTimeoutMs = 3_000L)
            }
            assertTrue(
                primarySummaries.any { it.cascadeId == "cas-fast-1" },
                "Primary Mac summary must NOT be discarded when secondary peer times out ($diag)",
            )
            client.close()
        }
    }

    @Test
    fun testTransientWebChannelReconnectAbsorbedForRecentlyVerifiedHostWithoutOfflineFlap() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyTRANSIENTTUNNEL00000000000000000"
            val hostUuid = "dev-workstation-v2"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            var failNextProxyOnce = false
            var proxyCallCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["dev-workstation","2.38.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        proxyCallCount += 1
                        if (failNextProxyOnce) {
                            failNextProxyOnce = false
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val payload = """{"workspaces":[{"workspaceUri":"file:///Users/dev/demo-repo","displayName":"demo-repo"}]}"""
                            val b64 = ByteString.of(*payload.encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "dev-workstation",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = hostUuid,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Prime liveness verification so host is known recently online
            val initialWorkspaces = client.getWorkspaceInfos()
            assertEquals(1, initialWorkspaces.size)
            assertEquals(1, proxyCallCount)

            // 2. Simulate Desktop's ~1.2s WebChannel drain/reconnect returning a 1-shot INSTANCE_NOT_REGISTERED
            failNextProxyOnce = true
            val workspacesAfterBlip = client.getWorkspaceInfos()
            assertEquals(1, workspacesAfterBlip.size)
            assertEquals(3, proxyCallCount, "Recently-verified host must absorb 1-shot INSTANCE_NOT_REGISTERED via single grace retry")
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().firstOrNull { it.uuid == hostUuid }?.status,
                "Recovered host must never be poisoned to DISCONNECTED",
            )

            // 3. Simulate 1-shot INSTANCE_NOT_REGISTERED during explicit probeHostReachability(verifyEndToEnd = true)
            failNextProxyOnce = true
            val probeAfterBlip = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
            assertTrue(probeAfterBlip.isSelectedHostOnline, "End-to-end probe must absorb 1-shot WebChannel reconnect blip")
            assertEquals(5, proxyCallCount)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                probeAfterBlip.availableRelayInstances.first { it.uuid == hostUuid }.status,
            )
            client.close()
        }
    }

    @Test
    fun testDiscoveryBackoffExpiresAndSkipsStaleFailures() {
        val arbiter = SmartHeartbeatCoordinator()
        fun decision(now: Long) = arbiter.evaluateNextSchedule(
            "host", RemoteConnectionChannel.CLOUD_RELAY, HeartbeatNetworkProfile.NORMAL_WIFI,
            isMeteredOrConstrained = false, isLowPowerMode = false, isStreamHealthy = false, nowMs = now,
        )
        val gen = arbiter.currentGeneration
        arbiter.recordDiscoveryFailure(gen, 100L, 200L)
        arbiter.recordDiscoveryFailure(gen, 100L, 201L)
        assertEquals(3_000L, decision(200L).nextDelayMs)
        assertEquals("discovery-backoff", decision(3_199L).triggerReason)
        assertFalse(decision(3_200L).triggerReason == "discovery-backoff")
        arbiter.recordDiscoveryFailure(gen, 3_300L, 3_400L)
        assertEquals(6_000L, decision(3_400L).nextDelayMs)
        arbiter.recordRelayListEvidence(generation = gen, nowMs = 3_500L)
        arbiter.recordDiscoveryFailure(gen, 3_300L, 3_600L)
        assertFalse(decision(3_600L).triggerReason == "discovery-backoff")
        arbiter.recordDiscoveryFailure(gen, 3_700L, 3_800L)
        arbiter.recordNetworkPath(isReachable = true, interfaceChanged = true, nowMs = 3_900L)
        arbiter.recordDiscoveryFailure(gen, 3_700L, 4_000L)
        assertFalse(decision(4_000L).triggerReason == "discovery-backoff")
    }

    @Test
    fun testDiscoveryDeadlinesShareWireWithoutResettingMessaging() = runTest {
        withContext(Dispatchers.Default) {
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val calls = kotlinx.coroutines.flow.MutableStateFlow(0)
            val engine = MockEngine {
                calls.update { it + 1 }
                entered.complete(Unit)
                gate.await()
                respond("""[[["demo-host",["demo","2.36.0",true],1,[1740000000,0]]],5]""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(instanceId = "demo-host", hostname = "demo",
                    channel = RemoteConnectionChannel.CLOUD_RELAY, endpointUrl = "https://antigravity.google.com/r/demo-host"),
                sessionCookie = "SAPISID=test; SID=test",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            try {
                val refresh = async { client.listRelayInstances() }
                entered.await()
                val probes = List(4) {
                    async {
                        assertFailsWith<AntigravityRpcError.HttpError> { client.listRelayInstances(timeoutMs = 180L) }
                    }
                }
                assertTrue(probes.awaitAll().all { it.statusCode == 504 })
                gate.complete(Unit)
                assertEquals("demo-host", refresh.await().single().uuid)
                assertEquals(1, calls.value, "Short probes must join the active wire read without replay")
                assertEquals(0, client.unaryPoolResetCount)
                assertEquals(0, client.streamingPoolResetCount)
            } finally {
                gate.complete(Unit)
                client.close()
            }
        }
    }

    @Test
    fun testListRelayInstancesSelfHealsHalfOpenSocketAndUnaryPoolResetPreservesStream() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "uuid-half-open-retry-1"
            val validKey = "AI" + "zaSyHALFOPENRETRY00000000000000000000"
            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "devmac01a2-dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )

            // 1. Client-side transport drop on first ListInstances attempt resets ONLY unary pool
            //    and succeeds on the single fresh-TCP retry without touching streaming pool.
            var transportAttempts = 0
            val transportDropEngine = MockEngine { _ ->
                transportAttempts += 1
                if (transportAttempts == 1) {
                    throw IllegalStateException("Connection reset by peer")
                }
                respond(
                    content = """[[["$hostUuid",["devmac01a2-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
            }
            val retryClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(transportDropEngine),
            )
            val instances = retryClient.listRelayInstances()
            assertEquals(1, instances.size)
            assertEquals(hostUuid, instances.first().uuid)
            assertEquals(2, transportAttempts, "Client transport drop must retry once on fresh TCP socket")
            assertEquals(1, retryClient.unaryPoolResetCount, "Retry must reset unary pool once")
            assertEquals(0, retryClient.streamingPoolResetCount, "Unary transport retry must never kill streaming pool")

            // 2. Explicit includeStreaming=false vs includeStreaming=true counters
            retryClient.resetTransportConnectionPool(reason = "unary_only", force = true, includeStreaming = false)
            assertEquals(2, retryClient.unaryPoolResetCount)
            assertEquals(0, retryClient.streamingPoolResetCount)
            retryClient.resetTransportConnectionPool(reason = "full_reset", force = true, includeStreaming = true)
            assertEquals(3, retryClient.unaryPoolResetCount)
            assertEquals(1, retryClient.streamingPoolResetCount)
            retryClient.close()

            // 3. Server-returned HTTP 504 response must NOT trigger transport retry (fail fast)
            var server504Calls = 0
            val server504Engine = MockEngine { _ ->
                server504Calls += 1
                respond(
                    content = "Gateway Timeout",
                    status = HttpStatusCode.GatewayTimeout,
                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                )
            }
            val failFastClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(server504Engine),
            )
            var caught504: Throwable? = null
            try {
                failFastClient.listRelayInstances()
            } catch (e: Throwable) {
                caught504 = e
            }
            assertTrue(caught504 is AntigravityRpcError.HttpError && caught504.statusCode == 504)
            assertEquals(1, server504Calls, "Server-returned HTTP 504 must fail fast without retrying")
            assertEquals(0, failFastClient.unaryPoolResetCount)
            failFastClient.close()

            // 4. Client-side timeout on idempotent read ProxyCommand (e.g. GetWorkspaceInfos on a
            //    half-open 5G/VPN HTTP/2 socket) must reset ONLY the unary pool and recover on retry.
            var proxyAttempts = 0
            val proxyTimeoutEngine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["devmac01a2-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        proxyAttempts += 1
                        if (proxyAttempts == 1) {
                            delay(200L)
                        }
                        val payloadB64 = ByteString.of(*"""{"workspaceInfos":[]}""".encodeToByteArray()).base64()
                        respond(
                            content = """["$payloadB64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val proxyRetryClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(proxyTimeoutEngine),
            )
            proxyRetryClient.seedRelayState(
                resolvedInstanceUuid = hostUuid,
                authUser = "0",
                relayApiKey = validKey,
                relayInstances = listOf(
                    RelayInstanceInfo(
                        uuid = hostUuid,
                        name = "devmac01a2-dark-ray",
                        version = "2.36.0",
                        status = RelayInstanceStatus.CONNECTED,
                    )
                ),
            )
            val workspaces = proxyRetryClient.getWorkspaceInfos(perCallTimeoutMs = 60L)
            assertEquals(0, workspaces.size)
            assertEquals(2, proxyAttempts, "Client-side timeout on GetWorkspaceInfos must retry once on a fresh unary socket")
            assertEquals(1, proxyRetryClient.unaryPoolResetCount, "Timeout retry must reset unary pool once")
            assertEquals(0, proxyRetryClient.streamingPoolResetCount, "Unary timeout retry must never reset streaming pool")
            proxyRetryClient.close()
        }
    }

    @Test
    fun testFreshSignInSkipsSilentRenewalAndHandshakeRespectsSharedDeadlineBudget() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "11111111-2222-3333-4444-555555555555-v2"
            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                isOnline = true,
            )
            val validKey = "AI" + "zaSyKMPFRESHINTERACTIVE00000000000000"

            // 1. Fresh interactive sign-in hitting 403 on ListInstances must skip headless silent renewal
            //    and record `skipRenewFresh`, then clear suppression in finally so mid-session calls still renew.
            val renewMutex = Mutex()
            var silentRenewCalls = 0
            val forbiddenEngine = MockEngine { _ ->
                respond(
                    content = "PERMISSION_DENIED",
                    status = HttpStatusCode.Forbidden,
                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                )
            }
            val freshClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=fresh_sap; __Secure-1PAPISID=fresh_1p; SID=fresh_sid; __Secure-1PSID=fresh_1psid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(forbiddenEngine),
                onSilentSessionRenew = { _, _ ->
                    renewMutex.withLock { silentRenewCalls += 1 }
                    dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        cookieHeader = "SAPISID=renewed_sap; SID=renewed_sid",
                        requiresInteractiveSignIn = false,
                    )
                },
            )
            freshClient.setSuppressSilentRenewalDuringHandshake(true)
            var thrownAuth: Throwable? = null
            try {
                freshClient.verifyConnection(allowCrossHostFallback = true)
            } catch (e: Throwable) {
                thrownAuth = e
            }
            assertTrue(thrownAuth is AntigravityRpcError.Unauthorized, "Fresh 403 must fail fast with Unauthorized, got: $thrownAuth")
            assertEquals(0, renewMutex.withLock { silentRenewCalls }, "Fresh interactive handshake must skip headless silent renewal on 403")
            assertTrue(
                freshClient.currentHandshakeDiagnostic().contains("skipRenewFresh"),
                "Diagnostic must record skipRenewFresh, got: ${freshClient.currentHandshakeDiagnostic()}",
            )

            // Suppression must be cleared after verifyConnection so later mid-session 403 still renews.
            runCatching { freshClient.listRelayInstances(authUserOverride = "0") }
            assertEquals(1, renewMutex.withLock { silentRenewCalls }, "Mid-session ListInstances 403 after handshake must trigger silent renewal")
            freshClient.close()

            // 2. Tight handshake budget must defer initial federated sync cleanly (`sync:skipBudget`)
            //    so the resolved host returns instead of stalling into a 504 timeout.
            val okRelayEngine = MockEngine { req ->
                if (req.url.encodedPath.endsWith("/ListInstances")) {
                    respond(
                        content = """[[["$hostUuid",["dev-workstation-alpha","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                } else {
                    respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val budgetClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=fresh_sap; SID=fresh_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(okRelayEngine),
            )
            budgetClient.handshakeBudgetMs = 1_000L
            val handshake = budgetClient.verifyConnection(allowCrossHostFallback = true)
            assertEquals("dev-workstation-alpha", handshake.resolvedHostname)
            assertFalse(handshake.initialSyncCompleted, "Tight handshake budget must defer initial sync")
            assertTrue(
                budgetClient.currentHandshakeDiagnostic().contains("sync:skipBudget"),
                "Diagnostic must record sync:skipBudget, got: ${budgetClient.currentHandshakeDiagnostic()}",
            )
            budgetClient.close()
        }
    }

    @Test
    fun testMultiFrameJetboxSnapshotRecoversAllPinnedConversationsAcrossCloudRelayAndDirectHost() = runTest {
        withContext(Dispatchers.Default) {
            fun buildUpdatesJson(startIdx: Int, count: Int, pinnedCount: Int): String {
                val entries = (0 until count).joinToString(",") { offset ->
                    val idx = startIdx + offset
                    val pinned = offset < pinnedCount
                    """"conv-$idx":{"summary":"Task $idx","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":$pinned,"title":"Task $idx"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}"""
                }
                return """{"updates":{$entries}}"""
            }

            // Simulate live Antigravity Desktop:
            // - GetAllCascadeTrajectories returns only a partial subset (2 items, 1 pinned).
            // - JetboxSubscribeToSummaries streams 3 frames (100 + 100 + 25 = 225 items, 24 pinned).
            val partialGactJson = """{"trajectorySummaries":{"conv-0":{"summary":"Task 0","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":true,"title":"Task 0"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]},"conv-1":{"summary":"Task 1","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":false,"title":"Task 1"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
            val frame0 = ConnectEnvelope.encode(buildUpdatesJson(startIdx = 0, count = 100, pinnedCount = 10).encodeToByteArray())
            val frame1 = ConnectEnvelope.encode(buildUpdatesJson(startIdx = 100, count = 100, pinnedCount = 8).encodeToByteArray())
            val frame2 = ConnectEnvelope.encode(buildUpdatesJson(startIdx = 200, count = 25, pinnedCount = 6).encodeToByteArray())
            val endFrame = ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)

            val relayBoqBody = """[["${ByteString.of(*frame0).base64()}",[["content-type","application/connect+json"]]],["${ByteString.of(*frame1).base64()}"],["${ByteString.of(*frame2).base64()}"],["${ByteString.of(*endFrame).base64()}"]]"""
            val hostUuid = "inst-pinned-multi-frame"
            val validKey = "AI" + "zaSyPINNEDMULTIFRAME00000000000000000"
            val modeMutex = Mutex()
            var jetboxMode = "ok"

            val relayEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["dev-workstation-alpha","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val unique = request.url.parameters["\$unique"].orEmpty()
                        val bodyText = request.body.toByteArray().decodeToString()
                        val isTraj = unique == "GetAllCascadeTrajectories" || bodyText.contains("GetAllCascadeTrajectories")
                        val payloadJson = if (isTraj) {
                            partialGactJson
                        } else {
                            """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}"""
                        }
                        val b64 = ByteString.of(*payloadJson.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/StreamProxyCommand") -> when (modeMutex.withLock { jetboxMode }) {
                        "ok" -> respond(
                            content = relayBoqBody,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                        "transient503" -> respond(
                            content = "unavailable",
                            status = HttpStatusCode.ServiceUnavailable,
                        )
                        else -> respond(
                            content = "not_found",
                            status = HttpStatusCode.NotFound,
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val relayClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "dev-workstation-alpha",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(relayEngine),
            )

            // 1. Full Cloud Relay sync collects ALL 3 Jetbox frames (225 conversations, 24 pinned)
            //    and marks the host authoritative.
            val fullRelay = relayClient.fetchFederatedWorkspacesAndSummaries(
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = true,
            )
            assertEquals(225, fullRelay.summaries.size, "Must collect all 3 Jetbox snapshot frames instead of stopping at frame 0")
            assertEquals(24, fullRelay.summaries.count { it.isPinned }, "All 24 pinned conversations across all frames must be preserved")
            assertEquals(listOf(hostUuid), fullRelay.effectiveAuthoritativeSummaryInstanceUuids())

            // 2. Handshake / skipped-Jetbox sync returns the partial GetAllCascadeTrajectories subset
            //    but MUST NOT mark the host authoritative (so cached/streamed pinned items are never wiped).
            val skippedJetbox = relayClient.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = false,
            )
            assertEquals(2, skippedJetbox.summaries.size)
            assertTrue(
                skippedJetbox.effectiveAuthoritativeSummaryInstanceUuids().isEmpty(),
                "Partial GetAllCascadeTrajectories with skipped Jetbox snapshot must NOT authorize pruning",
            )

            // 3. Transient Jetbox stream failure (503) MUST NOT authorize pruning based on partial GACT.
            modeMutex.withLock { jetboxMode = "transient503" }
            val failedJetbox = relayClient.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = true,
            )
            assertEquals(2, failedJetbox.summaries.size)
            assertTrue(
                failedJetbox.effectiveAuthoritativeSummaryInstanceUuids().isEmpty(),
                "Transient Jetbox failure must NOT authorize pruning cached pinned conversations",
            )

            // 4. Legacy host returning 404 (method unsupported) for Jetbox falls back to GACT as authoritative.
            modeMutex.withLock { jetboxMode = "unsupported404" }
            val legacyHost = relayClient.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = true,
            )
            assertEquals(2, legacyHost.summaries.size)
            assertEquals(
                listOf(hostUuid),
                legacyHost.effectiveAuthoritativeSummaryInstanceUuids(),
                "Legacy host without JetboxSubscribeToSummaries (404) must preserve authoritative GACT fallback",
            )
            relayClient.close()

            // 5. Direct Host mode also collects multi-frame JetboxSubscribeToSummaries snapshots.
            val directStreamBytes = frame0 + frame1 + frame2 + endFrame
            val directEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = partialGactJson,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/JetboxSubscribeToSummaries") -> respond(
                        content = directStreamBytes,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val directClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "direct-mac-01",
                    hostname = "dev-workstation-direct",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:41999",
                ),
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(directEngine),
            )
            val directSync = directClient.fetchFederatedWorkspacesAndSummaries(
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = true,
            )
            assertEquals(225, directSync.summaries.size, "Direct host must merge all Jetbox snapshot frames")
            assertEquals(24, directSync.summaries.count { it.isPinned }, "Direct host must recover all 24 pinned items")
            assertEquals(listOf("direct-mac-01"), directSync.effectiveAuthoritativeSummaryInstanceUuids())
            directClient.close()

            // 6. Multi-frame Jetbox snapshot where full 100-entry frames contain mostly/all hidden run_workflow rows
            //    must NOT falsely trigger <100 tail settlement or drop hidden-only frames.
            fun hiddenWorkflowEntryJson(id: String): String =
                """"$id":{"summary":"Workflow prompt","stepCount":4,"status":"CASCADE_RUN_STATUS_IDLE","lastModifiedTime":"2026-12-27T15:45:00Z","trajectoryMetadata":{"sourceMetadata":{"hideFromConversationList":true},"interactionMode":"INTERACTION_MODE_NON_INTERACTIVE"}}"""
            fun visibleChatEntryJson(id: String, title: String): String =
                """"$id":{"summary":"$title","stepCount":5,"status":"CASCADE_RUN_STATUS_IDLE","lastModifiedTime":"2026-12-27T16:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}"""

            val wfFrame0Entries = (1..5).map { visibleChatEntryJson("vis-f0-$it", "Visible F0 $it") } +
                (1..95).map { hiddenWorkflowEntryJson("wf-f0-$it") }
            val wfFrame1Entries = (1..100).map { hiddenWorkflowEntryJson("wf-f1-$it") }
            val wfFrame2Entries = (1..4).map { visibleChatEntryJson("vis-f2-$it", "Visible F2 $it") }
            val wfStreamBytes = ConnectEnvelope.encode("""{"updates":{${wfFrame0Entries.joinToString(",")}}}""".encodeToByteArray()) +
                ConnectEnvelope.encode("""{"updates":{${wfFrame1Entries.joinToString(",")}}}""".encodeToByteArray()) +
                ConnectEnvelope.encode("""{"updates":{${wfFrame2Entries.joinToString(",")}}}""".encodeToByteArray()) +
                endFrame

            val wfDirectEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{${visibleChatEntryJson("vis-f0-1", "Visible F0 1")},${hiddenWorkflowEntryJson("wf-f0-1")}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/JetboxSubscribeToSummaries") -> respond(
                        content = wfStreamBytes,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val wfDirectClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "direct-mac-wf",
                    hostname = "dev-workstation-wf",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:41998",
                ),
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(wfDirectEngine),
            )
            val wfSync = wfDirectClient.fetchFederatedWorkspacesAndSummaries(
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = true,
            )
            assertEquals(9, wfSync.summaries.size, "Must collect visible summaries across frames even past 100%-hidden middle frames")
            assertEquals(195, wfSync.hiddenCascadeIds.size, "Must propagate all 195 hidden workflow IDs for stale cache eviction")
            assertEquals(listOf("direct-mac-wf"), wfSync.effectiveAuthoritativeSummaryInstanceUuids())
            wfDirectClient.close()
        }
    }

    @Test
    fun testLightweightCloudPollWithNextPageTokenPreservesHasMoreCloudPages() = runTest {
        withContext(Dispatchers.Default) {
            fun pbVarint(v: Int): ByteArray {
                val out = mutableListOf<Byte>()
                var n = v
                while (n >= 0x80) {
                    out.add(((n and 0x7F) or 0x80).toByte())
                    n = n ushr 7
                }
                out.add(n.toByte())
                return out.toByteArray()
            }
            fun pbBytes(field: Int, data: ByteArray): ByteArray =
                pbVarint((field shl 3) or 2) + pbVarint(data.size) + data
            fun pbStr(field: Int, s: String): ByteArray = pbBytes(field, s.encodeToByteArray())

            val convMsg = pbStr(1, "Recent cloud chat") + pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/cloud-1")
            val listResp = pbBytes(1, convMsg) + pbStr(2, "next-page-token-2")
            val validKey = "AI" + "zaSyCLOUDLIGHTWEIGHT00000000000000000"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListConversations") -> respond(
                        content = listResp,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    path.endsWith("/ListProjects") -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac",
                    hostname = "dev-workstation-alpha",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val pollRes = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
                lightweightPoll = true,
            )
            assertTrue(pollRes.cloudSucceeded)
            assertEquals(1, pollRes.summaries.size)
            assertTrue(
                pollRes.hasMoreCloudPages,
                "lightweightPoll with non-empty nextPageToken must report hasMoreCloudPages=true so older cached Cloud conversations are preserved",
            )
            assertFalse(
                client.hasPendingCloudConversationsPage(),
                "lightweightPoll must not overwrite backfill pendingCloudNextPageToken",
            )
            client.close()
        }
    }

    @Test
    fun testDiscoverKeyFetchesBootstrapJsEvenWhenHtmlHasTwoBlockedWizKeysAndScansLargeBundleFast() = runTest {
        withContext(Dispatchers.Default) {
            val blockedWizKey1 = "AI" + "zaSyWIZBLOCKEDKEY11111111111111111111"
            val blockedWizKey2 = "AI" + "zaSyWIZBLOCKEDKEY22222222222222222222"
            val realConfigKey = "AI" + "zaSyREALBOQCFGKEY33333333333333333333"
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000099-v2"

            // Build a large (~260 KB) minified Google Boq-like HTML & JS payload to verify O(n) scanning
            // with zero regex backtracking stalls, containing TWO blocked WIZ keys in HTML and the real
            // ConfigService.API_KEY inside the bootstrap JS bundle.
            val padding = "<link rel=\"stylesheet\" href=\"/static/style.css\"><meta name=\"viewport\" content=\"width=device-width\">"
                .repeat(1_500)
            val htmlPayload = """
                <html><head>
                $padding
                <script>window.WIZ_global_data={"WIu0Nc":"$blockedWizKey1","QrtxK":"$blockedWizKey2"};</script>
                <link rel="modulepreload" href="/_/boq-jetski/_/js/main_bundle.mjs">
                </head><body></body></html>
            """.trimIndent()
            val jsPayload = "var pad='${"x".repeat(200_000)}';_.Zg.ConfigService.API_KEY=\"$realConfigKey\";"

            // 1. Verify O(n) linear extraction priority & script discovery on large HTML/JS
            val htmlKeys = SapisidHashGenerator.extractAllWebApiKeys(htmlPayload)
            assertEquals(listOf(blockedWizKey1, blockedWizKey2), htmlKeys)
            assertTrue(
                SapisidHashGenerator.extractHighConfidenceWebApiKeys(htmlPayload).isEmpty(),
                "Generic WIZ_global_data keys must not be treated as high-confidence ConfigService/meta keys",
            )
            assertEquals(
                listOf(realConfigKey),
                SapisidHashGenerator.extractHighConfidenceWebApiKeys(jsPayload),
            )
            val scripts = SapisidHashGenerator.extractBootstrapScriptUrls(
                html = htmlPayload,
                baseUrl = "https://antigravity.google.com/r/$hostUuid",
                limit = 2,
            )
            assertEquals(listOf("https://antigravity.google.com/_/boq-jetski/_/js/main_bundle.mjs"), scripts)

            // 2. End-to-end verifyConnection: starting with blockedWizKey1 -> 403 keyErr -> HTML has 2 generic WIZ keys
            //    -> MUST still fetch main_bundle.mjs -> prioritize realConfigKey -> ListInstances succeeds with HTTP 200!
            var jsFetchCount = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        val apiKey = request.headers["X-Goog-Api-Key"].orEmpty()
                        if (apiKey == realConfigKey) {
                            respond(
                                content = """[[["$hostUuid",["dev-workstation-alpha","2.36.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[7,"Requests to this API devtools_jetski_boq_api_proto.ApiService method ListInstances are blocked."]""",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/main_bundle.mjs") -> {
                        jsFetchCount += 1
                        respond(
                            content = jsPayload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                        )
                    }
                    path == "/r/$hostUuid" || path == "/" -> {
                        respond(
                            content = htmlPayload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "Antigravity Desktop",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                relayApiKey = blockedWizKey1,
                httpClientOverride = HttpClient(engine),
            )
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertEquals("dev-workstation-alpha", handshake.resolvedHostname)
            assertEquals(realConfigKey, handshake.resolvedRelayApiKey)
            assertEquals(1, jsFetchCount, "Discovery must still fetch bootstrap JS bundle when HTML only contains generic WIZ keys")
            assertTrue(
                client.currentHandshakeDiagnostic().contains("discoverKey:js("),
                "Handshake trace must record JS bundle discovery, got: ${client.currentHandshakeDiagnostic()}",
            )
            client.close()
        }
    }

    @Test
    fun testSnlM0eIgnoredStreamingDiscoveryFindsConfigKeyAnd400TriggersOneShotSilentRenewal() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "11111111-2222-3333-4444-555555555555-v2"
            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                isOnline = true,
            )
            val realConfigKey = "AI" + "zaSySTREAMCONFIGKEY000000000000000000"
            val firebaseKey = "AI" + "zaSyFIREBASEKEY0000000000000000000000"
            val xsrfToken = "AM0123456789abcdef_xsrf:1740000000000"

            // 1. Authenticated HTML with SNlM0e XSRF token + 0 AIza keys + large chunked m=_b bundle
            //    must never emit SNlM0e and must find ConfigService.API_KEY via streaming chunk scan.
            val htmlPayload = """
                <html><head>
                <script>window.WIZ_global_data = {"QrtxK":"","SNlM0e":"$xsrfToken"};</script>
                <script src="https://www.gstatic.com/_/mss/boq-jetski/_/js/k=boq-jetski.Test/m=_b"></script>
                </head></html>
            """.trimIndent()
            assertTrue(
                SapisidHashGenerator.extractAllWebApiKeys(htmlPayload).isEmpty(),
                "SNlM0e XSRF token must never be extracted as an API key",
            )
            val largeJsBundle = "var a='${"x".repeat(140_000)}';_.wi.ConfigService.API_KEY=\"$realConfigKey\";" +
                "var b='${"y".repeat(140_000)}';pDc={apiKey:\"$firebaseKey\",authDomain:\"antigravity.firebaseapp.com\"};"

            val observedSentKeys = mutableListOf<String>()
            val keyMutex = Mutex()
            val streamEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        val sentKey = request.headers["X-Goog-Api-Key"].orEmpty()
                        keyMutex.withLock { observedSentKeys.add(sentKey) }
                        if (sentKey == realConfigKey) {
                            respond(
                                content = """[[["$hostUuid",["dev-workstation-stream","2.38.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[3,"API key not valid. Please pass a valid API key.",[["type.googleapis.com/google.rpc.ErrorInfo",["API_KEY_INVALID","googleapis.com",[["service","cloudcode-pa.googleapis.com"]]]]]]""",
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.contains("boq-jetski") -> respond(
                        content = largeJsBundle,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                    )
                    else -> respond(
                        content = htmlPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "text/html"),
                    )
                }
            }
            val streamClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                authUser = "0",
                relayApiKey = null,
                httpClientOverride = HttpClient(streamEngine),
            )
            val streamHandshake = streamClient.verifyConnection(allowCrossHostFallback = true)
            assertEquals("dev-workstation-stream", streamHandshake.resolvedHostname)
            assertEquals(realConfigKey, streamHandshake.resolvedRelayApiKey)
            assertTrue(keyMutex.withLock { observedSentKeys.none { it == xsrfToken } })
            streamClient.close()

            // 2. When discoverKey fails (JS bundle 503) and ListInstances returns HTTP 400 API_KEY_INVALID,
            //    even during a fresh interactive handshake (`suppressSilentRenewalForHandshake = true`),
            //    a single bounded headless renewal must run to recover the verified API key.
            val renewMutex = Mutex()
            var renewCount = 0
            val recoveryKey = "AI" + "zaSyHEADLESSRECOVERY00000000000000000"
            val recoveryEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        val sentKey = request.headers["X-Goog-Api-Key"].orEmpty()
                        if (sentKey == recoveryKey) {
                            respond(
                                content = """[[["$hostUuid",["dev-workstation-renewed","2.38.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[3,"API key not valid. Please pass a valid API key.",[["type.googleapis.com/google.rpc.ErrorInfo",["API_KEY_INVALID","googleapis.com",[["service","cloudcode-pa.googleapis.com"]]]]]]""",
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.contains("boq-jetski") -> respond(
                        content = "Service Unavailable",
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                    )
                    else -> respond(
                        content = htmlPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "text/html"),
                    )
                }
            }
            val recoveryClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                authUser = "0",
                relayApiKey = null,
                httpClientOverride = HttpClient(recoveryEngine),
                onSilentSessionRenew = { _, _ ->
                    renewMutex.withLock { renewCount += 1 }
                    dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        cookieHeader = "SAPISID=sap_live; SID=sid_live",
                        relayApiKey = recoveryKey,
                        requiresInteractiveSignIn = false,
                    )
                },
            )
            recoveryClient.setSuppressSilentRenewalDuringHandshake(true)
            val renewedHandshake = recoveryClient.verifyConnection(allowCrossHostFallback = true)
            assertEquals("dev-workstation-renewed", renewedHandshake.resolvedHostname)
            assertEquals(recoveryKey, renewedHandshake.resolvedRelayApiKey)
            assertEquals(1, renewMutex.withLock { renewCount }, "400 API_KEY_INVALID must trigger exactly 1 bounded silent key recovery")
            recoveryClient.close()

            // 3. Transient server 500 -> 503 -> 200 on ListInstances must auto-retry and succeed.
            val srvMutex = Mutex()
            var srvAttempts = 0
            val transient500Engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/ListInstances")) {
                    val attempt = srvMutex.withLock { srvAttempts += 1; srvAttempts }
                    when (attempt) {
                        1 -> respond("Internal Server Error", HttpStatusCode.InternalServerError)
                        2 -> respond("Service Unavailable", HttpStatusCode.ServiceUnavailable)
                        else -> respond(
                            content = """[[["$hostUuid",["dev-workstation-500ok","2.38.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                } else {
                    respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val transientClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                authUser = "0",
                relayApiKey = realConfigKey,
                httpClientOverride = HttpClient(transient500Engine),
            )
            val recoveredInstances = transientClient.listRelayInstances(authUserOverride = "0")
            assertEquals(1, recoveredInstances.size)
            assertEquals("dev-workstation-500ok", recoveredInstances.first().name)
            assertEquals(3, srvMutex.withLock { srvAttempts }, "ListInstances must retry transient 500 and 503 up to 2 times")
            assertEquals(0, transientClient.unaryPoolResetCount, "An HTTP response is not proof of a broken socket")
            transientClient.close()

            // 4. Shared origin API key cache reuses proven key across clients without re-fetching HTML/JS,
            //    and evicts immediately when invalidated by HTTP 400 API_KEY_INVALID.
            try {
                AntigravityKmpRpcClient.clearAllCachedOriginRelayApiKeys()
                val cacheKey = "AI" + "zaSyCACHEDORIGINKEY000000000000000000"
                AntigravityKmpRpcClient.cacheOriginRelayApiKey("https://antigravity.google.com", cacheKey)
                var originPageFetches = 0
                val cachedEngine = MockEngine { request ->
                    if (request.url.encodedPath.endsWith("/ListInstances")) {
                        if (request.headers["X-Goog-Api-Key"] == cacheKey) {
                            respond(
                                content = """[[["$hostUuid",["dev-workstation-cached","2.38.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond("""[3,"API key not valid"]""", HttpStatusCode.BadRequest)
                        }
                    } else {
                        originPageFetches += 1
                        respond("<html></html>", HttpStatusCode.OK)
                    }
                }
                val cachedClient = AntigravityKmpRpcClient(
                    host = host,
                    sessionCookie = "SAPISID=sap_live; SID=sid_live",
                    relayApiKey = null,
                    httpClientOverride = HttpClient(cachedEngine),
                )
                cachedClient.enableSharedOriginApiKeyCache = true
                val cachedList = cachedClient.listRelayInstances(authUserOverride = "0")
                assertEquals("dev-workstation-cached", cachedList.first().name)
                assertEquals(0, originPageFetches, "Origin API key cache must skip re-downloading HTML/JS on retry")
                cachedClient.close()
            } finally {
                AntigravityKmpRpcClient.clearAllCachedOriginRelayApiKeys()
            }
        }
    }

    @Test
    fun testStreamInstanceNotRegisteredDoesNotPoisonRecentlyVerifiedHostAndSingleTransientTimeoutPreservesLiveness() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSySTREAMGRACE0000000000000000000000"
            val hostUuid = "demo-mac-stream-grace-v2"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            val wsPayload = """{"workspaces":[{"workspaceUri":"file:///Users/dev/demo-app","displayName":"demo-app"}]}"""
            val wsB64 = ByteString.of(*wsPayload.encodeToByteArray()).base64()
            val wsResp = """["$wsB64",[["content-type","application/json"]]]"""

            val stateMutex = Mutex()
            var proxyMode = "ok"
            var proxyUnregisteredOnce = false

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["demo-mac","2.38.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/StreamProxyCommand") -> {
                        respond(
                            content = boqUnregistered,
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val mode = stateMutex.withLock {
                            if (proxyMode == "unreg_once" && !proxyUnregisteredOnce) {
                                proxyUnregisteredOnce = true
                                "unreg"
                            } else if (proxyMode == "unreg_once") {
                                "ok"
                            } else {
                                proxyMode
                            }
                        }
                        when (mode) {
                            "unreg" -> respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            "504" -> respond(
                                content = "Gateway Timeout",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                            else -> respond(
                                content = wsResp,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.transientTunnelRetryDelayMs = 15L

            // 1. Verify host online end-to-end (populates lastEndToEndVerifiedAtMsByUuid & cachedRelayInstances)
            val initialWorkspaces = client.getWorkspaceInfos()
            assertEquals(1, initialWorkspaces.size)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().firstOrNull { it.uuid == hostUuid }?.status,
            )

            // 2. Passive StreamProxyCommand INSTANCE_NOT_REGISTERED (Desktop 1.2s WebChannel reconnect)
            //    must NOT immediately poison cachedRelayInstances to DISCONNECTED or fail concurrent unary RPCs.
            assertFailsWith<AntigravityRpcError.HttpError> {
                client.subscribeEnvelopeStream(
                    method = "JetboxSubscribeToSummaries",
                    instanceUuidOverride = hostUuid,
                    allowCrossHostFailover = false,
                ).collect { }
            }
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().firstOrNull { it.uuid == hostUuid }?.status,
                "Passive stream drop on recently-verified host must not immediately poison cachedRelayInstances",
            )

            // 3. Concurrent unary RPC hitting 1-shot INSTANCE_NOT_REGISTERED still uses its grace retry and succeeds
            stateMutex.withLock {
                proxyMode = "unreg_once"
                proxyUnregisteredOnce = false
            }
            val recoveredWorkspaces = client.getWorkspaceInfos()
            assertEquals(1, recoveredWorkspaces.size)

            // 4. Single transient 504 on explicit probe keeps recently-verified host alive (threshold = 2)
            stateMutex.withLock { proxyMode = "504" }
            val probeAfterSingle504 = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
            assertTrue(
                probeAfterSingle504.isSelectedHostOnline,
                "First transient 504 on a recently-verified host must stay below 2-strike offline threshold",
            )

            // 5. Policy guardrails: 1.5s handoff settle & 2-strike timeout threshold on Direct LAN
            assertEquals(1_500L, ConnectionPowerPolicy.NETWORK_HANDOFF_SETTLE_MS)
            assertEquals(
                2,
                ConnectionPowerPolicy.offlineFailureThreshold(
                    RemoteConnectionChannel.DIRECT_HOST,
                    AntigravityRpcError.HttpError(504, "timeout"),
                ),
            )
            assertEquals(
                1,
                ConnectionPowerPolicy.offlineFailureThreshold(
                    RemoteConnectionChannel.DIRECT_HOST,
                    AntigravityRpcError.HttpError(503, "refused"),
                ),
            )

            client.close()
        }
    }

    @Test
    fun testIdleKnownLiveHostBeyondFreshnessWindowRetainsGraceRetryAndStreamProtection() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-mac-idle-grace-v2"
            val validKey = "AI" + "zaSyIDLEGRACE000000000000000000000000"
            val boqUnregistered =
                """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            val wsJson = """{"workspaces":[{"workspaceUri":"file:///Users/dev/demo-app","displayName":"demo-app"}]}"""
            val wsResp = """["${ByteString.of(*wsJson.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""

            val stateMutex = Mutex()
            var proxyMode = "ok"
            var failedOnce = false
            var proxyCalls = 0

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/StreamProxyCommand") -> {
                        respond(
                            content = boqUnregistered,
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val mode = stateMutex.withLock {
                            proxyCalls += 1
                            if (proxyMode == "unreg_once" && !failedOnce) {
                                failedOnce = true
                                "unreg"
                            } else if (proxyMode == "unreg_once") {
                                "ok"
                            } else {
                                proxyMode
                            }
                        }
                        when (mode) {
                            "unreg" -> respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            "502" -> respond(
                                content = "Bad Gateway",
                                status = HttpStatusCode.BadGateway,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                            else -> respond(
                                content = wsResp,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.transientTunnelRetryDelayMs = 15L
            client.endToEndFreshnessWindowMs = 1L

            // 1. Prime liveness end-to-end, then let the freshness window expire (simulating > 2 min idle on Home)
            assertEquals(1, client.getWorkspaceInfos().size)
            delay(10L)

            // 2. Passive StreamProxyCommand drop after > 2 min idle must NOT poison cachedRelayInstances
            assertFailsWith<AntigravityRpcError.HttpError> {
                client.subscribeEnvelopeStream(
                    method = "JetboxSubscribeToSummaries",
                    instanceUuidOverride = hostUuid,
                    allowCrossHostFailover = false,
                ).collect { }
            }
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().firstOrNull { it.uuid == hostUuid }?.status,
                "Passive stream drop on an idle known-live host must not poison cachedRelayInstances",
            )

            // 3. Heartbeat probe (verifyEndToEnd=false) past freshness window runs liveness probe AND absorbs
            //    a 1-shot WebChannel reconnect blip via grace retry instead of flipping offline.
            stateMutex.withLock {
                proxyMode = "unreg_once"
                failedOnce = false
                proxyCalls = 0
            }
            val heartbeatProbe = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertTrue(
                heartbeatProbe.isSelectedHostOnline,
                "Heartbeat probe past freshness window must grant WebChannel reconnect grace retry to known-live host",
            )
            assertEquals(2, stateMutex.withLock { proxyCalls }, "Expected initial probe + 1 grace retry")

            // 4. Post-idle unary RPC hitting 1-shot INSTANCE_NOT_REGISTERED (even after a prior single 502)
            //    retains known-live grace retry and recovers seamlessly.
            delay(10L)
            stateMutex.withLock {
                proxyMode = "502"
                proxyCalls = 0
            }
            assertFailsWith<AntigravityRpcError.HttpError> {
                client.getWorkspaceInfos()
            }
            stateMutex.withLock {
                proxyMode = "unreg_once"
                failedOnce = false
                proxyCalls = 0
            }
            assertEquals(1, client.getWorkspaceInfos().size)
            assertEquals(2, stateMutex.withLock { proxyCalls }, "Expected single grace retry after transient 502 + idle window")

            client.close()
        }
    }

    @Test
    fun testSoftOfflineProbePreservesLiveCacheAndTwoStepGraceAbsorbsSlowWebChannelReconnect() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-mac-send-grace-v2"
            val validKey = "AI" + "zaSySENDGRACE000000000000000000000000"
            val boqUnregistered =
                """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            val wsJson = """{"workspaces":[{"workspaceUri":"file:///Users/dev/demo-app","displayName":"demo-app"}]}"""
            val wsResp = """["${ByteString.of(*wsJson.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""
            val emptyOkResp = """["${ByteString.of(*"{}".encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""

            val stateMutex = Mutex()
            var listStatusCode = 1 // 1=CONNECTED, 2=DISCONNECTED
            var sendFailCountRemaining = 0
            var sendAttempts = 0

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> {
                        val code = stateMutex.withLock { listStatusCode }
                        respond(
                            content = """[[["$hostUuid",["demo-mac","2.40.0",true],$code,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        val shouldFail = stateMutex.withLock {
                            sendAttempts += 1
                            if (sendFailCountRemaining > 0) {
                                sendFailCountRemaining -= 1
                                true
                            } else {
                                false
                            }
                        }
                        if (shouldFail) {
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = emptyOkResp,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond(
                            content = wsResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.transientTunnelRetryDelayMs = 15L

            // 1. Prime live status end-to-end
            assertEquals(1, client.getWorkspaceInfos().size)
            assertTrue(client.isRelayInstanceKnownLive(hostUuid))

            // 2. Soft-offline probe (preserveLiveCacheOnOffline = true) seeing a transient DISCONNECTED
            //    ListInstances blip must report isSelectedHostOnline=false to the caller WITHOUT poisoning
            //    cachedRelayInstances or erasing known-live status before the 2.5s confirmation recheck.
            stateMutex.withLock { listStatusCode = 2 }
            val softProbe = client.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = false,
                preserveLiveCacheOnOffline = true,
            )
            assertFalse(softProbe.isSelectedHostOnline)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().firstOrNull { it.uuid == hostUuid }?.status,
                "Soft-offline probe must preserve live cachedRelayInstances until confirmation probe commits offline",
            )
            assertTrue(
                client.isRelayInstanceKnownLive(hostUuid),
                "Soft-offline probe must preserve known-live status for concurrent sends and confirmation probe",
            )

            // 3. Concurrent SendUserCascadeMessage hitting 2 consecutive INSTANCE_NOT_REGISTERED errors
            //    (simulating a ~2-3.4s Desktop WebChannel reconnect) must recover on attempt 3 via 2-step grace.
            stateMutex.withLock {
                listStatusCode = 1
                sendFailCountRemaining = 2
                sendAttempts = 0
            }
            client.sendUserCascadeMessage(
                cascadeId = "cas-slow-webchannel-1",
                message = "hello with image",
                instanceUuidOverride = hostUuid,
            )
            assertEquals(
                3,
                stateMutex.withLock { sendAttempts },
                "SendUserCascadeMessage must absorb 2 consecutive INSTANCE_NOT_REGISTERED via 2-step grace retry",
            )
            assertTrue(client.isRelayInstanceKnownLive(hostUuid))

            client.close()
        }
    }

    @Test
    fun testSingleFlightCoalescingAndWeakNetworkMetadataShedding() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-mac-singleflight-shed-v1"
            val validKey = "AI" + "zaSySINGLEFLIGHTSHED0000000000000000"
            val listPayload = """[[["$hostUuid",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]"""
            val wsJson = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc"}]}"""
            val wsResp = """["${ByteString.of(*wsJson.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""
            val userStatusResp = """["${ByteString.of(*"""{"userStatus":{"email":"dev@example.test"}}""".encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""

            val stateMutex = Mutex()
            var listCalls = 0
            var wsCalls = 0
            var userStatusCalls = 0
            var listFailWith504 = false
            var listGate: CompletableDeferred<Unit>? = CompletableDeferred()
            var listEntered = CompletableDeferred<Unit>()
            var wsGate: CompletableDeferred<Unit>? = CompletableDeferred()
            var wsEntered = CompletableDeferred<Unit>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        val (fail504, gate, entered) = stateMutex.withLock {
                            listCalls += 1
                            Triple(listFailWith504, listGate, listEntered)
                        }
                        entered.complete(Unit)
                        gate?.await()
                        if (fail504) {
                            respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                        } else {
                            respond(
                                content = listPayload,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val unique = request.url.parameters["\$unique"].orEmpty()
                        when (unique) {
                            "GetWorkspaceInfos" -> {
                                val (gate, entered) = stateMutex.withLock {
                                    wsCalls += 1
                                    wsGate to wsEntered
                                }
                                entered.complete(Unit)
                                gate?.await()
                                respond(
                                    content = wsResp,
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetUserStatus" -> {
                                stateMutex.withLock { userStatusCalls += 1 }
                                respond(
                                    content = userStatusResp,
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond("", HttpStatusCode.NotFound)
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.transportRetryDelayMs = 0L

            // 1. Concurrent listRelayInstances calls coalesce into 1 network call.
            val firstList = async { client.listRelayInstances() }
            listEntered.await()
            val coalescedLists = List(3) { async { client.listRelayInstances() } }
            delay(30L)
            listGate?.complete(Unit)
            val listResults = (listOf(firstList) + coalescedLists).awaitAll()
            assertTrue(listResults.all { it.size == 1 && it.first().uuid == hostUuid })
            assertEquals(1, stateMutex.withLock { listCalls }, "4 concurrent listRelayInstances calls must coalesce into 1 HTTP request")
            assertTrue(client.coalescedReadHitCount >= 3)

            // 2. Concurrent GetWorkspaceInfos calls coalesce into 1 network call.
            stateMutex.withLock { listGate = null }
            val firstWs = async { client.getWorkspaceInfos() }
            wsEntered.await()
            val coalescedWs = List(2) { async { client.getWorkspaceInfos() } }
            delay(30L)
            wsGate?.complete(Unit)
            val wsResults = (listOf(firstWs) + coalescedWs).awaitAll()
            assertTrue(wsResults.all { it.size == 1 })
            assertEquals(1, stateMutex.withLock { wsCalls }, "3 concurrent GetWorkspaceInfos calls must coalesce into 1 HTTP request")

            // 3. 2 consecutive core 504 failures open weak-network metadata shedding gate.
            stateMutex.withLock {
                listFailWith504 = true
                wsGate = null
            }
            assertFailsWith<AntigravityRpcError.HttpError> { client.listRelayInstances() }
            assertFalse(client.isMetadataSheddingActive(), "Single transient failure must not open shedding gate")
            assertFailsWith<AntigravityRpcError.HttpError> { client.listRelayInstances() }
            assertTrue(client.isMetadataSheddingActive(), "2 consecutive core transport failures must open metadata shedding gate")

            // 4. Non-critical metadata RPC is shed locally (0 HTTP requests sent).
            val shedErr = assertFailsWith<AntigravityRpcError.HttpError> {
                client.callUnaryJson("GetUserStatus")
            }
            assertEquals(503, shedErr.statusCode)
            assertEquals(0, stateMutex.withLock { userStatusCalls }, "Shed metadata RPC must not hit network")
            assertEquals(1, client.shedMetadataRpcCount)

            // 5. Core RPC is NEVER shed, and its 200 success immediately closes the shedding gate.
            stateMutex.withLock { listFailWith504 = false }
            val recoveredWs = client.getWorkspaceInfos()
            assertEquals(1, recoveredWs.size)
            assertFalse(client.isMetadataSheddingActive(), "Core RPC success must close metadata shedding gate immediately")

            // 6. Metadata RPC now succeeds normally over the network.
            val statusJson = client.callUnaryJson("GetUserStatus")
            assertTrue(statusJson.containsKey("userStatus"))
            assertEquals(1, stateMutex.withLock { userStatusCalls })

            client.close()
        }
    }

    @Test
    fun testRetryAfterEwmaAdaptiveTimeoutPreWarmAndReadMicroCache() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Pure policy helpers: Retry-After (delta-seconds + IMF-fixdate) and EWMA adaptive timeouts
            assertEquals(5_000L, ConnectionPowerPolicy.parseRetryAfterDelayMs("5"))
            assertEquals(1_000L, ConnectionPowerPolicy.parseRetryAfterDelayMs("0.2"))
            assertEquals(30_000L, ConnectionPowerPolicy.parseRetryAfterDelayMs("120"))
            assertNull(ConnectionPowerPolicy.parseRetryAfterDelayMs("0"))
            // Tue, 15 Dec 2026 09:20:10 GMT = 1797326410000L; 10s ahead of 1797326400000L
            assertEquals(
                10_000L,
                ConnectionPowerPolicy.parseRetryAfterDelayMs(
                    rawHeaderValue = "Tue, 15 Dec 2026 09:20:10 GMT",
                    nowEpochMs = 1_797_326_400_000L,
                ),
            )
            assertNull(
                ConnectionPowerPolicy.parseRetryAfterDelayMs(
                    rawHeaderValue = "Tue, 15 Dec 2026 09:20:10 GMT",
                    nowEpochMs = 1_797_326_420_000L,
                ),
            )
            assertEquals(12_000L, ConnectionPowerPolicy.adaptiveUnaryTimeoutMs(null))
            assertEquals(8_000L, ConnectionPowerPolicy.adaptiveUnaryTimeoutMs(250.0))
            assertEquals(16_000L, ConnectionPowerPolicy.adaptiveUnaryTimeoutMs(4_000.0))
            assertEquals(20_000L, ConnectionPowerPolicy.adaptiveUnaryTimeoutMs(8_000.0))

            val hostUuid = "demo-mac-im-smooth-v1"
            val validKey = "AI" + "zaSyIMSMOOTHTEST00000000000000000000"
            val listPayload = """[[["$hostUuid",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]"""
            val wsJson = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc"}]}"""
            val wsResp = """["${ByteString.of(*wsJson.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""
            val statusResp = """["${ByteString.of(*"""{"userStatus":{"email":"dev@example.test"}}""".encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""
            val startResp = """["${ByteString.of(*"""{"cascadeId":"cas-new-1"}""".encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""

            val stateMutex = Mutex()
            var listCalls = 0
            var wsCalls = 0
            var statusCalls = 0
            var return429Once = true
            var preWarmGate: CompletableDeferred<Unit>? = null
            var preWarmEntered = CompletableDeferred<Unit>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        val (do429, gate, entered) = stateMutex.withLock {
                            listCalls += 1
                            val f = return429Once
                            if (f) return429Once = false
                            Triple(f, preWarmGate, preWarmEntered)
                        }
                        if (gate != null) {
                            entered.complete(Unit)
                            gate.await()
                        }
                        if (do429) {
                            respond(
                                content = "Too Many Requests",
                                status = HttpStatusCode.TooManyRequests,
                                headers = headersOf("Retry-After", "7"),
                            )
                        } else {
                            respond(
                                content = listPayload,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val unique = request.url.parameters["\$unique"].orEmpty()
                        when (unique) {
                            "GetWorkspaceInfos" -> {
                                stateMutex.withLock { wsCalls += 1 }
                                respond(
                                    content = wsResp,
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetUserStatus" -> {
                                stateMutex.withLock { statusCalls += 1 }
                                respond(
                                    content = statusResp,
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "StartCascade" -> respond(
                                content = startResp,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            else -> respond("", HttpStatusCode.NotFound)
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.transportRetryDelayMs = 0L

            // 2. 429 with Retry-After records server hint & activates metadata shedding, then recovers on retry
            val instances = client.listRelayInstances()
            assertEquals(1, instances.size)
            assertEquals(7_000L, client.lastObservedRetryAfterMs)

            // 3. EWMA RTT drives adaptive timeout, weak-network flag, and fast-recovery flag
            client.recordTestEwmaSampleMs(200L)
            client.recordTestEwmaSampleMs(200L)
            assertEquals(8_000L, client.adaptiveDefaultProxyTimeoutMs())
            assertFalse(client.isWeakNetworkLink())
            assertTrue(client.hasFastHealthyLinkForStreamRecovery())

            repeat(8) { client.recordTestEwmaSampleMs(4_000L) }
            assertTrue(client.isWeakNetworkLink(), "Sustained 4s EWMA RTT must flag weak network to pause background preloads")
            assertTrue(client.adaptiveDefaultProxyTimeoutMs() >= 14_000L)
            assertFalse(client.hasFastHealthyLinkForStreamRecovery())

            // Reset EWMA back to fast healthy state
            repeat(10) { client.recordTestEwmaSampleMs(150L) }
            assertFalse(client.isWeakNetworkLink())

            // 4. Post-reset single-channel Pre-Warm gate serializes secondary reads behind first warming request
            // Prime cachedRelayInstances before resetting so follower goes straight to ProxyCommand Pre-Warm gate
            assertEquals(1, client.getWorkspaceInfos().size)
            client.enablePostResetPreWarm = true
            client.postResetPreWarmWaitCapMs = 2_000L
            client.resetTransportConnectionPool(reason = "foreground_resume", force = true, includeStreaming = true)
            val gate = CompletableDeferred<Unit>()
            stateMutex.withLock {
                preWarmGate = gate
                preWarmEntered = CompletableDeferred()
                wsCalls = 0
            }
            val warmer = async { client.listRelayInstances() }
            stateMutex.withLock { preWarmEntered }.await()
            val follower = async { client.getWorkspaceInfos() }
            delay(50L)
            assertEquals(0, stateMutex.withLock { wsCalls }, "Secondary read must wait for post-reset Pre-Warm leader")
            assertEquals(1, client.preWarmWaitedRequestCount)
            gate.complete(Unit)
            assertEquals(1, warmer.await().size)
            assertEquals(1, follower.await().size)
            assertEquals(1, stateMutex.withLock { wsCalls })
            stateMutex.withLock { preWarmGate = null }
            client.enablePostResetPreWarm = false

            // 5. Short-TTL Read Micro-Cache serves repeated reads, bypasses bounded liveness probes, and invalidates on writes
            client.enableReadMicroCache = true
            stateMutex.withLock { wsCalls = 0; statusCalls = 0 }
            assertEquals(1, client.getWorkspaceInfos().size)
            assertEquals(1, client.getWorkspaceInfos().size)
            assertEquals(1, stateMutex.withLock { wsCalls }, "Repeated GetWorkspaceInfos within TTL must hit micro-cache")
            assertEquals(1, client.readMicroCacheHitCount)

            // Bounded liveness probe (perCallTimeoutMs != null) MUST always hit network
            assertEquals(1, client.getWorkspaceInfos(perCallTimeoutMs = 5_000L).size)
            assertEquals(2, stateMutex.withLock { wsCalls }, "Bounded liveness probe must bypass read micro-cache")

            // GetUserStatus micro-cache
            assertTrue(client.callUnaryJson("GetUserStatus").containsKey("userStatus"))
            assertTrue(client.callUnaryJson("GetUserStatus").containsKey("userStatus"))
            assertEquals(1, stateMutex.withLock { statusCalls }, "Repeated GetUserStatus within TTL must hit micro-cache")

            // Mutating write immediately invalidates read micro-cache for target host
            client.callUnaryJson("StartCascade")
            assertEquals(1, client.getWorkspaceInfos().size)
            assertEquals(3, stateMutex.withLock { wsCalls }, "Mutating write must invalidate read micro-cache")

            client.close()
        }
    }

    @Test
    fun testInitialHandshakeTimeoutNeverResetsUnaryPoolAndConcurrentProxyTimeoutsDebounce() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "11111111-2222-3333-4444-555555555599-v2"
            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                isOnline = true,
            )
            val validKey = "AI" + "zaSyKMPFASTHANDSHAKE0000000000000000"

            // 1. During initial handshake (after ListInstances just proved the unary pool is healthy),
            //    stalling GetWorkspaceInfos + GetAllCascadeTrajectories past the soft sync budget must
            //    defer cleanly WITHOUT triggering proxy_timeout_retry pool resets.
            val handshakeEngine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["devmac-fast-ray","2.40.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        // Stall past handshake soft-sync budget (~1.0s with 2.0s handshakeBudgetMs)
                        delay(2_500L)
                        respond(
                            content = "{}",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                }
            }
            val handshakeClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(handshakeEngine),
            )
            handshakeClient.handshakeBudgetMs = 2_000L
            handshakeClient.transportRetryDelayMs = 0L
            val handshake = handshakeClient.verifyConnection()
            assertEquals(hostUuid, handshake.resolvedInstanceUuid)
            assertEquals(
                0,
                handshakeClient.unaryPoolResetCount,
                "Initial handshake soft-sync timeout must never tear down the warm HTTP/2 unary pool",
            )
            assertEquals(0, handshakeClient.streamingPoolResetCount)
            handshakeClient.close()

            // 2. Outside initial handshake, parallel GetWorkspaceInfos + GetAllCascadeTrajectories
            //    client timeouts coalesce into a single unary pool reset instead of resetting twice.
            val counterMutex = Mutex()
            var wsAttempts = 0
            var trajAttempts = 0
            val concurrentEngine = MockEngine { req ->
                val path = req.url.encodedPath
                val bodyText = runCatching { req.body.toByteArray().decodeToString() }.getOrDefault("")
                when {
                    path.endsWith("/ProxyCommand") && bodyText.contains("GetWorkspaceInfos") -> {
                        val attempt = counterMutex.withLock {
                            wsAttempts += 1
                            wsAttempts
                        }
                        if (attempt == 1) delay(250L)
                        val payloadB64 = ByteString.of(*"""{"workspaceInfos":[]}""".encodeToByteArray()).base64()
                        respond(
                            content = """["$payloadB64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && bodyText.contains("GetAllCascadeTrajectories") -> {
                        val attempt = counterMutex.withLock {
                            trajAttempts += 1
                            trajAttempts
                        }
                        if (attempt == 1) delay(250L)
                        val payloadB64 = ByteString.of(*"""{"trajectorySummaries":{}}""".encodeToByteArray()).base64()
                        respond(
                            content = """["$payloadB64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val concurrentClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(concurrentEngine),
            )
            concurrentClient.transportRetryDelayMs = 0L
            concurrentClient.seedRelayState(
                resolvedInstanceUuid = hostUuid,
                authUser = "0",
                relayApiKey = validKey,
                relayInstances = listOf(
                    RelayInstanceInfo(
                        uuid = hostUuid,
                        name = "devmac-fast-ray",
                        version = "2.40.0",
                        status = RelayInstanceStatus.CONNECTED,
                    )
                ),
            )
            val wsDef = async { concurrentClient.getWorkspaceInfos(perCallTimeoutMs = 80L) }
            val trajDef = async { concurrentClient.getAllCascadeTrajectories(perCallTimeoutMs = 80L) }
            assertEquals(0, wsDef.await().size)
            assertEquals(0, trajDef.await().size)
            assertEquals(2, counterMutex.withLock { wsAttempts })
            assertEquals(2, counterMutex.withLock { trajAttempts })
            assertEquals(
                1,
                concurrentClient.unaryPoolResetCount,
                "Concurrent proxy timeout retries must debounce into 1 unary pool reset instead of resetting twice",
            )
            assertEquals(0, concurrentClient.streamingPoolResetCount)
            concurrentClient.close()
        }
    }

    @Test
    fun testDeadStrikeBurstCoalescingAndVerifiedHealWithoutDeadCooldown() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo01a2b3c-burst-heal-v1"
            val validKey = "AI" + "zaSyKMPBURSTHEAL000000000000000000000"
            val listPayload = """[[["$hostUuid",["demo01a2b3c-dark-ray","2.40.0",true],1,[1740000000,0]]],5]"""
            val wsJson = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc"}]}"""
            val wsResp = """["${ByteString.of(*wsJson.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""

            val engine = MockEngine { request ->
                val url = request.url.toString()
                when {
                    url.contains("ListInstances") -> respond(
                        content = listPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    url.contains("ProxyCommand") -> respond(
                        content = wsResp,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "demo01a2b3c-dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = hostUuid,
                httpClientOverride = HttpClient(engine),
            )
            client.enableReadMicroCache = false
            client.enablePostResetPreWarm = false

            val instances = client.listRelayInstances()
            assertEquals(1, instances.size)
            client.seedRelayState(
                resolvedInstanceUuid = hostUuid,
                authUser = "0",
                relayInstances = instances,
            )

            // 1. Burst of 4 concurrent dead marks within 3s must coalesce to Strike 1 (4s), not Strike 3 (25s)
            repeat(4) {
                client.markRelayInstancesDisconnected(setOf(hostUuid))
            }
            assertEquals(
                1,
                client.deadInstanceStrikeCountForTesting(hostUuid),
                "4 concurrent dead marks within 3s must coalesce to 1 strike (4s)",
            )
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                client.currentCachedRelayInstances().first { it.uuid == hostUuid }.status,
            )

            // 2. Even after the dead-instance cooldown is cleared while cachedRelayInstances still shows
            //    DISCONNECTED (e.g. post-cooldown or timeout downgrade), end-to-end verification heals
            //    cachedRelayInstances back to CONNECTED.
            client.setTargetRelayInstance(hostUuid, "demo01a2b3c-dark-ray")
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                client.currentCachedRelayInstances().first { it.uuid == hostUuid }.status,
            )
            client.markRelayInstanceVerified(hostUuid)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().first { it.uuid == hostUuid }.status,
                "markRelayInstanceVerified must heal locally-downgraded DISCONNECTED cache even after cooldown expires",
            )

            client.close()
        }
    }

    @Test
    fun testInteractiveWriteAndMetadataTimeoutGuardAndPlain504Formatting() = runTest {
        withContext(Dispatchers.Default) {
            assertTrue("ListTriggers" in AntigravityKmpRpcClient.NON_CRITICAL_METADATA_RPC_METHODS)
            assertTrue("GetTriggerOptions" in AntigravityKmpRpcClient.NON_CRITICAL_METADATA_RPC_METHODS)
            assertTrue("HandleCascadeUserInteraction" in AntigravityKmpRpcClient.EXPLICIT_USER_INTERACTIVE_WRITE_METHODS)
            assertTrue("SendUserCascadeMessage" in AntigravityKmpRpcClient.EXPLICIT_USER_INTERACTIVE_WRITE_METHODS)
            assertTrue("StartCascade" in AntigravityKmpRpcClient.EXPLICIT_USER_INTERACTIVE_WRITE_METHODS)
            assertTrue("CancelCascadeInvocation" in AntigravityKmpRpcClient.EXPLICIT_USER_INTERACTIVE_WRITE_METHODS)
            assertTrue(AntigravityKmpRpcClient.INTERACTIVE_WRITE_MIN_TIMEOUT_MS >= 20_000L)

            val rpc504 = AntigravityRpcError.HttpError(504, "ProxyCommand/GetCascadeTrajectorySteps timed out")
            val formattedRpc = ProtocolCompatibilityEngine.formatUserFacingRpcError(rpc504)
            assertFalse(formattedRpc.contains("ProxyCommand/"), "Must not leak internal RPC path: $formattedRpc")
            assertFalse(formattedRpc.contains("HTTP 504:"), "Must not leak raw HTTP 504 code: $formattedRpc")
            assertEquals("Request timed out (504). Tap Retry to try again.", formattedRpc)
            assertEquals(
                formattedRpc,
                ProtocolCompatibilityEngine.formatUserFacingRpcError(AntigravityRpcError.HttpError(500, formattedRpc)),
                "Already formatted timeout message must not double-wrap",
            )

            val send504 = AntigravityRpcError.HttpError(504, "ProxyCommand/SendUserCascadeMessage timed out")
            val formattedSend = ProtocolCompatibilityEngine.formatUserFacingSendError(send504)
            assertFalse(formattedSend.contains("ProxyCommand/"), "Must not leak internal RPC path: $formattedSend")
            assertEquals(
                "Request timed out (504). Check whether it arrived before retrying.",
                formattedSend,
            )

            val hostUuid = "demo-uuid-504-guard-001"
            val validKey = "AI" + "zaSyKMP504GUARD0000000000000000000000"
            val listPayload = """[[["$hostUuid",["demo01a2b3c-dark-ray","2.40.0",true],1,[1740000000,0]]],5]"""
            val mockEngine = MockEngine { request ->
                val urlStr = request.url.toString()
                when {
                    urlStr.contains("ListInstances") -> {
                        respond(
                            content = listPayload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    urlStr.contains("ProxyCommand") -> {
                        respond(
                            content = "ProxyCommand timed out",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }
            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "demo01a2b3c-dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test-sapisid-value; SID=test-sid-value",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(mockEngine),
            )
            client.transportRetryDelayMs = 0L
            client.enableReadMicroCache = false
            client.enablePostResetPreWarm = false

            val instances = client.listRelayInstances()
            client.seedRelayState(
                resolvedInstanceUuid = hostUuid,
                authUser = "0",
                relayInstances = instances,
            )
            client.markRelayInstanceVerified(hostUuid)
            assertTrue(client.isRelayInstanceKnownLive(hostUuid))

            // 1. Repeated 504 timeouts on HandleCascadeUserInteraction and ListTriggers must NOT mark
            //    the verified Desktop host dead or reset the unary HTTP/2 pool.
            val beforeResets = client.unaryPoolResetCount
            repeat(3) {
                runCatching {
                    client.callUnaryJson(
                        method = "HandleCascadeUserInteraction",
                        body = kotlinx.serialization.json.JsonObject(emptyMap()),
                        instanceUuidOverride = hostUuid,
                    )
                }
                runCatching {
                    client.callUnaryJson(
                        method = "ListTriggers",
                        body = kotlinx.serialization.json.JsonObject(emptyMap()),
                        instanceUuidOverride = hostUuid,
                    )
                }
            }
            assertTrue(
                client.isRelayInstanceKnownLive(hostUuid),
                "HandleCascadeUserInteraction and ListTriggers 504 timeouts must not clear verified liveness",
            )
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().first { it.uuid == hostUuid }.status,
                "HandleCascadeUserInteraction and ListTriggers 504 timeouts must not downgrade host to DISCONNECTED",
            )
            assertEquals(
                beforeResets,
                client.unaryPoolResetCount,
                "HandleCascadeUserInteraction and ListTriggers 504 timeouts must not trigger unary pool resets",
            )

            client.close()
        }
    }
}
