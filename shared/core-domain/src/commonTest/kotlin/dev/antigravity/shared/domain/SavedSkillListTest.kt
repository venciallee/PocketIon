package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.SkillInventory
import dev.antigravity.shared.protocol.SkillRead
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The skill list is several MB: it is saved on the phone and downloaded only when the user opens a list that shows it. */
class SavedSkillListTest {
    private val repo = listOf("file:///Users/dev/repo-a")

    private class MemoryFiles : SyncFileBlobStore {
        val files = mutableMapOf<String, String>()
        override fun readTextSync(name: String): String? = files[name]
        override fun writeTextSync(name: String, content: String) { files[name] = content }
        override fun deleteSync(name: String) { files.remove(name) }
        override fun clearAllSync() = files.clear()
    }

    private class Desktop {
        private val mutex = Mutex()
        private val calls = mutableMapOf<String, Int>()
        private val slashBodies = mutableListOf<String>()
        val storage = InMemoryProjectionStorage()
        var skillsGate: CompletableDeferred<Unit>? = null
        var firstPluginsGate: CompletableDeferred<Unit>? = null

        suspend fun skillDownloads(): Int = calls("GetAllSkills")

        suspend fun calls(method: String): Int = mutex.withLock { calls[method] ?: 0 }

        suspend fun lastSlashBody(): String = mutex.withLock { slashBodies.last() }

        private val engine = MockEngine { req ->
            val method = req.url.encodedPath.substringAfterLast('/')
            val requestBody = req.body.toByteArray().decodeToString()
            mutex.withLock {
                calls[method] = (calls[method] ?: 0) + 1
                if (method == "GetSlashCommands") slashBodies += requestBody
            }
            if (method == "GetAllPlugins") firstPluginsGate?.also { firstPluginsGate = null }?.await()
            val body = when (method) {
                "GetWorkspaceInfos" -> """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/repo-a"}]}"""
                "GetAllSkills" -> {
                    skillsGate?.await()
                    """{"skills":[{"name":"demo-skill","description":"Demo","path":"/Users/dev/.gemini/config/skills/demo-skill/SKILL.md"}]}"""
                }
                "GetAllPlugins" -> """{"plugins":[{"id":"demo","name":"demo","enabled":true}]}"""
                else -> "{}"
            }
            // This desktop has the request, but always answers it with an error.
            val status = if (method == "GetSlashCommands") HttpStatusCode.InternalServerError else HttpStatusCode.OK
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }

        fun startApp(hydrates: Boolean = false): AntigravityCoreCoordinator = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = hydrates,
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

        suspend fun connect(app: AntigravityCoreCoordinator): AntigravityCoreCoordinator {
            app.connectDirectLan(
                endpointUrlString = "https://127.0.0.1:42100",
                csrfToken = "test-csrf",
                hostName = "demo-mac",
                startSummaryStream = false,
            )
            return app
        }
    }

    private val desktop = Desktop()

    private fun AntigravityCoreCoordinator.actions(): List<String> =
        settingsStore.state.value.liveSlashCommands.orEmpty().map { it.command }

    @Test
    fun `a new app start shows the saved skills and downloads nothing`() = runTest {
        withContext(Dispatchers.Default) {
            desktop.connect(desktop.startApp()).refreshSlashCommands(repo, userInitiated = true)
            assertEquals(1, desktop.skillDownloads())

            val restarted = desktop.connect(desktop.startApp())
            restarted.refreshSlashCommands(repo)
            restarted.prewarmComposerContext(workspaceUri = repo.single())
            restarted.refreshSlashCommands(repo, userInitiated = true)

            assertTrue("/demo-skill" in restarted.actions())
            assertEquals(1, desktop.skillDownloads(), "An error of another request must not start the big download again")
        }
    }

