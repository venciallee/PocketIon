package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

/** The computer creates an automation, then refuses its project or turning it on. Parity with `AutomationSetupIssueTests.swift`. */
class AutomationSetupIssueTest {
    @Test
    fun anAutomationThatCouldNotBeTurnedOnIsPausedAndSaysWhy() = eachChannel { channel ->
        val computer = Computer(channel, refuses = mapOf(ENABLE to HttpStatusCode.InternalServerError))

        val created = computer.create(projectId = "p1")

        assertFalse(created.isEnabled)
        assertEquals(AutomationSectionKind.PAUSED, created.section)
        assertEquals("Paused", created.nextRunText)
        assertEquals("p1", created.projectId)
        val issue = assertNotNull(created.setupIssue)
        assertEquals(created.id, issue.automationId)
        assertEquals("Drink Water", issue.title)
        assertTrue(issue.isNotEnabled)
        assertNull(issue.missingProject)
        assertEquals("sidecar is busy", issue.detail)
        assertEquals(1, computer.actions.value.count { it == "SIDECAR_ACTION_CREATE" })
    }

    @Test
    fun aProjectTheComputerRefusedIsNotShownAsSet() = eachChannel { channel ->
        val computer = Computer(channel, refuses = mapOf(SET_PROJECT to HttpStatusCode.InternalServerError))

        val created = computer.create(projectId = "p1")

        assertTrue(created.isEnabled)
        assertEquals(AutomationSectionKind.SCHEDULED, created.section)
        assertNull(created.projectId)
        assertEquals("This Computer", created.projectSlug)
        assertTrue(created.scheduleSummary.startsWith("This Computer · "), created.scheduleSummary)
        val issue = assertNotNull(created.setupIssue)
        assertEquals("ledger-svc", issue.missingProject)
        assertFalse(issue.isNotEnabled)
    }

    @Test
    fun allProjectsCanBeRefusedToo() = eachChannel { channel ->
        val computer = Computer(channel, refuses = mapOf(SET_ALL_PROJECTS to HttpStatusCode.InternalServerError))

        val created = computer.create(projectSlug = "All projects", allProjects = true)

        assertFalse(created.allProjects)
        assertEquals("This Computer", created.projectSlug)
        assertEquals("All projects", created.setupIssue?.missingProject)
    }

    @Test
    fun bothCanBeRefused() = eachChannel { channel ->
        val refusal = HttpStatusCode.InternalServerError
        val computer = Computer(channel, refuses = mapOf(SET_PROJECT to refusal, ENABLE to refusal))

        val created = computer.create(projectId = "p1")

        assertFalse(created.isEnabled)
        assertNull(created.projectId)
        assertEquals("ledger-svc", created.setupIssue?.missingProject)
        assertEquals(true, created.setupIssue?.isNotEnabled)
    }

    @Test
    fun aProjectThatIsNotOnTheComputerIsReported() = eachChannel { channel ->
        val computer = Computer(channel)

        val created = computer.create(projectSlug = "gone")

        assertEquals("This Computer", created.projectSlug)
        val issue = assertNotNull(created.setupIssue)
        assertEquals("gone", issue.missingProject)
        assertEquals("“gone” isn’t a project on {name}. Refresh, then retry.", issue.detail)
        assertEquals("{name} 上没有项目“gone”。请刷新，然后重试。", issue.detailZh)
        assertFalse(SET_PROJECT in computer.actions.value)
    }

