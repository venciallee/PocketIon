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
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What happens to a failed message, and to the messages around it, once the user acts. */
class FailedSendRetryTest {
    private val cascadeId = "demo-retry-chat"
    private val file = ComposerAttachmentChip(
        id = "file-1",
        kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
        label = "First.png",
        targetUri = "attachment://photo/file-1/First.png",
        inlinePayload = "AAAA",
    )
    private val storage = InMemoryProjectionStorage()
    private val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())

    private fun entry(id: String, text: String, stepIndex: Int, ageMs: Long) = DurableOutboxEntry(
        id = "outbox-$id",
        cascadeId = cascadeId,
        kind = OutboxPayloadKind.USER_MESSAGE,
        messageText = text,
        stepIndex = stepIndex,
        createdAtEpochMs = currentTimeMillis() - ageMs,
        clientMessageId = "msg-$id",
        baselineMaxStepIndex = 0,
    )

    private fun bubble(id: String, text: String, stepIndex: Int, isQueued: Boolean) = CascadeStep(
        cascadeId = cascadeId,
        stepIndex = stepIndex,
        type = CortexStepType.USER_INPUT,
        status = CortexStepStatus.DONE,
        userInput = text,
        isQueuedInOutbox = isQueued,
        isOptimisticLocal = true,
        clientMessageId = "msg-$id",
    )

    /** "First" failed a minute ago. "Second" was already waiting behind it when [withWaiting] is set. */
    private suspend fun givenFailedMessage(withWaiting: Boolean, mayHaveArrived: Boolean = false) {
        storage.saveFailedSend(
            FailedSendRequest(
                cascadeId = cascadeId,
                stepIndex = 1,
                message = "First",
                clientMessageId = "msg-a",
                failedAtEpochMs = currentTimeMillis() - 60_000L,
                deliveryStateCode = if (mayHaveArrived) {
                    SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION.wireValue
                } else {
                    SendDeliveryState.FAILED.wireValue
                },
            ),
        )
        if (withWaiting) storage.enqueueOutbox(entry("b", "Second", stepIndex = 2, ageMs = 120_000L))
        storage.saveSteps(
            cascadeId,
            listOfNotNull(
                bubble("a", "First", 1, isQueued = false),
                bubble("b", "Second", 2, isQueued = true).takeIf { withWaiting },
            ),
        )
        store.hydratePersistedDeliveryState()
    }

    private class Host(
        private val sendStatus: suspend (String) -> HttpStatusCode = { HttpStatusCode.OK },
        private val body: String = "{}",
        private val readStatus: HttpStatusCode = HttpStatusCode.OK,
    ) {
        private val lock = Mutex()
        private val texts = listOf("First", "Second", "Third")
        private val received = mutableListOf<String>()
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "demo-mac",
                hostname = "Demo-Mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42111",
            ),
            csrfToken = "csrf-retry",
            httpClientOverride = HttpClient(
                MockEngine { request ->
                    val payload = request.body.toByteArray().decodeToString()
                    val text = texts.firstOrNull { it in payload }
                    val isSend = request.url.encodedPath.endsWith("/SendUserCascadeMessage") && text != null
                    if (isSend) lock.withLock { received += text.orEmpty() }
                    val status = if (isSend) sendStatus(text.orEmpty()) else readStatus
                    respond(
                        if (status == HttpStatusCode.OK) "{}" else body,
                        status,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
        )

        suspend fun received(): List<String> = lock.withLock { received.toList() }
    }

    private suspend fun withHost(host: Host, block: suspend (Host) -> Unit) = withContext(Dispatchers.Default) {
        try {
            block(host)
        } finally {
            host.client.close()
        }
    }

    /** The conversation is open in an app whose host answers every message with [answer]. */
    private suspend fun withApp(
        answer: suspend (AntigravityCoreCoordinator) -> HttpStatusCode,
        block: suspend (AntigravityCoreCoordinator) -> Unit,
    ) {
        var app: AntigravityCoreCoordinator? = null
        withHost(Host(sendStatus = { answer(checkNotNull(app)) }, body = "invalid request")) { host ->
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
                autoPreloadConversations = false,
                clientFactory = { _, _, _, _, _, _, _ -> host.client },
            )
            app = coordinator
            try {
                coordinator.connectDirectLan("http://127.0.0.1:42111", "csrf-retry", hostName = "Demo-Mac", startSummaryStream = false)
                coordinator.chatStore.setActiveCascade(cascadeId)
                block(coordinator)
            } finally {
                coordinator.close()
            }
        }
    }

    private fun AntigravityCoreCoordinator.typed() = chatState.value.draftInputText

    private fun AntigravityCoreCoordinator.files() = workspaceStore.state.value.attachedComposerChips

    private fun AntigravityCoreCoordinator.refused() = chatState.value.lastFailedSendByCascadeId[cascadeId]?.message

    private suspend fun queuedTexts() = storage.loadPendingOutbox().map { it.messageText }

    private fun failedText() = store.state.value.lastFailedSendByCascadeId[cascadeId]?.message

    @Test
    fun `a retried message goes ahead of the ones that waited for it`() = runTest {
        givenFailedMessage(withWaiting = true)

        store.retryLastFailedSend(client = null, cascadeId = cascadeId, isDeviceNetworkReachable = false)

        assertEquals(listOf("First", "Second"), queuedTexts())
    }

    @Test
    fun `a retry through a normal send keeps the order and shows one bubble`() = runTest {
        givenFailedMessage(withWaiting = true)

        store.sendMessage(
            client = null,
            cascadeId = cascadeId,
            message = "First",
            isDeviceNetworkReachable = false,
            clientMessageId = "msg-a",
        )

        assertEquals(listOf("First", "Second"), queuedTexts())
        assertNull(failedText())
        assertEquals(1, store.state.value.stepsByCascadeId.getValue(cascadeId).count { it.userInput == "First" })
    }

    @Test
    fun `an online retry is sent at once and before the waiting messages`() = runTest {
        givenFailedMessage(withWaiting = true)
        withHost(Host()) { host ->
            store.retryLastFailedSend(client = host.client, cascadeId = cascadeId)
            store.replayPendingOutbox(client = host.client)

            assertEquals(listOf("First", "Second"), host.received())
            assertEquals(emptyList(), queuedTexts())
        }
    }

    @Test
    fun `a new message goes out and leaves the failed one for the user`() = runTest {
        givenFailedMessage(withWaiting = false)
        withHost(Host()) { host ->
            store.sendMessage(client = host.client, cascadeId = cascadeId, message = "Third")

            assertEquals(listOf("Third"), host.received())
            assertEquals("First", failedText())
            assertEquals("First", storage.loadFailedSends().single().message)
        }
    }

    @Test
    fun `a new message written offline goes out later although an older one failed`() = runTest {
        givenFailedMessage(withWaiting = false)
        withHost(Host()) { host ->
            store.sendMessage(client = null, cascadeId = cascadeId, message = "Third", isDeviceNetworkReachable = false)
            store.replayPendingOutbox(client = host.client)

            assertEquals(listOf("Third"), host.received())
            assertEquals("First", failedText())
        }
    }

    @Test
    fun `a second rejected message waits in the queue instead of replacing the first`() = runTest {
        givenFailedMessage(withWaiting = false)
        store.setActiveCascade(cascadeId)
        withHost(Host(sendStatus = { HttpStatusCode.BadRequest }, body = "invalid request")) { host ->
            store.sendMessage(client = host.client, cascadeId = cascadeId, message = "Third")

            assertNotNull(store.state.value.stepLoadErrorText, "the second failure is reported as well")

            assertEquals("First", failedText())
            assertEquals(listOf<String?>("Third"), queuedTexts())
            assertEquals(emptyList(), store.lookAtOutbox().movable, "it waits for the user instead of being sent again")

            store.dismissFailedSend(cascadeId)
            store.replayPendingOutbox(client = host.client)
            assertEquals("Third", failedText(), "now the user can decide about the second one")
            assertFalse(store.isAwaitingUserTurn(cascadeId), "a kept failure must not keep the conversation loading")
        }
    }

    @Test
    fun `a second message that waited too long does not replace the first failure`() = runTest {
        givenFailedMessage(withWaiting = false)
        val late = entry("c", "Third", stepIndex = 2, ageMs = 0L)
        storage.enqueueOutbox(late)
        val later = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())

        later.hydratePersistedDeliveryState(nowMs = late.createdAtEpochMs + OutboxRetryPolicy.STALE_OUTBOX_TTL_MS + 1_000L)

        assertEquals("First", later.state.value.lastFailedSendByCascadeId.getValue(cascadeId).message)
        assertEquals(listOf<String?>("Third"), queuedTexts())
    }

    @Test
    fun `a message that the phone refused to send is not marked as sent`() = runTest {
        withHost(
            Host(
                sendStatus = { HttpStatusCode.ServiceUnavailable },
                body = "Selected Antigravity Desktop host is offline",
            ),
        ) { host ->
            store.sendMessage(client = host.client, cascadeId = cascadeId, message = "First")

            assertFalse(storage.loadPendingOutbox().single().wasDispatchedOnline)
        }
    }

    @Test
    fun `clearing an already resolved failure keeps the queued messages`() = runTest {
        storage.enqueueOutbox(entry("b", "Second", stepIndex = 2, ageMs = 0L))

        store.dismissFailedSend(cascadeId)

        assertEquals(listOf<String?>("Second"), queuedTexts())
    }

    @Test
    fun `deleting a failed message keeps the host message at the same position`() = runTest {
        givenFailedMessage(withWaiting = false)
        val fromHost = CascadeStep(cascadeId, 1, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Typed on the Desktop")
        store.commitStepUpdate(cascadeId, listOf(fromHost), writeSemantics = StepWriteSemantics.TAIL_REFRESH)

        store.dismissFailedSend(cascadeId)

        val texts = store.state.value.stepsByCascadeId.getValue(cascadeId).map { it.userInput }
        assertTrue("Typed on the Desktop" in texts, "still shown: $texts")
        assertFalse("First" in texts, "deleted: $texts")
    }

    @Test
    fun `retrying offline remembers that the message may have arrived`() = runTest {
        givenFailedMessage(withWaiting = false, mayHaveArrived = true)

        store.retryLastFailedSend(client = null, cascadeId = cascadeId, isDeviceNetworkReachable = false)

        val queued = storage.loadPendingOutbox().single()
        assertTrue(queued.wasDispatchedOnline, "the replay has to ask the host first")
        assertEquals(0, queued.baselineMaxStepIndex, "and to look from where the message was first sent")
    }

    @Test
    fun `a retry through a normal send checks an unconfirmed message before sending it again`() = runTest {
        givenFailedMessage(withWaiting = false, mayHaveArrived = true)
        // This host answers sends, but it cannot be asked which messages it has.
        withHost(Host(readStatus = HttpStatusCode.ServiceUnavailable)) { host ->
            val outcome = store.sendMessage(
                client = host.client,
                cascadeId = cascadeId,
                message = "First",
                clientMessageId = "msg-a",
            )

            assertEquals(emptyList(), host.received(), "it might run the same instruction twice")
            assertTrue(outcome.deliveryOutcomeUnknown)
            assertEquals("First", failedText())
        }
    }

    @Test
    fun `a refused message is back in the composer and sending it unchanged is its retry`() = runTest {
        var status = HttpStatusCode.BadRequest
        withApp({ status }) { app ->
            app.sendMessage(cascadeId, "First", attachments = listOf(file))

            assertEquals("First", app.typed())
            assertEquals(listOf(file), app.files())
            assertEquals("First", app.refused(), "it still says so in the list")

            status = HttpStatusCode.OK
            app.sendMessage(cascadeId, app.typed(), attachments = app.files())

            assertNull(app.refused())
            assertEquals("", app.typed())
            assertEquals(1, app.chatState.value.stepsByCascadeId.getValue(cascadeId).count { it.userInput == "First" })
        }
    }

    @Test
    fun `retry takes the message out of the composer until it is refused again`() = runTest {
        var status = HttpStatusCode.BadRequest
        val typedWhileSending = mutableListOf<String>()
        withApp({ app -> status.also { typedWhileSending += app.typed() } }) { app ->
            app.sendMessage(cascadeId, "First", attachments = listOf(file))

            app.retryLastFailedMessage(cascadeId)
            assertEquals("First", app.typed())
            assertEquals(listOf(file), app.files())

            status = HttpStatusCode.OK
            app.retryLastFailedMessage(cascadeId)
            assertEquals("", app.typed())
            assertEquals(emptyList(), app.files())
            assertTrue(typedWhileSending.all { it.isEmpty() }, "one message, in one place: $typedWhileSending")
        }
    }

    @Test
    fun `queued from the composer it no longer stands as failed`() = runTest {
        var status = HttpStatusCode.BadRequest
        withApp({ status }) { app ->
            app.sendMessage(cascadeId, "First")
            status = HttpStatusCode.OK

            app.enqueueFollowUpMessage(cascadeId, "Second")
            assertEquals("First", app.refused(), "another message")

            app.enqueueFollowUpMessage(cascadeId, app.typed())
            withContext(Dispatchers.Default) {
                withTimeout(5_000) { app.chatState.first { cascadeId !in it.lastFailedSendByCascadeId } }
            }
        }
    }

    @Test
    fun `retry leaves what was typed since`() = runTest {
        var status = HttpStatusCode.BadRequest
        withApp({ status }) { app ->
            app.sendMessage(cascadeId, "First")
            app.chatStore.setDraftInputText("Third")

            app.retryLastFailedMessage(cascadeId)
            assertEquals("Third", app.typed())

            status = HttpStatusCode.OK
            app.retryLastFailedMessage(cascadeId)
            assertEquals("Third", app.typed())
            assertNull(app.refused())
        }
    }

    @Test
    fun `a refused message does not replace what was typed in the meantime`() = runTest {
        withApp({ app -> HttpStatusCode.BadRequest.also { app.chatStore.setDraftInputText("Third") } }) { app ->
            app.sendMessage(cascadeId, "First")

            assertEquals("Third", app.typed())
            assertEquals("First", app.refused())
        }
    }

    @Test
    fun `a message refused after its conversation was left waits there`() = runTest {
        withApp({ app -> HttpStatusCode.BadRequest.also { app.chatStore.setActiveCascade("demo-other-chat") } }) { app ->
            app.sendMessage(cascadeId, "First")

            assertEquals("", app.typed())
            app.chatStore.setActiveCascade(cascadeId)
            assertEquals("First", app.typed())
        }
    }

    @Test
    fun `words do not come back without their files`() = runTest {
        withApp({ app -> HttpStatusCode.BadRequest.also { app.chatStore.setActiveCascade("demo-other-chat") } }) { app ->
            app.sendMessage(cascadeId, "First", attachments = listOf(file))

            assertEquals(emptyList(), app.files(), "another conversation is open")
            app.chatStore.setActiveCascade(cascadeId)
            assertEquals("", app.typed())
            assertEquals("First", app.refused())
        }
    }

    @Test
    fun `files sent without a word come back without the sentence for the agent`() = runTest {
        withApp({ HttpStatusCode.BadRequest }) { app ->
            app.sendMessage(cascadeId, "", attachments = listOf(file))

            assertEquals("", app.typed())
            assertEquals(listOf(file), app.files())
        }
    }

    @Test
    fun `a message that may have arrived does not come back`() = runTest {
        withApp({ HttpStatusCode.InternalServerError }) { app ->
            app.sendMessage(cascadeId, "First")

            assertEquals("First", app.refused())
            assertEquals("", app.typed(), "sending it again could run it twice")
        }
    }
}
