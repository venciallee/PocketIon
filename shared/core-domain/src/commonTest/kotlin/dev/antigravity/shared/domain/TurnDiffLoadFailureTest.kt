package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.GitCommitDraft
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurnDiffLoadFailureTest {

    @Test
    fun classifiesAuthUnsupportedAndOtherFailures() {
        val unsupported = "This host does not support Turn Diff"
        assertEquals(
            DiffLoadFailure.Kind.AUTH,
            DiffLoadFailure.from(AntigravityRpcError.Unauthorized(), unsupported).kind,
        )
        assertEquals(
            DiffLoadFailure.Kind.AUTH,
            DiffLoadFailure.from(AntigravityRpcError.HttpError(403, "forbidden"), unsupported).kind,
        )
        val unimplemented = DiffLoadFailure.from(
            AntigravityRpcError.HttpError(404, """{"code":"unimplemented","message":"GetTurnDiff is not implemented"}"""),
            unsupported,
        )
        assertEquals(DiffLoadFailure.Kind.UNSUPPORTED, unimplemented.kind)
        assertEquals("This host does not support Turn Diff", unimplemented.detail)
        val other = DiffLoadFailure.from(AntigravityRpcError.HttpError(504, "deadline exceeded"), unsupported)
        assertEquals(DiffLoadFailure.Kind.OTHER, other.kind)
        assertEquals("Your computer didn’t answer.", other.detail)
        assertEquals(
            "MacBook Pro 没有回应。",
            DiffLoadFailure.from(
                AntigravityRpcError.HttpError(504, "deadline exceeded"),
                unsupported,
                computer = "MacBook Pro.local",
                language = AppLanguage.ZH_HANS,
            ).detail,
        )
    }

    @Test
    fun aRefusalPassesOnWhatTheComputerSaidAndNeverACode() {
        assertEquals("", DiffLoadFailure.from(AntigravityRpcError.Unauthorized(), "").detail)
        assertEquals("", DiffLoadFailure.from(AntigravityRpcError.HttpError(403, ""), "").detail)
        assertEquals(
            "Token was revoked",
            DiffLoadFailure.from(AntigravityRpcError.HttpError(401, """{"message":"Token was revoked"}"""), "").detail,
        )
    }

    @Test
    fun aSheetsListSaysTheSameAboutTheChangedFiles() {
        fun listFailure(error: Throwable, channel: RemoteConnectionChannel? = null) =
            DiffLoadFailure.from(error, "This host does not support Turn Diff", channel).listFailure
        assertEquals(SheetListFailure.Kind.NO_ANSWER, listFailure(AntigravityRpcError.HttpError(504, "deadline exceeded"))?.kind)
        assertEquals(SheetListFailure.Kind.OTHER, listFailure(AntigravityRpcError.HttpError(500, "internal"))?.kind)
        val signIn = assertNotNull(listFailure(AntigravityRpcError.Unauthorized(), RemoteConnectionChannel.CLOUD_RELAY))
        assertEquals(SheetListFailure.Kind.SIGN_IN, signIn.kind)
        assertFalse(signIn.isHostRefusal)
        assertNull(
            listFailure(AntigravityRpcError.HttpError(404, """{"code":"unimplemented","message":"GetTurnDiff is not implemented"}""")),
            "A computer without this request has none to show, and that is no failure",
        )
    }

    @Test
    fun aLateDiffOfAnotherConversationIsDropped() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            val asked = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val slow = clientResponding(HttpStatusCode.GatewayTimeout) {
                asked.complete(Unit)
                gate.await()
            }
            val late = async { store.refreshTurnDiff(client = slow, cascadeId = "cas-1", fallbackSteps = listOf(editStep())) }
            asked.await()
            assertTrue(store.state.value.isLoadingTurnDiff)
            store.resetForConversation()
            assertFalse(store.state.value.isLoadingTurnDiff)

            gate.complete(Unit)
            late.await()
            assertTrue(store.state.value.diffs.isEmpty())
            assertNull(store.state.value.turnDiffLoadFailure)
        }
    }

    @Test
    fun failedRefreshKeepsStepFallbackButReportsTheFailure() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            store.refreshTurnDiff(
                client = clientResponding(HttpStatusCode.GatewayTimeout),
                cascadeId = "cas-diff-fail",
                fallbackSteps = listOf(editStep()),
            )

            val state = store.state.value
            assertEquals(1, state.diffs.size, "Step fallback must still be shown")
            val failure = assertNotNull(state.turnDiffLoadFailure, "A failed refresh must never be silent")
            assertEquals(DiffLoadFailure.Kind.OTHER, failure.kind)
            assertFalse(state.isLoadingTurnDiff)
        }
    }

    @Test
    fun failedRefreshWithoutFallbackIsNotAnEmptyState() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            store.refreshTurnDiff(
                client = clientResponding(HttpStatusCode.Unauthorized),
                cascadeId = "cas-diff-auth",
            )

            val state = store.state.value
            assertTrue(state.diffs.isEmpty())
            assertEquals(DiffLoadFailure.Kind.AUTH, state.turnDiffLoadFailure?.kind)
            assertFalse(state.isLoadingTurnDiff)

            store.resetForConversation()
            assertNull(store.state.value.turnDiffLoadFailure)
        }
    }

    @Test
    fun aFileThatCouldNotBeRevertedIsBackInTheListAndTheOneWhoAskedHearsWhy() = runTest {
        withContext(Dispatchers.Default) {
            val notices = mutableListOf<String>()
            val store = ReviewAndVcsStore(onCapabilityError = { notices += it }, computerName = { "MacBook Pro" })
            store.refreshTurnDiff(clientResponding(HttpStatusCode.GatewayTimeout), "cas-diff-fail", fallbackSteps = listOf(editStep()))
            val path = store.state.value.diffs.single().filePath

            val refusal = store.discardFile(clientResponding(HttpStatusCode.InternalServerError), "cas-diff-fail", path)
            assertEquals(HttpStatusCode.InternalServerError.value, (refusal as? AntigravityRpcError.HttpError)?.statusCode)
            assertEquals(listOf(path), store.state.value.diffs.map { it.filePath })
            assertTrue(notices.isEmpty(), "The toast with Retry says it, so nothing says it twice")

            assertNull(store.discardFile(clientResponding(HttpStatusCode.OK, body = "{}"), "cas-diff-fail", path))
            assertTrue(store.state.value.diffs.isEmpty())
        }
    }

    @Test
    fun aFailedReviewActionNamesTheComputerOfTheConversation() = runTest {
        withContext(Dispatchers.Default) {
            val notices = mutableListOf<String>()
            val store = ReviewAndVcsStore(
                onCapabilityError = { notices += it },
                language = { AppLanguage.ZH_HANS },
                computerName = { id -> "MacBook Pro".takeIf { id == "cas-1" } },
            )
            store.commitChanges(clientResponding(HttpStatusCode.GatewayTimeout), "cas-1", GitCommitDraft(message = "Fix the limiter"))
            assertEquals("无法提交更改 · MacBook Pro 没有回应。", notices.single())
        }
    }

    private fun clientResponding(
        status: HttpStatusCode,
        body: String = "host error",
        beforeAnswer: suspend () -> Unit = {},
    ): AntigravityKmpRpcClient {
        val engine = MockEngine {
            beforeAnswer()
            respond(body, status)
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

    private fun editStep() = CascadeStep(
        cascadeId = "cas-diff-fail",
        stepIndex = 1,
        type = CortexStepType.CODE_ACTION,
        status = CortexStepStatus.DONE,
        codeAction = CodeActionPayload(
            targetFileUri = "file:///Users/dev/workspace/sample-svc/middleware/ratelimit.go",
            description = "Add per-tenant bucket",
            additions = 1,
            deletions = 0,
            diffPreviewLines = listOf("@@ -18,2 +18,3 @@", " type bucket struct {", "+    mu sync.Mutex", " }"),
        ),
    )
}
