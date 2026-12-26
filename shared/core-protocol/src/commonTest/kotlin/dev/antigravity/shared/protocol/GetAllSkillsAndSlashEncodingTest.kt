package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SemanticIcon
import dev.antigravity.shared.model.SlashCommandCategory
import dev.antigravity.shared.model.SlashCommandExecutionKind
import dev.antigravity.shared.model.SlashCommandItem
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.ByteString.Companion.toByteString

class GetAllSkillsAndSlashEncodingTest {

    private fun testDirectHost(): RemoteHostInstance = RemoteHostInstance(
        instanceId = "host-skill-test",
        hostname = "demo-mac",
        endpointUrl = "https://127.0.0.1:42100",
        channel = RemoteConnectionChannel.DIRECT_HOST,
    )

    @Test
    fun getAllSkillsIsRegisteredInCapabilityRegistryReadPolicyAndMetadataAllowlist() {
        assertEquals(HostCapability.CUSTOMIZATIONS_CATALOG, HostCapability.capabilityForMethod("GetAllSkills"))
        assertTrue("GetAllSkills" in HostCapability.allRegisteredMethods)
        assertTrue(ReadRequestPolicy.isWhitelistedReadOnlyMethod("GetAllSkills"))
        assertTrue("GetAllSkills" in AntigravityKmpRpcClient.NON_CRITICAL_METADATA_RPC_METHODS)
    }

    @Test
    fun parseGetSlashCommandsResponsePreservesWireMetadata() {
        val resp = buildJsonObject {
            put("commands", buildJsonArray {
                add(buildJsonObject {
                    put("info", buildJsonObject {
                        put("name", "gemini-app")
                        put("type", "SLASH_COMMAND_TYPE_SKILL")
                        put("definitionPath", "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md")
                        put(
                            "modelFacingText",
                            "<SKILL>The user requested you read and use the \"gemini-app\" skill. The path to the skill file is:\n/Users/dev/.gemini/config/skills/gemini-app/SKILL.md</SKILL>",
                        )
                        put("displayName", "Gemini App")
                    })
                    put("description", "Delegate coding to desktop app")
                })
                add(buildJsonObject {
                    put("info", buildJsonObject {
                        put("name", "generative_ui")
                        put("type", 2)
                        put("definitionPath", "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md")
                    })
                    put("description", "Render interactive widgets")
                })
                add(buildJsonObject {
                    put("info", buildJsonObject {
                        put("name", "plan")
                        put("type", 1)
                        put("displayName", "Implementation Plan")
                    })
                    put("description", "Draft an implementation plan")
                })
            })
        }

        val parsed = V233RpcPayloadCodec.parseGetSlashCommandsResponse(resp)
        assertEquals(3, parsed.size)

        val gemini = parsed[0]
        assertEquals("/gemini-app", gemini.command)
        assertEquals("gemini-app", gemini.wireName)
        assertEquals("SLASH_COMMAND_TYPE_SKILL", gemini.slashCommandType)
        assertEquals("/Users/dev/.gemini/config/skills/gemini-app/SKILL.md", gemini.definitionPath)
        assertTrue(gemini.modelFacingText.orEmpty().startsWith("<SKILL>"))

        val genUi = parsed[1]
        assertEquals("/generative_ui", genUi.command)
        assertEquals("generative_ui", genUi.wireName)
        assertEquals("SLASH_COMMAND_TYPE_SKILL", genUi.slashCommandType)
        assertTrue(genUi.isBuiltInSkill)
        assertNotNull(genUi.resolvedModelFacingText())

        val plan = parsed[2]
        assertEquals("/plan", plan.command)
        assertEquals("plan", plan.wireName)
        assertEquals("SLASH_COMMAND_TYPE_SYSTEM", plan.slashCommandType)
    }

