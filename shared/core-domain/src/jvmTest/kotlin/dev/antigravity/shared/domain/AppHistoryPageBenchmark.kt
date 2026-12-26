package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.TlsEngineConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.time.TimeSource

/**
 * Loads an older page through the coordinator, exactly as the chat screen does, over a slow link. Runs only with
 * `POCKETION_NETBENCH_PORT` set to a port served by `ExternalChatRelay` of core-protocol. It uses public API only, so
 * the same file also measures older revisions.
 */
class AppHistoryPageBenchmark {
    @Test
    fun `older page over a slow link`() {
        val port = System.getenv("POCKETION_NETBENCH_PORT")?.toIntOrNull() ?: return
        println("NETBENCH app-slow-link " + runBlocking(Dispatchers.IO) { measure(port) })
    }

    private suspend fun measure(port: Int): String {
        val coordinator = coordinator(port)
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://127.0.0.1:$port/r/$HOST_ID",
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                relayApiKey = "AI" + "zaSyAPPBENCH0000000000000000000000000",
                strictTargetMatch = false,
            )
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = CASCADE_ID,
                    title = "Demo chat",
                    status = CortexStepStatus.DONE,
                    workspaceUri = "file:///Users/dev/demo",
                    stepCount = TOTAL_STEPS,
                    originInstanceUuid = HOST_ID,
                    originHostName = "demo-mac",
                ),
            )
            return untilLoaded(coordinator)
        } finally {
            coordinator.close()
        }
    }

    private fun coordinator(port: Int) = AntigravityCoreCoordinator(
        projectionStorage = InMemoryProjectionStorage(),
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
        enablePostConnectHydration = false,
        clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, _ ->
            AntigravityKmpRpcClient(
                host = host.copy(endpointUrl = "https://127.0.0.1:$port/r/$HOST_ID"),
                csrfToken = csrf,
                sessionCookie = cookie,
                authUser = authUser,
                resolvedInstanceUuid = resolvedUuid,
                relayApiKey = relayApiKey,
                tlsConfig = TlsEngineConfig(allowLocalSelfSignedTofu = true),
            )
        },
    )

    /** Keeps trying like someone who scrolled to the top and waits. */
    private suspend fun untilLoaded(coordinator: AntigravityCoreCoordinator): String {
        val start = TimeSource.Monotonic.markNow()
        val trail = mutableListOf<String>()
        while (start.elapsedNow().inWholeMilliseconds < MAX_MS) {
            val attempt = TimeSource.Monotonic.markNow()
            val outcome = try {
                val rows = coordinator.loadEarlierHistorySlice(CASCADE_ID, 300, PAGE_STEPS, TOTAL_STEPS, false, HOST_ID)
                if (rows.isEmpty()) "empty" else "ok(${rows.size})"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "fail(${e.message?.take(60)})"
            }
            trail += "$outcome:${attempt.elapsedNow().inWholeMilliseconds}ms"
            if (outcome.startsWith("ok")) {
                return "failures=${trail.size - 1} loadedMs=${start.elapsedNow().inWholeMilliseconds} trail=$trail"
            }
            delay(500L)
        }
        return "failures=${trail.size} loadedMs=never(>${MAX_MS}ms) trail=$trail"
    }

    private companion object {
        const val HOST_ID = "demo-mac-zombie-v1"
        const val CASCADE_ID = "demo-chat"
        const val TOTAL_STEPS = 400
        const val PAGE_STEPS = 40
        const val MAX_MS = 45_000L
    }
}
