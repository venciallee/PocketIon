package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchesSnapshot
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A list that could not be read never looks like an empty one. */
class ListLoadFailureTest {

    @Test
    fun artifactsThatCouldNotBeReadSayWhy() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()

            store.refreshArtifacts(clientResponding(HttpStatusCode.Forbidden), CASCADE)
            assertEquals(DiffLoadFailure.Kind.AUTH, store.state.value.artifactsLoadFailure?.kind)

            store.refreshArtifacts(clientResponding(HttpStatusCode.BadGateway), CASCADE)
            assertEquals(DiffLoadFailure.Kind.OTHER, store.state.value.artifactsLoadFailure?.kind)

            store.refreshArtifacts(clientResponding(HttpStatusCode.OK, "{}"), CASCADE)
            assertNull(store.state.value.artifactsLoadFailure)
            assertTrue(store.state.value.artifacts.isEmpty())
        }
    }

    @Test
    fun aHostWithoutTheMethodHasNoFailure() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            store.refreshArtifacts(
                clientResponding(HttpStatusCode.NotFound, """{"code":"unimplemented","message":"not implemented"}"""),
                CASCADE,
            )
            assertNull(store.state.value.artifactsLoadFailure)
        }
    }

    @Test
    fun aFailedReadKeepsTheArtifactsOfThisConversationOnly() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            store.refreshArtifacts(clientResponding(HttpStatusCode.OK, ONE_ARTIFACT), CASCADE)
            assertEquals(1, store.state.value.artifacts.size)

            store.refreshArtifacts(clientResponding(HttpStatusCode.BadGateway), CASCADE)
            assertEquals(1, store.state.value.artifacts.size)
            assertNotNull(store.state.value.artifactsLoadFailure)

            store.refreshArtifacts(clientResponding(HttpStatusCode.BadGateway), "cas-other")
            assertTrue(store.state.value.artifacts.isEmpty())

            store.resetForConversation()
            assertNull(store.state.value.artifactsLoadFailure)
        }
    }

    @Test
    fun branchesThatWereRefusedAreToldFromBranchesThatFailed() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            val key = RepoBranchesSnapshot.cacheKey(REPO, null)

            store.fetchRepoBranches(clientResponding(HttpStatusCode.Unauthorized), REPO, forceRefresh = true)
            assertNotNull(store.state.value.repoBranchErrorByKey[key])
            assertTrue(key in store.state.value.repoBranchRefusedKeys)

            store.fetchRepoBranches(clientResponding(HttpStatusCode.BadGateway), REPO, forceRefresh = true)
            assertNotNull(store.state.value.repoBranchErrorByKey[key])
            assertTrue(store.state.value.repoBranchRefusedKeys.isEmpty())
        }
    }

    @Test
    fun aHostWithoutBranchesHasAnswered() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            val key = RepoBranchesSnapshot.cacheKey(REPO, null)

            store.fetchRepoBranches(clientResponding(HttpStatusCode.BadGateway), REPO, forceRefresh = true)
            assertNull(store.state.value.repoBranchesByKey[key])

            store.fetchRepoBranches(clientResponding(HttpStatusCode.OK, "{}"), REPO, forceRefresh = true)
            assertEquals(emptyList(), store.state.value.repoBranchesByKey[key]?.branches)
            assertNull(store.state.value.repoBranchErrorByKey[key])
        }
    }

    private fun clientResponding(status: HttpStatusCode, body: String = "host error"): AntigravityKmpRpcClient {
        val engine = MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) }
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

    private companion object {
        const val CASCADE = "cas-list"
        const val REPO = "file:///Users/dev/workspace/sample-svc"
        const val ONE_ARTIFACT =
            """{"artifactSnapshots":[{"artifactAbsoluteUri":"file:///Users/dev/brain/plan.md","artifactName":"plan.md","content":"# Plan"}]}"""
    }
}
