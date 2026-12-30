package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.TurnChangeFileSummary
import dev.antigravity.shared.model.TurnChangesSummary
import dev.antigravity.shared.model.TurnDiffReviewScope
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.content.ByteArrayContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurnChangesStoreTest {

    private fun makeDirectHostClient(engine: MockEngine): AntigravityKmpRpcClient =
        AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-dev",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:9",
                isOnline = true,
            ),
            httpClientOverride = HttpClient(engine),
        )

    @Test
    fun turnChangesStoreNeverMutatesReviewAndVcsStoreDiffsAndCachesEmptyResults() = runTest {
        withContext(Dispatchers.Default) {
            var rpcCalls = 0
            val mockEngine = MockEngine { request ->
                rpcCalls++
                val raw = (request.body as? ByteArrayContent)?.bytes()?.decodeToString() ?: "{}"
                val body = Json.parseToJsonElement(raw).jsonObject
                val step = body["stepIndex"]?.jsonPrimitive?.content
                if (step == "2") {
                    respond(
                        content = """
                            {
                              "turnStartIndex": 2,
                              "fileDiffs": {
                                "file:///workspace/ratelimit.go": {"additions": 12, "deletions": 3, "isArtifactFile": false}
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                } else {
                    respond(
                        content = """{"turnStartIndex": 5, "fileDiffs": {}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            }
            val client = makeDirectHostClient(mockEngine)
            val reviewStore = ReviewAndVcsStore()
            val turnStore = TurnChangesStore()

            val s1 = turnStore.fetchSummaryIfNeeded("u0|h1", "cas-1", stepIndex = 2, client = client)
            assertNotNull(s1)
            assertEquals(1, s1.fileCount)
            assertEquals(0, reviewStore.state.value.diffs.size)

            // Second fetch for same turn hits cache (no extra RPC).
            val s1Again = turnStore.fetchSummaryIfNeeded("u0|h1", "cas-1", stepIndex = 2, client = client)
            assertEquals(s1, s1Again)
            assertEquals(1, rpcCalls)

            // Empty turn is cached too.
            val empty = turnStore.fetchSummaryIfNeeded("u0|h1", "cas-1", stepIndex = 5, client = client)
            assertNotNull(empty)
            assertTrue(empty.isEmpty)
            turnStore.fetchSummaryIfNeeded("u0|h1", "cas-1", stepIndex = 5, client = client)
            assertEquals(2, rpcCalls)
            assertTrue(reviewStore.state.value.diffs.isEmpty())
        }
    }

    @Test
    fun failedSummaryDoesNotLoopUntilRetryAllowed() = runTest {
        withContext(Dispatchers.Default) {
            var rpcCalls = 0
            var shouldFail = true
            val mockEngine = MockEngine { _ ->
                rpcCalls++
                if (shouldFail) {
                    respond(
                        content = """{"code":"unavailable","message":"offline"}""",
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                } else {
                    respond(
                        content = """{"turnStartIndex": 3, "fileDiffs": {"file:///workspace/router.go": {"additions": 4, "deletions": 1}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            }
            val client = makeDirectHostClient(mockEngine)
            val turnStore = TurnChangesStore()

            assertNull(turnStore.fetchSummaryIfNeeded("u0|h1", "cas-fail", stepIndex = 3, client = client))
            assertEquals(1, rpcCalls)

            // Repeated call does NOT loop while marked Failed.
            assertNull(turnStore.fetchSummaryIfNeeded("u0|h1", "cas-fail", stepIndex = 3, client = client))
            assertEquals(1, rpcCalls)

            // Reconnect / reopen clears Failed entry so one retry runs.
            shouldFail = false
            turnStore.allowRetryAfterReconnectOrReopen(scopeKey = "u0|h1", cascadeId = "cas-fail")
            val recovered = turnStore.fetchSummaryIfNeeded("u0|h1", "cas-fail", stepIndex = 3, client = client)
            assertNotNull(recovered)
            assertEquals(1, recovered.fileCount)
            assertEquals(2, rpcCalls)
        }
    }

    @Test
    fun loadTurnDiffForReviewFetchesTappedFileFirstWithFileUrisThenRest() = runTest {
        withContext(Dispatchers.Default) {
            val capturedFileUris = mutableListOf<List<String>>()
            val mockEngine = MockEngine { request ->
                val raw = (request.body as? ByteArrayContent)?.bytes()?.decodeToString() ?: "{}"
                val body = Json.parseToJsonElement(raw).jsonObject
                val uris = body["fileUris"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                capturedFileUris.add(uris)
                if (uris.isNotEmpty()) {
                    respond(
                        content = """
                            {
                              "fileDiffs": {
                                "file:///workspace/router.go": {
                                  "additions": 24,
                                  "deletions": 8,
                                  "originalContents": "a\n",
                                  "modifiedContents": "b\n"
                                }
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                } else {
                    respond(
                        content = """
                            {
                              "fileDiffs": {
                                "file:///workspace/ratelimit.go": {"additions": 412, "deletions": 9, "originalContents": "x\n", "modifiedContents": "y\n"},
                                "file:///workspace/ratelimit_test.go": {"additions": 386, "deletions": 4, "originalContents": "x\n", "modifiedContents": "y\n"},
                                "file:///workspace/router.go": {"additions": 24, "deletions": 8, "originalContents": "a\n", "modifiedContents": "b\n"}
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            }
            val client = makeDirectHostClient(mockEngine)
            val reviewStore = ReviewAndVcsStore()
            val turnStore = TurnChangesStore()
            val summary = TurnChangesSummary(
                cascadeId = "cas-focus",
                requestStepIndex = 4,
                turnStartIndex = 4,
                files = listOf(
                    TurnChangeFileSummary("file:///workspace/ratelimit.go", 412, 9),
                    TurnChangeFileSummary("file:///workspace/ratelimit_test.go", 386, 4),
                    TurnChangeFileSummary("file:///workspace/router.go", 24, 8),
                ),
            )
            val scope = TurnDiffReviewScope(
                cascadeId = "cas-focus",
                summary = summary,
                initialFocusFileUri = "file:///workspace/router.go",
            )

            turnStore.loadTurnDiffForReview("u0|h1", scope, client = client)

            assertEquals(
                listOf(listOf("file:///workspace/router.go"), emptyList()),
                capturedFileUris,
            )
            val loaded = turnStore.state.value.diffStateFor("u0|h1", "cas-focus", 4)
            assertTrue(loaded.loadedFullTurn)
            assertEquals(3, loaded.diffs.size)
            assertTrue(reviewStore.state.value.diffs.isEmpty())
        }
    }
}
