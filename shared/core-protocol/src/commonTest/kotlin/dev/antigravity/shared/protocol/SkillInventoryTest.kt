package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SkillSummary
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The host sends several MB for its skill list, so one answer has to serve every screen and app start. */
class SkillInventoryTest {
    private val repoA = listOf("file:///Users/dev/repo-a")
    private val repoB = listOf("file:///Users/dev/repo-b")
    private val minuteMs = 60_000L
    private val hourMs = 60 * minuteMs

    private class Clock(var nowMs: Long = 1_000_000_000L)

    private class Host(private val clock: Clock) {
        private val mutex = Mutex()
        private val calls = mutableMapOf<String, Int>()
        var skillsStatus = HttpStatusCode.OK
        var skillsGate: CompletableDeferred<Unit>? = null
        var saved = emptyList<SkillInventory>()

        suspend fun calls(method: String): Int = mutex.withLock { calls[method] ?: 0 }

        private val engine = MockEngine { req ->
            val method = req.url.encodedPath.substringAfterLast('/')
            mutex.withLock { calls[method] = (calls[method] ?: 0) + 1 }
            val request = req.body.toByteArray().decodeToString()
            val body = when (method) {
                "GetAllSkills" -> {
                    skillsGate?.await()
                    skills(request)
                }
                "GetSlashCommands" -> """{"commands":[]}"""
                "GetAllPlugins" -> """{"plugins":[{"id":"demo","name":"demo","enabled":true}]}"""
                "GetAllWorkflows" -> """{"workflows":[]}"""
                "ListMcpPrompts" -> """{"prompts":[]}"""
                else -> "{}"
            }
            val status = when (method) {
                "GetAllSkills" -> skillsStatus
                "GetAllCustomAgentConfigs" -> HttpStatusCode.NotFound
                else -> HttpStatusCode.OK
            }
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }

        private fun skills(request: String): String {
            val shared = """{"name":"shared","description":"Global","path":"/Users/dev/.gemini/config/skills/shared/SKILL.md","content":"${"x".repeat(5_000)}"}"""
            val repo = listOf("repo-a", "repo-b").firstOrNull { it in request }
                ?.let { """,{"name":"$it-skill","description":"Repo","path":"/Users/dev/$it/.agents/skills/x/SKILL.md"}""" }
                .orEmpty()
            return """{"skills":[$shared$repo]}"""
        }

        fun cache() = SkillInventoryCache(load = { saved }, save = { saved = it }, nowMs = { clock.nowMs })

