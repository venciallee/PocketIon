package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.ResolvedEmbedResource
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A file that can't be had: the sign-in was refused, or it just isn't there. */
class EmbedSignInFailureProtocolTest {

    private class Answer(val status: HttpStatusCode, val body: String)

    private val refused = Answer(HttpStatusCode.Unauthorized, "unauthorized")
    private val notFound = Answer(HttpStatusCode.NotFound, """{"code":"not_found","message":"file not found"}""")

    /** The ways a computer on the local network is asked for a file, in their order. */
    private val directWays = listOf(
        "ReadFile",
        "ReadArtifactFile",
        "GetArtifactSnapshots",
        "GetRevisionArtifact",
        "GetRevisionArtifact",
    )

    @Test
    fun everyWayRefusedIsASignInFailure() = runTest {
        withContext(Dispatchers.Default) {
            val asked = mutableListOf<String>()
            val client = directClient(asked) { refused }
            assertFailsWith<AntigravityRpcError.Unauthorized> { client.read() }
            assertEquals(directWays, asked, "Telling the reason must not cost a request")
        }
    }

    @Test
    fun forbiddenIsASignInFailureToo() = runTest {
        withContext(Dispatchers.Default) {
            val client = directClient { Answer(HttpStatusCode.Forbidden, "forbidden") }
            assertFailsWith<AntigravityRpcError.Unauthorized> { client.read() }
        }
    }

    @Test
    fun laterBytesOfAFileReportTheRefusalAsWell() = runTest {
        withContext(Dispatchers.Default) {
            val asked = mutableListOf<String>()
            val client = directClient(asked) { refused }
            assertFailsWith<AntigravityRpcError.Unauthorized> { client.read(startOffset = 1_024L) }
            assertEquals(listOf("ReadFile"), asked)
        }
    }

    @Test
    fun contentFromAnotherWayWins() = runTest {
        withContext(Dispatchers.Default) {
            val asked = mutableListOf<String>()
            val client = directClient(asked) { method ->
                if (method == "GetArtifactSnapshots") {
                    Answer(HttpStatusCode.OK, """{"artifacts":[{"artifactPath":"$PATH","content":"# Notes"}]}""")
                } else {
                    refused
                }
            }
            assertEquals("# Notes", assertNotNull(client.read()).textContent)
            assertEquals(directWays.take(3), asked)
        }
    }

    @Test
    fun aProperNotFoundProvesTheSignInWorks() = runTest {
        withContext(Dispatchers.Default) {
            val asked = mutableListOf<String>()
            val client = directClient(asked) { method -> if (method == "ReadArtifactFile") notFound else refused }
            assertNull(client.read())
            assertEquals(directWays, asked)
        }
    }

    @Test
    fun anEmptyAnswerProvesTheSignInWorks() = runTest {
        withContext(Dispatchers.Default) {
            val client = directClient { method ->
                if (method == "GetArtifactSnapshots") Answer(HttpStatusCode.OK, "{}") else refused
            }
            assertNull(client.read())
        }
    }

    @Test
    fun aMissingMethodProvesNothing() = runTest {
        withContext(Dispatchers.Default) {
            val client = directClient { method ->
                if (method == "ReadFile") {
                    refused
                } else {
                    Answer(HttpStatusCode.NotFound, """{"code":"unimplemented","message":"unknown method"}""")
                }
            }
            assertFailsWith<AntigravityRpcError.Unauthorized> { client.read() }
        }
    }

    @Test
    fun serverErrorsAndTimeoutsAreOrdinaryFailures() = runTest {
        withContext(Dispatchers.Default) {
            for (status in listOf(HttpStatusCode.InternalServerError, HttpStatusCode.GatewayTimeout)) {
                val asked = mutableListOf<String>()
                assertNull(directClient(asked) { Answer(status, "host error") }.read(), "$status")
                assertEquals(directWays.distinct(), asked.distinct())
            }
            assertNull(directClient { throw IllegalStateException("The request timed out") }.read())
        }
    }

    @Test
    fun anInvalidApiKeyIsNotAnExpiredSignIn() = runTest {
        withContext(Dispatchers.Default) {
            val invalidKey = Answer(HttpStatusCode.Forbidden, "API key not valid. Please pass a valid API key.")
            assertNull(relayClient(relay = invalidKey, cloud = invalidKey).read())
        }
    }

    @Test
    fun googleRefusingBothWaysOfTheRelayIsASignInFailure() = runTest {
        withContext(Dispatchers.Default) {
            val hosts = mutableListOf<String>()
            val client = relayClient(hosts, relay = refused, cloud = refused)
            assertFailsWith<AntigravityRpcError.Unauthorized> { client.read() }
            assertTrue(hosts.any { it == CLOUD_HOST }, "The cloud must still be asked: $hosts")
        }
    }

