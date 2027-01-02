package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A message whose answer was lost: it may have reached the host, or not. Only finding it there settles that. */
class UnconfirmedSendTest {
    private val cascadeId = "demo-unconfirmed-chat"
    private val storage = InMemoryProjectionStorage()
    private var store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())

    private fun work(index: Int) = CascadeStep(
        cascadeId = cascadeId,
        stepIndex = index,
        type = CortexStepType.PLANNER_RESPONSE,
        status = CortexStepStatus.DONE,
        plannerResponse = PlannerResponsePayload(response = "Working on step $index"),
    )

    private fun user(index: Int, text: String, id: String? = null) = CascadeStep(
        cascadeId = cascadeId,
        stepIndex = index,
        type = CortexStepType.USER_INPUT,
        status = CortexStepStatus.DONE,
        userInput = text,
        clientMessageId = id,
    )

    private fun unconfirmed(text: String) = FailedSendRequest(
        cascadeId = cascadeId,
        stepIndex = 5,
        message = text,
        clientMessageId = "msg-lost",
        failedAtEpochMs = currentTimeMillis() - 60_000L,
        deliveryStateCode = SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION.wireValue,
    )

    /** The host had steps 0 to 4 when the message was sent. */
    private suspend fun givenUnconfirmed(text: String = "Run the tests", onDisk: List<CascadeStep> = (0..4).map(::work)) {
        storage.saveSteps(cascadeId, onDisk)
        storage.saveFailedSend(unconfirmed(text))
        store.hydratePersistedDeliveryState()
    }

    private fun receive(steps: List<CascadeStep>, semantics: StepWriteSemantics = StepWriteSemantics.LIVE_DELTA) =
        store.commitStepUpdate(cascadeId, steps, writeSemantics = semantics)

    private fun failedText() = store.state.value.lastFailedSendByCascadeId[cascadeId]?.message

    private fun shownTexts() = store.state.value.stepsByCascadeId[cascadeId].orEmpty().mapNotNull { it.userInput }

    @Test
    fun `progress on the host does not hide a message that may be lost`() = runTest {
        givenUnconfirmed()

        receive((5..9).map(::work))

        assertEquals("Run the tests", failedText())
        assertTrue("Run the tests" in shownTexts(), "still shown: ${shownTexts()}")
    }

    @Test
    fun `progress saved before a restart does not hide it either`() = runTest {
        givenUnconfirmed(onDisk = (0..9).map(::work))

        assertEquals("Run the tests", failedText())
        assertNotNull(storage.loadFailedSends().singleOrNull())
    }

    @Test
    fun `its own bubble does not pass for a message from the host`() = runTest {
        // Saved without the mark that it exists only on the phone.
        givenUnconfirmed(onDisk = (0..4).map(::work) + user(5, "Run the tests", id = "msg-lost") + (6..9).map(::work))

        assertEquals("Run the tests", failedText())
    }

    @Test
    fun `a failure without an id is settled by its text`() = runTest {
        storage.saveSteps(cascadeId, (0..4).map(::work))
        storage.saveFailedSend(unconfirmed("Run the tests").copy(clientMessageId = null))
        store.hydratePersistedDeliveryState()

        receive(listOf(user(5, "Run the tests"), work(6)))

        assertNull(failedText())
        assertEquals(1, shownTexts().count { it == "Run the tests" })
    }

    @Test
    fun `it is still there after a second restart`() = runTest {
        givenUnconfirmed(onDisk = (0..9).map(::work))

        val restarted = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        restarted.hydratePersistedDeliveryState()

        assertEquals("Run the tests", restarted.state.value.lastFailedSendByCascadeId[cascadeId]?.message)
    }

    @Test
    fun `opening the finished conversation again reads nothing`() = runTest {
        givenUnconfirmed(onDisk = (0..9).map(::work))
        val host = Host(total = 10, messageAt = null)
        withHost(host) {
            store.syncSteps(it.client, cascadeId, knownStepCount = 10, summaryStatus = CortexStepStatus.DONE)

            assertEquals(0, it.requestCount())
            assertEquals("Run the tests", failedText())
        }
    }

    @Test
    fun `a new step is still fetched although the bubble takes its number`() = runTest {
        givenUnconfirmed(onDisk = (0..9).map(::work))
        withHost(Host(total = 11, messageAt = null)) {
            store.syncSteps(it.client, cascadeId, knownStepCount = 11, summaryStatus = CortexStepStatus.DONE)

            assertTrue(it.requestCount() > 0)
        }
    }

    @Test
    fun `newer steps that skip the place of the message do not count as an answer`() = runTest {
        givenUnconfirmed()

        receive((60..80).map(::work), StepWriteSemantics.AUTHORITATIVE_SNAPSHOT)

        assertEquals("Run the tests", failedText())
        assertTrue("Run the tests" in shownTexts(), "still shown: ${shownTexts()}")
    }

    @Test
    fun `the message showing up in the conversation settles it without asking the host`() = runTest {
        givenUnconfirmed()

        receive(listOf(work(5), user(6, "Run the tests"), work(7)))

        assertNull(failedText())
        assertEquals(1, shownTexts().count { it == "Run the tests" })
    }

    @Test
    fun `the message showing up in an older page settles it`() = runTest {
        givenUnconfirmed()
        receive((60..80).map(::work), StepWriteSemantics.AUTHORITATIVE_SNAPSHOT)

        receive((40..59).map { if (it == 45) user(it, "Run the tests") else work(it) }, StepWriteSemantics.EARLIER_PAGE)

        assertNull(failedText())
        assertEquals(1, shownTexts().count { it == "Run the tests" })
    }

    @Test
    fun `another message that contains the same words is not mistaken for it`() = runTest {
        givenUnconfirmed(text = "Continue")

        receive(listOf(work(5), user(6, "Continue with the docs", id = "msg-later"), work(7)))

        assertEquals("Continue", failedText())
        assertEquals(1, shownTexts().count { it == "Continue" })
    }

    @Test
    fun `finding the message after a retry does not start the conversation again`() = runTest {
        val host = Host(total = 100, messageAt = 20)
        withHost(host) {
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
                autoPreloadConversations = false,
                clientFactory = { _, _, _, _, _, _, _ -> it.client },
            )
            store = coordinator.chatStore
            try {
                coordinator.connectDirectLan("http://127.0.0.1:42112", "csrf-unconfirmed", hostName = "Demo-Mac", startSummaryStream = false)
                givenUnconfirmed()
                receive((60..99).map(::work), StepWriteSemantics.AUTHORITATIVE_SNAPSHOT)
                store.setActiveCascade(cascadeId)
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cascadeId,
                        title = "Demo",
                        workspaceUri = "file:///Users/dev/demo",
                        status = CortexStepStatus.ERROR,
                        statusSubtitle = "Couldn’t send · Tap to retry",
                        stepCount = 100,
                    ),
                )

                val outcome = coordinator.retryLastFailedMessage(cascadeId)

                assertTrue(outcome?.endedByDeliveryCheck == true, "outcome: $outcome")
                assertNull(failedText())
                assertEquals(0, it.sentCount())
                assertEquals(CortexStepStatus.DONE, coordinator.conversationSyncStore.state.value.summaries.single { s -> s.cascadeId == cascadeId }.status)
                assertNull(coordinator.liveChatStreamCascadeId, "nothing was sent, so there is no answer to wait for")
            } finally {
                coordinator.close()
            }
        }
    }

    /** Serves a conversation of [total] steps, page by page, and counts what it is asked for. */
    private inner class Host(private val total: Int, private val messageAt: Int?) {
        private val lock = Mutex()
        private val sent = mutableListOf<String>()
        private val pages = mutableListOf<IntRange>()
        private var requests = 0
        var beforeAnswer: suspend () -> Unit = {}
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "demo-mac",
                hostname = "Demo-Mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42112",
            ),
            csrfToken = "csrf-unconfirmed",
            httpClientOverride = HttpClient(
                MockEngine { request ->
                    val path = request.url.encodedPath
                    val body = request.body.toByteArray().decodeToString()
                    lock.withLock { requests += 1 }
                    beforeAnswer()
                    val json = headersOf(HttpHeaders.ContentType, "application/json")
                    when {
                        path.endsWith("/SendUserCascadeMessage") -> {
                            lock.withLock { sent += body }
                            respond("{}", HttpStatusCode.OK, json)
                        }
                        path.endsWith("/StreamAgentStateUpdates") -> {
                            val bounds = Regex("\"initialStepsPageBounds\":.\"startIndex\":(\\d+),\"endIndexExclusive\":(\\d+)")
                                .find(body)?.groupValues?.drop(1)?.map { it.toInt() } ?: listOf(total - 40, total)
                            val range = bounds.first() until minOf(bounds.last(), total)
                            lock.withLock { pages += range }
                            respond(frame(range), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/connect+json"))
                        }
                        "TrajectorySteps" in path -> respond("""{"code":"unimplemented"}""", HttpStatusCode.NotImplemented, json)
                        else -> respond("{}", HttpStatusCode.OK, json)
                    }
                },
            ),
        )

        private fun step(index: Int) = if (index == messageAt) {
            """{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Run the tests"}]}}"""
        } else {
            """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Working on step $index"}}"""
        }

        private fun frame(range: IntRange): ByteArray {
            val update = """{"indices":[${range.joinToString(",")}],"steps":[${range.joinToString(",") { step(it) }}],"totalLength":$total}"""
            val payload = """{"update":{"conversationId":"$cascadeId","mainTrajectoryUpdate":{"stepsUpdate":$update}}}"""
            return envelope(0, payload) + envelope(2, "{}")
        }

        private fun envelope(flags: Int, text: String): ByteArray {
            val bytes = text.encodeToByteArray()
            return byteArrayOf(flags.toByte()) + ByteArray(4) { (bytes.size ushr (24 - 8 * it)).toByte() } + bytes
        }

        suspend fun sentCount() = lock.withLock { sent.size }
        suspend fun requestCount() = lock.withLock { requests }
        suspend fun pages() = lock.withLock { pages.toList() }
    }

    private suspend fun withHost(host: Host, block: suspend (Host) -> Unit) = withContext(Dispatchers.Default) {
        try {
            block(host)
        } finally {
            host.client.close()
        }
    }

    @Test
    fun `a message sent behind another failed one is found although its bubble was one place later`() = runTest {
        storage.saveSteps(cascadeId, (0..4).map(::work))
        storage.saveFailedSend(unconfirmed("Run the tests").copy(stepIndex = 6, baselineMaxStepIndex = 4))
        store.hydratePersistedDeliveryState()

        withHost(Host(total = 10, messageAt = 5)) {
            val outcome = store.retryLastFailedSend(it.client, cascadeId)

            assertEquals(true, outcome?.dispatchedLive)
            assertEquals(0, it.sentCount(), "it would run the same instruction twice")
            assertNull(failedText())
        }
    }

    @Test
    fun `a message that the user deletes during the check is not sent`() = runTest {
        givenUnconfirmed()
        val host = Host(total = 10, messageAt = null)
        host.beforeAnswer = { store.dismissFailedSend(cascadeId) }
        withHost(host) {
            store.retryLastFailedSend(it.client, cascadeId)

            assertEquals(0, it.sentCount())
            assertNull(failedText())
        }
    }

    @Test
    fun `a message that the user deletes during the check is not sent by the iPhone app either`() = runTest {
        givenUnconfirmed()
        val host = Host(total = 10, messageAt = null)
        host.beforeAnswer = { store.dismissFailedSend(cascadeId) }
        withHost(host) {
            val outcome = store.sendMessage(it.client, cascadeId, "Run the tests", clientMessageId = "msg-lost")

            assertEquals(0, it.sentCount())
            assertTrue(outcome.endedByDeliveryCheck)
            assertNull(failedText())
        }
    }

    @Test
    fun `a second tap during the check does not send the message twice`() = runTest {
        givenUnconfirmed()
        val host = Host(total = 10, messageAt = null)
        val isFirstAnswer = MutableStateFlow(true)
        host.beforeAnswer = {
            if (isFirstAnswer.getAndUpdate { false }) {
                assertEquals(true, store.retryLastFailedSend(host.client, cascadeId)?.endedByDeliveryCheck)
            }
        }
        withHost(host) {
            store.retryLastFailedSend(it.client, cascadeId)

            assertEquals(1, it.sentCount())
            assertNull(failedText())
        }
    }

    @Test
    fun `a retry finds the message in the steps that the phone skipped`() = runTest {
        givenUnconfirmed()
        receive((60..99).map(::work), StepWriteSemantics.AUTHORITATIVE_SNAPSHOT)

        withHost(Host(total = 100, messageAt = 7)) { host ->
            val outcome = store.retryLastFailedSend(host.client, cascadeId)

            assertEquals(0, host.sentCount(), "it would run the same instruction twice")
            assertEquals(true, outcome?.dispatchedLive)
            assertNull(failedText())
            val pages = host.pages()
            assertTrue(pages.sumOf { it.count() } <= 80, "reads only what is missing: $pages")
        }
    }

    @Test
    fun `a retry sends the message once the host turns out not to have it`() = runTest {
        givenUnconfirmed()
        receive((60..99).map(::work), StepWriteSemantics.AUTHORITATIVE_SNAPSHOT)

        withHost(Host(total = 100, messageAt = null)) { host ->
            store.retryLastFailedSend(host.client, cascadeId)

            assertEquals(1, host.sentCount())
            assertNull(failedText())
        }
    }

    @Test
    fun `a retry never reads a long gap at once and goes on where it stopped`() = runTest {
        givenUnconfirmed()
        receive((960..999).map(::work), StepWriteSemantics.AUTHORITATIVE_SNAPSHOT)

        withHost(Host(total = 1_000, messageAt = null)) { host ->
            val outcome = store.retryLastFailedSend(host.client, cascadeId)

            val first = host.pages()
            assertEquals(0, host.sentCount(), "not proven to be missing yet")
            assertEquals(true, outcome?.deliveryOutcomeUnknown)
            assertEquals("Run the tests", failedText())
            assertTrue(first.sumOf { it.count() } <= 160, "one tap reads a few pages at most: $first")

            store.retryLastFailedSend(host.client, cascadeId)

            val second = host.pages().drop(first.size)
            assertTrue(second.minOf { it.first } > first.maxOf { it.last }, "nothing twice: $first then $second")
        }
    }

    @Test
    fun `first message of a new conversation settles when earlier page loads step 0`() = runTest {
        val firstFailed = FailedSendRequest(
            cascadeId = cascadeId,
            stepIndex = 0,
            message = "Run the tests",
            clientMessageId = "msg-first-0",
            failedAtEpochMs = currentTimeMillis() - 60_000L,
            deliveryStateCode = SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION.wireValue,
            baselineMaxStepIndex = -1,
        )
        storage.saveFailedSend(firstFailed)
        store.hydratePersistedDeliveryState()

        receive((40..79).map(::work), StepWriteSemantics.AUTHORITATIVE_SNAPSHOT)
        assertEquals("Run the tests", failedText())

        receive(listOf(user(0, "Run the tests")) + (1..39).map(::work), StepWriteSemantics.EARLIER_PAGE)

        assertNull(failedText())
        assertEquals(1, shownTexts().count { it == "Run the tests" })
    }

    @Test
    fun `first message of a new conversation settles on restart hydration when host steps exist`() = runTest {
        val firstFailed = FailedSendRequest(
            cascadeId = cascadeId,
            stepIndex = 0,
            message = "Run the tests",
            clientMessageId = "msg-first-hydrate",
            failedAtEpochMs = currentTimeMillis() - 60_000L,
            deliveryStateCode = SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION.wireValue,
            baselineMaxStepIndex = -1,
        )
        storage.saveSteps(cascadeId, listOf(user(0, "Run the tests"), work(1), work(2)))
        storage.saveFailedSend(firstFailed)

        store.hydratePersistedDeliveryState()

        assertNull(failedText())
        assertTrue(storage.loadFailedSends().isEmpty())
    }

    @Test
    fun `syncing a tail slice automatically reconciles an unconfirmed first message that landed at step 0`() = runTest {
        val host = Host(total = 80, messageAt = 0)
        withHost(host) {
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
                autoPreloadConversations = false,
                clientFactory = { _, _, _, _, _, _, _ -> it.client },
            )
            store = coordinator.chatStore
            try {
                coordinator.connectDirectLan("http://127.0.0.1:42112", "csrf-unconfirmed", hostName = "Demo-Mac", startSummaryStream = false)
                storage.saveFailedSend(
                    FailedSendRequest(
                        cascadeId = cascadeId,
                        stepIndex = 0,
                        message = "Run the tests",
                        clientMessageId = "msg-first-tail-repro",
                        failedAtEpochMs = currentTimeMillis() - 60_000L,
                        deliveryStateCode = SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION.wireValue,
                        baselineMaxStepIndex = -1,
                    )
                )
                store.hydratePersistedDeliveryState()
                store.setActiveCascade(cascadeId)
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cascadeId,
                        title = "Demo",
                        workspaceUri = "file:///Users/dev/demo",
                        status = CortexStepStatus.ERROR,
                        statusSubtitle = "Couldn’t send · Tap to retry",
                        stepCount = 80,
                    ),
                )

                // Sync only the tail slice (40..79) — step 0 was skipped by tail-first paging.
                coordinator.syncSteps(cascadeId, knownStepCount = 80)

                // Background auto-reconcile probes the skipped [0, 40) gap and settles automatically without Retry.
                withContext(Dispatchers.Default) {
                    var waited = 0
                    while (failedText() != null && waited < 200) {
                        kotlinx.coroutines.delay(25)
                        waited += 1
                    }
                }

                assertNull(failedText(), "auto-reconcile must clear failed send once step 0 is found on host")
                assertEquals(0, it.sentCount(), "must never re-send a message that already arrived")
                assertEquals(
                    CortexStepStatus.DONE,
                    coordinator.conversationSyncStore.state.value.summaries.single { s -> s.cascadeId == cascadeId }.status,
                )
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun `auto reconcile reads nothing when all steps since earliestStepIndex are already covered`() = runTest {
        givenUnconfirmed(onDisk = (0..9).map(::work))
        withHost(Host(total = 10, messageAt = null)) { host ->
            val settled = store.reconcileUnconfirmedFailedSendIfNeeded(
                client = host.client,
                cascadeId = cascadeId,
                knownStepCount = 10,
            )

            assertEquals(false, settled)
            assertEquals(0, host.requestCount())
            assertEquals("Run the tests", failedText())
        }
    }

    @Test
    fun `auto reconcile keeps failure when skipped gap does not contain the message and caches gap`() = runTest {
        givenUnconfirmed()
        receive((40..79).map(::work), StepWriteSemantics.AUTHORITATIVE_SNAPSHOT)
        withHost(Host(total = 80, messageAt = null)) { host ->
            val settledFirst = store.reconcileUnconfirmedFailedSendIfNeeded(
                client = host.client,
                cascadeId = cascadeId,
                knownStepCount = 80,
            )
            val requestsAfterFirst = host.requestCount()

            assertEquals(false, settledFirst)
            assertEquals("Run the tests", failedText())
            assertTrue(requestsAfterFirst > 0)

            // Gap [5, 40) is now cached in range cache, so a second check costs zero requests.
            val settledSecond = store.reconcileUnconfirmedFailedSendIfNeeded(
                client = host.client,
                cascadeId = cascadeId,
                knownStepCount = 80,
            )
            assertEquals(false, settledSecond)
            assertEquals(requestsAfterFirst, host.requestCount())
        }
    }

    @Test
    fun `image-only failed send settles when host user step has media`() = runTest {
        val photo = dev.antigravity.shared.model.ComposerAttachmentChip(
            id = "chip-1",
            kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "photo.jpg",
            targetUri = "attachment://photo/chip-1/photo.jpg",
            mimeType = "image/jpeg",
        )
        val failed = FailedSendRequest(
            cascadeId = cascadeId,
            stepIndex = 0,
            message = "",
            attachments = listOf(photo),
            clientMessageId = "msg-photo-only",
            deliveryStateCode = SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION.wireValue,
            baselineMaxStepIndex = -1,
        )
        val hostSteps = listOf(
            CascadeStep(
                cascadeId = cascadeId,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "",
                attachedMedia = listOf(
                    dev.antigravity.shared.model.StepMediaAttachment(
                        id = "srv-1",
                        label = "uploaded_media_123.jpg",
                        mimeType = "image/jpeg",
                    )
                ),
            ),
            work(1),
        )

        assertTrue(store.isFailedSendResolvedByServerSteps(failed, hostSteps))
    }
}
