package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.concurrent.Volatile
import kotlin.test.Test
import kotlin.test.assertEquals

/** Every refresh used to read every project again; only new projects and old answers need a `ReadProject`. */
class LocalProjectDetailReuseTest {
    @Volatile
    private var listedIds: List<String> = listOf("p1", "p2", "p3")

    @Volatile
    private var nameById: Map<String, String> = emptyMap()

    @Volatile
    private var folderUriById: Map<String, String> = emptyMap()

    @Volatile
    private var useSnakeCaseFolder: Boolean = false

    private val readIds = MutableStateFlow(emptyList<String>())

    @Volatile
    private var listCalls: Int = 0

    @Volatile
    private var clockMs: Long = 1_800_000_000_000L

    @Test
    fun aListRefreshReadsOnlyNewProjects() = runProjectTest { client ->
        assertEquals(listOf("p1", "p2", "p3"), refreshAndCollectReads(client))

        clockMs += 61_000L
        listedIds = listOf("p1", "p2", "p3", "p4")
        assertEquals(listOf("p4"), refreshAndCollectReads(client))
        assertEquals(2, listCalls)
    }

    @Test
    fun oldAnswersAreReadAgainSoRenamesStillArrive() = runProjectTest { client ->
        refreshAndCollectReads(client)

        clockMs += 181_000L
        assertEquals(listOf("p1", "p2", "p3"), refreshAndCollectReads(client))
    }

    @Test
    fun aForcedRefreshReadsEverything() = runProjectTest { client ->
        refreshAndCollectReads(client)

        clockMs += 5_000L
        assertEquals(listOf("p1", "p2", "p3"), refreshAndCollectReads(client, forceRefresh = true))
    }

    @Test
    fun aForcedRefreshDetectsInPlaceProjectRenameAndBypassesMicroCache() = runProjectTest(enableMicroCache = true) { client ->
        listedIds = listOf("p1")
        nameById = mapOf("p1" to "OldApp")
        folderUriById = mapOf("p1" to "file:///Users/dev/workspace/OldApp")
        assertEquals(listOf("p1"), refreshAndCollectReads(client))

        // Rename project in place within the 180s reuse & micro-cache window
        clockMs += 5_000L
        nameById = mapOf("p1" to "NewApp")
        folderUriById = mapOf("p1" to "file:///Users/dev/workspace/NewApp")
        useSnakeCaseFolder = true

        val refreshed = client.refreshLocalProjectIndexInBackground(
            instanceUuidOverride = HOST_UUID,
            forceRefresh = true,
        )
        kotlin.test.assertTrue(refreshed, "In-place project rename with forceRefresh must report refreshed=true")
        val enriched = client.enrichWorkspacesFromCachedLocalProjects(
            workspaces = listOf(
                dev.antigravity.shared.model.WorkspaceInfo(
                    workspaceUri = "file:///Users/dev/workspace/NewApp",
                    displayName = "NewApp",
                    activeBranch = "main",
                    isCloud = false,
                    originInstanceUuid = HOST_UUID,
                    originHostName = "Demo Mac",
                ),
            ),
            defaultInstanceUuid = HOST_UUID,
            hostNamesByInstanceUuid = mapOf(HOST_UUID to "Demo Mac"),
        )
        assertEquals(1, enriched.size)
        assertEquals("NewApp", enriched.single().displayName)
        assertEquals("p1", enriched.single().localProjectId)
        assertEquals("file:///Users/dev/workspace/NewApp", enriched.single().workspaceUri)
    }

    private suspend fun refreshAndCollectReads(
        client: AntigravityKmpRpcClient,
        forceRefresh: Boolean = false,
    ): List<String> {
        readIds.value = emptyList()
        client.refreshLocalProjectIndexInBackground(instanceUuidOverride = HOST_UUID, forceRefresh = forceRefresh)
        return readIds.value.sorted()
    }

    private fun runProjectTest(
        enableMicroCache: Boolean = false,
        block: suspend (AntigravityKmpRpcClient) -> Unit,
    ) = runTest {
        withContext(Dispatchers.Default.limitedParallelism(1)) {
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = HOST_UUID,
                    hostname = "Demo Mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$HOST_UUID",
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(relayEngine()),
            )
            client.setReadMicroCacheEnabledForTesting(enableMicroCache)
            client.localProjectIndexClockMs = { clockMs }
            client.resolveCloudRelayInstance()
            block(client)
        }
    }

    private fun relayEngine(): MockEngine = MockEngine { request ->
        val path = request.url.encodedPath
        val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
        val content = when {
            path.endsWith("/ListInstances") ->
                """[[["$HOST_UUID",["Demo Mac","2.38.0",true],1,[1740000000,0]]],5]"""
            path.endsWith("/ProxyCommand") -> proxied(answer(Json.parseToJsonElement(bytes.decodeToString()) as JsonArray))
            else -> "{}"
        }
        respond(content, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
    }

    private fun answer(command: JsonArray): String {
        val body = CloudRelayJspbCodec.decodeBase64Flexible((command[2] as JsonPrimitive).content)?.decodeToString().orEmpty()
        return when ((command[1] as JsonPrimitive).content.substringAfterLast('/')) {
            "ListProjects" -> {
                listCalls += 1
                """{"projectIds":[${listedIds.joinToString(",") { "\"$it\"" }}]}"""
            }
            "ReadProject" -> {
                val id = ((Json.parseToJsonElement(body) as JsonObject)["id"] as JsonPrimitive).content
                readIds.update { it + id }
                val name = nameById[id] ?: id
                val folderUri = folderUriById[id]
                if (folderUri != null) {
                    if (useSnakeCaseFolder) {
                        """{"project":{"id":"$id","name":"$name","project_resources":{"resources":[{"git_folder":{"folder_uri":"$folderUri","git_branch":"main"}}]}}}"""
                    } else {
                        """{"project":{"id":"$id","name":"$name","projectResources":{"resources":[{"gitFolder":{"folderUri":"$folderUri","gitBranch":"main"}}]}}}"""
                    }
                } else {
                    """{"project":{"id":"$id","name":"$name"}}"""
                }
            }
            else -> "{}"
        }
    }

    private fun proxied(json: String): String =
        """["${json.encodeToByteArray().toByteString().base64()}",[["content-type","application/json"]]]"""

    private companion object {
        const val HOST_UUID = "host-project-reuse-demo"
    }
}
