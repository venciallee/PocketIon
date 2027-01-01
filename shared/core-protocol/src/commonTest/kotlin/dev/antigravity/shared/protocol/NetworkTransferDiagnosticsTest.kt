package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetworkTransferDiagnosticsTest {

    @Test
    fun belowOneMiBIsIgnoredAndAtOrAboveIsRecordedAnonymized() {
        val diag = NetworkTransferDiagnostics(maxRecords = 4)
        val below = diag.recordIfLarge(
            channel = DiagnosticChannel.CLOUD_RELAY,
            method = "GetCascadeTrajectorySteps",
            targetRaw = "host-secret-uuid-1234",
            cascadeIdRaw = "cascade-secret-id-5678",
            requestBytes = 256L,
            responseBytes = NetworkTransferDiagnostics.LARGE_TRANSFER_THRESHOLD_BYTES - 1L,
            durationMs = 420L,
            httpStatus = 200,
            outcome = "ok",
            nowMs = 10_000L,
        )
        assertNull(below)
        assertTrue(diag.recordsSnapshot().isEmpty())
        assertTrue(diag.formatReportLines(10_500L).isEmpty())

        val line = diag.recordIfLarge(
            channel = DiagnosticChannel.CLOUD_RELAY,
            method = "GetCascadeTrajectorySteps",
            targetRaw = "host-secret-uuid-1234",
            cascadeIdRaw = "cascade-secret-id-5678",
            requestBytes = 512L,
            responseBytes = 1_572_864L, // 1.5 MiB
            durationMs = 1_500L,
            httpStatus = 200,
            outcome = "ok",
            nowMs = 10_000L,
        )
        assertNotNull(line)
        assertTrue("NetTransfer done ch=relay method=GetCascadeTrajectorySteps" in line, line)
        assertTrue("resp=1.5MB" in line, line)
        assertTrue("rate=1024KB/s" in line, line)
        assertFalse("host-secret-uuid-1234" in line, line)
        assertFalse("cascade-secret-id-5678" in line, line)

        val report = diag.formatReportLines(12_000L).joinToString("\n")
        assertTrue("Large Transfers (>=1MB, 1/1):" in report, report)
        assertTrue("[-2s] relay/GetCascadeTrajectorySteps" in report, report)
        assertTrue("resp=1.5MB (1572864B)" in report, report)
        assertTrue("c#" in report && "h#" in report, report)
        assertFalse("host-secret-uuid-1234" in report, report)
        assertFalse("cascade-secret-id-5678" in report, report)
    }

    @Test
    fun progressTrackerEmitsEveryMiBAndCapsMilestones() {
        var nowMs = 1_000L
        val emitted = mutableListOf<Triple<Long, Long, Long>>()
        val tracker = LargeTransferProgressTracker(
            startedAtMs = nowMs,
            clockMs = { nowMs },
            stepBytes = 1_048_576L,
            maxMilestones = 3,
        ) { bytes, elapsed, rate ->
            emitted.add(Triple(bytes, elapsed, rate))
        }

        tracker.onTotalBytes(512 * 1024L)
        assertTrue(emitted.isEmpty())

        nowMs = 2_000L
        tracker.onTotalBytes(1_048_576L)
        assertEquals(1, emitted.size)
        assertEquals(1_048_576L, emitted[0].first)
        assertEquals(1_000L, emitted[0].second)
        assertEquals(1_024L, emitted[0].third)

        nowMs = 3_000L
        tracker.onTotalBytes(1_500_000L)
        assertEquals(1, emitted.size)

        nowMs = 4_000L
        tracker.onTotalBytes(2_200_000L)
        assertEquals(2, emitted.size)

        nowMs = 5_000L
        tracker.onTotalBytes(3_500_000L)
        assertEquals(3, emitted.size)

        // Capped at maxMilestones = 3
        nowMs = 6_000L
        tracker.onTotalBytes(5_000_000L)
        assertEquals(3, emitted.size)
    }

    @Test
    fun relayTraceSurfacesFastLargeTransfersAndRequestSizeSummary() {
        val trace = RelayNetworkTrace()
        trace.onAttemptFinished(
            RelayRequestSample(
                method = "SendUserCascadeMessage",
                startedAtEpochMs = 5_000L,
                durationMs = 350L, // fast (< 1000ms), but >= 1 MiB request
                outcome = RelayRequestOutcome.OK,
                httpStatus = 200,
                requestBytes = 1_200_000,
                responseBytes = 128,
                targetTag = "h#deadbeef",
                wireId = 7L,
                exchange = RelayExchange(
                    elapsedMs = 350L,
                    status = 200,
                    headersAtMs = 320L,
                    firstBodyAtMs = 345L,
                    bytes = 128L,
                    failure = null,
                ),
            ),
        )

        val report = trace.formatReportLines(6_000L).joinToString("\n")
        assertTrue("req~1171KB" in report, report)
        assertTrue("Relay attempts" in report, report)
        assertTrue("reqB=1200000" in report, report)
    }

    @Test
    fun directLanLargePullAndMessageSendRecordDiagnosticsWithoutLeakingSecrets() = runTest {
        val largeContent = "a".repeat(1_200_000)
        val largeJsonResponse = """{"steps":[],"padding":"$largeContent"}"""
        val mockEngine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/GetCascadeTrajectorySteps") -> respond(
                    content = largeJsonResponse,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
                path.endsWith("/SendUserCascadeMessage") -> respond(
                    content = """{}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
                else -> respond(
                    content = """{}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        }
        val httpClient = HttpClient(mockEngine)
        val host = RemoteHostInstance(
            instanceId = "lan-host-secret-999",
            hostname = "Dev Mac",
            endpointUrl = "https://127.0.0.1:42424",
            channel = RemoteConnectionChannel.DIRECT_HOST,
        )
        val client = AntigravityKmpRpcClient(
            host = host,
            httpClientOverride = httpClient,
        )
        val isolatedOpTrace = OperationDiagnosticTrace()
        val isolatedTransferDiag = NetworkTransferDiagnostics()
        client.operationTrace = isolatedOpTrace
        client.transferDiagnostics = isolatedTransferDiag

        try {
            // 1. Direct LAN large (>1 MiB) response pull via callUnaryJson
            client.callUnaryJson(
                method = "GetCascadeTrajectorySteps",
                body = kotlinx.serialization.json.buildJsonObject {},
            )
            val largeRecords = isolatedTransferDiag.recordsSnapshot()
            assertEquals(1, largeRecords.size)
            assertEquals(DiagnosticChannel.DIRECT_HOST, largeRecords.single().channel)
            assertEquals("GetCascadeTrajectorySteps", largeRecords.single().method)
            assertTrue(largeRecords.single().responseBytes >= NetworkTransferDiagnostics.LARGE_TRANSFER_THRESHOLD_BYTES)

            val protoTraceAfterPull = client.recentProtocolDiagnosticsSnapshot().joinToString("\n")
            assertTrue("NetTransfer progress ch=direct method=GetCascadeTrajectorySteps" in protoTraceAfterPull, protoTraceAfterPull)
            assertTrue("NetTransfer done ch=direct method=GetCascadeTrajectorySteps" in protoTraceAfterPull, protoTraceAfterPull)
            assertFalse("lan-host-secret-999" in protoTraceAfterPull, protoTraceAfterPull)

            // 2. Message send records SEND_MESSAGE in OperationDiagnosticTrace and ChatSend in protocol trace
            val secretPrompt = "SUPER_SECRET_USER_PROMPT_DO_NOT_LOG"
            val secretCascade = "cascade-raw-id-secret-xyz"
            client.sendUserCascadeMessage(
                cascadeId = secretCascade,
                message = secretPrompt,
            )
            val sendEvents = isolatedOpTrace.recordsSnapshot().filter {
                it.operationKind == DiagnosticOperationKind.SEND_MESSAGE
            }
            assertEquals(1, sendEvents.size)
            assertEquals(DiagnosticChannel.DIRECT_HOST, sendEvents.single().channel)
            assertEquals("SendUserCascadeMessage", sendEvents.single().method)
            assertTrue(sendEvents.single().wireBytes > secretPrompt.length)
            assertEquals(DiagnosticFailureCategory.NONE, sendEvents.single().failureCategory)

            val protoTraceAfterSend = client.recentProtocolDiagnosticsSnapshot().joinToString("\n")
            assertTrue("ChatSend SendMsg ok c#" in protoTraceAfterSend, protoTraceAfterSend)
            assertTrue("req=" in protoTraceAfterSend, protoTraceAfterSend)
            assertFalse(secretPrompt in protoTraceAfterSend, protoTraceAfterSend)
            assertFalse(secretCascade in protoTraceAfterSend, protoTraceAfterSend)
        } finally {
            client.close()
            httpClient.close()
        }
    }
}
