package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.statusNotesOf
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
import kotlin.test.assertNull

/** What is read from the lines a computer sends for a conversation and for an automation. */
class ComputerLinesTest {

    /** The same check as in `ConversationStatusNotesTests.swift`. */
    @Test
    fun noLineThatTheAppMakesForAStateAddsAnythingToIt() {
        val work = listOf(Triple(false, 0, false), Triple(true, 0, false), Triple(false, 1, false), Triple(false, 3, false), Triple(false, 0, true))
        for (status in CortexStepStatus.entries) for (steps in listOf(0, 1, 18)) for ((unread, tasks, helpers) in work) {
            val line = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                status = status, stepCount = steps, isUnread = unread,
                isBackgroundWorking = tasks > 0, backgroundTaskCount = tasks, hasRunningSubagents = helpers,
            )
            assertNull(statusNotesOf(line), line)
        }
    }

    @Test
    fun theInstructionsOfAnAutomationAreReadInBothForms() = runTest {
        assertEquals("Summarize open pull requests", promptOf(""""agentapi","new-conversation","--model=pro","--","Summarize open pull requests""""))
        // Saved by an older version: without `--`. Its title in their place would be saved over the instructions.
        assertEquals("Summarize open pull requests", promptOf(""""agentapi","new-conversation","Summarize open pull requests""""))
        assertEquals(
            "Summarize open pull requests",
            promptOf(""""agentapi","new-conversation","--model","pro","--title=Pull requests","Summarize open pull requests""""),
        )
        assertEquals("Nightly", promptOf(""""agentapi","new-conversation""""))
    }

    private suspend fun promptOf(args: String): String {
        val sidecars = """{"sidecars":[{"sidecarId":"nightly-1","status":"SIDECAR_STATUS_RUNNING",
            "config":{"builtin":"schedule","displayName":"Nightly","args":["0 9 * * *",$args]},"userConfig":{"enabled":true}}]}"""
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "inst-1", hostname = "demo-mac", endpointUrl = "http://localhost:42111",
                channel = RemoteConnectionChannel.DIRECT_HOST, isOnline = true,
            ),
            httpClientOverride = HttpClient(
                MockEngine {
                    respond(
                        if (it.url.encodedPath.endsWith("/GetSidecars")) sidecars else "{}",
                        HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
        )
        return withContext(Dispatchers.Default) { client.listAutomations().single().prompt }
    }
}
