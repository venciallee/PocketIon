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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a computer sends without a time still counts, and nobody makes up a time for it. */
class RowWithoutTimeProtocolTest {
    private val knownMs = 1_700_000_000_000L

    private fun client(answer: (path: String) -> String = { "{}" }) = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = "inst-1", hostname = "demo-mac", endpointUrl = "http://localhost:42111",
            channel = RemoteConnectionChannel.DIRECT_HOST, isOnline = true,
        ),
        httpClientOverride = HttpClient(
            MockEngine { respond(answer(it.url.encodedPath), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
        ),
    )

    private fun row(status: CortexStepStatus, updatedAtMs: Long, isUnread: Boolean = false, viewedAtMs: Long? = null) = CascadeSummary(
        cascadeId = "cas-1", title = "Add a test", projectSlug = "demo", workspaceUri = "file:///Users/dev/demo", status = status,
        stepCount = 4, updatedAtEpochMs = updatedAtMs, isUnread = isUnread, lastUserViewTimeEpochMs = viewedAtMs, hasExplicitStatus = true,
    )

    private fun merge(existing: CascadeSummary, incoming: CascadeSummary): CascadeSummary {
        val rows = linkedMapOf(existing.cascadeId to existing)
        client().mergeSummaryInto(incoming, rows)
        return rows.values.single()
    }

    @Test
    fun aRunThatStartsOrEndsWithoutATimeIsSeen() {
        val started = merge(row(CortexStepStatus.DONE, knownMs), row(CortexStepStatus.IN_PROGRESS, 0L))
        assertEquals(CortexStepStatus.IN_PROGRESS, started.status)
        assertEquals(knownMs, started.updatedAtEpochMs)

        val ended = merge(row(CortexStepStatus.IN_PROGRESS, knownMs), row(CortexStepStatus.DONE, 0L))
        assertEquals(CortexStepStatus.DONE, ended.status)
        assertEquals(knownMs, ended.updatedAtEpochMs)
    }

    @Test
    fun anUnreadRowStaysUnreadWithoutATime() {
        val viewedBefore = knownMs - 5_000L
        val known = row(CortexStepStatus.DONE, knownMs, isUnread = true, viewedAtMs = viewedBefore)
        assertTrue(merge(known, row(CortexStepStatus.DONE, 0L, isUnread = true)).isUnread)

        val withoutAnyTime = row(CortexStepStatus.DONE, 0L, isUnread = true, viewedAtMs = viewedBefore)
        val merged = merge(withoutAnyTime, row(CortexStepStatus.DONE, 0L, isUnread = true))
        assertTrue(merged.isUnread)
        assertEquals(0L, merged.updatedAtEpochMs)
    }

    @Test
    fun aReadRowDoesNotTurnUnreadBecauseItCameWithoutATime() {
        val read = row(CortexStepStatus.DONE, knownMs, viewedAtMs = knownMs)
        assertFalse(merge(read, row(CortexStepStatus.DONE, 0L)).isUnread)
    }

    @Test
    fun anAutomationThatFailedSaysOnlyFailed() = runTest {
        withContext(Dispatchers.Default) {
            val automation = """{"sidecars":[{"sidecarId":"nightly-1","status":"SIDECAR_STATUS_BACKOFF",
                "config":{"builtin":"schedule","displayName":"Nightly","args":["0 9 * * *","agentapi","new-conversation","--","Check"]},
                "userConfig":{"enabled":true}}]}"""
            val item = client { path -> if (path.endsWith("/GetSidecars")) automation else "{}" }.listAutomations().single()
            assertEquals("Failed", item.lastRunText)
            assertTrue(item.needsReview)
        }
    }
}
