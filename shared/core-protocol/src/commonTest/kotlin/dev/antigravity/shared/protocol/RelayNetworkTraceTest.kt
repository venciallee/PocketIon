package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RelayNetworkTraceTest {

    private fun sample(
        method: String = "GetCascadeTrajectorySteps",
        durationMs: Long = 200L,
        outcome: RelayRequestOutcome = RelayRequestOutcome.OK,
        httpStatus: Int? = 200,
        isHostTunnelUnavailable: Boolean = false,
    ) = RelayRequestSample(
        method = method,
        startedAtEpochMs = 1_000L,
        durationMs = durationMs,
        outcome = outcome,
        httpStatus = httpStatus,
        isHostTunnelUnavailable = isHostTunnelUnavailable,
    )

    @Test
    fun testFastSuccessAndFastApplicationErrorsDoNotWarrantProbe() {
        assertFalse(RelayNetworkTrace.shouldProbe(sample(durationMs = 211L)))
        assertFalse(
            RelayNetworkTrace.shouldProbe(
                sample(durationMs = 222L, outcome = RelayRequestOutcome.SERVER_ERROR, httpStatus = 404),
            ),
        )
    }

    @Test
    fun testSlowTimedOutOrTunnelFailuresWarrantProbe() {
        assertTrue(RelayNetworkTrace.shouldProbe(sample(durationMs = 1_000L)))
        assertTrue(
            RelayNetworkTrace.shouldProbe(
                sample(outcome = RelayRequestOutcome.CLIENT_TIMEOUT, httpStatus = null),
            ),
        )
        assertTrue(
            RelayNetworkTrace.shouldProbe(
                sample(outcome = RelayRequestOutcome.TRANSPORT_ERROR, httpStatus = null),
            ),
        )
        assertTrue(
            RelayNetworkTrace.shouldProbe(
                sample(outcome = RelayRequestOutcome.SERVER_ERROR, httpStatus = 503),
            ),
        )
        assertTrue(
            RelayNetworkTrace.shouldProbe(
                sample(
                    outcome = RelayRequestOutcome.SERVER_ERROR,
                    httpStatus = 400,
                    isHostTunnelUnavailable = true,
                ),
            ),
        )
    }

    @Test
    fun testClassifyAttributesTheSlowHop() {
        assertEquals(
            RelaySegmentVerdict.PHONE_TO_RELAY_SLOW,
            RelayNetworkTrace.classify(null, null, null, false),
        )
        assertEquals(
            RelaySegmentVerdict.PHONE_TO_RELAY_SLOW,
            RelayNetworkTrace.classify(1_800L, RelayInstanceStatus.CONNECTED, 2_000L, false),
        )
        assertEquals(
            RelaySegmentVerdict.HOST_TUNNEL_DOWN,
            RelayNetworkTrace.classify(210L, RelayInstanceStatus.CONNECTED, 240L, true),
        )
        assertEquals(
            RelaySegmentVerdict.HOST_TUNNEL_DOWN,
            RelayNetworkTrace.classify(210L, RelayInstanceStatus.DISCONNECTED, null, false),
        )
        assertEquals(
            RelaySegmentVerdict.HOST_TUNNEL_SLOW,
            RelayNetworkTrace.classify(210L, RelayInstanceStatus.CONNECTED, null, false),
        )
        assertEquals(
            RelaySegmentVerdict.HOST_TUNNEL_SLOW,
            RelayNetworkTrace.classify(210L, RelayInstanceStatus.CONNECTED, 6_300L, false),
        )
        assertEquals(
            RelaySegmentVerdict.REQUEST_HEAVY_OR_QUEUED,
            RelayNetworkTrace.classify(210L, RelayInstanceStatus.CONNECTED, 430L, false),
        )
    }

    @Test
    fun testAnsweringTunnelOutranksStaleDisconnectedListing() {
        assertEquals(
            RelaySegmentVerdict.REQUEST_HEAVY_OR_QUEUED,
            RelayNetworkTrace.classify(210L, RelayInstanceStatus.DISCONNECTED, 430L, false),
        )
    }

    @Test
    fun testProbeSlotGatedByEnableFlagSpacingAndSingleRunner() {
        val trace = RelayNetworkTrace()
        val slow = sample(durationMs = 5_000L)

        assertFalse(trace.tryBeginProbe(slow, nowMs = 0L), "disabled by default")

        trace.isSegmentProbeEnabled = true
        assertFalse(trace.tryBeginProbe(sample(durationMs = 100L), nowMs = 0L), "fast request")
        assertTrue(trace.tryBeginProbe(slow, nowMs = 0L))
        assertFalse(trace.tryBeginProbe(slow, nowMs = 15_000L), "previous probe still running")

        trace.finishProbe(null)
        assertFalse(trace.tryBeginProbe(slow, nowMs = 9_999L), "inside the spacing window")
        assertTrue(trace.tryBeginProbe(slow, nowMs = 10_000L))
    }

    @Test
    fun testUnreleasedProbeSlotExpires() {
        val trace = RelayNetworkTrace()
        trace.isSegmentProbeEnabled = true
        val slow = sample(durationMs = 5_000L)

        assertTrue(trace.tryBeginProbe(slow, nowMs = 0L))
        assertFalse(trace.tryBeginProbe(slow, nowMs = RelayNetworkTrace.PROBE_STALE_AFTER_MS - 1))
        assertTrue(trace.tryBeginProbe(slow, nowMs = RelayNetworkTrace.PROBE_STALE_AFTER_MS))
    }

    @Test
    fun testSamplesBoundedAndInFlightNeverNegative() {
        val trace = RelayNetworkTrace(maxSamples = 3)
        assertEquals(0, trace.onAttemptStarted())
        assertEquals(1, trace.onAttemptStarted())
        repeat(5) { index -> trace.onAttemptFinished(sample(durationMs = index.toLong())) }

        assertEquals(listOf(2L, 3L, 4L), trace.samplesSnapshot().map { it.durationMs })
        assertEquals(0, trace.inFlightCount)
        trace.onAttemptAbandoned()
        assertEquals(0, trace.inFlightCount)
    }

    @Test
    fun testPercentileUsesNearestRank() {
        val durations = (1L..20L).toList()
        assertEquals(10L, RelayNetworkTrace.percentile(durations, 50))
        assertEquals(19L, RelayNetworkTrace.percentile(durations, 95))
        assertEquals(7L, RelayNetworkTrace.percentile(listOf(7L), 95))
        assertEquals(0L, RelayNetworkTrace.percentile(emptyList(), 50))
    }

    @Test
    fun testReportSeparatesDeviceTimeoutFromRelayErrorAndNamesSlowHop() {
        val trace = RelayNetworkTrace()
        assertTrue(trace.formatReportLines(nowMs = 0L).isEmpty())

        val timedOut = RelayRequestSample(
            method = "SendUserCascadeMessage",
            startedAtEpochMs = 1_000L,
            durationMs = 20_011L,
            outcome = RelayRequestOutcome.CLIENT_TIMEOUT,
            inFlightAtStart = 3,
        )
        trace.onAttemptStarted()
        trace.onAttemptFinished(timedOut)
        trace.onAttemptStarted()
        trace.onAttemptFinished(
            sample(
                method = "LoadTrajectory",
                durationMs = 211L,
                outcome = RelayRequestOutcome.SERVER_ERROR,
                httpStatus = 500,
            ),
        )
        trace.finishProbe(
            RelaySegmentProbeResult(
                trigger = timedOut,
                probedAtEpochMs = 22_000L,
                relayRttMs = 212L,
                relayHostStatus = RelayInstanceStatus.CONNECTED,
                hostRttMs = 6_332L,
                isHostTunnelUnavailable = false,
                verdict = RelaySegmentVerdict.HOST_TUNNEL_SLOW,
            ),
        )

        val report = trace.formatReportLines(nowMs = 64_000L).joinToString("\n")

        assertTrue("SendUserCascadeMessage n=1" in report, report)
        assertTrue("client-timeout=1" in report, report)
        assertTrue("LoadTrajectory n=1" in report && "http-error=1" in report, report)
        assertTrue("[-42s] SendUserCascadeMessage 20011ms client-timeout inflight=3" in report, report)
        assertTrue("phone-relay=212ms host=CONNECTED" in report, report)
        assertTrue("via-tunnel=6332ms (hop~6120ms)" in report, report)
        assertTrue("host-tunnel-slow=1" in report, report)
        assertFalse("504" in report, "a device-side timeout must not be reported as HTTP 504: $report")
    }

    @Test
    fun testTunnelUnavailableAnswerTriggersProbeBlamingDesktopTunnel() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["demo-agent","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond(
                            content = """[9,"tunnel not found"]""",
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.OK)
                }
            }
            val trace = RelayNetworkTrace().apply { isSegmentProbeEnabled = true }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "demo-agent",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                ),
                sessionCookie = "SAPISID=sample_cookie; SID=sample_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.relayNetworkTrace = trace

            // Only the recorded attempt matters here; whether the read itself throws is covered elsewhere.
            try {
                client.getWorkspaceInfos()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // expected: the relay answered `tunnel not found`
            }

            withTimeout(5_000L) {
                while (trace.probesSnapshot().isEmpty()) delay(20L)
            }
            val probe = assertNotNull(trace.probesSnapshot().firstOrNull())
            assertEquals(RelaySegmentVerdict.HOST_TUNNEL_DOWN, probe.verdict)
            assertTrue(probe.isHostTunnelUnavailable)
            assertEquals(RelayInstanceStatus.CONNECTED, probe.relayHostStatus)
            assertNotNull(probe.relayRttMs)
            assertTrue(trace.samplesSnapshot().all { it.isHostTunnelUnavailable && it.httpStatus == 400 })
            client.close()
        }
    }
}