    @Test
    fun aNotFoundOfTheCloudOutweighsARefusingRelay() = runTest {
        withContext(Dispatchers.Default) {
            val client = relayClient(relay = refused, cloud = notFound)
            assertNull(client.read())
        }
    }

    @Test
    fun aBare403OfTheCloudIsAboutTheConversation() = runTest {
        withContext(Dispatchers.Default) {
            val client = relayClient(
                relay = Answer(HttpStatusCode.BadGateway, "bad gateway"),
                cloud = Answer(HttpStatusCode.Forbidden, "The caller does not have permission"),
            )
            assertNull(client.read())
        }
    }

    @Test
    fun beingCalledOffEndsAllWays() = runTest {
        withContext(Dispatchers.Default) {
            val asked = mutableListOf<String>()
            val started = CompletableDeferred<Unit>()
            val client = directClient(asked) {
                started.complete(Unit)
                awaitCancellation()
            }
            var outcome: Result<ResolvedEmbedResource?>? = null
            val reading = launch { outcome = runCatching { client.read() } }
            started.await()
            reading.cancelAndJoin()
            assertTrue(assertNotNull(outcome).exceptionOrNull() is CancellationException)
            assertEquals(listOf("ReadFile"), asked)
        }
    }

    /** "No Swarm yet" is said only after somebody who knows has said so. */
    @Test
    fun aSwarmNobodyCouldTellAboutIsAFailure() = runTest {
        withContext(Dispatchers.Default) {
            assertFailsWith<AntigravityRpcError.Unauthorized> { directClient { refused }.readSwarm() }
            val broken = directClient { Answer(HttpStatusCode.InternalServerError, "host error") }
            assertEquals(500, assertFailsWith<AntigravityRpcError.HttpError> { broken.readSwarm() }.statusCode)
            assertFailsWith<Throwable> { directClient { throw IllegalStateException("timed out") }.readSwarm() }
        }
    }

    @Test
    fun aComputerWithoutTheFilesOfASwarmHasNone() = runTest {
        withContext(Dispatchers.Default) {
            assertNull(directClient { notFound }.readSwarm())
            // An older computer doesn't have the request at all.
            assertNull(directClient { Answer(HttpStatusCode.NotImplemented, "unimplemented") }.readSwarm())
        }
    }

    @Test
    fun aCloudConversationsSwarmFailsWithTheCloud() = runTest {
        withContext(Dispatchers.Default) {
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                relayClient(relay = notFound, cloud = refused).readSwarm(isCloud = true)
            }
            // For a conversation on the computer the cloud is only a second try.
            assertNull(relayClient(relay = notFound, cloud = refused).readSwarm())
        }
    }

    private suspend fun AntigravityKmpRpcClient.readSwarm(isCloud: Boolean = false) = fetchSwarmBoard(
        cascadeId = "cas-swarm-1",
        isCloudHint = isCloud,
        isConversationRunning = false,
        workspaceUri = "file:///Users/dev/workspace/sample-svc",
    )

    private suspend fun AntigravityKmpRpcClient.read(startOffset: Long = 0L): ResolvedEmbedResource? =
        fetchRemoteArtifactResource(uri = "file://$PATH", cascadeId = "cas-embed-1", startOffset = startOffset)

    private fun directClient(
        asked: MutableList<String> = mutableListOf(),
        answer: suspend (method: String) -> Answer,
    ): AntigravityKmpRpcClient {
        val engine = MockEngine { request ->
            val method = request.url.encodedPath.substringAfterLast('/')
            asked.add(method)
            val result = answer(method)
            respond(result.body, result.status, jsonHeaders)
        }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-dev",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:9",
                isOnline = true,
            ),
            httpClientOverride = HttpClient(engine),
        )
    }

    private fun relayClient(
        hosts: MutableList<String> = mutableListOf(),
        relay: Answer,
        cloud: Answer,
    ): AntigravityKmpRpcClient {
        val engine = MockEngine { request ->
            hosts.add(request.url.host)
            val result = if (request.url.host == CLOUD_HOST) cloud else relay
            respond(result.body, result.status, jsonHeaders)
        }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "relay-dev",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/relay-dev",
                isOnline = true,
            ),
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
            httpClientOverride = HttpClient(engine),
        )
    }

    private companion object {
        const val PATH = "/Users/dev/workspace/sample-svc/notes.md"
        const val CLOUD_HOST = "aicode.clients6.google.com"
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    }
}
