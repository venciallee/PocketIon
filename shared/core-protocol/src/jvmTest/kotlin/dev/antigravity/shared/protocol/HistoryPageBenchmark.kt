package dev.antigravity.shared.protocol

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test

/**
 * Scrolls up in a chat over the streams the app really uses. Runs only with `POCKETION_NETBENCH=1`, because it
 * uses production timeouts; set it to one case name, such as `slow-after`, to run just that. "before" is the same build with the path guard and the longer transfers turned off.
 */
class HistoryPageBenchmark {
    @Test
    fun `dead connection before`() = bench("dead-before") { deadConnectionCases(isAfter = false) }

    @Test
    fun `dead connection after`() = bench("dead-after") { deadConnectionCases(isAfter = true) }

    @Test
    fun `slow link before`() = bench("slow-before") { listOf(async { slowLink(isAfter = false) }) }

    @Test
    fun `slow link after`() = bench("slow-after") { listOf(async { slowLink(isAfter = true) }) }

    private fun bench(name: String, cases: suspend CoroutineScope.() -> List<Deferred<String>>) {
        if (System.getenv("POCKETION_NETBENCH") !in setOf("1", name)) return
        runBlocking(Dispatchers.IO) { cases().awaitAll() }.forEach(::println)
    }

    private fun CoroutineScope.deadConnectionCases(isAfter: Boolean) = listOf(false, true).flatMap { live ->
        listOf(200L, 11_000L).map { idleMs -> async { deadConnection(isAfter, live, idleMs) } }
    }

    private suspend fun deadConnection(isAfter: Boolean, live: Boolean, idleMs: Long): String = coroutineScope {
        DemoChatRelay().start().use { server ->
            val client = ZombieRelayFixture.client(server).apply { enablePathGuard = isAfter }
            val liveJob = if (live) openLiveChat(client) else null
            HistoryPageProbe.scrollUp(client, before = 340)
            server.blackholeOpenConnections()
            delay(idleMs)
            val result = HistoryPageProbe.untilLoaded(client, before = 300, maxMs = 60_000L)
            liveJob?.cancelAndJoin()
            "NETBENCH dead-connection after=$isAfter live=$live idleMs=$idleMs $result"
        }
    }

    /** About 430 KB on the wire for one page at 45 KB/s: longer than the old 6 s + 3 s, but always progressing. */
    private suspend fun slowLink(isAfter: Boolean): String = coroutineScope {
        DemoChatRelay(stepBytes = 8_000, bytesPerSecond = 45_000L).start().use { server ->
            val client = ZombieRelayFixture.client(server).apply { enablePathGuard = isAfter }
            client.getWorkspaceInfos()
            val result = HistoryPageProbe.untilLoaded(
                client, before = 300, maxMs = 45_000L, maxTransferMs = if (isAfter) 25_000L else 0L,
            )
            "NETBENCH slow-link after=$isAfter sentKB=${server.sentBytes / 1_000} $result"
        }
    }

    private suspend fun CoroutineScope.openLiveChat(client: AntigravityKmpRpcClient): Job {
        val ready = CompletableDeferred<Unit>()
        val job = launch {
            while (true) {
                runCatching { client.streamAgentStateUpdates(DemoChatRelay.CASCADE_ID).collect { ready.complete(Unit) } }
                delay(1_000L)
            }
        }
        withTimeout(10_000L) { ready.await() }
        return job
    }
}
