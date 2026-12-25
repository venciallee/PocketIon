package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.encodeUtf8
import kotlin.test.Test
import kotlin.test.assertTrue

internal object ZombieRelayFixture {
    const val HOST_UUID: String = "demo-mac-zombie-v1"
    private val relayKey: String = "AI" + "zaSyZOMBIERELAY00000000000000000000000"

    fun proxied(json: String): String =
        """["${json.encodeUtf8().base64()}",[["content-type","application/json"]]]"""

    fun defaultReply(call: BlackholeRelayServer.RpcCall): BlackholeRelayServer.Reply = when (call.rpcMethod) {
        "ListInstances" -> BlackholeRelayServer.Reply(
            body = """[[["$HOST_UUID",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]""",
        )
        "GetWorkspaceInfos" -> BlackholeRelayServer.Reply(
            body = proxied("""{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}"""),
        )
        "GetCascadeTrajectorySteps" -> BlackholeRelayServer.Reply(body = proxied("""{"steps":[]}"""))
        else -> BlackholeRelayServer.Reply(body = proxied("{}"))
    }

    fun client(server: BlackholeRelayServer): AntigravityKmpRpcClient = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = HOST_UUID,
            hostname = "demo-mac",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://127.0.0.1:${server.port}/r/$HOST_UUID",
            isOnline = true,
        ),
        sessionCookie = "SAPISID=test_sap; SID=test_sid",
        authUser = "0",
        resolvedInstanceUuid = HOST_UUID,
        relayApiKey = relayKey,
        tlsConfig = TlsEngineConfig(allowLocalSelfSignedTofu = true),
    )
}

/**
 * Measures how long real user actions keep failing after the shared HTTP/2 connection silently dies.
 * Uses production timeouts, so it takes about a minute and only runs with `POCKETION_NETBENCH=1`.
 */
class ZombieConnectionBenchmark {
    private data class Outcome(val label: String, val failures: Int, val recoveredMs: Long?, val trail: List<String>)

    @Test
    fun `time to recover after the connection silently dies`() {
        if (System.getenv("POCKETION_NETBENCH") != "1") return
        val outcomes = runBlocking(Dispatchers.IO) {
            listOf(
                async { measure("send", "SendUserCascadeMessage", busy = false) },
                async { measure("send+busy", "SendUserCascadeMessage", busy = true) },
                async { measure("approve", "HandleCascadeUserInteraction", busy = false) },
                async { measure("approve+busy", "HandleCascadeUserInteraction", busy = true) },
                async { measure("history", "GetCascadeTrajectorySteps", busy = false, perCallTimeoutMs = 6_000L) },
                async { measure("history+busy", "GetCascadeTrajectorySteps", busy = true, perCallTimeoutMs = 6_000L) },
                async { measure("probe", "GetWorkspaceInfos", busy = false, perCallTimeoutMs = 2_500L) },
                async { measure("probe+busy", "GetWorkspaceInfos", busy = true, perCallTimeoutMs = 2_500L) },
            ).awaitAll()
        }
        for (o in outcomes) {
            println("NETBENCH ${o.label.padEnd(14)} failures=${o.failures} recoveredMs=${o.recoveredMs} trail=${o.trail}")
        }
        assertTrue(outcomes.isNotEmpty())
    }

    private suspend fun measure(
        label: String,
        method: String,
        busy: Boolean,
        perCallTimeoutMs: Long? = null,
    ): Outcome = coroutineScope {
        BlackholeRelayServer(respond = ZombieRelayFixture::defaultReply).use { server ->
            val client = ZombieRelayFixture.client(server)
            client.getWorkspaceInfos()
            client.callUnaryJson(method)
            server.blackholeOpenConnections()
            val background = if (busy) {
                launch {
                    // Another screen's read that is already waiting on the dead connection.
                    while (true) {
                        runCatching { client.callUnaryJson("GetAllCascadeTrajectories", perCallTimeoutMs = 45_000L) }
                        delay(250L)
                    }
                }
            } else {
                null
            }
            delay(200L)
            val startedAt = System.currentTimeMillis()
            val trail = mutableListOf<String>()
            var recoveredMs: Long? = null
            while (System.currentTimeMillis() - startedAt < MAX_MEASURE_MS) {
                val attemptAt = System.currentTimeMillis()
                val result = runCatching { client.callUnaryJson(method, perCallTimeoutMs = perCallTimeoutMs) }
                val tookMs = System.currentTimeMillis() - attemptAt
                if (result.isSuccess) {
                    recoveredMs = System.currentTimeMillis() - startedAt
                    trail += "ok:${tookMs}ms"
                    break
                }
                trail += "${result.exceptionOrNull()?.let { it::class.simpleName }}:${tookMs}ms"
                delay(500L)
            }
            background?.cancel()
            Outcome(label, trail.count { !it.startsWith("ok") }, recoveredMs, trail)
        }
    }

    private companion object {
        const val MAX_MEASURE_MS: Long = 100_000L
    }
}