    @Test
    fun parseGetAllSkillsResponseAndMergeRespectsPriorityAndDisableSlashCommand() {
        val skillsResp = buildJsonObject {
            put("skills", buildJsonArray {
                add(buildJsonObject {
                    put("name", "gemini-app")
                    put("description", "Delegate coding to Gemini Mac App")
                    put("path", "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md")
                    put("customizationScope", "CUSTOMIZATION_SCOPE_GLOBAL")
                    put("disableSlashCommand", false)
                })
                add(buildJsonObject {
                    put("name", "codex-computer-use")
                    put("description", "Computer use automation")
                    put("path", "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md")
                    put("scope", "global")
                })
                add(buildJsonObject {
                    put("name", "generative_ui")
                    put("description", "Render interactive HTML widgets")
                    put("path", "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md")
                    put("isBuiltin", true)
                })
                add(buildJsonObject {
                    put("name", "hidden-bg-skill")
                    put("description", "Model-only skill")
                    put("path", "/Users/dev/repo/.agents/skills/hidden-bg-skill/SKILL.md")
                    put("scope", "workspace")
                    put("disableSlashCommand", true)
                })
            })
        }

        val decoded = V233RpcPayloadCodec.parseGetAllSkillsResponse(skillsResp)
        assertEquals(4, decoded.skills.size)
        assertEquals(3, decoded.slashCommands.size)
        assertTrue(decoded.skills.any { it.name == "hidden-bg-skill" && it.disableSlashCommand })
        assertFalse(decoded.slashCommands.any { it.command == "/hidden-bg-skill" })

        val codexSlash = decoded.slashCommands.first { it.command == "/codex-computer-use" }
        assertEquals("SLASH_COMMAND_TYPE_SKILL", codexSlash.slashCommandType)
        assertEquals("/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md", codexSlash.definitionPath)
        assertEquals("codex-computer-use", codexSlash.wireName)
        assertEquals(
            "<SKILL>The user requested you read and use the \"codex-computer-use\" skill. The path to the skill file is:\n/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md</SKILL>",
            codexSlash.resolvedModelFacingText(),
        )

        // Merging slashCommands -> skills -> workflows -> mcpPrompts keeps priority and enriches missing path.
        val slashWithoutPath = SlashCommandItem(
            command = "/gemini-app",
            title = "Gemini App",
            summary = "From GetSlashCommands",
            icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
            category = SlashCommandCategory.CUSTOM_SKILL,
            slashCommandType = "SLASH_COMMAND_TYPE_SKILL",
            wireName = "gemini-app",
        )
        val merged = V233RpcPayloadCodec.mergeLiveSlashCommands(
            slashCommands = listOf(slashWithoutPath),
            skills = decoded.slashCommands,
            workflows = emptyList(),
            mcpPrompts = emptyList(),
        )
        val mergedGemini = merged.first { it.command == "/gemini-app" }
        assertEquals("From GetSlashCommands", mergedGemini.summary)
        assertEquals("/Users/dev/.gemini/config/skills/gemini-app/SKILL.md", mergedGemini.definitionPath)
    }

