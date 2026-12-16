package dev.antigravity.shared.protocol

import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OperationDiagnosticTraceAndCapabilityTest {

    @Test
    fun operationTraceCorrelatesAttemptsWithAnonymizedTagsAndZeroLeakage() {
        val trace = OperationDiagnosticTrace(maxRecords = 16)
        val opId = trace.nextOperationId()
        val rawCascadeId = "secret-session-uuid-987654321"
        val rawHost = "dev-workstation-01.local"

        val cTag = OperationDiagnosticTrace.anonymizeTag("c", rawCascadeId)
        val hTag = OperationDiagnosticTrace.anonymizeTag("h", rawHost)
        assertNotEquals(rawCascadeId, cTag)
        assertNotEquals(rawHost, hTag)
        assertTrue(cTag!!.startsWith("c#"))
        assertTrue(hTag!!.startsWith("h#"))

        trace.record(
            DiagnosticEventRecord(
                opId = opId,
                timestampEpochMs = 10_000L,
                operationKind = DiagnosticOperationKind.PAGE_EARLIER,
                channel = DiagnosticChannel.CLOUD_RELAY,
                method = "GetCascadeTrajectorySteps(proto)",
                attempt = 1,
                conversationTag = cTag,
                hostTag = hTag,
                timings = DiagnosticPhaseTimings(totalMs = 1_250L, ttfbMs = 900L, decodeMs = 45L),
                stepRange = DiagnosticStepRange(
                    requestedStart = 3601,
                    requestedEndExclusive = 3651,
                    returnedStart = 3601,
                    returnedEndExclusive = 3651,
                    returnedCount = 50,
                    totalLength = 3701,
                ),
                wireBytes = 14_200,
                decodedBytes = 42_600,
                stateTransition = "merged-page",
            ),
        )
        trace.recordHistoryFetch(isFullHistory = false)
        trace.recordCacheLookup(CacheLookupTier.L1_MEMORY)
        trace.recordCacheLookup(CacheLookupTier.L2_DISK)
        trace.recordPoolReset("foreground", includeStreaming = true)

        val report = trace.formatReportLines(nowMs = 12_000L).joinToString("\n")
        assertTrue(report.contains(opId))
        assertTrue(report.contains("req=[3601,3651) ret=[3601,3651)/3701"))
        assertTrue(report.contains("boundedPages=1 fullHistory=0"))
        assertTrue(report.contains("foreground(all)=1"))
        assertFalse(report.contains(rawCascadeId))
        assertFalse(report.contains(rawHost))
    }

    @Test
    fun failureTaxonomyDistinguishesAllRequiredCategories() {
        assertEquals(
            DiagnosticFailureCategory.LOCAL_OFFLINE_BLOCKED to null,
            OperationDiagnosticTrace.classifyThrowable(IllegalStateException("any"), isOfflineBlocked = true),
        )
        assertEquals(
            DiagnosticFailureCategory.CANCELLED to null,
            OperationDiagnosticTrace.classifyThrowable(CancellationException("user cancelled")),
        )
        assertEquals(
            DiagnosticFailureCategory.AUTH_ERROR to 401,
            OperationDiagnosticTrace.classifyThrowable(AntigravityRpcError.Unauthorized("expired")),
        )
        assertEquals(
            DiagnosticFailureCategory.AUTH_ERROR to 403,
            OperationDiagnosticTrace.classifyThrowable(AntigravityRpcError.HttpError(403, "forbidden")),
        )
        assertEquals(
            DiagnosticFailureCategory.TUNNEL_UNAVAILABLE to 503,
            OperationDiagnosticTrace.classifyThrowable(
                AntigravityRpcError.HttpError(503, "tunnel session closed"),
            ),
        )
        assertEquals(
            DiagnosticFailureCategory.CLIENT_TIMEOUT to 504,
            OperationDiagnosticTrace.classifyThrowable(
                AntigravityRpcError.HttpError(504, "Client timeout after 12000ms"),
            ),
        )
        assertEquals(
            DiagnosticFailureCategory.HTTP_ERROR to 504,
            OperationDiagnosticTrace.classifyThrowable(
                AntigravityRpcError.HttpError(504, "Gateway Deadline Exceeded"),
            ),
        )
        assertEquals(
            DiagnosticFailureCategory.PROTOCOL_UNSUPPORTED to 501,
            OperationDiagnosticTrace.classifyThrowable(
                AntigravityRpcError.HttpError(501, "unimplemented method"),
            ),
        )
        assertEquals(
            DiagnosticFailureCategory.DECODE_ERROR to null,
            OperationDiagnosticTrace.classifyThrowable(AntigravityRpcError.DecodingError("bad proto")),
        )
        assertEquals(
            DiagnosticFailureCategory.TRANSPORT_ERROR to null,
            OperationDiagnosticTrace.classifyThrowable(RuntimeException("connection reset by peer")),
        )
    }

    @Test
    fun pageUpdateResponseClassificationAndVersionReset() {
        assertEquals(
            AgentStatePageUpdateSemantics.DELTA_ONLY,
            HostCapabilityProfile.classifyPageUpdateResponse(
                requestedStart = 3601,
                requestedEndExclusive = 3651,
                previousMinIndex = 3651,
                previousMaxIndex = 3700,
                returnedIndices = (3601 until 3651).toList(),
            ),
        )
        assertEquals(
            AgentStatePageUpdateSemantics.CUMULATIVE_SNAPSHOT,
            HostCapabilityProfile.classifyPageUpdateResponse(
                requestedStart = 3601,
                requestedEndExclusive = 3651,
                previousMinIndex = 3651,
                previousMaxIndex = 3700,
                returnedIndices = (3601..3700).toList(),
            ),
        )
        assertEquals(
            AgentStatePageUpdateSemantics.REPLACE_WINDOW,
            HostCapabilityProfile.classifyPageUpdateResponse(
                requestedStart = 50,
                requestedEndExclusive = 100,
                previousMinIndex = null,
                previousMaxIndex = null,
                returnedIndices = (50 until 100).toList(),
            ),
        )

        val profile = HostCapabilityProfile(hostKey = "host-a", reportedVersion = "2.38.0")
            .recordPageUpdateSemantics(AgentStatePageUpdateSemantics.CUMULATIVE_SNAPSHOT)
            .recordNegativeStreamStartSupport(true)
            .recordStepOffsetIgnored(true)

        assertEquals(AgentStatePageUpdateSemantics.CUMULATIVE_SNAPSHOT, profile.pageUpdateSemantics)
        assertEquals(true, profile.supportsNegativeStreamStartIndex)
        assertTrue(profile.stepOffsetIgnored)

        val upgraded = profile.updateReportedVersion("2.39.0")
        assertEquals(AgentStatePageUpdateSemantics.UNKNOWN, upgraded.pageUpdateSemantics)
        assertNull(upgraded.supportsNegativeStreamStartIndex)
        assertFalse(upgraded.stepOffsetIgnored)
    }
}
