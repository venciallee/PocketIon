package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SheetListFailure.Kind.NO_ANSWER
import dev.antigravity.shared.model.SheetListFailure.Kind.OTHER
import dev.antigravity.shared.model.SheetListFailure.Kind.SIGN_IN
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A list that could not be read never looks like an empty one. */
class ListLoadFailureTest {

    @Test
    fun branchesThatWereRefusedAreToldFromBranchesThatFailed() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            val key = RepoBranchesSnapshot.cacheKey(REPO, null)

            store.fetchRepoBranches(clientResponding(HttpStatusCode.Unauthorized), REPO, forceRefresh = true)
            assertEquals(SIGN_IN to true, store.state.value.repoBranchFailureByKey[key].told())

            store.fetchRepoBranches(clientResponding(HttpStatusCode.BadGateway), REPO, forceRefresh = true)
            assertEquals(NO_ANSWER to true, store.state.value.repoBranchFailureByKey[key].told())

            store.fetchRepoBranches(clientResponding(HttpStatusCode.InternalServerError), REPO, forceRefresh = true)
            assertEquals(OTHER to true, store.state.value.repoBranchFailureByKey[key].told())
        }
    }

    /** Through the relay the sign-in that ran out is the Google one of this phone. */
    @Test
    fun aListRefusedThroughTheRelayIsNotRefusedByTheComputer() = runTest {
        withContext(Dispatchers.Default) {
            val relay = clientResponding(HttpStatusCode.Unauthorized, channel = RemoteConnectionChannel.CLOUD_RELAY)
            val direct = clientResponding(HttpStatusCode.Unauthorized)
            val lists = WorkspaceAndAutomationStore()
            val key = RepoBranchesSnapshot.cacheKey(REPO, null)
            lists.fetchRepoBranches(relay, REPO, forceRefresh = true)
            assertEquals(SIGN_IN to false, lists.state.value.repoBranchFailureByKey[key].told())

            lists.refreshAutomations(relay, targetInstanceUuid = COMPUTER)
            assertEquals(SIGN_IN to false, lists.state.value.automationsLoadFailure.told())
            lists.refreshAutomations(direct)
            assertEquals(SIGN_IN to true, lists.state.value.automationsLoadFailure.told())

            val settings = SettingsAndCustomizationStore()
            settings.refreshCustomizations(relay, workspaceUris = listOf(REPO))
            assertEquals(SIGN_IN to false, settings.state.value.customizationsFailure.told())
            settings.refreshCustomizations(direct, workspaceUris = listOf(REPO))
            assertEquals(SIGN_IN to true, settings.state.value.customizationsFailure.told())
        }
    }

    @Test
    fun aSwarmBoardNobodyCouldTellAboutIsNotAConversationWithoutOne() = runTest {
        val store = OrchestrationAndSideChannelStore()

        store.refreshSwarmBoard("cas-a", channel = RemoteConnectionChannel.CLOUD_RELAY) {
            throw AntigravityRpcError.Unauthorized("401")
        }
        assertEquals(SIGN_IN to false, store.state.value.swarmBoardFailure.told())
        assertNull(store.state.value.swarmBoardUpdatedAtEpochMs, "Nobody has said that there is none")
        assertFalse(store.state.value.isLoadingSwarmBoard)

        store.refreshSwarmBoard("cas-a") {
            assertNotNull(store.state.value.swarmBoardFailure, "The reason stays until the next read has ended")
            null
        }
        assertNull(store.state.value.swarmBoardFailure)
        assertNotNull(store.state.value.swarmBoardUpdatedAtEpochMs)
    }

    @Test
    fun aReadOfTheSwarmThatWasCancelledSaysNothingNew() = runTest {
        val store = OrchestrationAndSideChannelStore()
        store.refreshSwarmBoard("cas-a") { throw AntigravityRpcError.HttpError(504, "gateway timeout") }
        assertFailsWith<CancellationException> {
            store.refreshSwarmBoard("cas-a", forceRefresh = true) { throw CancellationException("closed") }
        }
        assertEquals(NO_ANSWER to true, store.state.value.swarmBoardFailure.told())
        assertFalse(store.state.value.isLoadingSwarmBoard)
    }

    /** An older computer has no Swarm at all, so there is nothing to retry. */
    @Test
    fun aComputerWithoutSwarmsHasAnswered() = runTest {
        val store = OrchestrationAndSideChannelStore()
        store.refreshSwarmBoard("cas-a") { throw AntigravityRpcError.HttpError(501, "unimplemented") }
        assertNull(store.state.value.swarmBoardFailure)
        assertNotNull(store.state.value.swarmBoardUpdatedAtEpochMs)
    }

    /** What the failure tells the page: its kind, and whether the computer itself refused. */
    private fun SheetListFailure?.told(): Pair<SheetListFailure.Kind, Boolean>? = this?.let { it.kind to it.isHostRefusal }

    @Test
    fun aHostWithoutBranchesHasAnswered() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            val key = RepoBranchesSnapshot.cacheKey(REPO, null)

            store.fetchRepoBranches(clientResponding(HttpStatusCode.BadGateway), REPO, forceRefresh = true)
            assertNull(store.state.value.repoBranchesByKey[key])

            store.fetchRepoBranches(clientResponding(HttpStatusCode.OK, "{}"), REPO, forceRefresh = true)
            assertEquals(emptyList(), store.state.value.repoBranchesByKey[key]?.branches)
            assertNull(store.state.value.repoBranchFailureByKey[key])
        }
    }

    private fun clientResponding(
        status: HttpStatusCode,
        body: String = "host error",
        channel: RemoteConnectionChannel = RemoteConnectionChannel.DIRECT_HOST,
    ): AntigravityKmpRpcClient {
        val engine = MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-dev",
                hostname = "dev-mac",
                channel = channel,
                endpointUrl = "http://127.0.0.1:9",
                isOnline = true,
            ),
            httpClientOverride = HttpClient(engine),
        )
    }

    private companion object {
        const val REPO = "file:///Users/dev/workspace/sample-svc"
        const val COMPUTER = "7f3a9c1e-0b52-4d7e-9a44-2c6f1e8d5b30"
    }
}
