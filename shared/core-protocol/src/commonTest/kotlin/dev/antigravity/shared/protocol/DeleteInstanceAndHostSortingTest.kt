package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeleteInstanceAndHostSortingTest {

    @Test
    fun encodeDeleteInstanceRequestProducesSingleFieldJspbArray() {
        val bytes = CloudRelayJspbCodec.encodeDeleteInstanceRequest("  uuid-offline-1  ")
        assertEquals("""["uuid-offline-1"]""", bytes.decodeToString())
        assertTrue(CloudRelayJspbCodec.isInstanceAlreadyDeletedError(404, ""))
        assertTrue(CloudRelayJspbCodec.isInstanceAlreadyDeletedError(400, """[5,"NOT_FOUND"]"""))
        assertFalse(CloudRelayJspbCodec.isInstanceAlreadyDeletedError(500, "internal error"))
    }

    @Test
    fun sortAndCollapseHostsMatchBrowserRules() {
        val offlineOld = RelayInstanceInfo(
            uuid = "uuid-off-old",
            name = "demo-offline-old",
            status = RelayInstanceStatus.DISCONNECTED,
            updatedAtEpochMs = 1_000L,
        )
        val onlineNew = RelayInstanceInfo(
            uuid = "uuid-on-new",
            name = "demo-online-new",
            status = RelayInstanceStatus.CONNECTED,
            updatedAtEpochMs = 5_000L,
        )
        val idleMid = RelayInstanceInfo(
            uuid = "uuid-idle-mid",
            name = "demo-idle",
            status = RelayInstanceStatus.IDLE,
            updatedAtEpochMs = 4_000L,
        )
        val offlineRecent = RelayInstanceInfo(
            uuid = "uuid-off-recent",
            name = "demo-offline-recent",
            status = RelayInstanceStatus.DISCONNECTED,
            updatedAtEpochMs = 3_000L,
        )
        val offlineExtra = RelayInstanceInfo(
            uuid = "uuid-off-extra",
            name = "demo-offline-extra",
            status = RelayInstanceStatus.DISCONNECTED,
            updatedAtEpochMs = 500L,
        )

        val sorted = RelayInstanceInfo.sortForDisplay(
            listOf(offlineOld, idleMid, offlineExtra, onlineNew, offlineRecent),
        )
        assertEquals(
            listOf("uuid-on-new", "uuid-idle-mid", "uuid-off-recent", "uuid-off-old", "uuid-off-extra"),
            sorted.map { it.uuid },
        )

        val collapsedDefault = RelayInstanceInfo.partitionCollapsed(sorted, showAll = false, mustIncludeUuid = null)
        assertTrue(collapsedDefault.canCollapse)
        assertEquals(listOf("uuid-on-new", "uuid-idle-mid", "uuid-off-recent"), collapsedDefault.visible.map { it.uuid })
        assertEquals(2, collapsedDefault.hiddenCount)

        val collapsedMustInclude = RelayInstanceInfo.partitionCollapsed(
            sorted,
            showAll = false,
            mustIncludeUuid = "uuid-off-extra",
        )
        assertTrue(collapsedMustInclude.canCollapse)
        assertEquals(
            listOf("uuid-on-new", "uuid-idle-mid", "uuid-off-recent", "uuid-off-extra"),
            collapsedMustInclude.visible.map { it.uuid },
        )

        val expanded = RelayInstanceInfo.partitionCollapsed(sorted, showAll = true, mustIncludeUuid = null)
        assertTrue(expanded.canCollapse)
        assertEquals(5, expanded.visible.size)
    }

    @Test
    fun deleteRelayInstanceSendsVerifiedRpcAndPrunesClientCache() = runTest {
        withContext(Dispatchers.Default) {
            val capturedRequests = mutableListOf<Pair<String, String>>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                capturedRequests.add(path to bodyText)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]],["uuid-offline",["demo-pc","2.42.0",1],2,[1794406000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    path.endsWith("/DeleteInstance") -> respond(
                        content = "[]",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    else -> respond(content = "{}", status = HttpStatusCode.NotFound)
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "uuid-online",
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/uuid-online",
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyTESTDELETE00000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            client.resolveCloudRelayInstance()
            assertEquals(2, client.currentCachedRelayInstances().size)

            client.deleteRelayInstance("uuid-offline")
            assertTrue(
                capturedRequests.any { (path, body) ->
                    path.endsWith("/\$rpc/devtools_jetski_boq_api_proto.ApiService/DeleteInstance") &&
                        body == """["uuid-offline"]"""
                },
                "Expected DeleteInstance RPC with JSPB field-1 instance UUID array, got $capturedRequests",
            )
            assertEquals(listOf("uuid-online"), client.currentCachedRelayInstances().map { it.uuid })
        }
    }

    @Test
    fun deleteRelayInstanceTreats404IdempotentlyAndPropagatesServerFailure() = runTest {
        withContext(Dispatchers.Default) {
            var nextStatus = HttpStatusCode.NotFound
            var nextBody = """[5,"NOT_FOUND"]"""
            val engine = MockEngine {
                respond(
                    content = nextBody,
                    status = nextStatus,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "uuid-online",
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/uuid-online",
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyTESTDELETE00000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            // 404 / NOT_FOUND succeeds idempotently
            client.deleteRelayInstance("uuid-already-gone")

            // Server 500 must propagate (never swallowed)
            nextStatus = HttpStatusCode.InternalServerError
            nextBody = "backend failure"
            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                client.deleteRelayInstance("uuid-failing")
            }
            assertEquals(500, err.statusCode)
        }
    }
}
