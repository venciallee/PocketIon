package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.close
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The phone's own network trouble, or an outdated host list, must not decide whether a Desktop host is offline. */
class PhonePathHostStatusTest {
    private val hostId = "demo-mac-path-v1"
    private val otherHostId = "demo-mac-other-v1"

    private inner class Relay {
        private val lock = Mutex()
        private val askedHosts = mutableListOf<String>()

        @kotlin.concurrent.Volatile
        var isHostListedOnline = true

        @kotlin.concurrent.Volatile
        var isRelayAnswering = true

        @kotlin.concurrent.Volatile
        var isOtherHostAnswering = false

        var pings = 0
            private set

        private val engine = MockEngine { request ->
            val path = request.url.encodedPath
            if (path.endsWith("/generate_204")) lock.withLock { pings += 1 }
            when {
                "GetUserSettings" in request.url.toString() -> respond(slowBody(), HttpStatusCode.OK)
                path.endsWith("/ListInstances") -> respond(
                    content = """[[${instance(hostId, isHostListedOnline)},${instance(otherHostId, true)}],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/generate_204") ->
                    if (isRelayAnswering) respond("", HttpStatusCode.NoContent) else awaitCancellation()
                path.endsWith("/StreamProxyCommand") -> {
                    val body = (request.body as ByteArrayContent).bytes().decodeToString()
                    val target = ((Json.parseToJsonElement(body) as JsonArray)[0] as JsonPrimitive).content
                    lock.withLock { askedHosts += target }
                    respond(
                        content = """[["${frame()}",[["content-type","application/connect+json"]]]]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                // An answer with an error still proves that this host is there.
                isOtherHostAnswering && otherHostId in request.body.toByteArray().decodeToString() ->
                    respond("", HttpStatusCode.NotImplemented)
                // The Desktop tunnel never answers.
                else -> awaitCancellation()
            }
        }

        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = hostId,
                hostname = "Demo-Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostId",
                isOnline = true,
            ),
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            authUser = "0",
            resolvedInstanceUuid = hostId,
            relayApiKey = "AI" + "zaSyPATHSTATUS00000000000000000000000",
            httpClientOverride = HttpClient(engine),
        )

        /** Keeps sending for longer than a quiet connection may go unchecked. */
        private fun slowBody(): ByteChannel = ByteChannel(autoFlush = true).also { channel ->
            CoroutineScope(Dispatchers.Default).launch {
                // The reader may go away first.
                runCatching {
                    repeat(16) {
                        channel.writeFully(ByteArray(64) { ' '.code.toByte() })
                        delay(250L)
                    }
                    channel.close(null)
                }
            }
        }

        suspend fun askedHosts(): List<String> = lock.withLock { askedHosts.toList() }

        suspend fun isHostOnlineAfterProbes(count: Int): Boolean {
            repeat(count) {
                client.probeHostReachability(allowCrossHostFallback = false, totalBudgetMs = PROBE_BUDGET_MS)
            }
            return client.currentCachedRelayInstances().single { it.uuid == hostId }.status.isReachable
        }

        private fun instance(id: String, isOnline: Boolean) =
            """["$id",["Demo-Mac","2.42.0",true],${if (isOnline) 1 else 2},[1740000000,0]]"""

