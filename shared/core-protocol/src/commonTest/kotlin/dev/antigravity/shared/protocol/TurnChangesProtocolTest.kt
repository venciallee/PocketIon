package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TurnChangesProtocolTest {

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
    fun desktopGetTurnChangesSendsStepIndexAndStatsOnlyAndExcludesArtifacts() = runTest {
        withContext(Dispatchers.Default) {
            val recordedMethods = mutableListOf<String>()
            var capturedRequestJson = ""

            val mockEngine = MockEngine { request ->
                val method = request.url.encodedPath.substringAfterLast('/')
                recordedMethods.add(method)
                capturedRequestJson = (request.body as? ByteArrayContent)?.bytes()?.decodeToString() ?: "{}"
                when (method) {
                    "GetTurnDiff" -> respond(
                        content = """
                            {
                              "turnStartIndex": 4,
                              "turnEndIndexExclusive": 12,
                              "totalAdditions": 500,
                              "totalDeletions": 50,
                              "fileDiffs": {
                                "file:///Users/dev/ledger-svc/internal/middleware/ratelimit.go": {
                                  "additions": 412,
                                  "deletions": 9,
                                  "isArtifactFile": false
                                },
                                "file:///Users/dev/.gemini/brain/cas-1/plan.md": {
                                  "additions": 88,
                                  "deletions": 41,
                                  "isArtifactFile": true
                                },
                                "file:///Users/dev/ledger-svc/router.go": {
                                  "additions": 24,
                                  "deletions": 8,
                                  "isArtifactFile": false
                                }
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    else -> error("Unexpected RPC method: $method")
                }
            }

            val client = makeDirectHostClient(mockEngine)
            val summary = client.getTurnChanges(cascadeId = "cas-turn-1", stepIndex = 4)

            assertEquals(listOf("GetTurnDiff"), recordedMethods)
            assertFalse(recordedMethods.contains("GetTrajectoryFileDiffs"))

            val reqObj = Json.parseToJsonElement(capturedRequestJson).jsonObject
            assertEquals("cas-turn-1", reqObj["conversationId"]?.jsonPrimitive?.content)
            assertEquals(4, reqObj["stepIndex"]?.jsonPrimitive?.intOrNull)
            assertEquals(true, reqObj["statsOnly"]?.jsonPrimitive?.booleanOrNull)

            assertEquals(4, summary.turnStartIndex)
            assertEquals(12, summary.turnEndIndexExclusive)
            assertEquals(2, summary.fileCount)
            assertEquals("ratelimit.go", summary.files[0].fileName)
            assertEquals("router.go", summary.files[1].fileName)
            assertEquals(436, summary.totalAdditions)
            assertEquals(17, summary.totalDeletions)
        }
    }

    @Test
    fun desktopGetTurnChangesWithArtifactsOnlyReturnsEmptySummary() = runTest {
        withContext(Dispatchers.Default) {
            val mockEngine = MockEngine { _ ->
                respond(
                    content = """
                        {
                          "turnStartIndex": 2,
                          "fileDiffs": {
                            "file:///Users/dev/.gemini/brain/cas-1/walkthrough.md": {
                              "additions": 40,
                              "deletions": 0,
                              "isArtifactFile": true
                            }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
            val client = makeDirectHostClient(mockEngine)
            val summary = client.getTurnChanges(cascadeId = "cas-art", stepIndex = 2)
            assertTrue(summary.isEmpty)
            assertEquals(0, summary.totalAdditions)
            assertEquals(0, summary.totalDeletions)
        }
    }

    @Test
    fun desktopGetTurnDiffWithFileUrisSendsFileUrisAndNeverCallsTrajectoryFileDiffs() = runTest {
        withContext(Dispatchers.Default) {
            val recordedMethods = mutableListOf<String>()
            var capturedRequestJson = ""

            val mockEngine = MockEngine { request ->
                val method = request.url.encodedPath.substringAfterLast('/')
                recordedMethods.add(method)
                capturedRequestJson = (request.body as? ByteArrayContent)?.bytes()?.decodeToString() ?: "{}"
                respond(
                    content = """
                        {
                          "fileDiffs": {
                            "file:///Users/dev/ledger-svc/router.go": {
                              "additions": 2,
                              "deletions": 1,
                              "originalContents": "old\n",
                              "modifiedContents": "new1\nnew2\n",
                              "isArtifactFile": false
                            }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }

            val client = makeDirectHostClient(mockEngine)
            val diffs = client.getTurnDiff(
                cascadeId = "cas-focus",
                stepIndex = 4,
                fileUris = listOf("file:///Users/dev/ledger-svc/router.go"),
            )

            assertEquals(listOf("GetTurnDiff"), recordedMethods)
            val reqObj = Json.parseToJsonElement(capturedRequestJson).jsonObject
            assertEquals(4, reqObj["stepIndex"]?.jsonPrimitive?.intOrNull)
            val uris = reqObj["fileUris"]?.jsonArray?.map { it.jsonPrimitive.content }
            assertEquals(listOf("file:///Users/dev/ledger-svc/router.go"), uris)
            assertEquals(1, diffs.size)
            assertEquals("file:///Users/dev/ledger-svc/router.go", diffs[0].filePath)
        }
    }

    @Test
    fun cloudProtobufEncodesStatsOnlyAndFileUrisOnWire() {
        val statsBytes = DirectOnePlatformCodec.encodeGetTurnDiffRequest(
            conversationId = "v1/default/jetski/cas-cloud",
            stepIndex = 7,
            statsOnly = true,
        )
        assertTrue(statsBytes.isNotEmpty())
        val focusBytes = DirectOnePlatformCodec.encodeGetTurnDiffRequest(
            conversationId = "v1/default/jetski/cas-cloud",
            stepIndex = 7,
            statsOnly = false,
            fileUris = listOf("file:///workspace/middleware/config.go"),
        )
        assertTrue(focusBytes.decodeToString().contains("middleware/config.go"))
    }

    @Test
    fun parseTurnChangesSummarySortsFileDiffsMapByUriAndKeepsArrayOrder() {
        val mapResponse = Json.parseToJsonElement(
            """
            {
              "turnStartIndex": 3,
              "fileDiffs": {
                "file:///workspace/z.go": {"additions": 3, "deletions": 0},
                "file:///workspace/a.go": {"additions": 1, "deletions": 0},
                "file:///workspace/m.go": {"additions": 2, "deletions": 0}
              }
            }
            """.trimIndent(),
        ).jsonObject
        val mapSummary = V233RpcPayloadCodec.parseTurnChangesSummary(
            response = mapResponse,
            cascadeId = "cas-order",
            requestStepIndex = 3,
        )
        assertEquals(
            listOf("file:///workspace/a.go", "file:///workspace/m.go", "file:///workspace/z.go"),
            mapSummary.files.map { it.uri },
            "fileDiffs map answers must be sorted by URI",
        )

        val arrayResponse = Json.parseToJsonElement(
            """
            {
              "turnStartIndex": 3,
              "files": [
                {"filePath": "file:///workspace/z.go", "additions": 3, "deletions": 0},
                {"filePath": "file:///workspace/a.go", "additions": 1, "deletions": 0},
                {"filePath": "file:///workspace/m.go", "additions": 2, "deletions": 0}
              ]
            }
            """.trimIndent(),
        ).jsonObject
        val arraySummary = V233RpcPayloadCodec.parseTurnChangesSummary(
            response = arrayResponse,
            cascadeId = "cas-order",
            requestStepIndex = 3,
        )
        assertEquals(
            listOf("file:///workspace/z.go", "file:///workspace/a.go", "file:///workspace/m.go"),
            arraySummary.files.map { it.uri },
            "files[] array answers must keep host order",
        )
    }
}
