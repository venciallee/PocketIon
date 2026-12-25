package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/** How the fake relay answers one request. The body arrives in [chunks] pieces, [chunkGapMs] apart. */
internal data class RelayAnswer(
    val firstByteMs: Long,
    val chunks: Int = 1,
    val chunkGapMs: Long = 0L,
    val status: HttpStatusCode = HttpStatusCode.OK,
    /** Send this many chunks, then go silent without closing the connection. */
    val stallAfterChunks: Int? = null,
    /** Time between the headers and the first piece of the body. */
    val bodyDelayMs: Long = 0L,
)

internal data class RelayArrival(val method: String, val atMs: Long)

/**
 * A relay and one desktop behind it, on virtual test time, so a test can describe a slow link and
 * then check when each request really reached the wire.
 */
internal class WeakRelayFixture(
    private val testScope: TestScope,
    private val answer: (method: String, sequence: Int) -> RelayAnswer,
) {
    private data class Wire(
        val arrivals: List<RelayArrival> = emptyList(),
        val active: Int = 0,
    )

    private val wire = MutableStateFlow(Wire())
    private val dispatcher = StandardTestDispatcher(testScope.testScheduler)
    private val jspb = headersOf(HttpHeaders.ContentType, "application/json+protobuf")

    val arrivals: List<RelayArrival> get() = wire.value.arrivals
    val activeOnWire: Int get() = wire.value.active
    fun arrivalsOf(method: String): List<RelayArrival> = arrivals.filter { it.method == method }

    private val engine = MockEngine(
        MockEngineConfig().apply {
            this.dispatcher = this@WeakRelayFixture.dispatcher
            addHandler { request ->
                if (!request.url.encodedPath.endsWith("/ProxyCommand")) {
                    return@addHandler respond(INSTANCES, HttpStatusCode.OK, jspb)
                }
                val command = Json.parseToJsonElement(
                    (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString(),
                ) as JsonArray
                val method = (command[1] as JsonPrimitive).content.substringAfterLast('/')
                val sequence = arrivalsOf(method).size
                wire.update { it.copy(arrivals = it.arrivals + RelayArrival(method, nowMs), active = it.active + 1) }
                val plan = answer(method, sequence)
                val body = ByteChannel(autoFlush = true)
                try {
                    delay(plan.firstByteMs)
                } catch (e: Throwable) {
                    wire.update { it.copy(active = it.active - 1) }
                    throw e
                }
                testScope.backgroundScope.launch(this@WeakRelayFixture.dispatcher) { sendBody(body, payloadFor(method), plan) }
                respond(body, plan.status, jspb)
            }
        },
    )

    private val nowMs: Long get() = testScope.testScheduler.currentTime
    private fun wallClockMs(): Long = EPOCH_MS + nowMs

    val scheduler = UnifiedTaskNetworkScheduler(clockMs = ::wallClockMs)

    val client = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = HOST_ID,
            hostname = "demo-mac",
            version = "2.38.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$HOST_ID",
            isOnline = true,
        ),
        csrfToken = "",
        sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
        resolvedInstanceUuid = HOST_ID,
        relayApiKey = "AI" + "zaSyTESTKEY0000000000000000000000000",
        httpClientOverride = HttpClient(engine),
    ).also {
        it.readRequestCoordinator.shutdownNow()
        it.transportRetryDelayMs = 0L
        it.clockMsProvider = ::wallClockMs
        it.monotonicClockMs = { nowMs }
        it.taskScheduler = scheduler
        it.relayNetworkTrace = RelayNetworkTrace().apply { isSegmentProbeEnabled = true }
        it.relaySegmentProbeScopeOverride = testScope.backgroundScope
    }

    suspend fun fetchList(): FederatedWorkspaceSyncResult = client.fetchFederatedWorkspacesAndSummaries(
        skipRelayListRefresh = false,
        targetInstanceUuid = HOST_ID,
        includeCloud = false,
        includeJetboxSnapshot = false,
        awaitLocalProjectIndex = false,
    )

    private suspend fun sendBody(channel: ByteChannel, payload: String, plan: RelayAnswer) {
        val bytes = """["${payload.encodeToByteArray().encodeBase64()}",[]]""".encodeToByteArray()
        val size = (bytes.size + plan.chunks - 1) / plan.chunks
        try {
            delay(plan.bodyDelayMs)
            for (index in 0 until plan.chunks) {
                if (index == plan.stallAfterChunks) return
                if (index > 0) delay(plan.chunkGapMs)
                val from = (index * size).coerceAtMost(bytes.size)
                channel.writeFully(bytes, from, (from + size).coerceAtMost(bytes.size))
                channel.flush()
            }
            channel.flushAndClose()
        } finally {
            wire.update { it.copy(active = it.active - 1) }
        }
    }

    private fun payloadFor(method: String): String = when (method) {
        "GetAllCascadeTrajectories" ->
            """{"trajectorySummaries":{"$CHAT_ID":{"summary":"Demo","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE"}}}"""
        "GetWorkspaceInfos" -> """{"workspaceInfos":[{"workspaceUri":"file:///demo/project"}]}"""
        else -> "{}"
    }

    companion object {
        const val HOST_ID = "demo-mac-weak"
        const val CHAT_ID = "demo-chat-1"
        const val LIST = "GetAllCascadeTrajectories"
        const val STATUS = "GetWorkspaceInfos"
        private const val EPOCH_MS = 1_740_000_000_000L
        private const val INSTANCES =
            """[[["$HOST_ID",["demo-mac","2.38.0",true],1,[1740000000,0]]],5]"""
    }
}
