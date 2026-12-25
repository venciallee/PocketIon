package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SlashCommandItem
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `/` asks for names and descriptions only. The list with the full text of every skill is over ten times as big. */
class LightSkillListTest {
    private val repoA = listOf("file:///Users/dev/repo-a")
    private val repoB = listOf("file:///Users/dev/repo-b")
    private val minuteMs = 60_000L

    private class Clock(var nowMs: Long = 1_000_000_000L)

    private class Computer(private val clock: Clock) {
        private val mutex = Mutex()
        private val calls = mutableMapOf<String, Int>()
        var lightSkills = listOf("shared", "repo-skill")
        var lightError: Pair<Int, String>? = null
        var saved = emptyList<SkillInventory>()

        suspend fun calls(method: String): Int = mutex.withLock { calls[method] ?: 0 }

        private val engine = MockEngine { req ->
            val method = req.url.encodedPath.substringAfterLast('/')
            mutex.withLock { calls[method] = (calls[method] ?: 0) + 1 }
            val error = lightError.takeIf { method == "GetSlashCommands" }
            val body = error?.second ?: when (method) {
                "GetSlashCommands" -> lightList()
                "GetAllSkills" ->
                    """{"skills":[{"name":"full","description":"Full","path":"/Users/dev/.gemini/config/skills/full/SKILL.md"}]}"""
                "GetAllPlugins" -> """{"plugins":[{"id":"demo","name":"demo","enabled":true}]}"""
                else -> "{}"
            }
            val status = HttpStatusCode.fromValue(error?.first ?: 200)
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }

