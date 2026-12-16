package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ProtobufStepCodec
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * "Load earlier messages" asks for one bounded page. When that page fails because the link or the
 * relay failed, the failure must reach the caller instead of being answered with a download of the
 * whole conversation over the same link.
 */
class EarlierHistoryPageFailureTest {

    private companion object {
        const val CASCADE_ID = "cascade-paged-failure-300"
        const val SERVER_STEP_COUNT = 300
        const val CACHED_TAIL_START = 252
        const val PAGE_SIZE = 80
        const val EXPECTED_PAGE_OFFSET = CACHED_TAIL_START - PAGE_SIZE
    }

    private fun varintField(fieldNumber: Int, value: Int): ByteArray =
        ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 0).toULong()) +
            ProtobufStepCodec.encodeVarint(value.toULong())

    private fun lengthDelimited(fieldNumber: Int, payload: ByteArray): ByteArray =
        ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 2).toULong()) +
            ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
            payload

    private fun binarySteps(range: IntRange): ByteArray =
        range.fold(ByteArray(0)) { acc, index ->
            val step = if (index == 0) {
                varintField(1, 14) + varintField(4, 3) +
                    lengthDelimited(19, lengthDelimited(1, "Start task".encodeToByteArray()))
            } else {
                varintField(1, 15) + varintField(4, 3) +
                    lengthDelimited(20, lengthDelimited(1, "Wire Reply #$index".encodeToByteArray()))
            }
            acc + lengthDelimited(1, step)
        }

    /** Reads `step_offset` (field 2) from a binary `GetCascadeTrajectoryStepsRequest`. */
    private fun requestedOffset(bytes: ByteArray): Int {
        val cursor = intArrayOf(0)
        while (cursor[0] < bytes.size) {
            val tag = ProtobufStepCodec.readVarint(bytes, cursor)?.toInt() ?: break
            when (tag and 0x7) {
                0 -> {
                    val value = ProtobufStepCodec.readVarint(bytes, cursor) ?: break
                    if (tag ushr 3 == 2) return value.toInt()
                }
                2 -> {
                    // Read the length first: it advances the cursor past the length prefix itself.
                    val length = ProtobufStepCodec.readVarint(bytes, cursor)?.toInt() ?: break
                    cursor[0] += length
                }
                5 -> cursor[0] += 4
                1 -> cursor[0] += 8
                else -> break
            }
        }
        return 0
    }

    private fun MockRequestHandleScope.stepsFrom(offset: Int): HttpResponseData = respond(
        content = binarySteps(offset until SERVER_STEP_COUNT),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/proto"),
    )

    /**
     * Runs [block] against a coordinator that holds only the cached tail `252..299` of a 300-step
     * conversation. [answerStepsRequest] decides how the desktop answers each step request, given
     * the requested offset and how many step requests came before it.
     */
    private suspend fun withTailHydratedConversation(
        answerStepsRequest: MockRequestHandleScope.(offset: Int, earlierRequests: Int) -> HttpResponseData,
        block: suspend (coordinator: AntigravityCoreCoordinator, requestedOffsets: suspend () -> List<Int>) -> Unit,
    ) {
        val offsetsMutex = Mutex()
        val offsets = mutableListOf<Int>()
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/GetCascadeTrajectorySteps") -> {
                    val offset = requestedOffset((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0))
                    val earlierRequests = offsetsMutex.withLock { offsets.size.also { offsets.add(offset) } }
                    answerStepsRequest(offset, earlierRequests)
                }
                path.endsWith("/GetAllCascadeTrajectories") -> respond(
                    content = """{"trajectorySummaries":{}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetWorkspaceInfos") -> respond(
                    content = """{"workspaceInfos":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val coordinator = AntigravityCoreCoordinator(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
            secretStore = InMemorySecretStore(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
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
        try {
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42100",
                csrfToken = "csrf-paged-failure",
                hostName = "demo-mac",
                startSummaryStream = false,
            )
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = CASCADE_ID,
                        title = "Paged History Failure",
                        projectSlug = "demo",
                        workspaceUri = "file:///Users/dev/demo",
                        status = CortexStepStatus.DONE,
                        stepCount = SERVER_STEP_COUNT,
                        updatedAtEpochMs = 1_750_000_000_000L,
                        hasResolvedTitle = true,
                    ),
                ),
            )
            coordinator.chatStore.seedCachedSteps(
                CASCADE_ID,
                (CACHED_TAIL_START until SERVER_STEP_COUNT).map { index ->
                    CascadeStep(
                        cascadeId = CASCADE_ID,
                        stepIndex = index,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = PlannerResponsePayload(response = "Cached Tail #$index"),
                    )
                },
            )
            coordinator.chatStore.setActiveCascade(CASCADE_ID)
            offsetsMutex.withLock { offsets.clear() }
            block(coordinator) { offsetsMutex.withLock { offsets.toList() } }
        } finally {
            coordinator.close()
        }
    }

    private suspend fun AntigravityCoreCoordinator.loadPageBeforeCachedTail(): List<CascadeStep> =
        loadEarlierHistoryPage(
            cascadeId = CASCADE_ID,
            beforeStepIndex = CACHED_TAIL_START,
            pageSize = PAGE_SIZE,
            knownStepCount = SERVER_STEP_COUNT,
        )

    private fun assertCachedTailUntouched(coordinator: AntigravityCoreCoordinator) {
        val steps = coordinator.chatState.value.stepsByCascadeId[CASCADE_ID].orEmpty()
        assertEquals(CACHED_TAIL_START, steps.firstOrNull()?.stepIndex)
        assertEquals(SERVER_STEP_COUNT - CACHED_TAIL_START, steps.size)
        assertEquals("Cached Tail #$CACHED_TAIL_START", steps.first().plannerResponse?.response)
        assertFalse(coordinator.chatState.value.isLoadingSteps, "the loading indicator must be cleared")
    }

    @Test
    fun testGatewayErrorOnPageIsSurfacedWithoutDownloadingFullHistory() = runTest {
        withContext(Dispatchers.Default) {
            withTailHydratedConversation(
                answerStepsRequest = { _, _ ->
                    respond("upstream connect error", HttpStatusCode.ServiceUnavailable)
                },
            ) { coordinator, requestedOffsets ->
                val error = assertFailsWith<AntigravityRpcError.HttpError> {
                    coordinator.loadPageBeforeCachedTail()
                }

                assertEquals(503, error.statusCode)
                assertEquals(
                    listOf(EXPECTED_PAGE_OFFSET),
                    requestedOffsets(),
                    "only the page may be requested; the whole conversation must not be",
                )
                assertCachedTailUntouched(coordinator)
            }
        }
    }

    @Test
    fun testTransportFailureOnPageIsSurfacedWithoutDownloadingFullHistory() = runTest {
        withContext(Dispatchers.Default) {
            withTailHydratedConversation(
                answerStepsRequest = { _, _ -> throw IllegalStateException("Software caused connection abort") },
            ) { coordinator, requestedOffsets ->
                assertFailsWith<IllegalStateException> { coordinator.loadPageBeforeCachedTail() }

                assertEquals(listOf(EXPECTED_PAGE_OFFSET), requestedOffsets())
                assertCachedTailUntouched(coordinator)
            }
        }
    }

    @Test
    fun testConversationNotLoadedOnDesktopWakesAndRetriesSameBoundedPageWithoutFullHistory() = runTest {
        withContext(Dispatchers.Default) {
            withTailHydratedConversation(
                answerStepsRequest = { offset, earlierRequests ->
                    if (earlierRequests == 0) {
                        respond("trajectory not found", HttpStatusCode.NotFound)
                    } else {
                        stepsFrom(offset)
                    }
                },
            ) { coordinator, requestedOffsets ->
                val steps = coordinator.loadPageBeforeCachedTail()

                assertEquals(EXPECTED_PAGE_OFFSET, steps.first().stepIndex)
                val offsets = requestedOffsets()
                assertEquals(listOf(EXPECTED_PAGE_OFFSET, EXPECTED_PAGE_OFFSET), offsets,
                    "after LoadTrajectory wake, must retry the exact same bounded page and never request offset 0")
                assertFalse(coordinator.chatState.value.isLoadingSteps)
            }
        }
    }

    @Test
    fun testCloudRelayEarlierPageTimeoutRetriesWithHalfPageWithoutFullFallback() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-relay-page-retry-01"
            val validKey = "AI" + "zaSyPAGEDRETRY00000000000000000000000"
            val offsetsMutex = Mutex()
            val offsets = mutableListOf<Int>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["demo-mac","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val parsed = kotlinx.serialization.json.Json.parseToJsonElement(bodyText) as kotlinx.serialization.json.JsonArray
                        val rpcPath = (parsed[1] as kotlinx.serialization.json.JsonPrimitive).content
                        if (rpcPath.endsWith("/GetCascadeTrajectorySteps")) {
                            val reqBytes = dev.antigravity.shared.protocol.CloudRelayJspbCodec.decodeBase64Flexible(
                                (parsed[2] as kotlinx.serialization.json.JsonPrimitive).content,
                            ) ?: ByteArray(0)
                            val offset = requestedOffset(reqBytes)
                            offsetsMutex.withLock { offsets.add(offset) }
                            if (offset == EXPECTED_PAGE_OFFSET) {
                                respond("ProxyCommand timed out", HttpStatusCode.GatewayTimeout)
                            } else {
                                val protoBytes = binarySteps(offset until SERVER_STEP_COUNT)
                                val b64 = protoBytes.encodeBase64()
                                respond(
                                    content = """["$b64",[["content-type","application/proto"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                        } else {
                            val b64 = "{}".encodeToByteArray().encodeBase64()
                            respond(
                                content = """["$b64",[]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = InMemoryProjectionStorage(),
                preferencesStore = InMemoryPreferencesStore(),
                secretStore = InMemorySecretStore(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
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
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                    sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                    authUser = "0",
                    resolvedInstanceUuid = hostUuid,
                    relayApiKey = validKey,
                    startSummaryStream = false,
                )
                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = emptyList(),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = CASCADE_ID,
                            title = "Relay Paged Retry",
                            projectSlug = "demo",
                            workspaceUri = "file:///Users/dev/demo",
                            status = CortexStepStatus.DONE,
                            stepCount = SERVER_STEP_COUNT,
                            updatedAtEpochMs = 1_750_000_000_000L,
                            hasResolvedTitle = true,
                            originInstanceUuid = hostUuid,
                        ),
                    ),
                )
                coordinator.chatStore.seedCachedSteps(
                    CASCADE_ID,
                    (CACHED_TAIL_START until SERVER_STEP_COUNT).map { index ->
                        CascadeStep(
                            cascadeId = CASCADE_ID,
                            stepIndex = index,
                            type = CortexStepType.PLANNER_RESPONSE,
                            status = CortexStepStatus.DONE,
                            plannerResponse = PlannerResponsePayload(response = "Cached Tail #$index"),
                        )
                    },
                )
                coordinator.chatStore.setActiveCascade(CASCADE_ID)
                offsetsMutex.withLock { offsets.clear() }

                val loaded = coordinator.loadPageBeforeCachedTail()
                assertEquals(CACHED_TAIL_START - (PAGE_SIZE / 2), loaded.first().stepIndex)
                assertEquals(
                    listOf(EXPECTED_PAGE_OFFSET, CACHED_TAIL_START - (PAGE_SIZE / 2)),
                    offsetsMutex.withLock { offsets.toList() },
                    "504 on 80-step Cloud Relay page should retry once with 40-step half page, never offset 0",
                )
            } finally {
                coordinator.close()
            }
        }
    }
}
