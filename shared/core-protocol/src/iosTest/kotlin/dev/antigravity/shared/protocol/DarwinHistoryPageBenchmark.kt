@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.request.head
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import platform.posix.getenv
import kotlin.test.Test

/**
 * The same scroll-up as `HistoryPageBenchmark`, on the NSURLSession engine the iPhone app uses. It needs
 * `ExternalChatRelay` running on the Mac, so it does nothing unless `POCKETION_NETBENCH_PORT` is set.
 */
class DarwinHistoryPageBenchmark {
    @Test
    fun scrollUpOverNsUrlSession() {
        val port = env("POCKETION_NETBENCH_PORT") ?: return
        val scenario = env("POCKETION_NETBENCH_SCENARIO") ?: "dead"
        val isAfter = env("POCKETION_NETBENCH_AFTER") == "1"
        val maxMs = env("POCKETION_NETBENCH_MAX_MS")?.toLong() ?: 60_000L
        runBlocking(Dispatchers.Default) {
            val client = client(port).apply { enablePathGuard = isAfter }
            val live = CompletableDeferred<Unit>()
            val liveJob = launch {
                while (scenario == "dead") {
                    runCatching { client.streamAgentStateUpdates("demo-chat").collect { live.complete(Unit) } }
                    delay(1_000L)
                }
            }
            if (scenario == "dead") {
                withTimeout(15_000L) { live.await() }
                HistoryPageProbe.scrollUp(client, before = 340)
                breakOpenConnections(port)
                delay(env("POCKETION_NETBENCH_IDLE_MS")?.toLong() ?: 200L)
            } else {
                client.getWorkspaceInfos()
            }
            val result = HistoryPageProbe.untilLoaded(client, before = 300, maxMs, if (isAfter) 25_000L else 0L)
            liveJob.cancelAndJoin()
            println("NETBENCH ios $scenario after=$isAfter $result")
        }
    }

    private suspend fun breakOpenConnections(port: String) {
        val control = createManagedPlatformHttpClient("127.0.0.1", TlsEngineConfig(allowLocalSelfSignedTofu = true)).client
        control.head("https://127.0.0.1:$port/__blackhole")
        control.close()
    }

    private fun env(name: String): String? = getenv(name)?.toKString()?.takeIf { it.isNotEmpty() }

    private fun client(port: String) = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = HOST_UUID,
            hostname = "demo-mac",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://127.0.0.1:$port/r/$HOST_UUID",
            isOnline = true,
        ),
        sessionCookie = "SAPISID=test_sap; SID=test_sid",
        authUser = "0",
        resolvedInstanceUuid = HOST_UUID,
        relayApiKey = "test-relay-key",
        tlsConfig = TlsEngineConfig(allowLocalSelfSignedTofu = true),
    )

    private companion object {
        const val HOST_UUID = "demo-mac-zombie-v1"
    }
}
