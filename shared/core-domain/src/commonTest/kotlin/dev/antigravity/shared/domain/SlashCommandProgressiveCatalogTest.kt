package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `/` opens with the best known list; live discovery only adds to it until the full catalog is in. */
class SlashCommandProgressiveCatalogTest {

    private val repoA = listOf("file:///Users/dev/repo-a")
    private val repoB = listOf("file:///Users/dev/repo-b")

    private class Host {
        private val mutex = Mutex()
        private val calls = mutableMapOf<String, Int>()
        var skillsGate: CompletableDeferred<Unit>? = null
        var skillsEntered = CompletableDeferred<Unit>()
        var skillsStatus = HttpStatusCode.OK

        suspend fun calls(method: String): Int = mutex.withLock { calls[method] ?: 0 }

        val engine = MockEngine { req ->
            val method = req.url.encodedPath.substringAfterLast('/')
            mutex.withLock { calls[method] = (calls[method] ?: 0) + 1 }
            val body = when (method) {
                "GetWorkspaceInfos" -> """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/repo-a"}]}"""
                "GetSlashCommands" -> """{"commands":[]}"""
                "GetAllWorkflows" -> """{"workflows":[]}"""
                "ListMcpPrompts" -> """{"prompts":[{"name":"mcp-prompt","description":"Prompt"}]}"""
                "GetAllSkills" -> {
                    val repo = if (req.body.toByteArray().decodeToString().contains("repo-b")) "repo-b" else "repo-a"
                    skillsEntered.complete(Unit)
                    skillsGate?.await()
                    """{"skills":[
                        {"name":"shared-skill","description":"Global","path":"/Users/dev/.gemini/config/skills/shared-skill/SKILL.md"},
                        {"name":"$repo-skill","description":"Repo","path":"/Users/dev/$repo/.agents/skills/x/SKILL.md"}
                    ]}"""
                }
                else -> "{}"
            }
            respond(
                content = body,
                status = if (method == "GetAllSkills") skillsStatus else HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        suspend fun connect(): AntigravityCoreCoordinator {
            val secrets = InMemorySecretStore()
            secrets.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = "https://127.0.0.1:42100",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    hostname = "demo-mac",
                    csrfToken = "test-csrf",
                ),
            )
            val coordinator = AntigravityCoreCoordinator(
                secretStore = secrets,
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.restoreSavedSession(startSummaryStream = false)
            return coordinator
        }

        fun holdSkills(): CompletableDeferred<Unit> {
            skillsEntered = CompletableDeferred()
            return CompletableDeferred<Unit>().also { skillsGate = it }
        }
    }

    private fun AntigravityCoreCoordinator.live(): List<String> =
        settingsStore.state.value.liveSlashCommands.orEmpty().map { it.command }

    private fun AntigravityCoreCoordinator.matches(draft: String): List<String> =
        filteredSlashCommands(draft = draft, isRemoteAgent = false).map { it.command }

    private suspend fun AntigravityCoreCoordinator.awaitLive(command: String) {
        settingsStore.state.first { state -> state.liveSlashCommands.orEmpty().any { it.command == command } }
    }

    private suspend fun AntigravityCoreCoordinator.open(uris: List<String>, force: Boolean = false) =
        refreshSlashCommands(workspaceUris = uris, force = force, userInitiated = true)

    @Test
    fun partialResultNeverRemovesSkillsThatAreAlreadyListed() = runTest {
        withContext(Dispatchers.Default) {
            val host = Host()
            val coordinator = host.connect()
            coordinator.open(repoA)
            assertEquals(listOf("/repo-a-skill"), coordinator.matches("/repo-a-skill"))

            val gate = host.holdSkills()
            val refresh = async { coordinator.open(repoA, force = true) }
            host.skillsEntered.await()
            coordinator.settingsStore.state.first { it.isRefreshingSlashCommands }
            assertEquals(listOf("/repo-a-skill"), coordinator.matches("/repo-a-skill"))
            gate.complete(Unit)
            assertNotNull(refresh.await())
            assertEquals(listOf("/repo-a-skill"), coordinator.matches("/repo-a-skill"))
            assertFalse(coordinator.settingsStore.state.value.isRefreshingSlashCommands)
        }
    }

    @Test
    fun firstPartialOfAColdStartKeepsBuiltInsAndOffersALoadingRow() = runTest {
        withContext(Dispatchers.Default) {
            val host = Host()
            val coordinator = host.connect()
            val builtIns = coordinator.matches("/")
            val gate = host.holdSkills()
            val refresh = async { coordinator.open(repoA) }
            coordinator.awaitLive("/mcp-prompt")

            assertEquals(builtIns.toSet() + "/mcp-prompt", coordinator.matches("/").toSet())
            assertTrue(coordinator.isAwaitingSlashMatches("/repo-a", hasMatches = false, isRemoteAgent = false))
            assertFalse(coordinator.isAwaitingSlashMatches("/repo-a", hasMatches = false, isRemoteAgent = true))

            gate.complete(Unit)
            refresh.await()
            assertFalse(coordinator.isAwaitingSlashMatches("/zzz", hasMatches = false, isRemoteAgent = false))
            assertEquals(listOf("/shared-skill", "/repo-a-skill", "/mcp-prompt"), coordinator.live())
        }
    }