    @Test
    fun slashCommandPromptEncoderEncodesSingleMidMessageAndChainedSkillsAndDedupsAttachments() {
        val known = listOf(
            SlashCommandItem(
                command = "/gemini-app",
                title = "Gemini App",
                summary = "Delegate coding",
                icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
                category = SlashCommandCategory.CUSTOM_SKILL,
                slashCommandType = "SLASH_COMMAND_TYPE_SKILL",
                definitionPath = "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
                wireName = "gemini-app",
            ),
            SlashCommandItem(
                command = "/generative_ui",
                title = "Generative UI",
                summary = "Interactive widgets",
                icon = SemanticIcon.COMMAND_GENERATIVE_UI,
                category = SlashCommandCategory.APP_ONLY,
                aliases = listOf("/generative-ui"),
                isBuiltInSkill = true,
                slashCommandType = "SLASH_COMMAND_TYPE_SKILL",
                definitionPath = "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md",
                wireName = "generative_ui",
            ),
            SlashCommandItem(
                command = "/codex-computer-use",
                title = "Codex Computer Use",
                summary = "Desktop UI control",
                icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
                category = SlashCommandCategory.CUSTOM_SKILL,
                slashCommandType = "SLASH_COMMAND_TYPE_SKILL",
                definitionPath = "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md",
                wireName = "codex-computer-use",
            ),
            SlashCommandItem(
                command = "/new",
                title = "New Conversation",
                summary = "Local client action",
                icon = SemanticIcon.COMMAND_NEW_CHAT,
                category = SlashCommandCategory.APP_AND_CLI,
                executionKind = SlashCommandExecutionKind.CLIENT_ACTION,
            ),
            SlashCommandItem(
                command = "/feedback",
                title = "Report an issue",
                summary = "PocketIon only",
                icon = SemanticIcon.COMMAND_FEEDBACK,
                category = SlashCommandCategory.POCKET_ION,
                executionKind = SlashCommandExecutionKind.CLIENT_ACTION,
            ),
        )

        // 1. Plain prose, file paths, and client-only commands stay as a single text item.
        val plain = SlashCommandPromptEncoder.encode("Check /Users/dev/foo and apps/ios/App", known)
        assertEquals(1, plain.items.size)
        assertEquals("Check /Users/dev/foo and apps/ios/App", plain.items[0]["text"]?.jsonPrimitive?.contentOrNull)

        val clientOnly = SlashCommandPromptEncoder.encode("/new /feedback hello", known)
        assertEquals(1, clientOnly.items.size)
        assertEquals("/new /feedback hello", clientOnly.items[0]["text"]?.jsonPrimitive?.contentOrNull)

        // 2. Chained 3-skill prompt interleaves structured SlashCommandScopeItems and text.
        val chained = SlashCommandPromptEncoder.encode(
            "/gemini-app /generative_ui /codex-computer-use build a dashboard",
            known,
        )
        assertEquals(6, chained.items.size)
        assertEquals("gemini-app", chained.items[0]["item"]!!.jsonObject["slashCommand"]!!.jsonObject["info"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("SLASH_COMMAND_TYPE_SKILL", chained.items[0]["item"]!!.jsonObject["slashCommand"]!!.jsonObject["info"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("/Users/dev/.gemini/config/skills/gemini-app/SKILL.md", chained.items[0]["item"]!!.jsonObject["slashCommand"]!!.jsonObject["info"]!!.jsonObject["definitionPath"]!!.jsonPrimitive.content)
        assertTrue(chained.items[0]["item"]!!.jsonObject["slashCommand"]!!.jsonObject["info"]!!.jsonObject["modelFacingText"]!!.jsonPrimitive.content.contains("<SKILL>"))
        assertEquals(" ", chained.items[1]["text"]!!.jsonPrimitive.content)
        assertEquals("generative_ui", chained.items[2]["item"]!!.jsonObject["slashCommand"]!!.jsonObject["info"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(" ", chained.items[3]["text"]!!.jsonPrimitive.content)
        assertEquals("codex-computer-use", chained.items[4]["item"]!!.jsonObject["slashCommand"]!!.jsonObject["info"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(" build a dashboard", chained.items[5]["text"]!!.jsonPrimitive.content)

        // 3. Mid-message invocation preserves leading and trailing text.
        val mid = SlashCommandPromptEncoder.encode("please run /gemini-app now", known)
        assertEquals(3, mid.items.size)
        assertEquals("please run ", mid.items[0]["text"]!!.jsonPrimitive.content)
        assertEquals("gemini-app", mid.items[1]["item"]!!.jsonObject["slashCommand"]!!.jsonObject["info"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(" now", mid.items[2]["text"]!!.jsonPrimitive.content)

        // 4. Attachment deduplication and path enrichment.
        val duplicateChip = ComposerAttachmentChip(
            id = "chip-1",
            kind = ComposerAttachmentChip.Kind.SKILL,
            label = "/gemini-app",
        )
        assertNull(
            SlashCommandPromptEncoder.buildAttachmentSlashCommandScopeItem(
                chip = duplicateChip,
                knownSlashCommands = known,
                alreadyIncludedCommandNamesLowercase = mid.matchedCommandNamesLowercase,
            ),
        )

        val extraChip = ComposerAttachmentChip(
            id = "chip-2",
            kind = ComposerAttachmentChip.Kind.SKILL,
            label = "custom-audit",
            targetUri = "/Users/dev/repo/.agents/skills/custom-audit/SKILL.md",
        )
        val encodedChip = SlashCommandPromptEncoder.buildAttachmentSlashCommandScopeItem(
            chip = extraChip,
            knownSlashCommands = known,
            alreadyIncludedCommandNamesLowercase = mid.matchedCommandNamesLowercase,
        )
        assertNotNull(encodedChip)
        val chipInfo = encodedChip["item"]!!.jsonObject["slashCommand"]!!.jsonObject["info"]!!.jsonObject
        assertEquals("custom-audit", chipInfo["name"]!!.jsonPrimitive.content)
        assertEquals("SLASH_COMMAND_TYPE_SKILL", chipInfo["type"]!!.jsonPrimitive.content)
        assertEquals("/Users/dev/repo/.agents/skills/custom-audit/SKILL.md", chipInfo["definitionPath"]!!.jsonPrimitive.content)
        assertTrue(chipInfo["modelFacingText"]!!.jsonPrimitive.content.contains("custom-audit"))
    }

    @Test
    fun rpcClientFetchesGetAllSkillsMergesCustomizationsAndEncodesSendUserCascadeMessageItems() = runTest {
        var capturedSendBody: JsonObject? = null
        val engine = MockEngine { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/GetAllSkills") -> respond(
                    content = """
                        {
                          "skills": [
                            {
                              "name": "gemini-app",
                              "description": "Delegate coding",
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
                              "description": "Desktop automation",
                              "path": "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md",
                              "customizationScope": "CUSTOMIZATION_SCOPE_GLOBAL"
                            },
                            {
                              "name": "firebase:deploy",
                              "description": "Deploy via Firebase",
                              "path": "/Users/dev/.gemini/plugins/firebase/skills/deploy/SKILL.md",
                              "pluginName": "firebase"
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetAllPlugins") -> respond(
                    content = """
                        {
                          "plugins": [
                            {
                              "id": "plugin-firebase",
                              "name": "firebase",
                              "enabled": true,
                              "skills": [
                                {"name": "firebase:deploy", "description": "Plugin skill without path"}
                              ]
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetAllCustomAgentConfigs") -> respond(
                    content = """{"agents":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetSlashCommands") -> respond(
                    content = """
                        {
                          "commands": [
                            {
                              "info": {
                                "name": "plan",
                                "type": "SLASH_COMMAND_TYPE_SYSTEM",
                                "displayName": "Implementation Plan"
                              },
                              "description": "Draft a plan"
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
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
                else -> respond("""{}""", HttpStatusCode.NotFound)
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testDirectHost(),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        val catalog = client.fetchCustomizationsCatalog(workspaceUris = listOf("file:///Users/dev/repo"))
        assertEquals(4, catalog.skills.size)
        val firebaseSkill = catalog.skills.first { it.name == "firebase:deploy" }
        assertEquals("/Users/dev/.gemini/plugins/firebase/skills/deploy/SKILL.md", firebaseSkill.path)
        assertTrue(catalog.skills.any { it.name == "gemini-app" && it.path != null })

        val liveSlash = client.fetchSlashCommands(workspaceUris = listOf("file:///Users/dev/repo"))
        assertNotNull(liveSlash)
        assertTrue(liveSlash.any { it.command == "/plan" })
        assertTrue(liveSlash.any { it.command == "/gemini-app" })
        assertTrue(liveSlash.any { it.command == "/generative_ui" })
        assertTrue(liveSlash.any { it.command == "/codex-computer-use" })

        client.sendUserCascadeMessage(
            cascadeId = "cas-skill-wire-1",
            message = "/gemini-app /generative_ui /codex-computer-use render report",
            attachments = listOf(
                ComposerAttachmentChip(
                    id = "dup-gemini",
                    kind = ComposerAttachmentChip.Kind.SKILL,
                    label = "/gemini-app",
                ),
            ),
            knownSlashCommands = liveSlash,
        )

        val body = assertNotNull(capturedSendBody)
        val items = body["items"]!!.jsonArray
        val slashNames = items.mapNotNull { el ->
            el.jsonObject["item"]?.jsonObject
                ?.get("slashCommand")?.jsonObject
                ?.get("info")?.jsonObject
                ?.get("name")?.jsonPrimitive?.contentOrNull
        }
        assertEquals(listOf("gemini-app", "generative_ui", "codex-computer-use"), slashNames)
    }

    @Test
    fun fetchCustomizationsCatalogPropagatesUnauthorizedFromGetAllSkills() = runTest {
        val engine = MockEngine { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/GetAllSkills") -> respond(
                    content = """{"error":"unauthorized"}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetAllPlugins") -> respond(
                    content = """{"plugins":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> respond(
                    content = """{}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val client = AntigravityKmpRpcClient(
            host = testDirectHost(),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        assertFailsWith<AntigravityRpcError.Unauthorized> {
            client.fetchCustomizationsCatalog()
        }
    }

    @Test
    fun fetchSlashCommandsReturnsNullInsteadOfEmptyWhenPrimaryDiscoveryRpcsFail() = runTest {
        val engine = MockEngine { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/GetSlashCommands") -> respond(
                    content = """{"code":"deadline_exceeded","message":"timeout"}""",
                    status = HttpStatusCode.GatewayTimeout,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetAllSkills") -> respond(
                    content = """{"code":"unavailable","message":"shed"}""",
                    status = HttpStatusCode.ServiceUnavailable,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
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
                else -> respond(
                    content = """{}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val client = AntigravityKmpRpcClient(
            host = testDirectHost(),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        val result = client.fetchSlashCommands(workspaceUris = listOf("file:///Users/dev/repo"))
        assertNull(result, "Empty auxiliary RPCs must not poison fetchSlashCommands into [] when primary skill RPCs fail")
    }

    @Test
    fun userInitiatedSlashCommandsBypassCloudRelayMetadataSheddingWhileBackgroundRespectsIt() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "inst-skill-shed-1"
            val stateMutex = Mutex()
            var proxyCalls = 0
            var failListWith504 = false
            val validKey = "AI" + "zaSySKILLSHED0000000000000000000000000"
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> if (stateMutex.withLock { failListWith504 }) {
                        respond(
                            content = "gateway timeout",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    } else {
                        respond(
                            content = """[[["$hostUuid",["demo-mac","2.38.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        stateMutex.withLock { proxyCalls += 1 }
                        val bodyText = req.body.toByteArray().decodeToString()
                        val jspb = Json.parseToJsonElement(bodyText).jsonArray
                        val rpcPath = jspb[1].jsonPrimitive.content
                        val innerJson = when {
                            rpcPath.endsWith("/GetAllSkills") -> """{"skills":[{"name":"codex-computer-use","description":"Manual PC skill","path":"/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md"}]}"""
                            rpcPath.endsWith("/GetSlashCommands") -> """{"commands":[]}"""
                            rpcPath.endsWith("/GetAllWorkflows") -> """{"workflows":[]}"""
                            rpcPath.endsWith("/ListMcpPrompts") -> """{"prompts":[]}"""
                            else -> "{}"
                        }
                        val b64 = innerJson.encodeToByteArray().toByteString().base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val relayHost = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "demo-mac",
                endpointUrl = "https://antigravity.google.com",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
            )
            val client = AntigravityKmpRpcClient(
                host = relayHost,
                sessionCookie = "SAPISID=test-sapisid",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            try {
                // Seed reachable instance, then trigger 2 consecutive core control-plane 504 failures to open shedding gate.
                assertEquals(1, client.listRelayInstances().size)
                stateMutex.withLock { failListWith504 = true }
                runCatching { client.listRelayInstances() }
                runCatching { client.listRelayInstances() }
                assertTrue(client.isMetadataSheddingActive(targetUuid = hostUuid))

                // 1. Background refresh (userInitiated = false) respects metadata shedding and hits zero network calls.
                val background = client.fetchSlashCommands(
                    workspaceUris = listOf("file:///Users/dev/repo"),
                    instanceUuidOverride = hostUuid,
                    userInitiated = false,
                )
                assertNull(background)
                assertEquals(0, stateMutex.withLock { proxyCalls }, "Background slash refresh must stay shed during weak-network recovery")
                assertTrue(client.shedMetadataRpcCount >= 1)

                // 2. Interactive `/` trigger (userInitiated = true) bypasses shedding and fetches PC skills.
                val interactive = client.fetchSlashCommands(
                    workspaceUris = listOf("file:///Users/dev/repo"),
                    instanceUuidOverride = hostUuid,
                    userInitiated = true,
                )
                assertNotNull(interactive)
                assertTrue(interactive.any { it.command == "/codex-computer-use" })
                assertTrue(stateMutex.withLock { proxyCalls } >= 1)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun fetchSlashCommandsDetailedStripsTempCascadeIdStreamsPartialAndFallsBackToPluginSkills() = runTest {
        var capturedSlashReq: JsonObject? = null
        val partialSnapshots = mutableListOf<List<String>>()
        val engine = MockEngine { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/GetSlashCommands") -> {
                    capturedSlashReq = Json.parseToJsonElement(req.body.toByteArray().decodeToString()).jsonObject
                    respond(
                        content = """
                            {
                              "commands": [
                                {
                                  "info": {
                                    "name": "plan",
                                    "type": "SLASH_COMMAND_TYPE_SYSTEM"
                                  },
                                  "description": "Draft an implementation plan"
                                }
                              ]
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                path.endsWith("/GetAllSkills") -> respond(
                    content = """{"code":"deadline_exceeded","message":"payload timeout"}""",
                    status = HttpStatusCode.GatewayTimeout,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetAllPlugins") -> respond(
                    content = """
                        {
                          "plugins": [
                            {
                              "id": "mobile-use",
                              "name": "mobile-use",
                              "isEnabled": true,
                              "skills": [
                                {
                                  "name": "mobile-use",
                                  "description": "Operate iOS and Android simulators",
                                  "path": "/Users/dev/.gemini/config/plugins/mobile-use/skills/mobile-use/SKILL.md"
                                }
                              ]
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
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
                else -> respond("""{}""", HttpStatusCode.NotFound)
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testDirectHost(),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        try {
            val result = client.fetchSlashCommandsDetailed(
                workspaceUris = listOf("file:///Users/dev/repo"),
                cascadeId = "cas-optimistic-local-1",
                userInitiated = true,
                onPartialCommands = { partial ->
                    partialSnapshots.add(partial.map { it.command })
                },
            )
            // 1. Optimistic local `cas-...` ID is stripped and `cascadeConfig` is sent.
            val slashReq = assertNotNull(capturedSlashReq)
            assertNull(slashReq["cascadeId"], "Optimistic temp cascadeId must never be sent to GetSlashCommands")
            assertNotNull(slashReq["cascadeConfig"], "GetSlashCommands must include cascadeConfig")

            // 2. Partial callback emitted `/plan` before final completion.
            assertTrue(partialSnapshots.any { "/plan" in it })

            // 3. Plugin fallback surfaced `/mobile-use` even when `GetAllSkills` timed out, while flagging partial primary failure.
            val cmds = assertNotNull(result.commands)
            assertTrue(cmds.any { it.command == "/plan" })
            assertTrue(cmds.any { it.command == "/mobile-use" && it.definitionPath?.endsWith("mobile-use/SKILL.md") == true })
            assertTrue(result.hasPartialPrimaryFailure)
        } finally {
            client.close()
        }
    }

    @Test
    fun `the light list request names the model like a message does`() = runTest {
        // Without a model the computer answers every request with "plan model not specified".
        val sent = mutableListOf<JsonObject>()
        val engine = MockEngine { req ->
            if (req.url.encodedPath.endsWith("/GetSlashCommands")) {
                sent += Json.parseToJsonElement(req.body.toByteArray().decodeToString()).jsonObject
            }
            respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = AntigravityKmpRpcClient(
            host = testDirectHost(),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        fun JsonObject.requestedModel(): JsonObject? = this["cascadeConfig"]?.jsonObject
            ?.get("plannerConfig")?.jsonObject?.get("requestedModel")?.jsonObject
        try {
            client.fetchSlashCommandsDetailed(userInitiated = true, forceFreshRead = true, modelId = "MODEL_PLACEHOLDER_M37")
            client.fetchSlashCommandsDetailed(
                userInitiated = true,
                forceFreshRead = true,
                modelId = "demo-alias",
                isModelAlias = true,
            )
            client.fetchSlashCommandsDetailed(userInitiated = true, forceFreshRead = true)

            assertEquals(
                listOf(
                    JsonObject(mapOf("model" to JsonPrimitive("MODEL_PLACEHOLDER_M37"))),
                    JsonObject(mapOf("alias" to JsonPrimitive("demo-alias"))),
                    null,
                ),
                sent.map { it.requestedModel() },
            )
        } finally {
            client.close()
        }
    }
}
