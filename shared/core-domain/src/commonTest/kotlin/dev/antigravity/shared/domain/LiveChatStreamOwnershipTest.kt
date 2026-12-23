package dev.antigravity.shared.domain

import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The app decides which chat streams. Work that finishes late must not move the stream to another chat. */
class LiveChatStreamOwnershipTest {

    /** Holds one RPC open until the test releases it, so "finishes late" does not depend on timing. */
    private class HeldCall {
        val reached = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
    }

    private class Fixture(heartbeatLoop: Boolean) {
        val heldStepRead = MutableStateFlow<HeldCall?>(null)
        val heldSend = MutableStateFlow<HeldCall?>(null)
        val sendStatus = MutableStateFlow(HttpStatusCode.OK)

        private suspend fun hold(slot: MutableStateFlow<HeldCall?>) {
            val held = slot.value ?: return
            held.reached.complete(Unit)
            held.release.await()
        }

        private val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val body = when {
                path.endsWith("/GetWorkspaceInfos") -> """{"workspaceInfos":[{"workspace":"file:///Users/dev/demo"}]}"""
                path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{$SUMMARY_A,$SUMMARY_B}}"""
                path.endsWith("/StreamAgentStateUpdates") -> awaitCancellation()
                path.endsWith("/SendUserCascadeMessage") -> {
                    hold(heldSend)
                    if (sendStatus.value != HttpStatusCode.OK) return@MockEngine respond("Bad Gateway", sendStatus.value)
                    "{}"
                }
                path.endsWith("/GetCascadeTrajectorySteps") -> {
                    if (request.body.contentType?.toString().orEmpty().contains("proto")) {
                        return@MockEngine respond("", HttpStatusCode.UnsupportedMediaType)
                    }
                    hold(heldStepRead)
                    STEPS
                }
                else -> "{}"
            }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }

        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = heartbeatLoop,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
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

        val streaming: String? get() = coordinator.activeLiveChatStreamCascadeId

        suspend fun openChatA() {
            coordinator.connectDirectLan(
                endpointUrlString = "https://127.0.0.1:42100",
                csrfToken = "demo-token",
                hostName = "demo-mac",
                startSummaryStream = false,
            )
            coordinator.syncSteps(CHAT_A, knownStepCount = 2)
            coordinator.startLiveChatStream(CHAT_A)
        }

        /** Runs [whileReading] after the resume picked its chat and before its step read returns. */
        suspend fun CoroutineScope.resume(whileReading: suspend () -> Unit) {
            val held = HeldCall()
            heldStepRead.value = held
            val resume = async { coordinator.onForeground() }
            held.reached.await()
            heldStepRead.value = null
            whileReading()
            held.release.complete(Unit)
            resume.await()
        }
    }

    private fun fixtureTest(heartbeatLoop: Boolean, block: suspend Fixture.(CoroutineScope) -> Unit) = runTest {
        withContext(Dispatchers.Default) {
            val fixture = Fixture(heartbeatLoop)
            try {
                fixture.openChatA()
                fixture.block(this)
            } finally {
                fixture.coordinator.close()
            }
        }
    }

    @Test
    fun androidChatSwitchDuringResumeKeepsTheNewChatStreaming() = fixtureTest(heartbeatLoop = true) { scope ->
        coordinator.onBackground()
        scope.resume {
            coordinator.chatStore.setActiveCascade(CHAT_B)
            coordinator.stopLiveChatStream()
            coordinator.startLiveChatStream(CHAT_B)
        }
        assertEquals(CHAT_B, streaming)
    }

    @Test
    fun androidLeavingTheChatDuringResumeKeepsTheStreamClosed() = fixtureTest(heartbeatLoop = true) { scope ->
        coordinator.onBackground()
        scope.resume { coordinator.stopLiveChatStream() }
        assertNull(streaming)
    }

    @Test
    fun iosChatOpenedFromCacheKeepsStreamingWhenItStartsDuringResume() = fixtureTest(heartbeatLoop = false) { scope ->
        // The Swift store opens a cached chat with startLiveChatStream alone, so KMP still has chat A as active.
        coordinator.startLiveChatStream(CHAT_B)
        coordinator.stopLiveChatStream()
        coordinator.onBackground()
        scope.resume { coordinator.startLiveChatStream(CHAT_B) }
        assertEquals(CHAT_B, streaming)
    }

    @Test
    fun iosChatOpenedFromCacheKeepsStreamingWhenItStartsBeforeResume() = fixtureTest(heartbeatLoop = false) { scope ->
        coordinator.stopLiveChatStream()
        coordinator.onBackground()
        coordinator.startLiveChatStream(CHAT_B)
        scope.resume {}
        assertEquals(CHAT_B, streaming)
    }

    @Test
    fun androidResumeStillRestartsTheOpenChat() = fixtureTest(heartbeatLoop = true) { scope ->
        coordinator.onBackground()
        assertNull(streaming)
        scope.resume {}
        assertEquals(CHAT_A, streaming)
    }

    @Test
    fun secondBackgroundDuringResumeStillRestartsTheOpenChat() = fixtureTest(heartbeatLoop = true) { scope ->
        coordinator.onBackground()
        scope.resume {
            coordinator.onBackground()
            // Joins the resume that is still running, so that one has to bring the stream back. The pause only lets
            // it join; the result is the same if it starts its own resume instead.
            scope.async { coordinator.onForeground() }
            delay(100)
        }
        assertEquals(CHAT_A, streaming)
    }

    /** Sends in chat A, switches to chat B while the send is open, and lets the send finish. */
    private suspend fun Fixture.switchChatDuringSend(scope: CoroutineScope, keepOpenMs: Long, switchToB: suspend () -> Unit) {
        val held = HeldCall()
        heldSend.value = held
        val send = scope.async {
            coordinator.sendMessage(cascadeId = CHAT_A, message = "Run the tests", workspaceUri = "file:///Users/dev/demo")
        }
        held.reached.await()
        switchToB()
        delay(keepOpenMs)
        assertEquals(CHAT_B, streaming, "while the send is open")
        held.release.complete(Unit)
        send.await()
        assertEquals(CHAT_B, streaming, "after the send finished")
    }

    @Test
    fun androidChatSwitchDuringSlowSendKeepsTheNewChatStreaming() = fixtureTest(heartbeatLoop = true) { scope ->
        // A send that is still open after 1.2 s attaches the stream early.
        switchChatDuringSend(scope, keepOpenMs = 1_600L) {
            coordinator.chatStore.setActiveCascade(CHAT_B)
            coordinator.stopLiveChatStream()
            coordinator.startLiveChatStream(CHAT_B)
        }
    }

    @Test
    fun iosSwitchToCachedChatDuringSendKeepsTheNewChatStreaming() = fixtureTest(heartbeatLoop = false) { scope ->
        switchChatDuringSend(scope, keepOpenMs = 0L) { coordinator.startLiveChatStream(CHAT_B) }
    }

    @Test
    fun iosQueuedMessageSentLaterKeepsTheViewedChatStreaming() = fixtureTest(heartbeatLoop = false) {
        sendStatus.value = HttpStatusCode.BadGateway
        val queued = coordinator.sendMessage(cascadeId = CHAT_A, message = "Run the tests", workspaceUri = "file:///Users/dev/demo")
        assertTrue(queued.queuedInOutbox)
        coordinator.startLiveChatStream(CHAT_B)
        sendStatus.value = HttpStatusCode.OK
        coordinator.replayPendingOutbox()
        assertEquals(0, coordinator.chatState.value.pendingOutboxCount)
        assertEquals(CHAT_B, streaming)
    }

    @Test
    fun sendStillAttachesTheStreamToItsOwnChat() = fixtureTest(heartbeatLoop = true) {
        coordinator.stopLiveChatStream()
        coordinator.sendMessage(cascadeId = CHAT_A, message = "Run the tests", workspaceUri = "file:///Users/dev/demo")
        assertEquals(CHAT_A, streaming)
    }

    private companion object {
        const val CHAT_A = "chat-a"
        const val CHAT_B = "chat-b"
        const val SUMMARY_A =
            """"chat-a":{"summary":"Chat A","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","lastModifiedTime":"2026-12-01T15:24:00Z"}"""
        const val SUMMARY_B =
            """"chat-b":{"summary":"Chat B","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","lastModifiedTime":"2026-12-01T15:24:00Z"}"""
        const val STEPS =
            """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"Turn 1"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Turn 1 reply"}}]}"""
    }
}
