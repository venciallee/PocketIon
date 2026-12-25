package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.StepWriteSemantics
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Several queued messages in one conversation keep their order and none of them gets lost. */
class OutboxOrderingTest {
    private val cascadeId = "demo-ordering-chat"

    private fun entry(id: String, text: String, ageMs: Long, cascade: String = cascadeId, stepIndex: Int = 1) =
        DurableOutboxEntry(
            id = "outbox-$id",
            cascadeId = cascade,
            kind = OutboxPayloadKind.USER_MESSAGE,
            messageText = text,
            stepIndex = stepIndex,
            createdAtEpochMs = currentTimeMillis() - ageMs,
            clientMessageId = "msg-$id",
        )

    private suspend fun CascadeChatDomainStore.replayWhileUnreachable() = replayPendingOutbox(
        client = null,
        incrementRetryOnSkippedUnreachable = true,
        shouldReplayEntry = { false },
        unreachableReasonForEntry = { "No internet connection" },
    )

    private val expiredMs = OutboxRetryPolicy.STALE_OUTBOX_TTL_MS + 1_000L

    @Test
    fun `two expired messages in one conversation both stay recoverable`() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        storage.enqueueOutbox(entry("a", "First", ageMs = expiredMs + 1_000L, stepIndex = 1))
        storage.enqueueOutbox(entry("b", "Second", ageMs = expiredMs, stepIndex = 2))

        repeat(3) { store.replayWhileUnreachable() }
        assertEquals("First", store.state.value.lastFailedSendByCascadeId.getValue(cascadeId).message)
        assertEquals("Second", storage.loadPendingOutbox().single().messageText)

        store.dismissFailedSend(cascadeId)
        assertEquals("Second", storage.loadPendingOutbox().single().messageText, "deleting one message must keep the other")
        store.replayWhileUnreachable()
        assertEquals("Second", store.state.value.lastFailedSendByCascadeId.getValue(cascadeId).message)
    }

    @Test
    fun `two messages that expired while the app was closed both stay recoverable`() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        storage.enqueueOutbox(entry("a", "First", ageMs = expiredMs + 1_000L, stepIndex = 1))
        storage.enqueueOutbox(entry("b", "Second", ageMs = expiredMs, stepIndex = 2))
        val bubbles = listOf(1 to "First", 2 to "Second").map { (index, text) ->
            CascadeStep(
                cascadeId = cascadeId,
                stepIndex = index,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = text,
                isQueuedInOutbox = true,
            )
        }
        storage.saveSteps(cascadeId, bubbles)

        store.hydratePersistedDeliveryState()

        assertEquals("First", store.state.value.lastFailedSendByCascadeId.getValue(cascadeId).message)
        assertEquals("First", storage.loadFailedSends().single().message)
        assertEquals("Second", storage.loadPendingOutbox().single().messageText)
    }

    @Test
    fun `a later message is not sent ahead of one that failed`() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        storage.enqueueOutbox(entry("a", "First", ageMs = expiredMs, stepIndex = 1))
        storage.enqueueOutbox(entry("b", "Second", ageMs = 60_000L, stepIndex = 2))
        storage.enqueueOutbox(entry("c", "Elsewhere", ageMs = 60_000L, cascade = "demo-other-chat"))

        store.replayWhileUnreachable()

        val look = store.lookAtOutbox()
        assertEquals(listOf("outbox-c"), look.movable.map { it.id }, "only the other conversation still needs a look")
        assertEquals(1, look.heldCount, "a message behind a failed one waits for the user")
    }

    @Test
    fun `progress on the host does not hide a message that was never sent`() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        fun reply(index: Int) = CascadeStep(
            cascadeId = cascadeId,
            stepIndex = index,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
        )
        store.commitStepUpdate(cascadeId, listOf(reply(0)), writeSemantics = StepWriteSemantics.TAIL_REFRESH)
        storage.enqueueOutbox(entry("a", "First", ageMs = expiredMs, stepIndex = 1))
        store.replayWhileUnreachable()

        store.commitStepUpdate(cascadeId, (0..6).map(::reply), writeSemantics = StepWriteSemantics.TAIL_REFRESH)

        assertEquals("First", store.state.value.lastFailedSendByCascadeId.getValue(cascadeId).message)
    }

    @Test
    fun `a queued message with only an attachment is kept`() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        val chip = ComposerAttachmentChip("chip-1", ComposerAttachmentChip.Kind.FILE_MENTION, "notes.md")
        storage.enqueueOutbox(entry("a", "", ageMs = 0L).copy(attachments = listOf(chip)))

        store.hydratePersistedDeliveryState()
        store.replayWhileUnreachable()

        assertEquals(listOf(chip), storage.loadPendingOutbox().single().attachments)
    }

    @Test
    fun `a message that was never sent survives host progress and a restart`() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        fun reply(index: Int) = CascadeStep(cascadeId, index, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE)
        store.commitStepUpdate(cascadeId, listOf(reply(0)), writeSemantics = StepWriteSemantics.TAIL_REFRESH)
        store.sendMessage(client = null, cascadeId = cascadeId, message = "First")
        val queued = storage.loadPendingOutbox().single()
        storage.updateOutbox(queued.copy(createdAtEpochMs = queued.createdAtEpochMs - expiredMs))
        store.replayWhileUnreachable()
        store.commitStepUpdate(cascadeId, (0..6).map(::reply), writeSemantics = StepWriteSemantics.TAIL_REFRESH)
        store.persistLiveStepsSnapshot(cascadeId, store.state.value.stepsByCascadeId.getValue(cascadeId))

        val restarted = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        restarted.hydratePersistedDeliveryState()

        assertEquals("First", restarted.state.value.lastFailedSendByCascadeId.getValue(cascadeId).message)
    }

    private fun directClient(engine: MockEngine) = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = "demo-mac",
            hostname = "Demo-Mac",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:42111",
        ),
        csrfToken = "csrf-ordering",
        httpClientOverride = HttpClient(engine),
    )

    @Test
    fun `an expired session is reported instead of waiting for a delivery check`() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
            storage.enqueueOutbox(entry("a", "First", 0L).copy(wasDispatchedOnline = true, baselineMaxStepIndex = 0))
            val client = directClient(MockEngine { respond("session expired", HttpStatusCode.Unauthorized) })

            store.replayPendingOutbox(client = client)

            val failed = store.state.value.lastFailedSendByCascadeId.getValue(cascadeId)
            assertTrue(failed.isDeliveryOutcomeUnknown, "it was sent once, so nobody knows whether it arrived")
            client.close()
        }
    }

    @Test
    fun `a message is marked as sent before it leaves the phone`() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
            storage.enqueueOutbox(entry("a", "First", 0L).copy(baselineMaxStepIndex = 0))
            val sending = CompletableDeferred<Unit>()
            val client = directClient(
                MockEngine { request ->
                    if (request.url.encodedPath.endsWith("/SendUserCascadeMessage")) {
                        sending.complete(Unit)
                        awaitCancellation()
                    }
                    respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                },
            )

            val replay = launch { store.replayPendingOutbox(client = client) }
            sending.await()
            replay.cancelAndJoin()

            assertTrue(storage.loadPendingOutbox().single().wasDispatchedOnline)
            client.close()
        }
    }
}
