package dev.antigravity.shared.domain

import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ConnectEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * There is one live stream. After a foreground resume or a reconnect, the resync reads the latest
 * steps of the chat it picked and then restarts the stream. The user can open another chat during
 * that read, and the stream must then stay on the chat they opened.
 */
class RecoveryResyncViewedChatTest {

    private companion object {
        const val CHAT_A = "cascade-recovery-chat-a"
        const val CHAT_B = "cascade-recovery-chat-b"

        /** Long enough that no stall check reads steps while a test runs. */
        const val NEVER_MS = 600_000L

        val SUMMARIES = listOf(CHAT_A, CHAT_B).joinToString(",") { id ->
            """"$id":{"summary":"$id","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","lastModifiedTime":"2026-12-01T15:24:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/demo"}]}"""
        }
    }

    /** Holds every step read from the moment it is installed until [release]. */
    private class StepReadGate {
        val firstHeldChat = CompletableDeferred<String>()
        private val released = CompletableDeferred<Unit>()

        suspend fun hold(cascadeId: String) {
            firstHeldChat.complete(cascadeId)
            released.await()
        }

        fun release() {
            released.complete(Unit)
        }
    }

    private class Fixture(
        val coordinator: AntigravityCoreCoordinator,
        private val scope: CoroutineScope,
        private val gate: MutableStateFlow<StepReadGate?>,
    ) {
        /**
         * Runs [recovery], waits until its step read is on the wire, runs [whileReading], then lets
         * the read finish and waits for [recovery] to end. Returns the chat whose steps were read.
         */
        suspend fun recoverWhile(recovery: suspend () -> Unit, whileReading: () -> Unit): String {
            val held = StepReadGate()
            gate.value = held
            val running = scope.async { recovery() }
            val readChat = held.firstHeldChat.await()
            whileReading()
            held.release()
            running.await()
            return readChat
        }
    }