    @Test
    fun `nothing is asked of the computer until the user opens a list that shows skills`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp())

            app.prewarmComposerContext(workspaceUri = repo.single())
            app.refreshSlashCommands(repo)
            app.refreshCustomizations(skillRead = SkillRead.SAVED_ONLY)

            assertEquals(0, desktop.skillDownloads())
            assertEquals(0, desktop.calls("GetSlashCommands"))
            assertEquals(1, desktop.calls("ReadDir"), "The files for `@` are small and still load early")
            assertFalse(app.settingsStore.state.value.isRefreshingSlashCommands)

            app.refreshSlashCommands(repo, userInitiated = true)
            assertEquals(1, desktop.skillDownloads())
            assertTrue("/demo-skill" in app.actions())
        }
    }

    @Test
    fun `connecting downloads no skills`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp(hydrates = true))
            withTimeout(20_000L) { while (desktop.calls("GetUserStatus") + desktop.calls("GetAllPlugins") == 0) delay(20) }
            delay(500)

            assertEquals(0, desktop.skillDownloads())
            assertEquals(0, desktop.calls("GetSlashCommands"))
        }
    }

    @Test
    fun `focusing the message box shows the saved skills of that repository only`() = runTest {
        withContext(Dispatchers.Default) {
            desktop.connect(desktop.startApp()).refreshSlashCommands(repo, userInitiated = true)

            val restarted = desktop.connect(desktop.startApp())
            restarted.prewarmComposerContext(workspaceUri = repo.single())

            assertTrue("/demo-skill" in restarted.actions())
            assertEquals(1, desktop.skillDownloads())
        }
    }

    @Test
    fun `opening the list names the chosen model`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp())
            app.refreshSlashCommands(repo, userInitiated = true)

            val chosen = app.settingsStore.state.value.resolvedSelectedModelId
            assertTrue("\"requestedModel\"" in desktop.lastSlashBody(), desktop.lastSlashBody())
            assertTrue(chosen in desktop.lastSlashBody(), "$chosen is missing in ${desktop.lastSlashBody()}")
        }
    }

    @Test
    fun `saved skills are there before the connection is`() = runTest {
        withContext(Dispatchers.Default) {
            val first = desktop.connect(desktop.startApp())
            first.refreshSlashCommands(repo, userInitiated = true)
            val hostKey = first.connectionStore.state.value.activeHost?.instanceId.orEmpty()

            val offline = desktop.startApp()
            val shown = offline.showSavedSlashCommands(repo, instanceUuidOverride = hostKey)

            assertTrue(shown.orEmpty().any { it.command == "/demo-skill" })
            assertTrue("/demo-skill" in offline.actions())
        }
    }

    private suspend fun AntigravityCoreCoordinator.send(message: String) {
        // Only the reads before the message matter here; this computer does not know the chat.
        runCatching { sendMessage(cascadeId = "chat-1", message = message, workspaceUri = repo.single()) }
            .onFailure { if (it is CancellationException) throw it }
    }

    @Test
    fun `sending text with a path or a built-in command downloads no skills`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp())
            listOf("look in /tmp please", "/goal fix it").forEach { app.send(it) }
            assertEquals(0, desktop.skillDownloads())
        }
    }

    @Test
    fun `sending a pasted skill the phone does not know asks the computer`() = runTest {
        withContext(Dispatchers.Default) {
            desktop.connect(desktop.startApp()).refreshSlashCommands(repo, userInitiated = true)
            val old = desktop.storage.loadSkillInventories().map { it.copy(fetchedAtMs = 5L) }
            desktop.storage.saveSkillInventories(old)

            val app = desktop.connect(desktop.startApp())
            app.prewarmComposerContext(workspaceUri = repo.single())
            app.send("/new-skill go")
            assertEquals(2, desktop.skillDownloads())
        }
    }

    @Test
    fun `a saved skill is looked for once when its message goes out`() = runTest {
        withContext(Dispatchers.Default) {
            desktop.connect(desktop.startApp()).refreshSlashCommands(repo, userInitiated = true)

            val app = desktop.connect(desktop.startApp())
            app.prewarmComposerContext(workspaceUri = repo.single())
            app.send("/demo-skill go")
            assertEquals(2, desktop.skillDownloads(), "The saved list can't say whether the skill is still there")

            app.send("/demo-skill again")
            assertEquals(2, desktop.skillDownloads(), "The computer was asked a moment ago")
        }
    }

    @Test
    fun `signing out deletes the saved skills`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp())
            app.refreshSlashCommands(repo, userInitiated = true)
            assertEquals(1, desktop.storage.loadSkillInventories().size)

            app.disconnectAndClearCredentials()

            assertEquals(emptyList(), desktop.storage.loadSkillInventories())
        }
    }

    @Test
    fun `the plugins page shows plugins while skills are still loading`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp())
            val gate = CompletableDeferred<Unit>().also { desktop.skillsGate = it }

            val page = async { app.refreshCustomizations() }
            val early = app.settingsStore.state.first { it.customizations.plugins.isNotEmpty() }

            assertEquals(CustomizationsLoadPhase.LOADING, early.customizationsLoadPhase)
            assertTrue(early.customizations.skills.isEmpty())
            gate.complete(Unit)
            assertEquals(1, page.await().skills.size)
            assertEquals(CustomizationsLoadPhase.LOADED, app.settingsStore.state.value.customizationsLoadPhase)
        }
    }

    @Test
    fun `connecting does not end the download the plugins page waits for`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp())
            val gate = CompletableDeferred<Unit>().also { desktop.skillsGate = it }
            val page = async { app.refreshCustomizations() }
            app.settingsStore.state.first { it.customizations.plugins.isNotEmpty() }

            app.refreshCustomizations(skillRead = SkillRead.SAVED_ONLY)

            val state = app.settingsStore.state.value
            assertEquals(CustomizationsLoadPhase.LOADING, state.customizationsLoadPhase, "Without skills it looks empty")
            assertTrue(state.isRefreshingCustomizations)
            gate.complete(Unit)
            assertEquals(1, page.await().skills.size)
        }
    }

    @Test
    fun `an older saved-only read does not replace what the plugins page loaded`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp())
            val gate = CompletableDeferred<Unit>().also { desktop.firstPluginsGate = it }
            val connecting = async { app.refreshCustomizations(skillRead = SkillRead.SAVED_ONLY) }
            withTimeout(20_000L) { while (desktop.calls("GetAllPlugins") == 0) delay(10) }

            // The page asks for a project, so its request does not join the one that already waits.
            app.refreshCustomizations(workspaceUri = repo.single())
            assertEquals(1, app.settingsStore.state.value.customizations.skills.size)

            gate.complete(Unit)
            connecting.await()
            assertEquals(1, app.settingsStore.state.value.customizations.skills.size)
        }
    }

    @Test
    fun `the refresh button asks the computer and connecting does not`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp())
            app.refreshCustomizations(skillRead = SkillRead.SAVED_ONLY)
            assertEquals(0, desktop.skillDownloads())

            app.refreshCustomizations()
            app.refreshCustomizations()
            assertEquals(1, desktop.skillDownloads())

            app.refreshCustomizations(probeIfOffline = true)
            assertEquals(2, desktop.skillDownloads())
            assertFalse(app.settingsStore.state.value.isRefreshingCustomizations)
        }
    }

    @Test
    fun `the saved file survives a restart and a damaged file counts as empty`() = runTest {
        val files = MemoryFiles()
        val saved = SkillInventory("mac-a", repo, skills = emptyList(), slashCommands = emptyList(), fetchedAtMs = 5L)
        FileBackedProjectionStorage(files).saveSkillInventories(listOf(saved))

        assertEquals(listOf(saved), FileBackedProjectionStorage(files).loadSkillInventories())

        val name = files.files.keys.single()
        files.files[name] = "{damaged"
        assertEquals(emptyList(), FileBackedProjectionStorage(files).loadSkillInventories())

        FileBackedProjectionStorage(files).saveSkillInventories(emptyList())
        assertFalse(name in files.files, "An empty list leaves no file behind")
    }

    @Test
    fun `a saved-only read that fails late leaves the computer offline on the page`() = runTest {
        withContext(Dispatchers.Default) {
            val app = desktop.connect(desktop.startApp())
            val gate = CompletableDeferred<Unit>().also { desktop.firstPluginsGate = it }
            val connecting = async { app.refreshCustomizations(skillRead = SkillRead.SAVED_ONLY) }
            withTimeout(20_000L) { while (desktop.calls("GetAllPlugins") == 0) delay(10) }

            app.settingsStore.setCustomizationsDisconnected(scopeKey = "global", hostName = "demo-mac", message = "demo-mac is offline")
            gate.complete(Unit)
            connecting.await()

            val state = app.settingsStore.state.value
            assertEquals(CustomizationsLoadPhase.DISCONNECTED, state.customizationsLoadPhase)
            assertEquals("demo-mac is offline", state.customizationsErrorMessage)
        }
    }
}
