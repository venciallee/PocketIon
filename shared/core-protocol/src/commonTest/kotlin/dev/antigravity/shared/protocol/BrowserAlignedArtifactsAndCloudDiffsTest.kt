package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.DiffCompareMode
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowserAlignedArtifactsAndCloudDiffsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun pbVarint(value: Long): ByteArray = ProtobufStepCodec.encodeVarint(value.toULong())

    private fun pbTag(field: Int, wire: Int): ByteArray = pbVarint(((field shl 3) or wire).toLong())

    private fun pbBytes(field: Int, data: ByteArray): ByteArray =
        pbTag(field, 2) + pbVarint(data.size.toLong()) + data

    private fun pbString(field: Int, s: String): ByteArray = pbBytes(field, s.encodeToByteArray())

    private fun pbVarintField(field: Int, value: Long): ByteArray = pbTag(field, 0) + pbVarint(value)

    private fun pbTimestamp(seconds: Long): ByteArray = pbVarintField(1, seconds)

    private fun buildArtifactSnapshotProto(
        name: String,
        uri: String,
        content: String = "",
        lastEditedSec: Long = 0L,
        artifactType: Int = 0,
        summary: String = "",
        version: Int = 1,
        requestFeedback: Boolean = false,
        userFacing: Boolean = true,
        includeMetadata: Boolean = true,
        urlPayloadUrl: String? = null,
        urlPayloadTitle: String? = null,
    ): ByteArray {
        var out = byteArrayOf()
        if (name.isNotEmpty()) out += pbString(1, name)
        if (content.isNotEmpty()) out += pbString(2, content)
        if (uri.isNotEmpty()) out += pbString(3, uri)
        if (lastEditedSec > 0L) out += pbBytes(4, pbTimestamp(lastEditedSec))
        if (includeMetadata) {
            var meta = byteArrayOf()
            if (artifactType > 0) meta += pbVarintField(1, artifactType.toLong())
            if (summary.isNotEmpty()) meta += pbString(2, summary)
            if (version > 0) meta += pbVarintField(5, version.toLong())
            if (requestFeedback) meta += pbVarintField(6, 1)
            if (userFacing) meta += pbVarintField(7, 1)
            out += pbBytes(6, meta)
        }
        if (urlPayloadUrl != null || urlPayloadTitle != null) {
            var up = byteArrayOf()
            if (urlPayloadUrl != null) up += pbString(1, urlPayloadUrl)
            if (urlPayloadTitle != null) up += pbString(2, urlPayloadTitle)
            out += pbBytes(7, up)
        }
        return out
    }

    private fun buildTrajectoryFileDiffProto(
        uri: String,
        original: String = "",
        modified: String = "",
        isArtifact: Boolean = false,
        isKnowledge: Boolean = false,
        firstStep: Int? = null,
        lastStep: Int? = null,
        isNoop: Boolean = false,
    ): ByteArray {
        var out = pbString(1, uri)
        if (original.isNotEmpty()) out += pbString(2, original)
        if (modified.isNotEmpty()) out += pbString(3, modified)
        if (isArtifact) out += pbVarintField(4, 1)
        if (isKnowledge) out += pbVarintField(5, 1)
        if (firstStep != null) out += pbVarintField(8, firstStep.toLong())
        if (lastStep != null) out += pbVarintField(9, lastStep.toLong())
        if (isNoop) out += pbVarintField(10, 1)
        return out
    }

    private fun buildGetConversationResponseWithArtifacts(
        conversationId: String,
        artifacts: List<ByteArray>,
        diffs: List<ByteArray> = emptyList(),
    ): ByteArray {
        var artUpdate = byteArrayOf()
        artifacts.forEachIndexed { idx, bytes ->
            artUpdate += pbVarintField(1, idx.toLong())
            artUpdate += pbBytes(2, bytes)
        }
        artUpdate += pbVarintField(3, artifacts.size.toLong())

        var agentUpdate = pbString(1, conversationId) + pbBytes(10, artUpdate)
        if (diffs.isNotEmpty()) {
            var diffUpdate = byteArrayOf()
            diffs.forEachIndexed { idx, bytes ->
                diffUpdate += pbVarintField(1, idx.toLong())
                diffUpdate += pbBytes(2, bytes)
            }
            diffUpdate += pbVarintField(3, diffs.size.toLong())
            agentUpdate += pbBytes(11, diffUpdate)
        }
        return pbString(1, conversationId) + pbBytes(2, agentUpdate)
    }

    @Test
    fun decodesAgentStateUpdateField10ArtifactsAndField11DiffsInProtobuf() {
        val plan = buildArtifactSnapshotProto(
            name = "implementation_plan.md",
            uri = "file:///home/dev/.gemini/brain/cas-1/implementation_plan.md",
            content = "# Plan",
            lastEditedSec = 1_760_000_000L,
            artifactType = 1,
            summary = "Design outline",
            version = 3,
            requestFeedback = true,
            userFacing = true,
        )
        val scratchInternal = buildArtifactSnapshotProto(
            name = "internal.md",
            uri = "file:///home/dev/.gemini/brain/cas-1/internal.md",
            content = "hidden",
            userFacing = false,
        )
        val urlBookmark = buildArtifactSnapshotProto(
            name = "PR #42.url.json",
            uri = "file:///home/dev/.gemini/brain/cas-1/PR #42.url.json",
            includeMetadata = false,
            urlPayloadUrl = "https://github.com/org/repo/pull/42",
            urlPayloadTitle = "PR #42",
        )
        val codeDiff = buildTrajectoryFileDiffProto(
            uri = "file:///workspace/src/Main.kt",
            original = "val a = 1\n",
            modified = "val a = 2\nval b = 3\n",
        )
        val artifactDiff = buildTrajectoryFileDiffProto(
            uri = "file:///home/dev/.gemini/brain/cas-1/implementation_plan.md",
            original = "old",
            modified = "new",
            isArtifact = true,
        )
        val lazyStubDiff = buildTrajectoryFileDiffProto(
            uri = "file:///workspace/src/LazyOnly.kt",
            firstStep = 2,
            lastStep = 4,
        )

        val payload = buildGetConversationResponseWithArtifacts(
            conversationId = "v1/default/jetski_remote_agents_3p_devbox/conv-1",
            artifacts = listOf(plan, scratchInternal, urlBookmark),
            diffs = listOf(codeDiff, artifactDiff, lazyStubDiff),
        )
        val decoded = ProtobufStepCodec.decodeGetConversationResponse(payload, "conv-1")

        assertTrue(decoded.hasArtifactSnapshotsUpdate)
        assertEquals(3, decoded.artifactSnapshots.size)
        assertEquals(listOf(0, 1, 2), decoded.artifactSnapshotsIndices)
        assertEquals(3, decoded.artifactSnapshotsTotalLength)

        val first = decoded.artifactSnapshots[0]
        assertEquals(ArtifactKind.IMPLEMENTATION_PLAN, first.kind)
        assertEquals("Design outline", first.summary)
        assertEquals(3, first.version)
        assertTrue(first.requestFeedback)
        assertTrue(first.userFacing)
        assertEquals(1_760_000_000_000L, first.updatedAtEpochMs)

        assertFalse(decoded.artifactSnapshots[1].userFacing, "Proto3 omitted user_facing=false must stay hidden")

        val third = decoded.artifactSnapshots[2]
        assertEquals(ArtifactKind.URL_BOOKMARK, third.kind)
        assertEquals("https://github.com/org/repo/pull/42", third.content)
        assertEquals("PR #42", third.title)
        assertTrue(third.userFacing)

        assertTrue(decoded.hasTrajectoryFileDiffsUpdate)
        assertEquals(1, decoded.trajectoryFileDiffs.size, "Artifact diffs and lazy empty stubs must be filtered out")
        assertEquals("file:///workspace/src/Main.kt", decoded.trajectoryFileDiffs[0].filePath)
        assertEquals(2, decoded.trajectoryFileDiffs[0].additions)
        assertEquals(1, decoded.trajectoryFileDiffs[0].deletions)
    }

    @Test
    fun decodesJsonStreamAgentStateUpdateArtifactsAndDiffs() {
        val raw = """
            {
              "update": {
                "artifactSnapshotsUpdate": {
                  "indices": [0, 1],
                  "totalLength": 2,
                  "artifactSnapshots": [
                    {
                      "artifactName": "walkthrough.md",
                      "artifactAbsoluteUri": "file:///brain/walkthrough.md",
                      "content": "Done",
                      "artifactMetadata": {
                        "artifactType": "ARTIFACT_TYPE_WALKTHROUGH",
                        "summary": "Summary text",
                        "userFacing": true,
                        "version": 2
                      }
                    },
                    {
                      "artifactName": "Live App.url.json",
                      "artifactAbsoluteUri": "file:///brain/Live App.url.json",
                      "urlArtifactPayload": {
                        "url": "https://example.com/app",
                        "title": "Live App"
                      }
                    }
                  ]
                },
                "trajectoryFileDiffsUpdate": {
                  "indices": [0, 1],
                  "totalLength": 2,
                  "trajectoryFileDiffs": [
                    {
                      "uri": "file:///repo/App.swift",
                      "originalContent": "let x = 1\n",
                      "modifiedContent": "let x = 2\n"
                    },
                    {
                      "uri": "file:///repo/Stub.swift",
                      "firstTouchedStepIndex": 1,
                      "lastTouchedStepIndex": 2
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val obj = json.parseToJsonElement(raw) as JsonObject
        val decoded = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(obj, "cas-desktop-1")

        assertTrue(decoded.hasArtifactSnapshotsUpdate)
        assertEquals(2, decoded.artifactSnapshots.size)
        assertEquals(ArtifactKind.WALKTHROUGH, decoded.artifactSnapshots[0].kind)
        assertEquals(ArtifactKind.URL_BOOKMARK, decoded.artifactSnapshots[1].kind)
        assertTrue(decoded.hasTrajectoryFileDiffsUpdate)
        assertEquals(1, decoded.trajectoryFileDiffs.size)
        assertEquals("file:///repo/App.swift", decoded.trajectoryFileDiffs[0].filePath)
    }

    @Test
    fun getTrajectoryFileDiffsDirectCloudCodecRoundTrips() {
        val req = DirectOnePlatformCodec.encodeGetTrajectoryFileDiffsRequest(
            conversationId = "v1/default/jetski_remote_agents_3p_devbox/abc",
            fileUris = listOf("file:///repo/A.kt", "file:///repo/B.kt"),
        )
        assertTrue(req.isNotEmpty())

        val respBytes = pbBytes(
            1,
            buildTrajectoryFileDiffProto(
                uri = "file:///repo/A.kt",
                original = "a\n",
                modified = "a\nb\n",
            ),
        ) + pbString(2, "file:///repo/Missing.kt")

        val decoded = DirectOnePlatformCodec.decodeGetTrajectoryFileDiffsResponse(respBytes)
        assertEquals(1, decoded.diffs.size)
        assertEquals("file:///repo/A.kt", decoded.diffs[0].uri)
        assertEquals("a\n", decoded.diffs[0].originalContent)
        assertEquals("a\nb\n", decoded.diffs[0].modifiedContent)
        assertEquals(listOf("file:///repo/Missing.kt"), decoded.unavailableUris)
    }

    @Test
    fun cloudGetArtifactSnapshotsUsesDirectGetConversationAndNeverProxiesToDesktop() = runTest {
        withContext(Dispatchers.Default) {
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/cloud-art-1"
            val requestedPaths = mutableListOf<String>()
            val planBytes = buildArtifactSnapshotProto(
                name = "implementation_plan.md",
                uri = "file:///home/antigravity/.gemini/brain/implementation_plan.md",
                content = "# Cloud Plan",
                artifactType = 1,
                userFacing = true,
            )
            val getConvPayload = buildGetConversationResponseWithArtifacts(
                conversationId = cloudCid,
                artifacts = listOf(planBytes),
            )
            val engine = MockEngine { request ->
                requestedPaths.add(request.url.encodedPath)
                when {
                    request.url.encodedPath.endsWith(".JetskiRemoteAgentProxyService/GetConversation") -> {
                        respond(
                            content = getConvPayload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    else -> {
                        respond(
                            content = """[5,"not_found: trajectory not found"]""",
                            status = HttpStatusCode.NotFound,
                        )
                    }
                }
            }
            val client = makeCloudRelayClient(engine)
            val snapshots = client.getArtifactSnapshots(cascadeId = cloudCid, isCloudHint = true)

            assertEquals(1, snapshots.size)
            assertEquals(ArtifactKind.IMPLEMENTATION_PLAN, snapshots[0].kind)
            assertEquals("# Cloud Plan", snapshots[0].content)
            assertTrue(
                requestedPaths.none { it.contains("ProxyCommand") || it.endsWith("/GetArtifactSnapshots") },
                "Cloud conversation must never proxy GetArtifactSnapshots to Desktop: $requestedPaths",
            )
        }
    }

    @Test
    fun cloudGetArtifactSnapshotsPreserves401UnauthorizedError() = runTest {
        withContext(Dispatchers.Default) {
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/cloud-auth-1"
            val engine = MockEngine { request ->
                assertTrue(
                    request.url.encodedPath.endsWith(".JetskiRemoteAgentProxyService/GetConversation"),
                    "Unexpected path: ${request.url.encodedPath}",
                )
                respond(
                    content = "unauthenticated",
                    status = HttpStatusCode.Unauthorized,
                )
            }
            val client = makeCloudRelayClient(engine)
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.getArtifactSnapshots(cascadeId = cloudCid, isCloudHint = true)
            }
        }
    }

    @Test
    fun cloudGetTurnDiffUsesDirectGetTrajectoryFileDiffsAndNeverFallsBackToDesktop() = runTest {
        withContext(Dispatchers.Default) {
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/cloud-diff-1"
            val requestedPaths = mutableListOf<String>()
            val diffResp = pbBytes(
                1,
                buildTrajectoryFileDiffProto(
                    uri = "file:///workspace/src/Fix.kt",
                    original = "old()\n",
                    modified = "new()\n",
                ),
            )
            val engine = MockEngine { request ->
                requestedPaths.add(request.url.encodedPath)
                when {
                    request.url.encodedPath.endsWith(".JetskiRemoteAgentProxyService/GetTrajectoryFileDiffs") -> {
                        respond(
                            content = diffResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    else -> {
                        respond(
                            content = """[5,"not_found: trajectory not found"]""",
                            status = HttpStatusCode.NotFound,
                        )
                    }
                }
            }
            val client = makeCloudRelayClient(engine)
            val diffs = client.getTurnDiff(
                cascadeId = cloudCid,
                mode = DiffCompareMode.TURN,
                stepIndex = null,
                isCloudHint = true,
            )

            assertEquals(1, diffs.size)
            assertEquals("file:///workspace/src/Fix.kt", diffs[0].filePath)
            assertEquals(1, diffs[0].additions)
            assertEquals(1, diffs[0].deletions)
            assertTrue(
                requestedPaths.none { it.contains("ProxyCommand") },
                "Cloud GetTurnDiff must never fall back to Desktop ProxyCommand: $requestedPaths",
            )
        }
    }

    @Test
    fun cloudGetTurnDiffNotFoundThrowsCloudErrorWithoutDesktopProxyFallback() = runTest {
        withContext(Dispatchers.Default) {
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/cloud-missing-1"
            val requestedPaths = mutableListOf<String>()
            val engine = MockEngine { request ->
                requestedPaths.add(request.url.encodedPath)
                respond(
                    content = "not found",
                    status = HttpStatusCode.NotFound,
                )
            }
            val client = makeCloudRelayClient(engine)
            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                client.getTurnDiff(
                    cascadeId = cloudCid,
                    mode = DiffCompareMode.TURN,
                    stepIndex = null,
                    isCloudHint = true,
                )
            }
            assertEquals(404, err.statusCode)
            assertTrue(
                requestedPaths.none { it.contains("ProxyCommand") },
                "Cloud 404 must never proxy to Desktop: $requestedPaths",
            )
        }
    }

    private fun makeCloudRelayClient(engine: MockEngine): AntigravityKmpRpcClient = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = "desktop-uuid-1",
            hostname = "mac-mini",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com",
            isOnline = true,
        ),
        sessionCookie = "SAPISID=test_sapisid_value; SID=test_sid_value",
        authUser = "0",
        resolvedInstanceUuid = "desktop-uuid-1",
        relayApiKey = "test-relay-api-key",
        httpClientOverride = HttpClient(engine),
    )
}
