package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RepoBranchFailureTest {
    private val repo = "file:///Users/alex/code/ledger-svc"
    private val answer = """{"repos":[{"repoUri":"$repo","branches":[{"name":"main","isCurrentBranch":true},{"name":"feat/a"}]}]}"""

    @Test
    fun saysWhyThereAreNoBranches() = runTest {
        withContext(Dispatchers.Default) {
            suspend fun kindAfter(status: HttpStatusCode, body: String = "host error"): SheetListFailure.Kind? {
                val store = WorkspaceAndAutomationStore()
                assertNull(store.fetchRepoBranches(clientResponding(status, body), repo, forceRefresh = true))
                assertTrue(store.state.value.loadingRepoBranchKeys.isEmpty(), "Nothing waits any more")
                return store.repoBranchFailure(repo)?.kind
            }
            assertEquals(SheetListFailure.Kind.NO_ANSWER, kindAfter(HttpStatusCode.GatewayTimeout))
            assertEquals(SheetListFailure.Kind.SIGN_IN, kindAfter(HttpStatusCode.Unauthorized))
            assertEquals(SheetListFailure.Kind.SIGN_IN, kindAfter(HttpStatusCode.Forbidden))
            assertNull(kindAfter(HttpStatusCode.OK, """{"repos":[]}"""), "A folder without a repository isn't a failure")
            assertNull(kindAfter(HttpStatusCode.NotFound, """{"code":"unimplemented","message":"GetRepoInfos is not implemented"}"""))
        }
    }

    @Test
    fun withNobodyToAskItDoesNotWaitForever() = runTest {
        val store = WorkspaceAndAutomationStore()
        store.fetchRepoBranches(client = null, repoUri = repo)
        assertEquals(SheetListFailure.Kind.NO_ANSWER, store.repoBranchFailure(repo)?.kind)

        val heldBack = WorkspaceAndAutomationStore()
        heldBack.fetchRepoBranches(clientResponding(HttpStatusCode.OK, answer), repo, isScreenVisible = false)
        assertNull(heldBack.repoBranchFailure(repo), "Nobody looks")
        heldBack.fetchRepoBranches(clientResponding(HttpStatusCode.OK, answer), repo, isUnderPressure = true)
        assertEquals(SheetListFailure.Kind.NO_ANSWER, heldBack.repoBranchFailure(repo)?.kind)

        val verification = WorkspaceAndAutomationStore()
        verification.fetchRepoBranches(client = null, repoUri = repo, isVerificationMode = true)
        assertNull(verification.repoBranchFailure(repo))
    }

    @Test
    fun theFailureStaysUntilTheNextLoadHasEnded() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            store.fetchRepoBranches(clientResponding(HttpStatusCode.OK, answer), repo)
            store.fetchRepoBranches(clientResponding(HttpStatusCode.GatewayTimeout), repo, forceRefresh = true)
            assertEquals(2, store.cachedRepoBranches(repo)?.branches?.size, "What was there stays")
            assertEquals(SheetListFailure.Kind.NO_ANSWER, store.repoBranchFailure(repo)?.kind)

            var duringRetry: SheetListFailure? = null
            val retry = client { duringRetry = store.repoBranchFailure(repo) }
            store.fetchRepoBranches(retry, repo, forceRefresh = true)
            assertEquals(SheetListFailure.Kind.NO_ANSWER, duringRetry?.kind)
            assertNull(store.repoBranchFailure(repo))
        }
    }

    @Test
    fun aPullRightAfterTheLastAnswerReachesTheComputer() = runTest {
        withContext(Dispatchers.Default) {
            var asked = 0
            val computer = client { asked += 1 }.apply { setReadMicroCacheEnabledForTesting(true) }
            val store = WorkspaceAndAutomationStore()
            store.fetchRepoBranches(computer, repo)
            store.fetchRepoBranches(computer, repo)
            assertEquals(1, asked, "The store itself has a fresh answer")
            store.fetchRepoBranches(computer, repo, forceRefresh = true)
            assertEquals(2, asked)
        }
    }

    @Test
    fun aSignInThatRanOutLaterReplacesTheOldReason() = runTest {
        val signIn = SheetListFailure(SheetListFailure.Kind.SIGN_IN)
        val noAnswer = SheetListFailure(SheetListFailure.Kind.NO_ANSWER)
        val store = WorkspaceAndAutomationStore()
        store.fetchRepoBranches(client = null, repoUri = repo, failureWithoutClient = noAnswer)
        store.fetchRepoBranches(client = null, repoUri = repo, failureWithoutClient = signIn)
        assertEquals(signIn, store.repoBranchFailure(repo))
        store.fetchRepoBranches(client = null, repoUri = repo, failureWithoutClient = noAnswer)
        assertEquals(signIn, store.repoBranchFailure(repo), "What was said first stays")
    }

    @Test
    fun anotherComputerStartsWithoutTheFailureOfTheLast() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            store.fetchRepoBranches(clientResponding(HttpStatusCode.GatewayTimeout), repo)
            assertEquals(SheetListFailure.Kind.NO_ANSWER, store.repoBranchFailure(repo)?.kind)
            store.resetRepoBranchesCache()
            assertNull(store.repoBranchFailure(repo))
        }
    }

    private fun clientResponding(status: HttpStatusCode, body: String = "host error") = client(status, body) {}

    private fun client(status: HttpStatusCode = HttpStatusCode.OK, body: String = answer, onRequest: () -> Unit) = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = "lan-dev",
            hostname = "dev-mac",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:9",
            isOnline = true,
        ),
        httpClientOverride = HttpClient(MockEngine { onRequest(); respond(body, status) }),
    )
}