        private fun frame(): String {
            val steps = (0 until PAGE_STEPS).joinToString(",") { """{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE"}""" }
            val indices = (0 until PAGE_STEPS).joinToString(",")
            val update = """{"update":{"conversationId":"$CASCADE_ID","mainTrajectoryUpdate":""" +
                """{"stepsUpdate":{"indices":[$indices],"totalLength":$PAGE_STEPS,"steps":[$steps]}}}}"""
            return ConnectEnvelope.encode(update.encodeToByteArray()).toByteString().base64()
        }
    }

    private suspend fun Relay.loadPage(priority: ReadRequestPriority) = client.fetchBoundedHistoryPage(
        cascadeId = CASCADE_ID,
        startIndex = 0,
        endIndexExclusive = PAGE_STEPS,
        knownStepCount = PAGE_STEPS,
        instanceUuidOverride = hostId,
        perCallTimeoutMs = 3_000L,
        priority = priority,
    )

    @Test
    fun `a page the user waits for asks its own host although the list says offline`() = runTest {
        withContext(Dispatchers.Default) {
            val relay = Relay().apply { isHostListedOnline = false }
            relay.client.resolveCloudRelayInstance()

            assertEquals(PAGE_STEPS, relay.loadPage(ReadRequestPriority.P0_INTERACTIVE).size)
            assertEquals(listOf(hostId), relay.askedHosts(), "never another host")
        }
    }

    @Test
    fun `background pages still respect the offline status`() = runTest {
        withContext(Dispatchers.Default) {
            val relay = Relay().apply { isHostListedOnline = false }
            relay.client.resolveCloudRelayInstance()

            assertFailsWith<AntigravityRpcError.HttpError> { relay.loadPage(ReadRequestPriority.P3_PRELOAD) }
            assertTrue(relay.askedHosts().isEmpty())
        }
    }

    @Test
    fun `probes without any answer from the relay do not mark the host offline`() = runTest {
        withContext(Dispatchers.Default) {
            val relay = Relay().apply { isRelayAnswering = false }
            relay.client.enablePathGuard = true
            relay.client.resolveCloudRelayInstance()

            assertTrue(relay.isHostOnlineAfterProbes(AntigravityKmpRpcClient.TRANSIENT_PROBE_OFFLINE_THRESHOLD + 1))
        }
    }

    @Test
    fun `a host that stays silent while the relay answers is marked offline`() = runTest {
        withContext(Dispatchers.Default) {
            // When every host is silent, the check reports a timeout and marks none of them.
            val relay = Relay().apply { isOtherHostAnswering = true }
            relay.client.enablePathGuard = true
            relay.client.resolveCloudRelayInstance()

            assertFalse(relay.isHostOnlineAfterProbes(AntigravityKmpRpcClient.TRANSIENT_PROBE_OFFLINE_THRESHOLD + 1))
        }
    }

    @Test
    fun `a long download proves that the connection is alive`() = runTest {
        withContext(Dispatchers.Default) {
            val relay = Relay()
            relay.client.enablePathGuard = true
            relay.client.resolveCloudRelayInstance()
            val download = launch { runCatching { relay.client.callUnaryJson("GetUserSettings", JsonObject(emptyMap())) } }
            delay(3_000L)

            val write = launch { runCatching { relay.client.callUnaryJson("SetUserSettings", JsonObject(emptyMap())) } }
            delay(300L)
            assertEquals(0, relay.pings)

            write.cancelAndJoin()
            download.cancelAndJoin()
        }
    }

    @Test
    fun `an unanswered action is not reported as certainly not sent`() {
        fun textFor(body: String) =
            ProtocolCompatibilityEngine.formatUserFacingRpcError(AntigravityRpcError.HttpError(504, body))
        val silent = "(${AntigravityRpcError.PHONE_PATH_SILENT_MARKER})"

        assertTrue("Check whether" in textFor("ProxyCommand/HandleCascadeUserInteraction timed out $silent"))
        assertFalse("Check whether" in textFor("ProxyCommand/GetCascadeTrajectorySteps timed out $silent"))
        assertFalse(
            "Check whether" in textFor(AntigravityRpcError.NOT_SENT_PREFIX + AntigravityRpcError.PHONE_PATH_SILENT_MARKER),
        )
    }

    @Test
    fun `an offline or circuit-open host does not recover from stale list when e2e probe times out`() = runTest {
        withContext(Dispatchers.Default) {
            val arbiter = SmartHeartbeatCoordinator()
            val relay = Relay().apply { isOtherHostAnswering = true }
            relay.client.heartbeatArbiter = arbiter
            relay.client.enablePathGuard = true
            relay.client.resolveCloudRelayInstance()

            // Simulate host marked offline / circuit-open in the arbiter while cachedRelayInstances still lists CONNECTED.
            arbiter.markTargetOffline(hostId)
            arbiter.recordTargetFailure(
                hostId = hostId,
                isStrongAnomaly = true,
                isConfirmedUnregistered = true,
                isConfirmedTunnelFailure = true,
            )
            assertTrue(arbiter.isHostOfflineOrCircuitOpen(hostId))
            assertTrue(arbiter.shouldBypassFreshEvidenceReuse(hostId))

            val probe = relay.client.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = true,
                totalBudgetMs = PROBE_BUDGET_MS,
                requireVerifiedRecovery = true,
            )
            assertFalse(probe.isSelectedHostOnline, "Stale ListInstances CONNECTED must not recover an offline/circuit-open host when E2E probe times out")
            assertFalse(probe.targetVerified)
        }
    }

    private companion object {
        const val CASCADE_ID = "demo-path-chat"
        const val PAGE_STEPS = 4

        /** Long enough for one stall check (40% of the attempt) and its answer. */
        const val PROBE_BUDGET_MS = 1_500L
    }
}
