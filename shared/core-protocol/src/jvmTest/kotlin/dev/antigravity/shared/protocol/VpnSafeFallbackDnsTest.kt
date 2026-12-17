package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okio.ByteString
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VpnSafeFallbackDnsTest {

    @Test
    fun ordersIpv4BeforeIpv6AndAlwaysPrefersFreshSystemDns() {
        val ipv6 = InetAddress.getByName("2001:db8::1")
        val ipv4First = InetAddress.getByName("203.0.113.10")
        val ipv4Second = InetAddress.getByName("203.0.113.20")
        var currentAnswers: List<InetAddress> = listOf(ipv6, ipv4First)
        var delegateCalls = 0
        var nowMs = 1_000L

        val dns = VpnSafeFallbackDns(
            delegate = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    delegateCalls += 1
                    return currentAnswers
                }
            },
            clockMs = { nowMs },
        )

        val first = dns.lookup("relay.example.test")
        assertEquals(listOf(ipv4First, ipv6), first, "IPv4 addresses must be ordered ahead of IPv6")
        assertEquals(1, delegateCalls)

        // When VPN switches exit nodes and system DNS returns a new IP, fresh system answer must win immediately.
        currentAnswers = listOf(ipv4Second)
        nowMs += 5_000L
        val second = dns.lookup("relay.example.test")
        assertEquals(listOf(ipv4Second), second, "Fresh system DNS answer must always override cached fallback")
        assertEquals(2, delegateCalls)

        // IPv6-only hostnames remain intact.
        currentAnswers = listOf(ipv6)
        val ipv6Only = dns.lookup("ipv6-only.example.test")
        assertEquals(listOf(ipv6), ipv6Only)
    }

    @Test
    fun fallsBackToRecentNonFakeIpOnTransientDnsFailureUntilTtlOrPoolClear() {
        val realIp = InetAddress.getByName("203.0.113.55")
        var shouldFail = false
        var nowMs = 10_000L

        val dns = VpnSafeFallbackDns(
            delegate = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    if (shouldFail) throw UnknownHostException("Transient VPN DNS drop for $hostname")
                    return listOf(realIp)
                }
            },
            fallbackTtlMs = 60_000L,
            clockMs = { nowMs },
        )

        assertEquals(listOf(realIp), dns.lookup("relay.example.test"))
        assertEquals(1, dns.cachedHostCount())

        // Transient DNS drop within 60s TTL serves stale fallback.
        shouldFail = true
        nowMs += 30_000L
        assertEquals(listOf(realIp), dns.lookup("relay.example.test"))

        // Pool reset / VPN switch clears fallback cache immediately.
        dns.clearCache()
        assertEquals(0, dns.cachedHostCount())
        assertFailsWith<UnknownHostException> {
            dns.lookup("relay.example.test")
        }

        // Re-populate and verify TTL expiration purges stale answer.
        shouldFail = false
        assertEquals(listOf(realIp), dns.lookup("relay.example.test"))
        shouldFail = true
        nowMs += 60_001L
        assertFailsWith<UnknownHostException> {
            dns.lookup("relay.example.test")
        }
        assertEquals(0, dns.cachedHostCount())
    }

    @Test
    fun neverCachesFakeIpAddressesAndEvictsPreVpnRealIpWhenFakeIpAppears() {
        val realIp = InetAddress.getByName("203.0.113.77")
        val fakeIp18 = InetAddress.getByName("198.18.0.42")
        val fakeIp19 = InetAddress.getByName("198.19.255.1")
        val nonFake198 = InetAddress.getByName("198.20.0.1")

        assertTrue(VpnSafeFallbackDns.isFakeIpAddress(fakeIp18))
        assertTrue(VpnSafeFallbackDns.isFakeIpAddress(fakeIp19))
        assertFalse(VpnSafeFallbackDns.isFakeIpAddress(realIp))
        assertFalse(VpnSafeFallbackDns.isFakeIpAddress(nonFake198))

        var answers: List<InetAddress>? = listOf(realIp)
        val dns = VpnSafeFallbackDns(
            delegate = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    answers ?: throw UnknownHostException("DNS failed for $hostname")
            },
        )

        // 1. Pre-VPN real IP gets cached.
        assertEquals(listOf(realIp), dns.lookup("relay.example.test"))
        assertEquals(1, dns.cachedHostCount())

        // 2. VPN turns on with FakeIP: lookup returns FakeIP and MUST evict the pre-VPN real IP.
        answers = listOf(fakeIp18)
        assertEquals(listOf(fakeIp18), dns.lookup("relay.example.test"))
        assertEquals(0, dns.cachedHostCount())

        // 3. Subsequent DNS error while VPN FakeIP is active MUST throw rather than replaying stale IP.
        answers = null
        assertFailsWith<UnknownHostException> {
            dns.lookup("relay.example.test")
        }
    }

    @Test
    fun preConnectClassifierAndStratifiedWriteRetryPreventDuplicateConversations() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Pre-Connect vs Post-Send classifier unit contract
            assertTrue(isPreConnectTransportError(UnknownHostException("dns blip")))
            assertTrue(isPreConnectTransportError(ConnectException("refused")))
            assertTrue(isPreConnectTransportError(NoRouteToHostException("no route")))
            assertTrue(isPreConnectTransportError(RuntimeException("wrapped", ConnectException("refused"))))
            assertFalse(isPreConnectTransportError(SocketTimeoutException("read timed out")))
            assertFalse(isPreConnectTransportError(EOFException("eof after write")))
            assertFalse(isPreConnectTransportError(IOException("connection reset by peer")))
            assertFalse(isPreConnectTransportError(AntigravityRpcError.HttpError(504, "Gateway Timeout")))

            val hostUuid = "demo-mac-preconnect-write-v1"
            val validKey = "AI" + "zaSyPRECONNECTWRITE00000000000000000"
            val listPayload = """[[["$hostUuid",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]"""
            val wsResp = """["${ByteString.of(*"""{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}""".encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""
            val startResp = """["${ByteString.of(*"""{"cascadeId":"cas-preconnect-ok"}""".encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""

            val lock = Mutex()
            val startErrors = ArrayDeque<Throwable>()
            var startCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = listPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val unique = request.url.parameters["\$unique"].orEmpty()
                        when (unique) {
                            "GetWorkspaceInfos" -> respond(
                                content = wsResp,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            "StartCascade" -> {
                                val injected = lock.withLock {
                                    startCalls += 1
                                    startErrors.removeFirstOrNull()
                                }
                                if (injected != null) throw injected
                                respond(
                                    content = startResp,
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

            // Prime cached instances
            assertEquals(1, client.getWorkspaceInfos().size)

            // 2. Pre-Connect UnknownHostException on StartCascade safely retries once (0 bytes reached server)
            lock.withLock {
                startCalls = 0
                startErrors += UnknownHostException("VPN DNS switching")
            }
            val started1 = client.callUnaryJson("StartCascade")
            assertEquals("cas-preconnect-ok", started1["cascadeId"]?.toString()?.trim('"'))
            assertEquals(2, lock.withLock { startCalls })
            assertEquals(1, client.unaryPoolResetCount)

            // 3. Pre-Connect ConnectException on StartCascade safely retries once, while the 60s
            //    per-pool automatic reset cap suppresses a second immediate pool reset.
            lock.withLock {
                startCalls = 0
                startErrors += ConnectException("VPN tunnel restarting")
            }
            val started2 = client.callUnaryJson("StartCascade")
            assertEquals("cas-preconnect-ok", started2["cascadeId"]?.toString()?.trim('"'))
            assertEquals(2, lock.withLock { startCalls })
            assertEquals(1, client.unaryPoolResetCount, "60s per-pool auto reset cap must suppress rapid second pool reset")
            assertTrue(client.suppressedPoolResetCount >= 1)

            // 4. Post-Send IOException / SocketTimeoutException on StartCascade MUST NEVER retry
            lock.withLock {
                startCalls = 0
                startErrors += IOException("connection reset after request sent")
            }
            assertFailsWith<IOException> {
                client.callUnaryJson("StartCascade")
            }
            assertEquals(1, lock.withLock { startCalls }, "Post-send IOException must never auto-retry StartCascade")
            assertEquals(1, client.unaryPoolResetCount)

            // A handoff can span both initial attempts.
            lock.withLock {
                startCalls = 0
                startErrors += ConnectException("route changing")
                startErrors += ConnectException("route still changing")
            }
            val recovered = client.callUnaryJson("StartCascade")
            assertEquals("cas-preconnect-ok", recovered["cascadeId"]?.toString()?.trim('"'))
            assertEquals(3, lock.withLock { startCalls })

            lock.withLock {
                startCalls = 0
                startErrors += ConnectException("route changing")
                startErrors += SocketTimeoutException("delivery unknown")
            }
            assertFailsWith<SocketTimeoutException> { client.callUnaryJson("StartCascade") }
            assertEquals(2, lock.withLock { startCalls })

            lock.withLock {
                startCalls = 0
                repeat(3) { startErrors += ConnectException("offline") }
            }
            assertFailsWith<ConnectException> { client.callUnaryJson("StartCascade") }
            assertEquals(3, lock.withLock { startCalls })

            client.close()
        }
    }
}