    private fun engine(gate: MutableStateFlow<StepReadGate?>) = MockEngine { request ->
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val path = request.url.encodedPath
        when {
            // Both streams stay open: a dropped one would start step reads of its own.
            path.endsWith("/StreamAgentStateUpdates") -> awaitCancellation()
            path.endsWith("/JetboxSubscribeToSummaries") -> {
                val stream = ByteChannel(autoFlush = true)
                stream.writeFully(ConnectEnvelope.encode("""{"updates":{$SUMMARIES}}""".encodeToByteArray()))
                respond(stream, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/connect+json"))
            }
            path.endsWith("/GetCascadeTrajectorySteps") -> {
                val body = request.body.toByteArray().decodeToString()
                gate.value?.hold(if (CHAT_B in body) CHAT_B else CHAT_A)
                if (request.body.contentType?.toString().orEmpty().contains("proto")) {
                    respond("", HttpStatusCode.UnsupportedMediaType)
                } else {
                    respond(
                        """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"Question"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Answer"}}]}""",
                        HttpStatusCode.OK,
                        json,
                    )
                }
            }
            path.endsWith("/GetWorkspaceInfos") ->
                respond("""{"workspaceInfos":[{"workspace":"file:///Users/dev/demo"}]}""", HttpStatusCode.OK, json)
            path.endsWith("/GetAllCascadeTrajectories") ->
                respond("""{"trajectorySummaries":{$SUMMARIES}}""", HttpStatusCode.OK, json)
            else -> respond("{}", HttpStatusCode.OK, json)
        }
    }

    /** [kmpOwnsForegroundLoop] is `true` on Android and `false` on iOS, where the Swift store owns it. */
    private fun recoveryTest(kmpOwnsForegroundLoop: Boolean, block: suspend Fixture.() -> Unit) = runTest {
        withContext(Dispatchers.Default) {
            val gate = MutableStateFlow<StepReadGate?>(null)
            val engine = engine(gate)
            val coordinator = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = kmpOwnsForegroundLoop,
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
            coordinator.liveStreamActiveStallPollMsOverride = NEVER_MS
            coordinator.liveStreamIdleCatchUpPollMsOverride = NEVER_MS
            coordinator.liveStreamInitialFrameTimeoutMsOverride = NEVER_MS
            try {
                coordinator.connectDirectLan(
                    endpointUrlString = "https://127.0.0.1:42100",
                    csrfToken = "csrf-recovery-resync",
                    hostName = "demo-mac",
                    startSummaryStream = false,
                )
                Fixture(coordinator, this, gate).block()
            } finally {
                gate.value?.release()
                coordinator.close()
            }
        }
    }

    private fun Fixture.assertViewedAndStreamed(cascadeId: String) {
        assertEquals(cascadeId, coordinator.chatState.value.activeCascadeId, "viewed chat")
        assertEquals(cascadeId, coordinator.activeLiveChatStreamCascadeId, "streamed chat")
    }

    @Test
    fun androidResumeKeepsTheStreamOnTheChatOpenedDuringTheStepRead() = recoveryTest(kmpOwnsForegroundLoop = true) {
        coordinator.syncSteps(CHAT_A, knownStepCount = 2)
        coordinator.startLiveChatStream(CHAT_A)
        coordinator.onBackground()

        val readChat = recoverWhile(recovery = { coordinator.onForeground() }) {
            coordinator.chatStore.setActiveCascade(CHAT_B)
            coordinator.startLiveChatStream(CHAT_B)
        }

        assertEquals(CHAT_A, readChat)
        assertViewedAndStreamed(CHAT_B)
    }

    @Test
    fun androidResumeStartsNoStreamForAChatTheUserLeftBeforeTheNextOneStreams() =
        recoveryTest(kmpOwnsForegroundLoop = true) {
            coordinator.syncSteps(CHAT_A, knownStepCount = 2)
            coordinator.startLiveChatStream(CHAT_A)
            coordinator.onBackground()

            // The app starts the stream of a chat only once its first steps are loaded.
            recoverWhile(recovery = { coordinator.onForeground() }) {
                coordinator.chatStore.setActiveCascade(CHAT_B)
            }

            assertEquals(CHAT_B, coordinator.chatState.value.activeCascadeId)
            assertNull(coordinator.activeLiveChatStreamCascadeId)
        }

    @Test
    fun androidReconnectKeepsTheStreamOnTheChatOpenedDuringTheStepRead() = recoveryTest(kmpOwnsForegroundLoop = true) {
        coordinator.syncSteps(CHAT_A, knownStepCount = 2)
        coordinator.startLiveChatStream(CHAT_A)

        val readChat = recoverWhile(recovery = { coordinator.reconnectNow() }) {
            coordinator.chatStore.setActiveCascade(CHAT_B)
            coordinator.startLiveChatStream(CHAT_B)
        }

        assertEquals(CHAT_A, readChat)
        assertViewedAndStreamed(CHAT_B)
    }

    @Test
    fun reconnectStillRestartsTheStreamOfTheChatTheUserStaysOn() = recoveryTest(kmpOwnsForegroundLoop = true) {
        coordinator.syncSteps(CHAT_A, knownStepCount = 2)

        recoverWhile(recovery = { coordinator.reconnectNow() }) {}

        assertViewedAndStreamed(CHAT_A)
    }

    @Test
    fun aRetriedConnectionRunsToItsEndAfterTheSheetThatWaitedForItIsGone() = recoveryTest(kmpOwnsForegroundLoop = true) {
        coordinator.syncSteps(CHAT_A, knownStepCount = 2)
        val sheet = CoroutineScope(Dispatchers.Default)

        recoverWhile(recovery = { sheet.launch { coordinator.retryConnection() }.join() }) { sheet.cancel() }

        // The stream is the last thing a reconnect starts.
        withTimeout(10_000) { while (coordinator.activeLiveChatStreamCascadeId == null) delay(5) }
        assertViewedAndStreamed(CHAT_A)
    }

    @Test
    fun iosResumeResyncsTheChatOpenedFromCacheNotTheLastOneSynced() = recoveryTest(kmpOwnsForegroundLoop = false) {
        coordinator.syncSteps(CHAT_A, knownStepCount = 2)
        // Swift opens a cached idle chat with a stream start alone, without a KMP step sync.
        coordinator.startLiveChatStream(CHAT_B)
        coordinator.stopLiveChatStream()
        coordinator.onBackground()

        val readChat = recoverWhile(recovery = { coordinator.onForeground() }) {
            coordinator.startLiveChatStream(CHAT_B)
        }

        assertEquals(CHAT_B, readChat)
        assertViewedAndStreamed(CHAT_B)
    }

    @Test
    fun iosResumeKeepsTheStreamOnTheCachedChatOpenedDuringTheStepRead() = recoveryTest(kmpOwnsForegroundLoop = false) {
        coordinator.syncSteps(CHAT_A, knownStepCount = 2)
        coordinator.startLiveChatStream(CHAT_A)
        coordinator.stopLiveChatStream()
        coordinator.onBackground()

        val readChat = recoverWhile(recovery = { coordinator.onForeground() }) {
            coordinator.startLiveChatStream(CHAT_B)
        }

        assertEquals(CHAT_A, readChat)
        assertViewedAndStreamed(CHAT_B)
    }

    @Test
    fun iosResumeResyncsTheChatOpenedWithoutASyncOrAStream() = recoveryTest(kmpOwnsForegroundLoop = false) {
        coordinator.syncSteps(CHAT_A, knownStepCount = 2)
        coordinator.startLiveChatStream(CHAT_A)
        // Swift shows a large idle chat from its cache and leaves its stream off, so the stream of the
        // previous chat is still running when the app goes to the background.
        coordinator.markChatOpened(CHAT_B)
        coordinator.onBackground()

        val readChat = recoverWhile(recovery = { coordinator.onForeground() }) {}

        assertEquals(CHAT_B, readChat)
        assertViewedAndStreamed(CHAT_B)
    }

    @Test
    fun iosResumeStartsNoStreamForAChatTheUserLeftForACachedOne() = recoveryTest(kmpOwnsForegroundLoop = false) {
        coordinator.syncSteps(CHAT_A, knownStepCount = 2)
        coordinator.startLiveChatStream(CHAT_A)
        coordinator.onBackground()

        val readChat = recoverWhile(recovery = { coordinator.onForeground() }) {
            coordinator.markChatOpened(CHAT_B)
        }

        assertEquals(CHAT_A, readChat)
        assertEquals(CHAT_B, coordinator.chatState.value.activeCascadeId)
        assertNull(coordinator.activeLiveChatStreamCascadeId)
    }

    @Test
    fun openingAChatWithoutAServerIdKeepsTheViewedChat() = recoveryTest(kmpOwnsForegroundLoop = false) {
        coordinator.markChatOpened(CHAT_A)

        coordinator.markChatOpened("")
        coordinator.markChatOpened("cascade-new-local-draft")

        assertEquals(CHAT_A, coordinator.chatState.value.activeCascadeId)
        assertNull(coordinator.activeLiveChatStreamCascadeId)
    }
}