    @Test
    fun prefetchedCatalogOpensWithoutRequestsAndConcurrentOpensShareOneRefresh() = runTest {
        withContext(Dispatchers.Default) {
            val host = Host()
            val coordinator = host.connect()
            val gate = host.holdSkills()
            val first = async { coordinator.open(repoA) }
            host.skillsEntered.await()
            val second = async { coordinator.open(repoA) }
            gate.complete(Unit)
            assertEquals(first.await(), second.await())
            assertEquals(1, host.calls("GetAllSkills"))

            coordinator.open(repoB)
            assertEquals(2, host.calls("GetAllSkills"))
            assertTrue(coordinator.needsSlashCommandsRefresh(workspaceUris = repoA))
            coordinator.open(repoA)
            assertEquals(2, host.calls("GetAllSkills"), "Going back to a workspace reuses its catalog")
            assertTrue("/repo-a-skill" in coordinator.live())
            assertFalse("/repo-b-skill" in coordinator.live())
            assertFalse(coordinator.needsSlashCommandsRefresh(workspaceUris = repoA))
        }
    }

    @Test
    fun otherWorkspaceStartsFromTheHostsSharedEntriesOnly() = runTest {
        withContext(Dispatchers.Default) {
            val host = Host()
            val coordinator = host.connect()
            coordinator.open(repoA)
            val gate = host.holdSkills()
            val refresh = async { coordinator.open(repoB) }
            host.skillsEntered.await()
            assertTrue("/shared-skill" in coordinator.live())
            assertFalse("/repo-a-skill" in coordinator.live(), "Skills of another repository must not be offered")
            gate.complete(Unit)
            refresh.await()
            assertTrue("/repo-b-skill" in coordinator.live())
        }
    }

    @Test
    fun backgroundRefreshOfAnotherWorkspaceOnlyFillsTheCache() = runTest {
        withContext(Dispatchers.Default) {
            val host = Host()
            val coordinator = host.connect()
            coordinator.open(repoA)
            val shown = coordinator.live()
            coordinator.refreshSlashCommands(workspaceUris = repoB, userInitiated = false)
            assertEquals(shown, coordinator.live())
            assertFalse(coordinator.settingsStore.state.value.isRefreshingSlashCommands)

            val calls = host.calls("GetAllSkills")
            coordinator.open(repoB)
            assertTrue("/repo-b-skill" in coordinator.live())
            assertEquals(calls, host.calls("GetAllSkills"))
        }
    }

    @Test
    fun closingThePopupKeepsTheDownloadRunningAndDisconnectStopsIt() = runTest {
        withContext(Dispatchers.Default) {
            val host = Host()
            val coordinator = host.connect()
            var gate = host.holdSkills()
            val popup = async { coordinator.open(repoA) }
            host.skillsEntered.await()
            popup.cancelAndJoin()
            gate.complete(Unit)
            coordinator.awaitLive("/repo-a-skill")
            coordinator.open(repoA)
            assertEquals(1, host.calls("GetAllSkills"))

            gate = host.holdSkills()
            val pending = async { coordinator.open(repoB) }
            host.skillsEntered.await()
            coordinator.disconnectAndClearCredentials()
            pending.await()
            gate.complete(Unit)
            assertNull(coordinator.settingsStore.state.value.liveSlashCommands)
            assertFalse(coordinator.settingsStore.state.value.isRefreshingSlashCommands)
        }
    }

    @Test
    fun failedSkillDownloadKeepsKnownRowsAndStaysMarkedIncomplete() = runTest {
        withContext(Dispatchers.Default) {
            val host = Host()
            val coordinator = host.connect()
            coordinator.open(repoA)
            host.skillsStatus = HttpStatusCode.ServiceUnavailable
            coordinator.open(repoA, force = true)
            assertTrue("/repo-a-skill" in coordinator.live())
            assertTrue(coordinator.isLastSlashCommandsFetchIncomplete())
            assertTrue(coordinator.needsSlashCommandsRefresh(workspaceUris = repoA))
        }
    }

    @Test
    fun prewarmLoadsAScopeOnce() = runTest {
        withContext(Dispatchers.Default) {
            val host = Host()
            val coordinator = host.connect()
            coordinator.prewarmComposerContext(workspaceUri = repoA.single())
            assertEquals(1, host.calls("ReadDir"))
            assertEquals(1, host.calls("GetAllSkills"))
            coordinator.prewarmComposerContext(workspaceUri = repoA.single())
            assertEquals(1, host.calls("GetAllSkills"))
            assertFalse(coordinator.needsSlashCommandsRefresh(workspaceUris = repoA))
            coordinator.prewarmComposerContext(workspaceUri = "cloud://repo", isCloudSession = true)
            assertEquals(1, host.calls("GetAllSkills"))
        }
    }
}
