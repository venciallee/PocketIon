package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtifactsLoadFailureTest {
    @Test
    fun saysWhyTheListDidNotCome() {
        fun kind(error: Throwable) = SheetListFailure.from(error)?.kind
        assertEquals(SheetListFailure.Kind.SIGN_IN, kind(AntigravityRpcError.Unauthorized()))
        assertEquals(SheetListFailure.Kind.SIGN_IN, kind(AntigravityRpcError.HttpError(403, "forbidden")))
        listOf(-1, 408, 502, 503, 504).forEach { assertEquals(SheetListFailure.Kind.NO_ANSWER, kind(AntigravityRpcError.HttpError(it, "")), "$it") }
        assertEquals(SheetListFailure.Kind.NO_ANSWER, kind(IllegalStateException("Request timeout has expired")))
        assertEquals(SheetListFailure.Kind.OTHER, kind(AntigravityRpcError.HttpError(500, "internal")))
        assertEquals(SheetListFailure.Kind.OTHER, kind(AntigravityRpcError.DecodingError("bad")))
        assertNull(kind(AntigravityRpcError.HttpError(404, """{"code":"unimplemented","message":"GetArtifactSnapshots is not implemented"}""")))
    }

    @Test
    fun aFailedRefreshKeepsTheListAndSaysSo() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            val plan = """{"artifactSnapshots":[{"artifactName":"plan.md","artifactAbsoluteUri":"file:///repo/brain/plan.md"}]}"""
            store.refreshArtifacts(clientResponding(HttpStatusCode.OK, plan), "cas-1")
            assertEquals(1, store.state.value.artifacts.size)
            assertNull(store.state.value.artifactsLoadFailure)

            store.refreshArtifacts(clientResponding(HttpStatusCode.GatewayTimeout), "cas-1")
            assertEquals(1, store.state.value.artifacts.size, "What was there stays")
            assertEquals(SheetListFailure.Kind.NO_ANSWER, assertNotNull(store.state.value.artifactsLoadFailure).kind)

            store.refreshArtifacts(client = null, cascadeId = "cas-1")
            assertEquals(1, store.state.value.artifacts.size, "It stays without a connection too")

            store.refreshArtifacts(clientResponding(HttpStatusCode.OK, """{"artifactSnapshots":[]}"""), "cas-1")
            assertTrue(store.state.value.artifacts.isEmpty())
            assertNull(store.state.value.artifactsLoadFailure)
        }
    }

    @Test
    fun aRejectedSessionIsNotAnEmptyList() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            store.refreshArtifacts(clientResponding(HttpStatusCode.Unauthorized), "cas-1")
            assertTrue(store.state.value.artifacts.isEmpty())
            assertEquals(SheetListFailure.Kind.SIGN_IN, store.state.value.artifactsLoadFailure?.kind)

            store.resetForConversation()
            assertNull(store.state.value.artifactsLoadFailure)
        }
    }

    private fun clientResponding(status: HttpStatusCode, body: String = "host error") = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = "lan-dev",
            hostname = "dev-mac",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:9",
            isOnline = true,
        ),
        httpClientOverride = HttpClient(MockEngine { respond(body, status) }),
    )
}