    @Test
    fun aRefusedSignInIsNotSwallowed() = eachChannel { channel ->
        for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
            val created = Computer(channel, refuses = mapOf(ENABLE to status)).create()

            assertFalse(created.isEnabled)
            assertTrue(created.setupIssue?.detail.orEmpty().isNotBlank(), "$status")
            assertFalse("${status.value}" in created.setupIssue?.detail.orEmpty(), "$status")
        }
    }

    @Test
    fun thereIsNoIssueWhenTheComputerTakesEverything() = eachChannel { channel ->
        val withProject = Computer(channel).create(projectId = "p1")
        assertNull(withProject.setupIssue)
        assertTrue(withProject.isEnabled)
        assertEquals("p1", withProject.projectId)
        assertEquals("ledger-svc", withProject.projectSlug)

        assertNull(Computer(channel).create(projectSlug = "This Computer").setupIssue)
        assertNull(Computer(channel).create(projectSlug = "").setupIssue)

        val paused = Computer(channel).create(enableImmediately = false)
        assertNull(paused.setupIssue, "Paused is what was asked for")
        assertFalse(paused.isEnabled)
    }

    @Test
    fun stoppingTheRequestIsNotARefusal() = eachChannel { channel ->
        val computer = Computer(channel, holds = ENABLE)
        var hasAnswer = false
        val creating = async {
            computer.create()
            hasAnswer = true
        }
        computer.holding.await()

        creating.cancel()
        creating.join()

        assertFalse(hasAnswer, "Nobody waits for the answer any more")
    }

    private fun eachChannel(check: suspend CoroutineScope.(RemoteConnectionChannel) -> Unit) = runTest {
        withContext(Dispatchers.Default) {
            check(RemoteConnectionChannel.DIRECT_HOST)
            check(RemoteConnectionChannel.CLOUD_RELAY)
        }
    }

    /** Takes every request, except that it refuses the actions in [refuses] and never answers [holds]. */
    @OptIn(ExperimentalEncodingApi::class)
    private class Computer(
        private val channel: RemoteConnectionChannel,
        private val refuses: Map<String, HttpStatusCode> = emptyMap(),
        private val holds: String? = null,
    ) {
        val actions = MutableStateFlow(emptyList<String>())
        val holding = CompletableDeferred<Unit>()

        private val isRelay = channel == RemoteConnectionChannel.CLOUD_RELAY

        private val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val sent = when (val content = request.body) {
                is ByteArrayContent -> content.bytes().decodeToString()
                is TextContent -> content.text
                else -> ""
            }
            val body = if (path.endsWith("/ProxyCommand")) sent + unwrap(sent) else sent
            val action = ACTION.find(body)?.value
            if (action != null) actions.update { it + action }
            if (action != null && action == holds) {
                holding.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
            val refusal = refuses[action]
            when {
                path.endsWith("/ListInstances") -> respond(ROSTER, HttpStatusCode.OK, PROTOBUF_JSON)
                path.endsWith("/CreateAutomation") ->
                    respond("""{"code":"unimplemented","message":"unknown method"}""", HttpStatusCode.NotFound, JSON)
                refusal != null -> respond("""{"message":"sidecar is busy"}""", refusal, JSON)
                isRelay -> respond(
                    """["${Base64.encode("{}".encodeToByteArray())}",[["content-type","application/json"]]]""",
                    HttpStatusCode.OK,
                    PROTOBUF_JSON,
                )
                else -> respond("{}", HttpStatusCode.OK, JSON)
            }
        }

        private val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = HOST,
                hostname = "dev-mac",
                channel = channel,
                endpointUrl = if (isRelay) "https://antigravity.google.com/r/$HOST" else "http://127.0.0.1:42100",
                isOnline = true,
            ),
            sessionCookie = if (isRelay) "SAPISID=test_sapisid; SID=test_sid" else null,
            resolvedInstanceUuid = HOST.takeIf { isRelay },
            relayApiKey = ("AI" + "zaSyVALIDKEY0000000000000000000000000").takeIf { isRelay },
            httpClientOverride = HttpClient(engine),
        )

        suspend fun create(
            projectId: String? = null,
            projectSlug: String = if (projectId == null) "This Computer" else "ledger-svc",
            allProjects: Boolean = false,
            enableImmediately: Boolean = true,
        ): AutomationItem = client.createAutomationStructured(
            displayName = "Drink Water",
            prompt = "Drink water",
            cronExpression = "0 9 * * *",
            projectSlug = projectSlug,
            projectId = projectId,
            allProjects = allProjects,
            enableImmediately = enableImmediately,
            instanceUuidOverride = HOST.takeIf { isRelay },
        )

        private fun unwrap(body: String): String =
            BASE64_PART.findAll(body).joinToString(" ") { part ->
                runCatching { Base64.decode(part.groupValues[1]).decodeToString() }.getOrDefault("")
            }
    }

    private companion object {
        const val HOST = "aaaaaaaa-0000-4000-8000-000000000001"
        const val ENABLE = "SIDECAR_ACTION_ENABLE"
        const val SET_PROJECT = "SIDECAR_ACTION_SET_PROJECT"
        const val SET_ALL_PROJECTS = "SIDECAR_ACTION_SET_ALL_PROJECTS"
        const val ROSTER = """[[["$HOST",["dev-mac","2.40.0",true],1,[1740000000,0]]],5]"""
        val ACTION = Regex("SIDECAR_ACTION_[A-Z_]+")
        val BASE64_PART = Regex("\"([A-Za-z0-9+/=]{8,})\"")
        val JSON = headersOf(HttpHeaders.ContentType, "application/json")
        val PROTOBUF_JSON = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
    }
}
