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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
    fun aRejectedSignInOverTheRelayIsTheGoogleOne() {
        fun isHostRefusal(channel: RemoteConnectionChannel?) =
            SheetListFailure.from(AntigravityRpcError.Unauthorized(), channel)?.isHostRefusal
        assertEquals(false, isHostRefusal(RemoteConnectionChannel.CLOUD_RELAY))
        assertEquals(true, isHostRefusal(RemoteConnectionChannel.DIRECT_HOST))
        assertEquals(true, isHostRefusal(null))
    }

    @Test
    fun whatAListSaysWhenThereIsNobodyToAsk() {
        fun relay(requiresCloudSignIn: Boolean) = ConnectionState(
            hasPairedBackend = true,
            activeHost = host.copy(channel = RemoteConnectionChannel.CLOUD_RELAY),
            requiresCloudSignIn = requiresCloudSignIn,
        )
        assertNull(ConnectionState().failureWithoutClient)
        assertEquals(SheetListFailure(SheetListFailure.Kind.NO_ANSWER), relay(requiresCloudSignIn = false).failureWithoutClient)
        assertEquals(
            SheetListFailure(SheetListFailure.Kind.SIGN_IN, isHostRefusal = false),
            relay(requiresCloudSignIn = true).failureWithoutClient,
        )
        val direct = ConnectionState(hasPairedBackend = true, activeHost = host, requiresCloudSignIn = true)
        assertEquals(SheetListFailure.Kind.NO_ANSWER, direct.failureWithoutClient?.kind, "Google isn't asked on the way to it")
    }

    @Test
    fun nobodyToAskIsNotAnAnswer() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore(failureWithoutClient = { SheetListFailure(SheetListFailure.Kind.NO_ANSWER) })
            store.refreshArtifacts(clientResponding(HttpStatusCode.OK, PLAN), "cas-1")
            store.refreshArtifacts(client = null, cascadeId = "cas-1")
            assertEquals(1, store.state.value.artifacts.size, "What was there stays")
            assertEquals(SheetListFailure.Kind.NO_ANSWER, store.state.value.artifactsLoadFailure?.kind)

            store.refreshArtifacts(client = null, cascadeId = "cas-2")
            assertTrue(store.state.value.artifacts.isEmpty())
            assertEquals(SheetListFailure.Kind.NO_ANSWER, store.state.value.artifactsLoadFailure?.kind, "An empty list would be a guess")
        }
    }

    @Test
    fun anAnswerForAnotherConversationIsDropped() = runTest {
        withContext(Dispatchers.Default) {
            listOf(HttpStatusCode.OK, HttpStatusCode.Unauthorized).forEach { lateStatus ->
                val store = ReviewAndVcsStore()
                val asked = CompletableDeferred<Unit>()
                val gate = CompletableDeferred<Unit>()
                val slow = clientResponding(lateStatus, PLAN) {
                    asked.complete(Unit)
                    gate.await()
                }
                val late = async { store.refreshArtifacts(slow, "cas-1") }
                asked.await()
                store.resetForConversation()
                store.refreshArtifacts(clientResponding(HttpStatusCode.OK, """{"artifactSnapshots":[]}"""), "cas-2")

                gate.complete(Unit)
                late.await()
                assertEquals("cas-2", store.state.value.cascadeId)
                assertTrue(store.state.value.artifacts.isEmpty(), "$lateStatus")
                assertNull(store.state.value.artifactsLoadFailure, "$lateStatus")
            }
        }
    }

    @Test
    fun aLateAnswerDoesNotFillAConversationNobodyAskedAboutYet() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            val asked = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val slow = clientResponding(HttpStatusCode.OK, PLAN) {
                asked.complete(Unit)
                gate.await()
            }
            val late = async { store.refreshArtifacts(slow, "cas-1") }
            asked.await()
            store.resetForConversation()
            gate.complete(Unit)
            late.await()
            assertTrue(store.state.value.artifacts.isEmpty())
        }
    }

    @Test
    fun anotherConversationStartsWithoutTheRowsOfTheOneBefore() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            store.refreshArtifacts(clientResponding(HttpStatusCode.OK, PLAN), "cas-ledger-outbox")
            store.refreshArtifacts(clientResponding(HttpStatusCode.GatewayTimeout), "conversations/cas-ledger-outbox")
            assertEquals(1, store.state.value.artifacts.size, "The same one with its long name")

            // Opened from a link: nothing has reset the store.
            store.refreshArtifacts(clientResponding(HttpStatusCode.GatewayTimeout), "cas-2")
            assertTrue(store.state.value.artifacts.isEmpty())
        }
    }

    @Test
    fun aFailedRefreshKeepsTheListAndSaysSo() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            store.refreshArtifacts(clientResponding(HttpStatusCode.OK, PLAN), "cas-1")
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

    @Test
    fun creatingLocalDraftClearsPreviousConversationArtifactsAndSkipsRemoteRpc() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac()
            val coordinator = coordinatorFor(mac)
            val okClient = clientResponding(HttpStatusCode.OK, PLAN)
            coordinator.reviewStore.refreshArtifacts(okClient, "cas-previous")
            coordinator.orchestrationStore.updateLiveOverview(
                dev.antigravity.shared.model.ConversationOverviewSnapshot(
                    modifiedFiles = listOf("src/Monitor.kt"),
                    artifacts = coordinator.reviewStore.state.value.artifacts,
                    changedFilesCount = 1,
                    totalAdditions = 10,
                ),
            )
            assertEquals(1, coordinator.reviewStore.state.value.artifacts.size)
            assertEquals(1, coordinator.orchestrationStore.state.value.overview.modifiedFiles.size)

            val draftId = coordinator.createLocalDraftConversation(projectSlug = "demo-repo", title = "Fresh chat")
            assertTrue(coordinator.isLocalDraftCascadeId(draftId))
            assertTrue(coordinator.reviewStore.state.value.artifacts.isEmpty(), "New draft must not inherit prior artifacts")
            assertTrue(coordinator.reviewStore.state.value.diffs.isEmpty(), "New draft must not inherit prior diffs")
            assertTrue(coordinator.orchestrationStore.state.value.overview.artifacts.isEmpty())
            assertTrue(coordinator.orchestrationStore.state.value.overview.modifiedFiles.isEmpty())

            // Refreshing an unsent local draft must skip backend RPCs and stay cleanly empty without failures.
            mac.refuses.value = "GetArtifactSnapshots"
            val beforeReads = mac.artifactReads
            val overview = coordinator.refreshConversationOverview(draftId)
            assertEquals(beforeReads, mac.artifactReads, "Unsent local draft must not issue backend artifact RPCs")
            assertTrue(overview.artifacts.isEmpty())
            assertTrue(overview.modifiedFiles.isEmpty())
            assertNull(coordinator.reviewStore.state.value.artifactsLoadFailure)
            assertNull(coordinator.reviewStore.state.value.turnDiffLoadFailure)
        }
    }

    private val host = RemoteHostInstance(
        instanceId = "lan-dev",
        hostname = "dev-mac",
        channel = RemoteConnectionChannel.DIRECT_HOST,
        endpointUrl = "http://127.0.0.1:9",
        isOnline = true,
    )

    private fun clientResponding(
        status: HttpStatusCode,
        body: String = "host error",
        beforeAnswer: suspend () -> Unit = {},
    ) = AntigravityKmpRpcClient(
        host = host,
        httpClientOverride = HttpClient(
            MockEngine {
                beforeAnswer()
                respond(body, status)
            },
        ),
    )

    private companion object {
        const val PLAN = """{"artifactSnapshots":[{"artifactName":"plan.md","artifactAbsoluteUri":"file:///repo/brain/plan.md"}]}"""
    }
}