        fun client(cache: SkillInventoryCache = cache()) = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "mac-a",
                hostname = "demo-mac",
                endpointUrl = "https://127.0.0.1:42100",
                channel = RemoteConnectionChannel.DIRECT_HOST,
            ),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        ).apply {
            enableReadMicroCache = false
            skillInventoryCache = cache
        }
    }

    private val clock = Clock()
    private val host = Host(clock)

    private suspend fun AntigravityKmpRpcClient.slash(uris: List<String>, userInitiated: Boolean = true, force: Boolean = false) =
        fetchSlashCommandsDetailed(uris, userInitiated = userInitiated, forceFreshRead = force)
            .commands.orEmpty().map { it.command }

    @Test
    fun `the actions list and the plugins page share one download`() = runTest {
        val client = host.client()

        assertEquals(listOf("/shared", "/repo-a-skill"), client.slash(repoA))
        assertEquals(listOf("shared", "repo-a-skill"), client.fetchCustomizationsCatalog(repoA).skills.map { it.name })

        assertEquals(1, host.calls("GetAllSkills"))
    }

    @Test
    fun `the page for all projects leaves out the skills of one repository`() = runTest {
        val client = host.client()
        client.slash(repoA)

        assertEquals(listOf("shared"), client.fetchCustomizationsCatalog().skills.map { it.name })
        assertEquals(1, host.calls("GetAllSkills"))
    }

    @Test
    fun `a new app start shows the saved list without a download`() = runTest {
        host.client().slash(repoA)
        clock.nowMs += 3 * hourMs

        val afterRestart = host.client()

        assertEquals(listOf("/shared", "/repo-a-skill"), afterRestart.slash(repoA, userInitiated = false))
        assertEquals(1, host.calls("GetAllSkills"))
    }

    @Test
    fun `opening an old list shows it first and then downloads the new one`() = runTest {
        withContext(Dispatchers.Default) {
            host.client().slash(repoA)
            clock.nowMs += 11 * minuteMs
            val gate = CompletableDeferred<Unit>().also { host.skillsGate = it }
            val shown = CompletableDeferred<List<String>>()

            val refresh = async {
                host.client().fetchSlashCommandsDetailed(
                    workspaceUris = repoA,
                    userInitiated = true,
                    onPartialCommands = { rows -> shown.complete(rows.map { it.command }) },
                )
            }

            assertEquals(listOf("/shared", "/repo-a-skill"), shown.await())
            assertFalse(refresh.isCompleted)
            gate.complete(Unit)
            refresh.await()
            assertEquals(2, host.calls("GetAllSkills"))
        }
    }

    @Test
    fun `work the user did not ask for never downloads the list`() = runTest {
        val client = host.client()
        client.slash(repoA, userInitiated = false)
        assertEquals(0, host.calls("GetAllSkills"))

        client.slash(repoA)
        clock.nowMs += 72 * hourMs
        assertEquals(listOf("/shared", "/repo-a-skill"), client.slash(repoA, userInitiated = false))
        assertEquals(1, host.calls("GetAllSkills"))
    }

    @Test
    fun `refresh always asks the computer`() = runTest {
        val client = host.client()
        client.slash(repoA)
        client.slash(repoA, force = true)
        client.fetchCustomizationsCatalog(repoA, skillRead = SkillRead.REFRESH)

        assertEquals(3, host.calls("GetAllSkills"))
    }

    @Test
    fun `the plugins page can stay with what is saved`() = runTest {
        val client = host.client()

        val catalog = client.fetchCustomizationsCatalog(repoA, skillRead = SkillRead.SAVED_ONLY)

        assertEquals(listOf("demo"), catalog.plugins.map { it.name })
        assertEquals(0, host.calls("GetAllSkills"))
    }

    @Test
    fun `plugins are shown before a slow skill list`() = runTest {
        withContext(Dispatchers.Default) {
            val gate = CompletableDeferred<Unit>().also { host.skillsGate = it }
            val shown = CompletableDeferred<List<String>>()

            val page = async {
                host.client().fetchCustomizationsCatalog(repoA, onPartialCatalog = { part -> shown.complete(part.plugins.map { it.name }) })
            }

            assertEquals(listOf("demo"), shown.await())
            assertFalse(page.isCompleted)
            gate.complete(Unit)
            assertEquals(2, page.await().skills.size)
        }
    }

    @Test
    fun `a failed download keeps the saved list and says so`() = runTest {
        val client = host.client()
        client.slash(repoA)
        host.skillsStatus = HttpStatusCode.ServiceUnavailable

        val result = client.fetchSlashCommandsDetailed(repoA, userInitiated = true, forceFreshRead = true)

        assertEquals(listOf("/shared", "/repo-a-skill"), result.commands.orEmpty().map { it.command })
        assertTrue(result.hasPartialPrimaryFailure)
        val page = client.fetchCustomizationsCatalog(repoA, skillRead = SkillRead.REFRESH)
        assertEquals(2, page.skills.size)
        assertEquals(SheetListFailure.Kind.NO_ANSWER, page.skillFailure?.kind)
        host.skillsStatus = HttpStatusCode.OK
        assertFalse(client.fetchCustomizationsCatalog(repoA, skillRead = SkillRead.REFRESH).hasSkillFailure)
    }

    @Test
    fun `a second screen waits for the download of the first and uses it`() = runTest {
        withContext(Dispatchers.Default) {
            val client = host.client()
            client.slash(repoA)
            clock.nowMs += 11 * minuteMs
            val gate = CompletableDeferred<Unit>().also { host.skillsGate = it }
            val actions = async { client.slash(repoA) }
            while (host.calls("GetAllSkills") < 2) yield()
            val globalPage = async { client.fetchCustomizationsCatalog() }
            while (host.calls("GetAllPlugins") == 0) yield()
            gate.complete(Unit)

            assertEquals(2, actions.await().size)
            assertEquals(listOf("shared"), globalPage.await().skills.map { it.name })
            assertEquals(2, host.calls("GetAllSkills"))
        }
    }

    @Test
    fun `a plugin that changes during a download makes that list old`() = runTest {
        withContext(Dispatchers.Default) {
            val client = host.client()
            val gate = CompletableDeferred<Unit>().also { host.skillsGate = it }
            val opened = async { client.slash(repoA) }
            while (host.calls("GetAllSkills") == 0) yield()
            client.togglePlugin("demo", isEnabled = false)
            gate.complete(Unit)
            opened.await()

            client.slash(repoA)

            assertEquals(2, host.calls("GetAllSkills"))
        }
    }

    @Test
    fun `turning a plugin on or off makes the next open download again`() = runTest {
        val client = host.client()
        client.slash(repoA)
        client.togglePlugin("demo", isEnabled = false)

        assertEquals(listOf("/shared", "/repo-a-skill"), client.slash(repoA))
        assertEquals(2, host.calls("GetAllSkills"))
    }

    @Test
    fun `only the short text is saved`() = runTest {
        host.client().slash(repoA)

        val saved = host.saved.single()

        assertEquals("mac-a" to repoA, saved.hostKey to saved.workspaceUris)
        assertTrue(saved.toString().length < 2_000, "The skill's full text must not be kept")
    }

    @Test
    fun `a list that cannot be saved still works until the app closes`() = runTest {
        val client = host.client(
            SkillInventoryCache(save = { error("disk is full") }, nowMs = { clock.nowMs }),
        )

        assertEquals(listOf("/shared", "/repo-a-skill"), client.slash(repoA))
        assertEquals(listOf("/shared", "/repo-a-skill"), client.slash(repoA))
        assertEquals(1, host.calls("GetAllSkills"))
    }

    @Test
    fun `two screens that open the list at once share one download`() = runTest {
        withContext(Dispatchers.Default) {
            val client = host.client()
            val gate = CompletableDeferred<Unit>().also { host.skillsGate = it }
            val reads = client.readRequestCoordinator
            val first = async { client.slash(repoA) }
            // Only the held skill download is left, so the next joined request can only be that one.
            while (host.calls("GetAllSkills") == 0 || reads.activeInFlightCount() > 1) yield()
            val joinedBefore = reads.statsSnapshot().inFlightCoalescedHits
            val second = async { client.slash(repoA) }
            while (reads.statsSnapshot().inFlightCoalescedHits == joinedBefore && host.calls("GetAllSkills") == 1) yield()
            gate.complete(Unit)

            assertEquals(listOf("/shared", "/repo-a-skill"), first.await())
            assertEquals(listOf("/shared", "/repo-a-skill"), second.await())
            assertEquals(1, host.calls("GetAllSkills"))
        }
    }

    @Test
    fun `opening the list right after a download uses its answer even before it is saved`() = runTest {
        val client = host.client().apply { enableReadMicroCache = true }
        client.slash(repoA)
        // What the second screen sees while the first one is still reading the answer.
        client.skillInventoryCache = SkillInventoryCache(nowMs = { clock.nowMs })

        assertEquals(listOf("/shared", "/repo-a-skill"), client.slash(repoA))
        assertEquals(1, host.calls("GetAllSkills"))

        client.slash(repoA, force = true)
        assertEquals(2, host.calls("GetAllSkills"))
    }

    @Test
    fun `reloading the plugins page over a direct connection always asks the computer`() = runTest {
        val client = host.client().apply { enableReadMicroCache = true }

        client.fetchCustomizationsCatalog(repoA)
        client.fetchCustomizationsCatalog(repoA, skillRead = SkillRead.REFRESH)

        assertEquals(2, host.calls("GetAllPlugins"))
        assertEquals(2, host.calls("GetAllSkills"))
    }

    @Test
    fun `an old answer cannot bring back a list that was cleared at sign-out`() = runTest {
        val cache = host.cache()
        val ticket = cache.ticket("mac-a")
        cache.clear()

        cache.remember(inventory(repoA), ticket)

        assertNull(cache.find("mac-a", repoA))
        assertEquals(emptyList(), host.saved)
    }

    @Test
    fun `lists of a removed computer are forgotten and only a few workspaces are kept`() = runTest {
        val cache = host.cache()
        repeat(10) { index ->
            clock.nowMs += 1
            cache.remember(inventory(listOf("file:///repo-$index")), cache.ticket("mac-a"))
        }

        assertEquals(SkillInventoryCache.MAX_SAVED_LISTS, host.saved.size)
        assertNotNull(cache.find("mac-a", listOf("file:///repo-9")))
        assertNull(cache.find("mac-a", listOf("file:///repo-0")))

        cache.forgetHosts(setOf("mac-a"))
        assertEquals(emptyList(), host.saved)
    }

    @Test
    fun `another repository starts from the skills that both have`() = runTest {
        val cache = host.cache()
        host.client(cache).slash(repoA)

        assertNull(cache.find("mac-a", repoB))
        assertEquals(listOf("shared"), cache.bestKnown("mac-a", repoB)?.skills.orEmpty().map { it.name })
        assertNull(cache.bestKnown("mac-b", repoB))
    }

    @Test
    fun `a clock that was set back does not keep a list fresh forever`() = runTest {
        val client = host.client()
        client.slash(repoA)
        clock.nowMs -= 48 * hourMs

        client.slash(repoA)

        assertEquals(2, host.calls("GetAllSkills"))
    }

    @Test
    fun `a request that the computer does not have is not repeated`() = runTest {
        val client = host.client()
        client.fetchCustomizationsCatalog(repoA)
        client.fetchCustomizationsCatalog(repoA)
        client.fetchModelCatalog()

        assertEquals(1, host.calls("GetAllCustomAgentConfigs"))
    }

    /** Through the relay the same refusal arrives as "Unknown Error", without the word unimplemented. */
    @Test
    fun `an unknown error from the relay counts as a missing request only for the unverified one`() {
        val error = AntigravityRpcError.HttpError(500, """[2,"Unknown Error."]""")

        assertTrue(ProtocolCompatibilityEngine.isMethodMissingOnHost("GetAllCustomAgentConfigs", error))
        assertFalse(ProtocolCompatibilityEngine.isMethodMissingOnHost("GetSlashCommands", error))
        assertFalse(
            ProtocolCompatibilityEngine.isMethodMissingOnHost(
                "GetAllCustomAgentConfigs",
                AntigravityRpcError.HttpError(503, "unavailable"),
            ),
        )
        assertTrue("GetAllCustomAgentConfigs" in HostCapability.allRegisteredMethods)
    }

    private fun inventory(uris: List<String>) = SkillInventory(
        hostKey = "mac-a",
        workspaceUris = uris,
        skills = listOf(SkillSummary(name = "shared", description = "Global", scope = "Global")),
        slashCommands = emptyList(),
        fetchedAtMs = clock.nowMs,
    )
}
