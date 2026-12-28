package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AutomationProjectChange
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutomationAndCloud403RegressionTest {

    private fun pbVarint(field: Int, value: Long): ByteArray =
        ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) + ProtobufStepCodec.encodeVarint(value.toULong())

    private fun pbLen(field: Int, payload: ByteArray): ByteArray =
        ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
            ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload

    private fun pbStr(field: Int, text: String): ByteArray =
        pbLen(field, text.encodeToByteArray())

    private fun buildCloudConversationEntry(
        id: String,
        title: String,
        updatedEpochSec: Long,
        workspaceUri: String = "",
    ): ByteArray {
        val ts = pbVarint(1, updatedEpochSec)
        var conv = pbStr(1, title) +
            pbVarint(2, 5L) +
            pbLen(3, ts) +
            pbStr(4, id) +
            pbVarint(5, 1L)
        if (workspaceUri.isNotEmpty()) {
            conv += pbLen(9, pbStr(1, workspaceUri))
        }
        return conv
    }

    @Test
    fun testLocalDesktopSummaryWithEmptyWorkspacesAndUuidProjectIdStaysLocalAndFiltersSoftDeleted() {
        val localProjUuid = "11111111-2222-3333-4444-555555555555"
        val payload = buildJsonObject {
            put("summary", "Evening Hydration Reminder")
            put("stepCount", 4)
            put("status", "CASCADE_RUN_STATUS_IDLE")
            put("projectId", localProjUuid)
            put("workspaces", buildJsonArray {})
        }

        val decoded = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
            cascadeId = "local-auto-run-01",
            value = payload,
            forceCloud = false,
            originInstanceUuid = "mac-dev-01",
            originHostName = "dev-mac",
        )

        assertNotNull(decoded)
        assertFalse(decoded.isCloud, "Local Desktop summary without workspace URI must remain local")
        assertNull(decoded.cloudProjectId, "Local Desktop project UUID must never leak into cloudProjectId")
        assertEquals(localProjUuid, decoded.localProjectId)
        assertEquals("", decoded.workspaceUri, "Must not fabricate cloud://<uuid> URI for local summary")
        assertEquals("Recents", decoded.projectSlug, "Raw project UUID must not leak into projectSlug")
        assertEquals("", decoded.branchName)
        assertFalse(AntigravityCloudDetector.isCloudWorkspaceUri(decoded.workspaceUri))

        // Soft-deleted summaries (`deleted`, `isDeleted`, `is_deleted`) must be excluded
        for (flag in listOf("deleted", "isDeleted", "is_deleted")) {
            val deletedPayload = buildJsonObject {
                put("summary", "Deleted Reminder")
                put("stepCount", 3)
                put("status", "CASCADE_RUN_STATUS_IDLE")
                put(flag, JsonPrimitive(true))
            }
            assertNull(
                JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                    cascadeId = "deleted-$flag",
                    value = deletedPayload,
                    forceCloud = false,
                ),
                "Summary with $flag=true must be hidden",
            )
        }

        // Unmatched ephemeral UUID workspace path in Direct OnePlatform response falls back cleanly to Recents
        val listResp = pbLen(
            1,
            buildCloudConversationEntry(
                id = "projects/demo-proj/locations/global/conversations/cid-ephemeral-1",
                title = "Cloud Reminder",
                updatedEpochSec = 1_740_000_500L,
                workspaceUri = "file:///workspace/$localProjUuid",
            ),
        )
        val page = DirectOnePlatformCodec.decodeListConversationsResponse(listResp)
        assertEquals(1, page.summaries.size)
        assertEquals("Recents", page.summaries[0].projectSlug)
        assertEquals("", page.summaries[0].workspaceUri)
    }

    @Test
    fun testDirectCloudListConversationsFiltersSubagentsAndHiddenInternalAndRollsUpActiveChild() {
        val parentFullId = "v1/default/jetski_remote_agents_3p_devbox/11111111-aaaa-bbbb-cccc-000000000001"
        val parentBareId = "11111111-aaaa-bbbb-cccc-000000000001"
        val idleParentId = "v1/default/jetski_remote_agents_3p_devbox/22222222-aaaa-bbbb-cccc-000000000002"
        val bgTaskConvId = "v1/default/jetski_remote_agents_3p_devbox/33333333-aaaa-bbbb-cccc-000000000003"

        // 1. Running child subagent arrives BEFORE its parent in the response, referencing bare parent UUID
        val runningSubagent = pbStr(1, "Subagent") +
            pbVarint(2, 4L) +
            pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/sub-active-1") +
            pbVarint(5, 2L) + // RUNNING
            pbLen(
                17,
                pbStr(5, parentBareId) +
                    pbLen(8, pbStr(1, "research") + pbStr(2, "MCP Events Code Researcher")),
            )

        // 2. Completed subagent of idleParentId must be hidden and MUST NOT mark idleParentId as running
        val finishedSubagent = pbStr(1, "MCP Apps Code Researcher") +
            pbVarint(2, 12L) +
            pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/sub-done-2") +
            pbVarint(5, 1L) + // IDLE/DONE
            pbLen(17, pbStr(5, idleParentId))

        // 3. Subagent with only subagent_spec (no parent_conversation_id)
        val specOnlySubagent = pbStr(1, "Skills Researcher") +
            pbVarint(2, 3L) +
            pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/sub-spec-3") +
            pbVarint(5, 1L) +
            pbLen(17, pbLen(8, pbStr(1, "research")))

        // 4. Subagent flagged only via CortexTrajectorySource.SUBAGENT (16)
        val sourceOnlySubagent = pbStr(1, "Source Subagent") +
            pbVarint(2, 2L) +
            pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/sub-src-4") +
            pbVarint(5, 1L) +
            pbVarint(20, 16L)

        // 5. Hidden internal via trajectory_metadata.source_metadata.hide_from_conversation_list = true
        val hiddenSourceMeta = pbStr(1, "Hidden Tool Task") +
            pbVarint(2, 2L) +
            pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/hidden-5") +
            pbVarint(5, 1L) +
            pbLen(17, pbLen(12, pbVarint(3, 1L)))

        // 6. Battle-mode fork (trajectory_metadata.is_battle_mode_fork = true)
        val battleFork = pbStr(1, "Battle Fork") +
            pbVarint(2, 2L) +
            pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/battle-6") +
            pbVarint(5, 1L) +
            pbLen(17, pbVarint(16, 1L))

        // 7. Side question (trajectory_type = 22) and commit-message generation (trajectory_type = 23)
        val sideQuestion = pbStr(1, "Side Question") +
            pbVarint(2, 2L) +
            pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/side-7") +
            pbVarint(5, 1L) +
            pbVarint(22, 22L)
        val commitGen = pbStr(1, "Commit Msg") +
            pbVarint(2, 1L) +
            pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/commit-8") +
            pbVarint(5, 1L) +
            pbVarint(22, 23L)

        // 8. Visible parent conversations
        val activeParent = pbStr(1, "Research MCP Progress") +
            pbVarint(2, 9L) +
            pbStr(4, parentFullId) +
            pbVarint(5, 1L) + // Main turn settled IDLE while subagent is still running
            pbLen(15, pbVarint(8, 1L)) // marked_as_unread = true before rollup

        val idleParent = pbStr(1, "Finished Research") +
            pbVarint(2, 8L) +
            pbStr(4, idleParentId) +
            pbVarint(5, 1L)

        val bgTaskConv = pbStr(1, "Background Worker") +
            pbVarint(2, 6L) +
            pbStr(4, bgTaskConvId) +
            pbVarint(5, 1L) +
            pbVarint(21, 1L) + // not_fully_idle = true
            pbVarint(29, 2L) // background_task_count = 2

        val listResp = pbLen(1, runningSubagent) +
            pbLen(1, finishedSubagent) +
            pbLen(1, specOnlySubagent) +
            pbLen(1, sourceOnlySubagent) +
            pbLen(1, hiddenSourceMeta) +
            pbLen(1, battleFork) +
            pbLen(1, sideQuestion) +
            pbLen(1, commitGen) +
            pbLen(1, activeParent) +
            pbLen(1, idleParent) +
            pbLen(1, bgTaskConv)

        val page = DirectOnePlatformCodec.decodeListConversationsResponse(listResp)
        assertEquals(
            listOf(parentFullId, idleParentId, bgTaskConvId),
            page.summaries.map { it.cascadeId },
            "All subagent, battle-fork, hidden source_metadata, side-question, and commit-message entries must be excluded",
        )

        val decodedActiveParent = page.summaries[0]
        assertTrue(decodedActiveParent.hasRunningSubagents, "Active child subagent must roll up onto matching parent")
        assertFalse(decodedActiveParent.isUnread, "Running subagent rollup must suppress unread badge")
        assertTrue(decodedActiveParent.hasAuthoritativeActivityState)

        val decodedIdleParent = page.summaries[1]
        assertFalse(decodedIdleParent.hasRunningSubagents, "Finished child subagent must not mark parent running")

        val decodedBg = page.summaries[2]
        assertTrue(decodedBg.notFullyIdle)
        assertEquals(2, decodedBg.backgroundTaskCount)
        assertTrue(decodedBg.isBackgroundWorking)
        assertFalse(decodedBg.isUnread)
        assertTrue(decodedBg.hasAuthoritativeActivityState)

        // JSON decoder parity: subagentSpec, numeric/enum SUBAGENT source, and nested trajectoryMetadata.sourceMetadata.hideFromConversationList
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "json-subagent-spec",
                value = buildJsonObject {
                    put("summary", "Subagent")
                    put("stepCount", 2)
                    put("trajectoryMetadata", buildJsonObject {
                        put("subagentSpec", buildJsonObject { put("role", "Code Researcher") })
                    })
                },
            ),
        )
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "json-subagent-source",
                value = buildJsonObject {
                    put("summary", "Subagent")
                    put("stepCount", 2)
                    put("source", "CORTEX_TRAJECTORY_SOURCE_SUBAGENT")
                },
            ),
        )
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "json-nested-hide",
                value = buildJsonObject {
                    put("summary", "Hidden")
                    put("stepCount", 2)
                    put("trajectoryMetadata", buildJsonObject {
                        put("sourceMetadata", buildJsonObject { put("hideFromConversationList", true) })
                    })
                },
            ),
        )
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "json-snake-case-hide",
                value = buildJsonObject {
                    put("summary", "Hidden workflow")
                    put("stepCount", 4)
                    put("trajectory_metadata", buildJsonObject {
                        put("source_metadata", buildJsonObject { put("hide_from_conversation_list", true) })
                    })
                },
            ),
        )
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "json-non-interactive-str",
                value = buildJsonObject {
                    put("summary", "Non-interactive workflow")
                    put("stepCount", 4)
                    put("trajectoryMetadata", buildJsonObject {
                        put("interactionMode", "INTERACTION_MODE_NON_INTERACTIVE")
                    })
                },
            ),
        )
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "json-non-interactive-int",
                value = buildJsonObject {
                    put("summary", "Non-interactive workflow numeric")
                    put("stepCount", 4)
                    put("trajectoryMetadata", buildJsonObject {
                        put("interactionMode", 2)
                    })
                },
            ),
        )

        // DirectOnePlatformCodec protobuf field 17 -> field 25 == 2 (INTERACTION_MODE_NON_INTERACTIVE)
        val nonInteractiveCloudEntry = pbStr(1, "Hidden workflow proto") +
            pbVarint(2, 4L) +
            pbStr(4, "projects/demo-proj/locations/global/conversations/cid-workflow-noninteractive") +
            pbVarint(5, 1L) +
            pbLen(17, pbVarint(25, 2L))
        val visibleCloudEntry = pbStr(1, "Visible interactive chat") +
            pbVarint(2, 4L) +
            pbStr(4, "projects/demo-proj/locations/global/conversations/cid-interactive-visible") +
            pbVarint(5, 1L) +
            pbLen(17, pbVarint(25, 1L))
        val nonInteractivePage = DirectOnePlatformCodec.decodeListConversationsResponse(
            pbLen(1, nonInteractiveCloudEntry) + pbLen(1, visibleCloudEntry),
        )
        assertEquals(1, nonInteractivePage.summaries.size)
        assertEquals("projects/demo-proj/locations/global/conversations/cid-interactive-visible", nonInteractivePage.summaries[0].cascadeId)

        // Jetbox event decoding: reports rawEntryCount before filtering and emits hidden IDs into removedCascadeIds
        val jetboxPayload = buildJsonObject {
            put("updates", buildJsonObject {
                put("cid-visible-1", buildJsonObject {
                    put("summary", "Visible Chat")
                    put("stepCount", 3)
                    put("status", "CASCADE_RUN_STATUS_IDLE")
                    put("trajectoryMetadata", buildJsonObject {
                        put("interactionMode", "INTERACTION_MODE_INTERACTIVE")
                    })
                })
                for (i in 1..99) {
                    put("cid-workflow-$i", buildJsonObject {
                        put("summary", "RedTeam Audit Template")
                        put("stepCount", 4)
                        put("status", "CASCADE_RUN_STATUS_IDLE")
                        put("trajectoryMetadata", buildJsonObject {
                            put("sourceMetadata", buildJsonObject {
                                put("hideFromConversationList", true)
                            })
                            put("interactionMode", "INTERACTION_MODE_NON_INTERACTIVE")
                        })
                    })
                }
            })
        }
        val jetboxEvent = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(jetboxPayload)
        assertEquals(100, jetboxEvent.rawEntryCount, "rawEntryCount must reflect pre-filter frame size for tail detection")
        assertEquals(listOf("cid-visible-1"), jetboxEvent.summaries.map { it.cascadeId })
        assertEquals(99, jetboxEvent.removedCascadeIds.size, "Hidden workflow rows must emit into removedCascadeIds for cache eviction")
        assertTrue("cid-workflow-1" in jetboxEvent.removedCascadeIds)
        assertTrue("cid-workflow-99" in jetboxEvent.removedCascadeIds)

        val gactDetailed = JsonStepAndSummaryDecoder.decodeTrajectorySummariesResponseDetailed(
            buildJsonObject {
                put("trajectorySummaries", jetboxPayload["updates"]!!)
            },
        )
        assertEquals(listOf("cid-visible-1"), gactDetailed.summaries.map { it.cascadeId })
        assertEquals(99, gactDetailed.hiddenCascadeIds.size)
        assertTrue("cid-workflow-42" in gactDetailed.hiddenCascadeIds)
    }

    @Test
    fun desktopJetboxEvictsCliRowsWithoutInferringSourceFromTitleOrInteractionMode() {
        val updates = buildJsonObject {
            val sources = mapOf(
                "terminal" to JsonPrimitive("CORTEX_TRAJECTORY_SOURCE_CLI"),
                "numeric" to JsonPrimitive(17),
                "desktop" to JsonPrimitive(18),
            )
            for ((id, source) in sources) {
                put(id, buildJsonObject {
                    put("summary", "Review CLI command")
                    put("stepCount", 3)
                    put("trajectoryMetadata", buildJsonObject { put("interactionMode", "INTERACTION_MODE_INTERACTIVE") })
                    put("source", source)
                })
            }
        }
        val payload = buildJsonObject { put("updates", updates) }
        val local = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(payload)
        assertEquals(3, local.rawEntryCount)
        assertEquals(listOf("desktop"), local.summaries.map { it.cascadeId })
        assertEquals(setOf("terminal", "numeric"), local.removedCascadeIds.toSet())
        assertEquals(3, JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(payload, forceCloud = true).summaries.size)
        val delta = buildJsonObject {
            put("delta", buildJsonObject {
                put("cascadeId", "terminal")
                put("source", "CORTEX_TRAJECTORY_SOURCE_CLI")
            })
        }
        assertEquals(listOf("terminal"), JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(delta).removedCascadeIds)
    }

    @Test
    fun testCloudGetConversation403ThrowsHttpErrorNotUnauthorizedWhile401StillThrowsUnauthorized() = runTest {
        withContext(Dispatchers.Default) {
            var getConvStatus = HttpStatusCode.Forbidden
            var listNextPageToken = "page-token-2"
            val cloudCid = "projects/demo-proj/locations/global/conversations/cid-deleted-403"
            val pb403Status = pbVarint(1, 7L) + pbStr(2, "The caller does not have permission")
            val pb401Status = pbVarint(1, 16L) + pbStr(2, "Request had invalid authentication credentials.")

            val engine = MockEngine { request ->
                val method = request.url.encodedPath.substringAfterLast('/')
                when {
                    request.url.host == "aicode.clients6.google.com" && method == "ListConversations" -> {
                        var body = pbLen(
                            1,
                            buildCloudConversationEntry(
                                id = "projects/demo-proj/locations/global/conversations/cid-healthy-1",
                                title = "Healthy Cloud Chat",
                                updatedEpochSec = 1_740_000_500L,
                            ),
                        )
                        if (listNextPageToken.isNotEmpty()) {
                            body += pbStr(2, listNextPageToken)
                        }
                        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    request.url.host == "aicode.clients6.google.com" &&
                        (method == "GetConversation" || method == "SendUserCascadeMessage") -> {
                        val payload = if (getConvStatus == HttpStatusCode.Unauthorized) pb401Status else pb403Status
                        respond(payload, getConvStatus, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    request.url.host == "aicode.clients6.google.com" -> {
                        respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    else -> respond("Desktop offline", HttpStatusCode.ServiceUnavailable)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "mac-dev-01",
                    hostname = "dev-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/mac-dev-01",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.directCloudRetryBaseDelayMs = 0L

            // 1. Even before session verification, GetConversation 403 throws HttpError(403), NOT Unauthorized
            val err403 = assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(cascadeId = cloudCid, isCloud = true)
            }
            assertEquals(403, err403.statusCode)
            val formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(err403)
            assertTrue(formatted.contains("no longer accessible"), "Unexpected formatted 403: $formatted")
            assertFalse(formatted.startsWith("HTTP 403:"), "Must not double-prefix already formatted 403 message")
            assertFalse(formatted.contains("Unauthorized"), "Must not mislabel resource 403 as Unauthorized")

            // 2. Federated sync propagates `hasMoreCloudPages` accurately from `nextPageToken`
            val pagedSync = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
                includeJetboxSnapshot = false,
            )
            assertTrue(pagedSync.cloudSucceeded)
            assertTrue(pagedSync.hasMoreCloudPages, "Non-empty nextPageToken must report hasMoreCloudPages=true")

            listNextPageToken = ""
            val finalSync = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
                includeJetboxSnapshot = false,
            )
            assertTrue(finalSync.cloudSucceeded)
            assertFalse(finalSync.hasMoreCloudPages, "Empty nextPageToken must report hasMoreCloudPages=false")

            // 3. Once session is verified, SendUserCascadeMessage 403 also throws HttpError(403), NOT Unauthorized
            val send403 = assertFailsWith<AntigravityRpcError.HttpError> {
                client.sendUserCascadeMessage(
                    cascadeId = cloudCid,
                    message = "Ping deleted chat",
                    modelId = "MODEL_PLACEHOLDER_M37",
                    isCloud = true,
                )
            }
            assertEquals(403, send403.statusCode)

            // 4. Genuine HTTP 401 UNAUTHENTICATED still throws Unauthorized
            getConvStatus = HttpStatusCode.Unauthorized
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.fetchAllTrajectorySteps(cascadeId = cloudCid, isCloud = true)
            }
        }
    }

    @Test
    fun testListAutomationsDiscoversEmptyRosterRetriesPeerHostFallsBackToDesktopTriggersAndAvoidsSelfIdSlug() = runTest {
        withContext(Dispatchers.Default) {
            val hostAId = "inst-alpha-001"
            val hostBId = "inst-beta-002"
            val stateMutex = kotlinx.coroutines.sync.Mutex()
            var listInstancesCalls = 0
            var listProjectsCalls = 0
            var readProjectCalls = 0
            var hostBGetSidecarsAttempts = 0
            val desktopTriggerMethods = mutableListOf<String>()

            fun extractRequestBodyText(request: io.ktor.client.request.HttpRequestData): String {
                return when (val content = request.body) {
                    is io.ktor.http.content.ByteArrayContent -> content.bytes().decodeToString()
                    is io.ktor.http.content.TextContent -> content.text
                    else -> ""
                }
            }

            fun encodeBase64Std(input: ByteArray): String {
                val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
                val sb = StringBuilder(((input.size + 2) / 3) * 4)
                var i = 0
                while (i < input.size) {
                    val b0 = input[i].toInt() and 0xFF
                    val b1 = if (i + 1 < input.size) input[i + 1].toInt() and 0xFF else 0
                    val b2 = if (i + 2 < input.size) input[i + 2].toInt() and 0xFF else 0
                    sb.append(alphabet[(b0 shr 2) and 0x3F])
                    sb.append(alphabet[((b0 and 0x03) shl 4) or ((b1 shr 4) and 0x0F)])
                    sb.append(if (i + 1 < input.size) alphabet[((b1 and 0x0F) shl 2) or ((b2 shr 6) and 0x03)] else '=')
                    sb.append(if (i + 2 < input.size) alphabet[b2 and 0x3F] else '=')
                    i += 3
                }
                return sb.toString()
            }

            fun jspbProxyResp(jsonBody: String): String {
                val b64 = encodeBase64Std(jsonBody.encodeToByteArray())
                return """["$b64",[["content-type","application/json"]]]"""
            }

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = extractRequestBodyText(request)
                when {
                    // Direct OnePlatform ListTriggers unavailable -> forces Desktop LanguageServerService/ListTriggers fallback
                    request.url.host == "aicode.clients6.google.com" -> {
                        respond(
                            ByteArray(0),
                            HttpStatusCode.NotImplemented,
                            headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    path.endsWith("/ListInstances") -> {
                        stateMutex.lock()
                        listInstancesCalls += 1
                        stateMutex.unlock()
                        val listJson = """[[["$hostAId",["alpha-mac","2.40.0",true],1,[1740000000,0]],["$hostBId",["beta-mac","2.40.0",true],1,[1740000000,0]]],5]"""
                        respond(listJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    path.endsWith("/ForwardProxyCommand") || path.endsWith("/ProxyCommand") -> {
                        val isHostB = bodyText.contains(hostBId)
                        when {
                            bodyText.contains("/ListProjects") -> {
                                stateMutex.lock()
                                listProjectsCalls += 1
                                stateMutex.unlock()
                                respond(jspbProxyResp("""{"projectIds":[]}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            bodyText.contains("/ReadProject") -> {
                                stateMutex.lock()
                                readProjectCalls += 1
                                stateMutex.unlock()
                                respond(
                                    jspbProxyResp("""{"project":{"id":"proj-beta-1","name":"sample-svc"}}"""),
                                    HttpStatusCode.OK,
                                    headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            bodyText.contains("/GetSidecars") && isHostB -> {
                                stateMutex.lock()
                                hostBGetSidecarsAttempts += 1
                                val attempt = hostBGetSidecarsAttempts
                                stateMutex.unlock()
                                if (attempt == 1) {
                                    respond("Transient peer hiccup", HttpStatusCode.InternalServerError)
                                } else {
                                    val sidecarsJson = """{"sidecars":[
                                        {"sidecarId":"morning-brief-01","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule","displayName":"Morning Brief","args":["0 9 * * *","agentapi","new-conversation","--","Summarize commits"]},"userConfig":{"enabled":true,"projectId":"proj-beta-1"}},
                                        {"sidecarId":"evening-review-02","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule","displayName":"Evening Review","args":["0 21 * * *","agentapi","new-conversation","--model=house-model-7","--","Review open bugs"]},"userConfig":{"enabled":true}},
                                        {"sidecarId":"paused-check-03","status":"SIDECAR_STATUS_STOPPED","config":{"builtin":"schedule","displayName":"Paused Check","args":["0 21 * * *","agentapi","new-conversation","--","Hydration check"]},"userConfig":{"enabled":false}},
                                        {"sidecarId":"plugin-daemon-99","status":"SIDECAR_STATUS_RUNNING","pluginPath":"/plugins/demo","config":{"command":"node","displayName":"Plugin Helper"}}
                                    ]}"""
                                    respond(jspbProxyResp(sidecarsJson), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                                }
                            }
                            bodyText.contains("/GetSidecars") -> {
                                val sidecarsJson = """{"sidecars":[
                                    {"sidecarId":"ping-a1b2c3","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule","displayName":"Ping","args":["0 19 * * *","agentapi","new-conversation","--","Say hi"],"agentPermissions":{"workspaceUris":["file:///Users/dev/.gemini/config/sidecars/ping-a1b2c3"]}},"userConfig":{"enabled":true}}
                                ]}"""
                                respond(jspbProxyResp(sidecarsJson), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            bodyText.contains("/GetSidecarEvents") -> {
                                respond(jspbProxyResp("""{"events":[]}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            bodyText.contains("/ListTriggers") -> {
                                stateMutex.lock()
                                desktopTriggerMethods.add("ListTriggers")
                                stateMutex.unlock()
                                val trigJson = """{"triggers":[
                                    {"triggerId":"trig-cloud-01","state":"TRIGGER_STATE_ACTIVE","displayName":"Cloud Daily Digest","prompt":"Summarize cloud alerts","optionId":"cron","fields":{"expression":{"values":["0 8 * * *"]},"time_zone":{"values":["UTC"]}}}
                                ]}"""
                                respond(jspbProxyResp(trigJson), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            bodyText.contains("/UpdateTrigger") -> {
                                stateMutex.lock()
                                desktopTriggerMethods.add("UpdateTrigger")
                                stateMutex.unlock()
                                respond(jspbProxyResp("""{}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            bodyText.contains("/RunTrigger") -> {
                                stateMutex.lock()
                                desktopTriggerMethods.add("RunTrigger")
                                stateMutex.unlock()
                                respond(jspbProxyResp("""{}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            bodyText.contains("/DeleteTrigger") -> {
                                stateMutex.lock()
                                desktopTriggerMethods.add("DeleteTrigger")
                                stateMutex.unlock()
                                respond(jspbProxyResp("""{}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            else -> respond(jspbProxyResp("""{}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostAId,
                    hostname = "alpha-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostAId",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = hostAId,
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.directCloudRetryBaseDelayMs = 0L

            // 1. Cold start with empty roster discovers both hosts, retries hostB transient error,
            //    falls back to Desktop ListTriggers, skips plugin sidecars, and never blocks on ListProjects.
            val allItems = client.listAutomations(includeAllOnlineLocalHosts = true)
            assertEquals(1, listInstancesCalls, "Cold-start All Hosts must discover relay roster via ListInstances")
            assertEquals(0, listProjectsCalls, "listAutomations must not block GetSidecars on full ListProjects scan")
            assertEquals(1, readProjectCalls, "Only referenced uncached projectId should be resolved via ReadProject")
            assertEquals(2, hostBGetSidecarsAttempts, "Peer host transient failure must retry once")
            assertEquals(5, allItems.size, "Expected 1 hostA + 3 hostB + 1 desktop-fallback cloud trigger")

            val pingItem = allItems.firstOrNull { it.id == "ping-a1b2c3" }
            assertNotNull(pingItem)
            assertEquals("This Computer", pingItem.projectSlug, "Sidecar self-ID directory must not leak into projectSlug")
            assertFalse(pingItem.scheduleSummary.contains("ping-a1b2c3"))

            val briefItem = allItems.firstOrNull { it.id == "morning-brief-01" }
            assertNotNull(briefItem)
            assertEquals("sample-svc", briefItem.projectSlug, "Targeted ReadProject must resolve referenced project name")

            assertEquals(null, briefItem.modelArg)
            assertEquals("Flash", briefItem.modelLabel)
            val reviewItem = allItems.first { it.id == "evening-review-02" }
            assertEquals("house-model-7", reviewItem.modelArg, "Edit must be able to save the model back")
            assertTrue(reviewItem.scheduleSummary.endsWith("house-model-7"))

            val cloudItem = allItems.firstOrNull { it.id == "trig-cloud-01" }
            assertNotNull(cloudItem)
            assertEquals(DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID, cloudItem.originInstanceUuid)

            // 2. Explicit targetInstanceUuid queries hostB directly even when activeHost is hostA
            val hostBOnly = client.listAutomations(includeAllOnlineLocalHosts = false, targetInstanceUuid = hostBId)
            assertTrue(hostBOnly.any { it.id == "morning-brief-01" })
            assertTrue(hostBOnly.any { it.id == "evening-review-02" })
            assertTrue(hostBOnly.any { it.id == "paused-check-03" })
            assertFalse(hostBOnly.any { it.id == "ping-a1b2c3" }, "Explicit hostB scope must exclude hostA sidecars")

            // 3. Cloud trigger mutations fall back to Desktop LanguageServerService/*Trigger instead of ManageSidecar
            client.setAutomationPaused("trig-cloud-01", paused = true, instanceUuidOverride = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID)
            client.triggerAutomationNow("trig-cloud-01", instanceUuidOverride = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID)
            client.deleteAutomation("trig-cloud-01", instanceUuidOverride = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID)
            assertTrue("ListTriggers" in desktopTriggerMethods)
            assertTrue("UpdateTrigger" in desktopTriggerMethods)
            assertTrue("RunTrigger" in desktopTriggerMethods)
            assertTrue("DeleteTrigger" in desktopTriggerMethods)
        }
    }

    @Test
    fun automationCreateAndRunNowUseFastPathWithoutProjectScanAndWithTargetedEvents() = runTest {
        withContext(Dispatchers.Default) {
            // 1. ManageSidecar & RunTrigger must be classified as explicit mutating writes.
            assertTrue(ReadRequestPolicy.isMutatingWriteMethod("ManageSidecar"))
            assertTrue(ReadRequestPolicy.isMutatingWriteMethod("RunTrigger"))
            assertTrue(ReadRequestPolicy.isMutatingWriteMethod("CreateTrigger"))

            val hostId = "11111111-2222-3333-4444-555555555555"
            var listProjectsCalls = 0
            var createCalls = 0
            var enableCalls = 0
            var runNowCalls = 0
            val savedBodies = mutableListOf<String>()
            var getSidecarEventsCalls = 0

            fun encodeBase64Std(input: ByteArray): String {
                val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
                val sb = StringBuilder()
                var i = 0
                while (i < input.size) {
                    val b0 = input[i].toInt() and 0xFF
                    val b1 = if (i + 1 < input.size) input[i + 1].toInt() and 0xFF else 0
                    val b2 = if (i + 2 < input.size) input[i + 2].toInt() and 0xFF else 0
                    sb.append(alphabet[b0 shr 2])
                    sb.append(alphabet[((b0 and 0x03) shl 4) or (b1 shr 4)])
                    sb.append(if (i + 1 < input.size) alphabet[((b1 and 0x0F) shl 2) or ((b2 shr 6) and 0x03)] else '=')
                    sb.append(if (i + 2 < input.size) alphabet[b2 and 0x3F] else '=')
                    i += 3
                }
                return sb.toString()
            }

            fun jspbProxyResp(jsonBody: String): String {
                val b64 = encodeBase64Std(jsonBody.encodeToByteArray())
                return """["$b64",[["content-type","application/json"]]]"""
            }

            fun decodeBase64Std(b64: String): String {
                val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
                val out = mutableListOf<Byte>()
                var buf = 0
                var bits = 0
                for (ch in b64) {
                    if (ch == '=') break
                    val v = alphabet.indexOf(ch)
                    if (v < 0) continue
                    buf = (buf shl 6) or v
                    bits += 6
                    if (bits >= 8) {
                        bits -= 8
                        out.add(((buf shr bits) and 0xFF).toByte())
                    }
                }
                return out.toByteArray().decodeToString()
            }

            fun extractInnerJson(bodyText: String): String {
                val arr = runCatching {
                    kotlinx.serialization.json.Json.parseToJsonElement(bodyText) as? kotlinx.serialization.json.JsonArray
                }.getOrNull() ?: return bodyText
                val b64 = (arr.getOrNull(2) as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return bodyText
                return decodeBase64Std(b64)
            }

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val bodyText = when (val b = req.body) {
                    is io.ktor.http.content.ByteArrayContent -> b.bytes().decodeToString()
                    is io.ktor.http.content.TextContent -> b.text
                    else -> ""
                }
                when {
                    path.endsWith("/ListInstances") -> {
                        val listJson = """[[["$hostId",["dev-mac","2.40.0",true],1,[1740000000,0]]],5]"""
                        respond(listJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    path.endsWith("/ProxyCommand") || path.endsWith("/ForwardProxyCommand") -> {
                        when {
                            bodyText.contains("/ListProjects") -> {
                                listProjectsCalls += 1
                                respond(jspbProxyResp("""{"projectIds":["p1"]}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            bodyText.contains("/ManageSidecar") -> {
                                val innerJson = extractInnerJson(bodyText)
                                when {
                                    innerJson.contains("SIDECAR_ACTION_CREATE") -> {
                                        createCalls += 1
                                        respond(
                                            jspbProxyResp("""{"sidecarId":"drink-water-01","status":"SIDECAR_STATUS_RUNNING","userConfig":{"enabled":true}}"""),
                                            HttpStatusCode.OK,
                                            headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                        )
                                    }
                                    innerJson.contains("SIDECAR_ACTION_ENABLE") -> {
                                        enableCalls += 1
                                        respond(jspbProxyResp("""{}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                                    }
                                    innerJson.contains("SIDECAR_ACTION_UPDATE") || innerJson.contains("SIDECAR_ACTION_SET_") -> {
                                        savedBodies += innerJson
                                        respond(jspbProxyResp("""{}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                                    }
                                    innerJson.contains("SIDECAR_ACTION_RUN_NOW") -> {
                                        runNowCalls += 1
                                        respond(jspbProxyResp("""{}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                                    }
                                    else -> respond(jspbProxyResp("""{}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                                }
                            }
                            bodyText.contains("/GetSidecarEvents") -> {
                                getSidecarEventsCalls += 1
                                respond(
                                    jspbProxyResp("""{"events":[{"timestampMs":"1797838226000","payload":{"newConversation":{"conversationId":"cas-drink-1","prompt":"Drink water"}}}]}"""),
                                    HttpStatusCode.OK,
                                    headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond(jspbProxyResp("""{}"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostId,
                    hostname = "dev-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostId",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = hostId,
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            val created = client.createAutomationStructured(
                displayName = "Drink Water",
                prompt = "Drink water",
                cronExpression = "CRON_TZ=UTC 0 9 * * *",
                projectSlug = "This Computer",
                enableImmediately = true,
                instanceUuidOverride = hostId,
            )
            assertEquals("drink-water-01", created.id)
            assertEquals(0, listProjectsCalls, "This Computer create must never trigger ListProjects scan")
            assertEquals(1, createCalls)
            assertEquals(0, enableCalls, "Must skip redundant ENABLE when CREATE response already reports enabled")

            client.triggerAutomationNow(automationId = created.id, instanceUuidOverride = hostId)
            val runs = client.fetchSidecarRunRecords(sidecarId = created.id, instanceUuidOverride = hostId)
            assertEquals(1, runNowCalls)
            assertEquals(1, getSidecarEventsCalls)
            assertEquals(1, runs.size)
            assertEquals("cas-drink-1", runs.first().cascadeId)

            suspend fun save(projectSlug: String, newProject: AutomationProjectChange?) {
                savedBodies.clear()
                client.updateAutomation(
                    automationId = created.id,
                    displayName = "Drink Water",
                    prompt = "Drink water",
                    cronExpression = "0 9 * * *",
                    projectSlug = projectSlug,
                    instanceUuidOverride = hostId,
                    newProject = newProject,
                )
            }
            // `UPDATE` has no project in it: a new one goes out right after it, and only when it did change.
            save("ledger-svc", newProject = null)
            assertEquals(1, savedBodies.size)
            save("ledger-svc", AutomationProjectChange(projectId = "p1"))
            assertEquals(2, savedBodies.size)
            assertTrue("SIDECAR_ACTION_UPDATE" in savedBodies.first())
            assertTrue("SIDECAR_ACTION_SET_PROJECT" in savedBodies.last() && "\"p1\"" in savedBodies.last())
            save("All projects", AutomationProjectChange(allProjects = true))
            assertTrue("SIDECAR_ACTION_SET_ALL_PROJECTS" in savedBodies.last())
            assertFailsWith<IllegalArgumentException> { save("gone", AutomationProjectChange()) }
            assertTrue(savedBodies.isEmpty(), "nothing is saved when the project is not on the computer")
        }
    }

    @Test
    fun automationsAreAskedForWhileAHostRecoversOnlyWhenSomeoneWaits() = runTest {
        withContext(Dispatchers.Default) {
            val hostId = "inst-recovering-1"
            var isRelayDown = false
            val asked = MutableStateFlow(emptyList<String>())
            val json = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> if (isRelayDown) {
                        respond("gateway timeout", HttpStatusCode.GatewayTimeout)
                    } else {
                        respond("""[[["$hostId",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]""", HttpStatusCode.OK, json)
                    }
                    path.endsWith("/ProxyCommand") -> {
                        asked.update { it + request.url.parameters["\$unique"].orEmpty() }
                        val nothing = "{}".encodeToByteArray().toByteString().base64()
                        respond("""["$nothing",[["content-type","application/json"]]]""", HttpStatusCode.OK, json)
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostId,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostId",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = hostId,
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.directCloudRetryBaseDelayMs = 0L
            try {
                assertEquals(1, client.listRelayInstances().size)
                isRelayDown = true
                repeat(2) { assertFailsWith<AntigravityRpcError.HttpError> { client.listRelayInstances() } }
                assertTrue(client.isMetadataSheddingActive(targetUuid = hostId))

                assertFailsWith<AntigravityRpcError.HttpError> { client.loadAutomations() }
                assertEquals(emptyList(), asked.value, "A quiet read must leave a host alone that recovers")

                val read = client.loadAutomations(isUserWaiting = true)
                assertTrue(asked.value.containsAll(listOf("GetSidecars", "ListTriggers")), "asked: ${asked.value}")
                assertEquals(emptyList(), read.unavailableHosts, "Everything answered, so nothing is missing")
            } finally {
                client.close()
            }
        }
    }
}
