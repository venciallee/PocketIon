package dev.antigravity.shared.domain

import dev.antigravity.shared.model.EmbedSignInException
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The conversation learns that a file is missing because of the sign-in, and never keeps that as the file's content. */
class EmbedSignInFailureDomainTest {

    private val fileUri = "file:///Users/dev/workspace/sample-svc/notes.md"
    private var status = HttpStatusCode.OK
    private var body = "{}"

    private val engine = MockEngine { request ->
        val isFileWay = FILE_WAYS.any { request.url.encodedPath.endsWith(it) }
        respond(
            content = if (isFileWay) body else "{}",
            status = if (isFileWay) status else HttpStatusCode.OK,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
        )
    }

    @Test
    fun aRefusedSignInIsReportedAndForgotten() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = connectedCoordinator()
            status = HttpStatusCode.Unauthorized
            repeat(2) {
                val refusal = assertFailsWith<EmbedSignInException> { coordinator.resolveEmbedResource(fileUri, "cas-1") }
                assertTrue(refusal.isHostRefusal)
            }

            status = HttpStatusCode.OK
            body = """{"content":"IyBOb3Rlcw==","encoding":"base64"}"""
            val found = assertNotNull(coordinator.resolveEmbedResource(fileUri, "cas-1"))
            assertEquals("# Notes", found.textContent)
        }
    }

    @Test
    fun anOrdinaryFailureStaysAnEmptyAnswer() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = connectedCoordinator()
            status = HttpStatusCode.InternalServerError
            body = "host error"
            assertNull(coordinator.resolveEmbedResource(fileUri, "cas-1"))
        }
    }

    @Test
    fun theNextPartOfALongFileKeepsItsQuietFailure() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = connectedCoordinator()
            status = HttpStatusCode.Unauthorized
            assertNull(coordinator.fetchEmbedResourceChunk(fileUri, offset = 1_024L, cascadeId = "cas-1"))
        }
    }

    private suspend fun connectedCoordinator(): AntigravityCoreCoordinator {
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
            clientFactory = { host: RemoteHostInstance, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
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

    private companion object {
        val FILE_WAYS = listOf("/ReadFile", "/ReadArtifactFile", "/GetArtifactSnapshots", "/GetRevisionArtifact")
    }
}
