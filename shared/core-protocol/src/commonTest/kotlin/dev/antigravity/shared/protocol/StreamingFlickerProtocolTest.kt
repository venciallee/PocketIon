package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StreamingFlickerProtocolTest {

    private fun makeClient(): Pair<AntigravityKmpRpcClient, HttpClient> {
        val mockHttp = HttpClient(
            MockEngine {
                respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "inst-active",
                hostname = "dev-host-a",
                endpointUrl = "http://localhost:42111",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                isOnline = true,
            ),
            httpClientOverride = mockHttp,
        )
        return client to mockHttp
    }

    @Test
    fun mergeSummaryIntoPrioritizesActiveStatusOverPeerIdleAtEqualStepCount() {
        val (client, mockHttp) = makeClient()
        try {
            val cid = "cas-multi-window"
            val active = CascadeSummary(
                cascadeId = cid,
                title = "Fix streaming flicker",
                projectSlug = "sample-repo",
                workspaceUri = "file:///Users/dev/sample-repo",
                branchName = "main",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 12,
                updatedAtEpochMs = 1_700_000_000_000L,
                originInstanceUuid = "inst-active",
                originHostName = "dev-host-a",
                hasExplicitStatus = true,
            )
            val peerIdle = active.copy(
                status = CortexStepStatus.UNSPECIFIED,
                updatedAtEpochMs = 1_700_000_001_000L,
                originInstanceUuid = "inst-peer",
                originHostName = "dev-host-b",
                hasExplicitStatus = true,
            )

            val map = linkedMapOf(cid to active)
            client.mergeSummaryInto(peerIdle, map)
            val merged = assertNotNull(map[cid])
            assertEquals(CortexStepStatus.IN_PROGRESS, merged.status)
            assertEquals("inst-active", merged.originInstanceUuid)
            assertEquals("dev-host-a", merged.originHostName)

            // Reverse order: peer IDLE arrives first, then active IN_PROGRESS overrides and claims origin.
            val reverseMap = linkedMapOf(cid to peerIdle)
            client.mergeSummaryInto(active, reverseMap)
            val mergedReverse = assertNotNull(reverseMap[cid])
            assertEquals(CortexStepStatus.IN_PROGRESS, mergedReverse.status)
            assertEquals("inst-active", mergedReverse.originInstanceUuid)
            assertEquals("dev-host-a", mergedReverse.originHostName)
        } finally {
            mockHttp.close()
        }
    }

    @Test
    fun omittedStatusPartialDeltaDoesNotClobberInProgress() {
        val (client, mockHttp) = makeClient()
        try {
            val cid = "cas-partial-delta"
            val partialJson = Json.parseToJsonElement(
                """
                {
                  "summary": "Partial delta title",
                  "stepCount": 14,
                  "lastModifiedTime": "2026-12-21T10:00:00Z"
                }
                """.trimIndent(),
            )
            val decodedPartial = assertNotNull(
                JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                    cascadeId = cid,
                    value = partialJson,
                    originInstanceUuid = "inst-active",
                    originHostName = "dev-host-a",
                ),
            )
            assertFalse(decodedPartial.hasExplicitStatus)
            assertEquals(CortexStepStatus.UNSPECIFIED, decodedPartial.status)

            val existing = CascadeSummary(
                cascadeId = cid,
                title = "Partial delta title",
                projectSlug = "sample-repo",
                workspaceUri = "file:///Users/dev/sample-repo",
                branchName = "main",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 14,
                updatedAtEpochMs = 1_700_000_000_000L,
                originInstanceUuid = "inst-active",
                originHostName = "dev-host-a",
                hasExplicitStatus = true,
            )
            val map = linkedMapOf(cid to existing)
            client.mergeSummaryInto(decodedPartial, map)
            val merged = assertNotNull(map[cid])
            assertEquals(CortexStepStatus.IN_PROGRESS, merged.status)
            assertTrue(merged.hasExplicitStatus)

            // Explicit IDLE status sets hasExplicitStatus == true.
            val explicitIdleJson = Json.parseToJsonElement(
                """
                {
                  "summary": "Explicit idle",
                  "status": "CASCADE_RUN_STATUS_IDLE",
                  "stepCount": 15,
                  "lastModifiedTime": "2026-12-21T10:00:05Z"
                }
                """.trimIndent(),
            )
            val decodedExplicit = assertNotNull(
                JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                    cascadeId = cid,
                    value = explicitIdleJson,
                ),
            )
            assertTrue(decodedExplicit.hasExplicitStatus)
        } finally {
            mockHttp.close()
        }
    }
}