        private fun lightList(): String {
            val system = """{"info":{"name":"plan","type":"SLASH_COMMAND_TYPE_SYSTEM"},"description":"Plan first"}"""
            val skills = lightSkills.map { name ->
                val folder = if (name == "repo-skill") "/Users/dev/repo-a/.agents" else "/Users/dev/.gemini/config"
                """{"info":{"name":"$name","type":"SLASH_COMMAND_TYPE_SKILL","definitionPath":"$folder/skills/$name/SKILL.md"},"description":"Does $name"}"""
            }
            return """{"commands":[${(listOf(system) + skills).joinToString(",")}]}"""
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
    private val computer = Computer(clock)

    private suspend fun AntigravityKmpRpcClient.open(
        uris: List<String> = repoA,
        force: Boolean = false,
        onPartial: ((List<SlashCommandItem>) -> Unit)? = null,
    ) = fetchSlashCommandsDetailed(uris, userInitiated = true, forceFreshRead = force, onPartialCommands = onPartial)

    private fun AntigravityKmpRpcClient.SlashCommandDiscoveryResult.names() = commands.orEmpty().map { it.command }

    @Test
    fun `opening the list downloads only the light one`() = runTest {
        val opened = computer.client().open()

        assertEquals(listOf("/plan", "/shared", "/repo-skill"), opened.names())
        assertFalse(opened.hasPartialPrimaryFailure)
        assertEquals(1, computer.calls("GetSlashCommands"))
        assertEquals(0, computer.calls("GetAllSkills"))
    }

    @Test
    fun `the next app start shows the light list at once`() = runTest {
        computer.client().open()
        clock.nowMs += 11 * minuteMs
        computer.lightError = 504 to "timeout"

        val shown = mutableListOf<List<String>>()
        val opened = computer.client().open { partial -> shown += partial.map { it.command } }

        assertEquals(listOf("/plan", "/shared", "/repo-skill"), shown.first())
        assertEquals(listOf("/plan", "/shared", "/repo-skill"), opened.names())
        assertTrue(opened.hasPartialPrimaryFailure, "The screen must know that the list is an old one")
    }

    @Test
    fun `opening again within ten minutes asks for no skills and the refresh button asks again`() = runTest {
        val client = computer.client()
        client.open()
        clock.nowMs += 9 * minuteMs

        assertEquals(listOf("/plan", "/shared", "/repo-skill"), client.open().names())
        assertEquals(1, computer.calls("GetSlashCommands"))

        client.open(force = true)
        assertEquals(2, computer.calls("GetSlashCommands"))
        assertEquals(0, computer.calls("GetAllSkills"))
    }

    @Test
    fun `a skill that was deleted on the computer leaves the list`() = runTest {
        val client = computer.client()
        client.open()
        clock.nowMs += 11 * minuteMs
        computer.lightSkills = listOf("shared")

        assertEquals(listOf("/plan", "/shared"), client.open().names())
    }

    @Test
    fun `turning a plugin on or off makes the next open ask again`() = runTest {
        val cache = computer.cache()
        val client = computer.client(cache)
        client.open()
        cache.expire(computer.saved.single().hostKey)

        client.open()

        assertEquals(2, computer.calls("GetSlashCommands"))
    }

    @Test
    fun `another repository starts from the skills that both have`() = runTest {
        val cache = computer.cache()
        computer.client(cache).open()

        val hostKey = computer.saved.single().hostKey
        assertEquals(listOf("/plan", "/shared"), cache.bestKnownSlashCommands(hostKey, repoB)?.map { it.command })
        assertNull(cache.bestKnownSlashCommands("another-mac", repoB))
    }

    @Test
    fun `a computer that turns the light list down is asked for the full one`() = runTest {
        val refusals = listOf(
            500 to """{"code":"unknown","message":"failed to resolve cascade config: plan model not specified"}""",
            500 to """[2,"Unknown Error."]""",
            501 to """{"code":"unimplemented","message":"unimplemented"}""",
            404 to "404 page not found",
        )
        for (refusal in refusals) {
            val old = Computer(clock).apply { lightError = refusal }

            assertEquals(listOf("/full"), old.client().open().names(), "$refusal")
            assertEquals(1, old.calls("GetAllSkills"), "$refusal")
        }
    }

    @Test
    fun `a light list without any skill is completed with the full one`() = runTest {
        computer.lightSkills = emptyList()

        assertEquals(listOf("/plan", "/full"), computer.client().open().names())
        assertEquals(1, computer.calls("GetAllSkills"))
    }

    @Test
    fun `a bad connection never starts the big download`() = runTest {
        val lost = listOf(
            504 to "timeout",
            408 to "timeout",
            429 to "slow down",
            502 to "bad gateway",
            503 to "unavailable",
            400 to """{"error":"INSTANCE_NOT_REGISTERED"}""",
            500 to """[4,"context deadline exceeded"]""",
            500 to """{"code":"unknown","message":"read tcp: connection reset by peer"}""",
            500 to """{"code":"unknown","message":"unexpected EOF"}""",
        )
        for (failure in lost) {
            val away = Computer(clock).apply { lightError = failure }

            val opened = away.client().open()

            assertTrue(opened.hasPartialPrimaryFailure, "$failure")
            assertEquals(0, away.calls("GetAllSkills"), "$failure")
            assertEquals(0, away.calls("GetAllPlugins"), "$failure")
        }
    }

    @Test
    fun `the plugins page still loads its own skills after the light list`() = runTest {
        val client = computer.client()
        client.open()

        assertEquals(listOf("full"), client.fetchCustomizationsCatalog(repoA).skills.map { it.name })
        assertEquals(1, computer.calls("GetAllSkills"))
    }

    @Test
    fun `the light list does not make old skills on the plugins page look new`() = runTest {
        val client = computer.client()
        client.fetchCustomizationsCatalog(repoA)
        clock.nowMs += 11 * minuteMs
        client.open()

        assertEquals(listOf("full"), client.fetchCustomizationsCatalog(repoA, skillRead = SkillRead.SAVED_ONLY).skills.map { it.name })
        client.fetchCustomizationsCatalog(repoA)
        assertEquals(2, computer.calls("GetAllSkills"))
    }

    @Test
    fun `an answer that arrives after sign-out is not saved`() = runTest {
        val cache = computer.cache()
        val ticket = cache.ticket("mac-a")
        cache.clear()

        cache.rememberSlashCommands("mac-a", repoA, SlashCommandItem.allCommands, ticket)

        assertNull(cache.bestKnownSlashCommands("mac-a", repoA))
    }
}
