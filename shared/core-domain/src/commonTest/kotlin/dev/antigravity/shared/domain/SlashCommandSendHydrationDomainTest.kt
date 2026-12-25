package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SlashCommandSendHydrationDomainTest {

    @Test
    fun sendMessageHydratesSlashSkillsWhenUnloadedAndEncodesStructuredScopeItems() = runTest {
        withContext(Dispatchers.Default) {
            var getAllSkillsCalls = 0
            var capturedSendBody: JsonObject? = null
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/pocketion"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetSlashCommands") -> respond(
                        content = """{"commands":[]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllSkills") -> {
                        getAllSkillsCalls += 1
                        respond(
                            content = """
                                {
                                  "skills": [
                                    {
                                      "name": "gemini-app",
                                      "description": "Delegate coding to desktop app",
                                      "path": "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
                                      "customizationScope": "CUSTOMIZATION_SCOPE_GLOBAL"
                                    },
                                    {
                                      "name": "generative_ui",
                                      "description": "Render interactive widgets",
                                      "path": "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md",
                                      "isBuiltin": true
                                    },
                                    {
                                      "name": "codex-computer-use",
                                      "description": "Computer use automation",
                                      "path": "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md",
                                      "customizationScope": "CUSTOMIZATION_SCOPE_GLOBAL"
                                    }
                                  ]
                                }
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/GetAllWorkflows") -> respond(
                        content = """{"workflows":[]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/ListMcpPrompts") -> respond(
                        content = """{"prompts":[]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/SendUserCascadeMessage") -> {
                        capturedSendBody = Json.parseToJsonElement(req.body.toByteArray().decodeToString()).jsonObject
                        respond(
                            content = """{}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond(
                        content = """{}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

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
            val testCascadeId = "b1c2d3e4-0001-4000-8000-000000000001"
            coordinator.restoreSavedSession(startSummaryStream = false)
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = testCascadeId,
                    title = "Live skill chat",
                    projectSlug = "pocketion",
                    workspaceUri = "file:///Users/dev/pocketion",
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_794_406_100_000L,
                ),
            )

            // Sending a plain message does NOT trigger slash command hydration.
            coordinator.sendMessage(
                cascadeId = testCascadeId,
                message = "Check build status",
                workspaceUri = "file:///Users/dev/pocketion",
            )
            assertEquals(0, getAllSkillsCalls)

            // Sending a message containing desktop skills hydrates once and emits structured SlashCommandScopeItems.
            coordinator.sendMessage(
                cascadeId = testCascadeId,
                message = "/gemini-app /generative_ui /codex-computer-use inspect layout",
                workspaceUri = "file:///Users/dev/pocketion",
            )
            assertEquals(1, getAllSkillsCalls)

            val sendBody = assertNotNull(capturedSendBody)
            val slashNames = sendBody["items"]!!.jsonArray.mapNotNull { el ->
                el.jsonObject["item"]?.jsonObject
                    ?.get("slashCommand")?.jsonObject
                    ?.get("info")?.jsonObject
                    ?.get("name")?.jsonPrimitive?.contentOrNull
            }
            assertEquals(listOf("gemini-app", "generative_ui", "codex-computer-use"), slashNames)

            // Mid-message filtering now resolves hydrated desktop skills.
            val midMatches = coordinator.filteredSlashCommands(
                draft = "please /gem",
                isRemoteAgent = false,
            )
            assertTrue(midMatches.any { it.command == "/gemini-app" })
        }
    }

    @Test
    fun primarySkillRpcFailureDoesNotPoisonLiveCatalogAndWorkspaceChangeMarksRefreshNeeded() = runTest {
        withContext(Dispatchers.Default) {
            var failPrimary = true
            var skillCalls = 0
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/repo-a"},{"workspaceUri":"file:///Users/dev/repo-b"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetSlashCommands") -> {
                        if (failPrimary) {
                            respond("timeout", HttpStatusCode.GatewayTimeout)
                        } else {
                            respond("""{"commands":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        }
                    }
                    path.endsWith("/GetAllSkills") -> {
                        skillCalls += 1
                        if (failPrimary) {
                            respond("shed", HttpStatusCode.ServiceUnavailable)
                        } else {
                            val reqBody = req.body.toByteArray().decodeToString()
                            val skillName = if (reqBody.contains("repo-b")) "repo-b-skill" else "codex-computer-use"
                            respond(
                                content = """{"skills":[{"name":"$skillName","description":"Desktop skill","path":"/Users/dev/.gemini/config/skills/$skillName/SKILL.md"}]}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    path.endsWith("/GetAllWorkflows") -> respond("""{"workflows":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/ListMcpPrompts") -> respond("""{"prompts":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    else -> respond("""{}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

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

            // 1. Primary skill RPCs fail while auxiliary RPCs return empty -> must NOT poison liveSlashCommands with [].
            val failedAttempt = coordinator.refreshSlashCommands(
                workspaceUris = listOf("file:///Users/dev/repo-a"),
                force = true,
                userInitiated = false,
            )
            assertNull(failedAttempt)
            assertNull(coordinator.settingsStore.state.value.liveSlashCommands)
            assertTrue(coordinator.needsSlashCommandsRefresh(workspaceUris = listOf("file:///Users/dev/repo-a")))

            // 2. Retry succeeds for repo-a -> liveSlashCommands hydrated; repo-a no longer needs refresh, repo-b does.
            failPrimary = false
            val recovered = coordinator.refreshSlashCommands(
                workspaceUris = listOf("file:///Users/dev/repo-a"),
                force = true,
                userInitiated = true,
            )
            assertNotNull(recovered)
            assertTrue(recovered.any { it.command == "/codex-computer-use" })
            assertFalse(coordinator.needsSlashCommandsRefresh(workspaceUris = listOf("file:///Users/dev/repo-a")))
            assertTrue(coordinator.needsSlashCommandsRefresh(workspaceUris = listOf("file:///Users/dev/repo-b")))

            // 3. Lazy refresh on workspace switch to repo-b fetches repo-b's skills cleanly.
            val repoB = coordinator.refreshSlashCommands(
                workspaceUris = listOf("file:///Users/dev/repo-b"),
                force = false,
                userInitiated = true,
            )
            assertNotNull(repoB)
            assertTrue(repoB.any { it.command == "/repo-b-skill" })
            assertFalse(coordinator.needsSlashCommandsRefresh(workspaceUris = listOf("file:///Users/dev/repo-b")))
            assertEquals(2, skillCalls, "A timeout must not start the big download; the other two opens needed it")
        }
    }

    @Test
    fun partialPrimaryFailureDoesNotLockOutNeedsRefreshAndInteractiveRetryBypassesBackgroundCooldown() = runTest {
        var failSkills = true
        var skillCalls = 0

        val engine = MockEngine { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/GetWorkspaceInfos") -> respond(
                    content = """{"workspaces":[{"workspaceUri":"file:///Users/dev/repo-a","displayName":"repo-a"}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetAllCascadeTrajectories") -> respond(
                    content = """{"trajectorySummaries":{}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetSlashCommands") -> respond(
                    content = """{"commands":[{"info":{"name":"plan","type":"SLASH_COMMAND_TYPE_SYSTEM"},"description":"Draft plan"}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetAllSkills") -> {
                    skillCalls += 1
                    if (failSkills) {
                        respond("timeout", HttpStatusCode.GatewayTimeout)
                    } else {
                        respond(
                            content = """{"skills":[{"name":"mobile-use","description":"Operate simulators","path":"/Users/dev/.gemini/config/plugins/mobile-use/skills/mobile-use/SKILL.md"}]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                path.endsWith("/GetAllPlugins") -> respond(
                    content = """{"plugins":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetAllWorkflows") -> respond("""{"workflows":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                path.endsWith("/ListMcpPrompts") -> respond("""{"prompts":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                else -> respond("""{}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }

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

        // 1. Opening `/` gets `/plan` while `GetAllSkills` fails -> must keep `needsSlashCommandsRefresh == true`.
        val partial = coordinator.refreshSlashCommands(
            workspaceUris = listOf("file:///Users/dev/repo-a"),
            force = false,
            userInitiated = true,
        )
        assertEquals(listOf("/plan"), partial?.map { it.command })
        assertTrue(coordinator.isLastSlashCommandsFetchIncomplete())
        assertTrue(coordinator.needsSlashCommandsRefresh(workspaceUris = listOf("file:///Users/dev/repo-a")))

        // 2. Retry must not wait for the failure cooldown and hydrates `/mobile-use`.
        failSkills = false
        val recovered = coordinator.refreshSlashCommands(
            workspaceUris = listOf("file:///Users/dev/repo-a"),
            force = true,
            userInitiated = true,
        )
        assertNotNull(recovered)
        assertTrue(recovered.any { it.command == "/mobile-use" })
        assertFalse(coordinator.isLastSlashCommandsFetchIncomplete())
        assertFalse(coordinator.needsSlashCommandsRefresh(workspaceUris = listOf("file:///Users/dev/repo-a")))
        assertFalse(coordinator.settingsStore.state.value.isRefreshingSlashCommands)
        assertEquals(2, skillCalls)
    }
}
