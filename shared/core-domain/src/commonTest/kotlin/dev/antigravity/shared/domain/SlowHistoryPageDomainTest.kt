package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ConnectEnvelope
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import dev.antigravity.shared.protocol.OperationDeadlineKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Loads an older page the way the app does, through the coordinator and the shared read task. */
class SlowHistoryPageDomainTest {
    private val hostId = "demo-mac-slow-page"
    private val cascadeId = "demo-slow-page-chat"
    private val totalSteps = 200

    /** Sends one page in [chunks] pieces, [chunkGapMs] apart; `null` sends the response headers and then nothing. */
    private inner class SlowRelay(private val chunks: Int?, private val chunkGapMs: Long) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val lock = Mutex()
        private var pageRequests = 0

        private val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
            when {
                path.endsWith("/ListInstances") ->
                    respond("""[[["$hostId",["Demo-Mac","2.42.0",true],1,[1740000000,0]]],5]""", HttpStatusCode.OK, headers)
                path.endsWith("/StreamProxyCommand") -> {
                    val command = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
                    if ("/StreamAgentStateUpdates" !in command) return@MockEngine respond("", HttpStatusCode.NotFound)
                    lock.withLock { pageRequests += 1 }
                    val channel = ByteChannel(autoFlush = true)
                    scope.launch { sendPage(channel) }
                    respond(channel, HttpStatusCode.OK, headers)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val coordinator = AntigravityCoreCoordinator(
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = HttpClient(engine),
                )
            },
        )

        private suspend fun sendPage(channel: ByteChannel) {
            if (chunks == null) return
            val indices = 100 until 140
            val steps = indices.joinToString(",") {
                """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Reply $it"}}"""
            }
            val frame = ConnectEnvelope.encode(
                (
                    """{"update":{"conversationId":"$cascadeId","mainTrajectoryUpdate":{"stepsUpdate":{""" +
                        """"indices":[${indices.joinToString(",")}],"totalLength":$totalSteps,"steps":[$steps]}}}}"""
                    ).encodeToByteArray(),
            ).toByteString().base64()
            val body = """[["$frame",[["content-type","application/connect+json"]]],""".encodeToByteArray()
            val chunkSize = (body.size + chunks - 1) / chunks
            for (start in body.indices step chunkSize) {
                delay(chunkGapMs)
                channel.writeFully(body.copyOfRange(start, minOf(start + chunkSize, body.size)))
            }
        }

        suspend fun pageRequestCount(): Int = lock.withLock { pageRequests }

        suspend fun connect() {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostId",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSySLOWPAGE000000000000000000000000",
                strictTargetMatch = false,
            )
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cascadeId,
                    title = "Slow page",
                    status = CortexStepStatus.DONE,
                    workspaceUri = "file:///Users/dev/demo",
                    stepCount = totalSteps,
                    originInstanceUuid = hostId,
                    originHostName = "Demo-Mac",
                ),
            )
        }

        /** The production budget (9 s, 6 s per stage) scaled down to keep the test short. */
        private fun budget() = OperationDeadlineBudget(
            kind = OperationDeadlineKind.HISTORY_PAGE_LOAD,
            totalBudgetMs = 900L,
            singleStageCapMs = 600L,
            minShrinkRetryBudgetMs = 5_000L,
        )

        /** What someone who scrolled to the top waits for. */
        suspend fun loadPage(): List<Int> = coordinator.loadEarlierHistoryPageInternal(
            cascadeId = cascadeId,
            beforeStepIndex = 140,
            pageSize = 40,
            knownStepCount = totalSteps,
            instanceUuidOverride = hostId,
            budgetOverride = budget(),
        ).map { it.stepIndex }.filter { it in 100 until 140 }

        /** What scrolling towards the top starts in the background. */
        suspend fun prefetchPage() = coordinator.historyPagingEngine.requestEarlierHistoryPage(
            request = ChatHistoryPageRequest(
                cascadeId = cascadeId,
                beforeStepIndex = 140,
                pageSize = 40,
                knownStepCount = totalSteps,
                instanceUuidOverride = hostId,
                triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
                applyToVisibleTimeline = false,
            ),
            transport = coordinator.buildHistoryPagingTransport(budgetOverride = budget()),
        )

        suspend fun close() {
            scope.cancel()
            coordinator.close()
        }
    }

    private suspend fun withRelay(chunks: Int?, chunkGapMs: Long, block: suspend SlowRelay.() -> Unit) =
        withContext(Dispatchers.Default) {
            val relay = SlowRelay(chunks, chunkGapMs)
            try {
                relay.connect()
                relay.block()
            } finally {
                relay.close()
            }
        }

    @Test
    fun `a page that is still arriving at its deadline is finished and not asked for again`() = runTest {
        withRelay(chunks = 12, chunkGapMs = 150L) {
            assertEquals((100 until 140).toList(), loadPage())
            assertEquals(1, pageRequestCount())
        }
    }

    @Test
    fun `a request that joins a page already being loaded waits for it too`() = runTest {
        withRelay(chunks = 12, chunkGapMs = 150L) {
            val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                background.launch { runCatching { prefetchPage() } }
                delay(300L)
                assertEquals((100 until 140).toList(), loadPage())
                assertEquals(1, pageRequestCount())
            } finally {
                background.cancel()
            }
        }
    }

    @Test
    fun `a page that never arrives still fails at its deadline`() = runTest {
        withRelay(chunks = null, chunkGapMs = 0L) {
            assertFailsWith<Throwable> { loadPage() }
        }
    }
}
