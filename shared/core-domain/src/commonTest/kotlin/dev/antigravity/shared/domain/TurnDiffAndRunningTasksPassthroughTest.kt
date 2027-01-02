package dev.antigravity.shared.domain

import dev.antigravity.shared.model.DiffCompareMode
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TurnDiffAndRunningTasksPassthroughTest {

    private fun makeCoordinator(engine: MockEngine): AntigravityCoreCoordinator =
        AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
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

    private suspend fun connect(coordinator: AntigravityCoreCoordinator) {
        coordinator.connectDirectLan(
            endpointUrlString = "https://127.0.0.1:42100",
            csrfToken = "test-csrf",
            hostName = "demo-mac",
            startSummaryStream = false,
        )
    }

    @Test
    fun passthroughsReturnClientResultsForwardArgumentsAndWriteNoStoreState() = runTest {
        withContext(Dispatchers.Default) {
            val mutex = Mutex()
            val recorded = mutableListOf<Pair<String, String>>()
            val engine = MockEngine { request ->
                val method = request.url.encodedPath.substringAfterLast('/')
                val rawBody = request.body.toByteArray().decodeToString()
                mutex.withLock { recorded += method to rawBody }
                val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                when (method) {
                    "GetWorkspaceInfos" -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, jsonHeaders)
                    "GetTurnDiff" -> {
                        val body = Json.parseToJsonElement(rawBody).jsonObject
                        val statsOnly = body["statsOnly"]?.jsonPrimitive?.content == "true"
                        val fileUris = body["fileUris"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                        if (statsOnly) {
                            respond(
                                content = """
                                    {
                                      "turnStartIndex": 4,
                                      "turnEndIndexExclusive": 9,
                                      "fileDiffs": {
                                        "file:///workspace/Sources/App.swift": {
                                          "additions": 7,
                                          "deletions": 2,
                                          "isArtifactFile": false
                                        }
                                      }
                                    }
                                """.trimIndent(),
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders,
                            )
                        } else {
                            val targetUri = fileUris.firstOrNull() ?: "file:///workspace/Sources/App.swift"
                            respond(
                                content = """
                                    {
                                      "fileDiffs": {
                                        "$targetUri": {
                                          "additions": 1,
                                          "deletions": 1,
                                          "originalContents": "old\n",
                                          "modifiedContents": "new\n",
                                          "isArtifactFile": false
                                        }
                                      }
                                    }
                                """.trimIndent(),
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders,
                            )
                        }
                    }
                    "GetTrajectoryFileDiffs" -> respond(
                        content = """
                            {
                              "diffs": [
                                {
                                  "uri": "file:///workspace/Sources/Model.swift",
                                  "originalContent": "let a = 1\n",
                                  "modifiedContent": "let a = 2\n",
                                  "isArtifactFile": false
                                }
                              ]
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                    "ListBackgroundTasks" -> respond(
                        content = """
                            {
                              "tasks": [
                                {
                                  "conversationId": "cas-pass-1",
                                  "task": {"taskId": "task-1", "toolSummary": "Run unit tests"}
                                },
                                {
                                  "conversationId": "cas-other",
                                  "task": {"taskId": "task-2", "toolSummary": "Unrelated task"}
                                }
                              ]
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                    else -> respond("{}", HttpStatusCode.OK, jsonHeaders)
                }
            }

            val coordinator = makeCoordinator(engine)
            try {
                connect(coordinator)
                val reviewBefore = coordinator.reviewStore.state.value
                val turnChangesBefore = coordinator.turnChangesStore.state.value
                val orchestrationBefore = coordinator.orchestrationStore.state.value

                val summary = coordinator.getTurnChanges(
                    cascadeId = "cas-pass-1",
                    stepIndex = 4,
                    instanceUuidOverride = null,
                    isCloudHint = false,
                )
                assertEquals("cas-pass-1", summary.cascadeId)
                assertEquals(4, summary.turnStartIndex)
                assertEquals(9, summary.turnEndIndexExclusive)
                assertEquals(1, summary.files.size)
                assertEquals("file:///workspace/Sources/App.swift", summary.files[0].uri)
                assertEquals(7, summary.totalAdditions)
                assertEquals(2, summary.totalDeletions)

                val fullDiffs = coordinator.getTurnDiff(
                    cascadeId = "cas-pass-1",
                    turnNumber = 2,
                    mode = DiffCompareMode.WORKING_TREE,
                    instanceUuidOverride = null,
                    stepIndex = null,
                    isCloudHint = false,
                    fileUris = emptyList(),
                )
                assertEquals(1, fullDiffs.size)
                assertEquals("file:///workspace/Sources/Model.swift", fullDiffs[0].filePath)
                assertEquals(2, fullDiffs[0].turnNumber)
                assertEquals(DiffCompareMode.WORKING_TREE, fullDiffs[0].compareScope)

                val scopedDiffs = coordinator.getTurnDiff(
                    cascadeId = "cas-pass-1",
                    turnNumber = null,
                    mode = DiffCompareMode.TURN,
                    instanceUuidOverride = null,
                    stepIndex = 4,
                    isCloudHint = false,
                    fileUris = listOf("file:///workspace/Sources/Focus.swift"),
                )
                assertEquals(1, scopedDiffs.size)
                assertEquals("file:///workspace/Sources/Focus.swift", scopedDiffs[0].filePath)

                val tasks = coordinator.listRunningTasks(
                    conversationId = "cas-pass-1",
                    instanceUuid = null,
                )
                assertEquals(1, tasks.size)
                assertEquals("task-1", tasks[0].id)
                assertEquals("Run unit tests", tasks[0].title)

                // Verify store state was not mutated by any pass-through call.
                assertEquals(reviewBefore, coordinator.reviewStore.state.value)
                assertEquals(turnChangesBefore, coordinator.turnChangesStore.state.value)
                assertEquals(orchestrationBefore, coordinator.orchestrationStore.state.value)

                val methods = mutex.withLock { recorded.map { it.first } }
                assertTrue(methods.contains("GetTurnDiff"))
                assertTrue(methods.contains("GetTrajectoryFileDiffs"))
                assertTrue(methods.contains("ListBackgroundTasks"))
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun passthroughsThrow503WhenThereIsNoActiveClientAndWriteNoStoreState() = runTest {
        val coordinator = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
        )
        try {
            val reviewBefore = coordinator.reviewStore.state.value
            val turnChangesBefore = coordinator.turnChangesStore.state.value
            val orchestrationBefore = coordinator.orchestrationStore.state.value

            val changesErr = assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.getTurnChanges(cascadeId = "cas-offline", stepIndex = 2)
            }
            assertEquals(503, changesErr.statusCode)

            val diffErr = assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.getTurnDiff(cascadeId = "cas-offline")
            }
            assertEquals(503, diffErr.statusCode)

            val tasksErr = assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.listRunningTasks(conversationId = "cas-offline", instanceUuid = null)
            }
            assertEquals(503, tasksErr.statusCode)

            assertEquals(reviewBefore, coordinator.reviewStore.state.value)
            assertEquals(turnChangesBefore, coordinator.turnChangesStore.state.value)
            assertEquals(orchestrationBefore, coordinator.orchestrationStore.state.value)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun passthroughsRethrowClientErrorsAndCancellationUnchangedWithoutWritingStoreState() = runTest {
        withContext(Dispatchers.Default) {
            var mode = "ok"
            val engine = MockEngine { request ->
                val method = request.url.encodedPath.substringAfterLast('/')
                val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                if (method == "GetWorkspaceInfos") {
                    return@MockEngine respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, jsonHeaders)
                }
                when (mode) {
                    "circuit" -> respond(
                        content = "CIRCUIT_OPEN: target host circuit breaker is open [$method]",
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = jsonHeaders,
                    )
                    "unauthorized" -> respond(
                        content = "token expired",
                        status = HttpStatusCode.Unauthorized,
                        headers = jsonHeaders,
                    )
                    "cancel" -> throw CancellationException("caller cancelled")
                    else -> respond("{}", HttpStatusCode.OK, jsonHeaders)
                }
            }

            val coordinator = makeCoordinator(engine)
            try {
                connect(coordinator)
                val reviewBefore = coordinator.reviewStore.state.value
                val turnChangesBefore = coordinator.turnChangesStore.state.value
                val orchestrationBefore = coordinator.orchestrationStore.state.value

                mode = "circuit"
                val changesCircuit = assertFailsWith<AntigravityRpcError.HttpError> {
                    coordinator.getTurnChanges(cascadeId = "cas-err", stepIndex = 1)
                }
                assertEquals(503, changesCircuit.statusCode)
                assertTrue(changesCircuit.body.contains("CIRCUIT_OPEN:"))

                val diffCircuit = assertFailsWith<AntigravityRpcError.HttpError> {
                    coordinator.getTurnDiff(cascadeId = "cas-err")
                }
                assertEquals(503, diffCircuit.statusCode)
                assertTrue(diffCircuit.body.contains("CIRCUIT_OPEN:"))

                val tasksCircuit = assertFailsWith<AntigravityRpcError.HttpError> {
                    coordinator.listRunningTasks(conversationId = "cas-err", instanceUuid = null)
                }
                assertEquals(503, tasksCircuit.statusCode)
                assertTrue(tasksCircuit.body.contains("CIRCUIT_OPEN:"))

                mode = "unauthorized"
                assertFailsWith<AntigravityRpcError.Unauthorized> {
                    coordinator.getTurnChanges(cascadeId = "cas-err", stepIndex = 1)
                }
                assertFailsWith<AntigravityRpcError.Unauthorized> {
                    coordinator.getTurnDiff(cascadeId = "cas-err")
                }
                assertFailsWith<AntigravityRpcError.Unauthorized> {
                    coordinator.listRunningTasks(conversationId = "cas-err", instanceUuid = null)
                }

                mode = "cancel"
                assertFailsWith<CancellationException> {
                    coordinator.getTurnChanges(cascadeId = "cas-err", stepIndex = 1)
                }
                assertFailsWith<CancellationException> {
                    coordinator.getTurnDiff(cascadeId = "cas-err")
                }
                assertFailsWith<CancellationException> {
                    coordinator.listRunningTasks(conversationId = "cas-err", instanceUuid = null)
                }

                assertEquals(reviewBefore, coordinator.reviewStore.state.value)
                assertEquals(turnChangesBefore, coordinator.turnChangesStore.state.value)
                assertEquals(orchestrationBefore, coordinator.orchestrationStore.state.value)
            } finally {
                coordinator.close()
            }
        }
    }
}
