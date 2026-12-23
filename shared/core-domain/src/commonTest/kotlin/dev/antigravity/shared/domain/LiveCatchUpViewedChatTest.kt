package dev.antigravity.shared.domain

import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The live stream of a chat reads that chat's steps by itself: its watchdog does when the stream goes
 * quiet, and a host without the stream method is polled. The stream can outlive the visit to its
 * chat, because the next chat takes it over only once its own first steps are loaded. Those reads
 * must not put the old chat back as the viewed one.
 */
class LiveCatchUpViewedChatTest {

    private companion object {
        const val CHAT_A = "cascade-catch-up-chat-a"
        const val CHAT_B = "cascade-catch-up-chat-b"
        const val CATCH_UP_MS = 20L

        val SUMMARIES = listOf(CHAT_A, CHAT_B).joinToString(",") { id ->
            """"$id":{"summary":"$id","stepCount":2,"status":"CASCADE_RUN_STATUS_RUNNING","lastModifiedTime":"2026-12-01T15:24:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/demo"}]}"""
        }
    }

    /** Once [holding], reports every step read when it reaches the host and answers it on [HeldRead.release]. */
    private class StepReads {
        class HeldRead {
            private val released = CompletableDeferred<Unit>()

            fun release() {
                released.complete(Unit)
            }

            suspend fun awaitRelease() = released.await()
        }

        val holding = MutableStateFlow(false)
        private val arrived = mapOf(
            CHAT_A to Channel<HeldRead>(Channel.UNLIMITED),
            CHAT_B to Channel<HeldRead>(Channel.UNLIMITED),
        )

        suspend fun next(cascadeId: String): HeldRead = arrived.getValue(cascadeId).receive()

        suspend fun onRead(cascadeId: String) {
            if (!holding.value) return
            val read = HeldRead()
            arrived.getValue(cascadeId).send(read)
            read.awaitRelease()
        }
    }

    private class Fixture(
        val coordinator: AntigravityCoreCoordinator,
        val scope: CoroutineScope,
        val reads: StepReads,
    ) {
        val viewedChat: String get() = coordinator.chatState.value.activeCascadeId
    }

    private fun engine(
        reads: StepReads,
        hostHasLiveStream: Boolean,
        binaryReadStatus: HttpStatusCode,
    ) = MockEngine { request ->
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val path = request.url.encodedPath
        when {
            path.endsWith("/StreamAgentStateUpdates") ->
                if (hostHasLiveStream) awaitCancellation() else respond("", HttpStatusCode.NotImplemented)
            path.endsWith("/GetCascadeTrajectorySteps") -> {
                val body = request.body.toByteArray().decodeToString()
                reads.onRead(if (CHAT_B in body) CHAT_B else CHAT_A)
                if (request.body.contentType?.toString().orEmpty().contains("proto")) {
                    respond("", binaryReadStatus)
                } else {
                    respond(
                        """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"Question"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_IN_PROGRESS","plannerResponse":{"thinking":"Working"}}]}""",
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
    private fun catchUpTest(
        kmpOwnsForegroundLoop: Boolean,
        hostHasLiveStream: Boolean = true,
        binaryReadStatus: HttpStatusCode = HttpStatusCode.UnsupportedMediaType,
        block: suspend Fixture.() -> Unit,
    ) = runTest {
        withContext(Dispatchers.Default) {
            val reads = StepReads()
            val engine = engine(reads, hostHasLiveStream, binaryReadStatus)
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
            coordinator.liveStreamActiveStallPollMsOverride = CATCH_UP_MS
            coordinator.liveStreamIdleCatchUpPollMsOverride = CATCH_UP_MS
            coordinator.liveStreamInitialFrameTimeoutMsOverride = 600_000L
            try {
                coordinator.connectDirectLan(
                    endpointUrlString = "https://127.0.0.1:42100",
                    csrfToken = "csrf-catch-up",
                    hostName = "demo-mac",
                    startSummaryStream = false,
                )
                coordinator.syncSteps(CHAT_A, knownStepCount = 2)
                Fixture(coordinator, this, reads).block()
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun androidWatchdogReadsOfThePreviousChatLeaveTheOpenedChatViewed() = catchUpTest(kmpOwnsForegroundLoop = true) {
        reads.holding.value = true
        coordinator.startLiveChatStream(CHAT_A)
        val readBeforeSwitch = reads.next(CHAT_A)

        coordinator.chatStore.setActiveCascade(CHAT_B)
        readBeforeSwitch.release()
        reads.next(CHAT_A).release()
        reads.next(CHAT_A)

        assertEquals(CHAT_B, viewedChat)
    }

    @Test
    fun iosWatchdogReadsOfThePreviousChatLeaveTheChatThatIsStillLoadingViewed() =
        catchUpTest(kmpOwnsForegroundLoop = false) {
            reads.holding.value = true
            coordinator.startLiveChatStream(CHAT_A)
            val readBeforeSwitch = reads.next(CHAT_A)

            // The Swift store starts the stream of an uncached chat only after its first steps arrive.
            val opening = scope.async { coordinator.refreshLatestSteps(CHAT_B, knownStepCount = 2) }
            val firstReadOfB = reads.next(CHAT_B)
            readBeforeSwitch.release()
            reads.next(CHAT_A).release()
            reads.next(CHAT_A)

            assertEquals(CHAT_B, viewedChat)
            reads.holding.value = false
            firstReadOfB.release()
            opening.await()
        }

    @Test
    fun pollingThePreviousChatOnAHostWithoutLiveStreamLeavesTheOpenedChatViewed() =
        catchUpTest(kmpOwnsForegroundLoop = true, hostHasLiveStream = false) {
            reads.holding.value = true
            coordinator.startLiveChatStream(CHAT_A)
            val readBeforeSwitch = reads.next(CHAT_A)

            coordinator.chatStore.setActiveCascade(CHAT_B)
            readBeforeSwitch.release()
            reads.next(CHAT_A)

            assertEquals(CHAT_B, viewedChat)
        }

    /**
     * The catch-up of a chat on an offline host returns its cached steps without a full read. Here a
     * failed binary read is not remembered, so each round still starts with one, which marks the end
     * of the round before.
     */
    @Test
    fun watchdogReadsOfThePreviousChatOnAnOfflineHostKeepTheOpenedChatsError() =
        catchUpTest(kmpOwnsForegroundLoop = true, binaryReadStatus = HttpStatusCode.InternalServerError) {
            reads.holding.value = true
            coordinator.startLiveChatStream(CHAT_A)
            val readBeforeSwitch = reads.next(CHAT_A)

            coordinator.chatStore.setActiveCascade(CHAT_B)
            coordinator.chatStore.setStepLoadError("Could not load this chat.")
            coordinator.connectionStore.markInstanceOffline()
            readBeforeSwitch.release()
            reads.next(CHAT_A).release()
            reads.next(CHAT_A)

            assertEquals("Could not load this chat.", coordinator.chatState.value.stepLoadErrorText)
        }
}
