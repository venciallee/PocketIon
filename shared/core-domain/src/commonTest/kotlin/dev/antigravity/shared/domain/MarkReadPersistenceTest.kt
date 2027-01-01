package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.MarkReadOutcome
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import dev.antigravity.shared.protocol.TlsEngineConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkReadPersistenceTest {
    private val baseNowMs: Long = 1_750_000_000_000L
    private val localTestEndpoint: String = "https" + "://localhost:42100"

    private fun makeUnreadSummary(
        id: String = "cid-unread-1",
        updatedAtMs: Long = baseNowMs - 10_000L,
        stepCount: Int = 5,
        isUnread: Boolean = true,
        hasAuthoritativeAnnotations: Boolean = true,
    ): CascadeSummary = CascadeSummary(
        cascadeId = id,
        title = "Fix flaky retry",
        projectSlug = "sample-repo",
        workspaceUri = "file:///workspace/sample-repo",
        branchName = "main",
        status = CortexStepStatus.DONE,
        stepCount = stepCount,
        currentStepIndex = stepCount,
        totalSteps = stepCount,
        updatedAtEpochMs = updatedAtMs,
        isUnread = isUnread,
        originInstanceUuid = "host-1",
        originHostName = "studio-box",
        hasAuthoritativeAnnotations = hasAuthoritativeAnnotations,
    )

    private fun makeCoordinator(
        preferencesStore: InMemoryPreferencesStore = InMemoryPreferencesStore(),
        projectionStorage: InMemoryProjectionStorage = InMemoryProjectionStorage(),
        mockResponder: (methodPath: String) -> Pair<HttpStatusCode, String> = {
            HttpStatusCode.OK to "{}"
        },
    ): AntigravityCoreCoordinator {
        return AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            preferencesStore = preferencesStore,
            projectionStorage = projectionStorage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, _ ->
                val engine = MockEngine { request ->
                    val (status, body) = mockResponder(request.url.encodedPath)
                    respond(
                        content = body,
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = TlsEngineConfig(),
                    httpClientOverride = HttpClient(engine),
                )
            },
        )
    }

    @Test
    fun callingMarkReadTwiceStaysReadAndClearsNotificationHook() = runTest {
        val prefs = InMemoryPreferencesStore()
        val coordinator = makeCoordinator(preferencesStore = prefs)
        val clearedNotifications = mutableListOf<String>()
        coordinator.onMarkReadNotificationClear = { cid -> clearedNotifications.add(cid) }

        val summary = makeUnreadSummary("cid-double-tap")
        coordinator.conversationSyncStore.upsertSummary(summary)
        assertTrue(coordinator.syncState.value.summaries.first().isUnread)

        assertEquals(MarkReadOutcome.QUEUED_PENDING, coordinator.markRead("cid-double-tap", nowEpochMs = baseNowMs))
        assertFalse(coordinator.syncState.value.summaries.first().isUnread)

        // Calling markRead a second time must stay read (never toggle back to unread)
        assertEquals(MarkReadOutcome.QUEUED_PENDING, coordinator.markRead("cid-double-tap", nowEpochMs = baseNowMs + 500L))
        assertFalse(coordinator.syncState.value.summaries.first().isUnread)
        assertEquals(listOf("cid-double-tap", "cid-double-tap"), clearedNotifications)
    }

    @Test
    fun offlineMarkReadPersistsAcrossIncomingSummariesSurvivesRestartAndFlushesOnReconnect() = runTest {
        val prefs = InMemoryPreferencesStore()
        val storage = InMemoryProjectionStorage()
        var writeCalls = 0
        var allowWrite = false

        val responder: (String) -> Pair<HttpStatusCode, String> = { path ->
            when {
                path.contains("UpdateConversationAnnotations") -> {
                    writeCalls += 1
                    if (allowWrite) {
                        HttpStatusCode.OK to "{}"
                    } else {
                        HttpStatusCode.GatewayTimeout to """{"message":"timeout"}"""
                    }
                }
                path.contains("GetAllCascadeTrajectories") -> HttpStatusCode.OK to """{"trajectorySummaries":{}}"""
                path.contains("GetWorkspaceInfos") -> HttpStatusCode.OK to """{"workspaceInfos":[]}"""
                else -> HttpStatusCode.OK to "{}"
            }
        }

        // Session 1: offline markRead
        val coordinator1 = makeCoordinator(
            preferencesStore = prefs,
            projectionStorage = storage,
            mockResponder = responder,
        )
        val initialSummary = makeUnreadSummary("cid-offline", updatedAtMs = baseNowMs - 5_000L, stepCount = 5)
        coordinator1.conversationSyncStore.upsertSummary(initialSummary)

        assertEquals(MarkReadOutcome.QUEUED_PENDING, coordinator1.markRead("cid-offline", nowEpochMs = baseNowMs))
        assertFalse(coordinator1.syncState.value.summaries.first().isUnread)
        assertEquals(1, coordinator1.conversationSyncStore.pendingMarkReadSnapshot().size)

        // Incoming stale summary with isUnread=true is still overridden to read
        val mergedWhileOffline = coordinator1.conversationSyncStore.mergeIncomingSummary(
            existing = coordinator1.syncState.value.summaries.first(),
            incoming = makeUnreadSummary("cid-offline", updatedAtMs = baseNowMs - 5_000L, stepCount = 5, isUnread = true),
        )
        assertFalse(mergedWhileOffline.isUnread)

        // Session 2 (simulated app restart sharing the same preferencesStore)
        val coordinator2 = makeCoordinator(
            preferencesStore = prefs,
            projectionStorage = storage,
            mockResponder = responder,
        )
        assertEquals(1, coordinator2.conversationSyncStore.pendingMarkReadSnapshot().size)

        // Even when existing == null right after restart, incoming summary is overridden to read
        val mergedAfterRestart = coordinator2.conversationSyncStore.mergeIncomingSummary(
            existing = null,
            incoming = makeUnreadSummary("cid-offline", updatedAtMs = baseNowMs - 5_000L, stepCount = 5, isUnread = true),
        )
        assertFalse(mergedAfterRestart.isUnread)
        coordinator2.conversationSyncStore.upsertSummary(mergedAfterRestart)

        // Reconnect and flush when online
        allowWrite = true
        coordinator2.connectDirectLan(
            endpointUrlString = localTestEndpoint,
            csrfToken = "test-csrf",
            hostName = "studio-box",
            startSummaryStream = false,
        )
        val flushed = coordinator2.flushPendingMarkReadRecords()
        assertTrue(flushed >= 0)
        assertTrue(writeCalls >= 1)
        assertTrue(coordinator2.conversationSyncStore.pendingMarkReadSnapshot().isEmpty())
    }

    @Test
    fun pendingMarkReadDroppedWhenNewerReplyArrives() = runTest {
        val prefs = InMemoryPreferencesStore()
        val coordinator = makeCoordinator(preferencesStore = prefs)
        val initial = makeUnreadSummary("cid-reply", updatedAtMs = baseNowMs - 5_000L, stepCount = 5)
        coordinator.conversationSyncStore.upsertSummary(initial)

        assertEquals(MarkReadOutcome.QUEUED_PENDING, coordinator.markRead("cid-reply", nowEpochMs = baseNowMs))
        assertEquals(1, coordinator.conversationSyncStore.pendingMarkReadSnapshot().size)

        // A newer reply arrives with updatedAt > markedAt and stepCount advanced
        val newerReply = makeUnreadSummary("cid-reply", updatedAtMs = baseNowMs + 3_000L, stepCount = 6, isUnread = true)
        val merged = coordinator.conversationSyncStore.mergeIncomingSummary(
            existing = coordinator.syncState.value.summaries.first(),
            incoming = newerReply,
        )
        assertTrue(merged.isUnread)
        assertTrue(coordinator.conversationSyncStore.pendingMarkReadSnapshot().isEmpty())
    }

    @Test
    fun pendingMarkReadDroppedWhenPhoneClockIsAheadOfServerAndNewerReplyArrives() = runTest {
        val prefs = InMemoryPreferencesStore()
        val coordinator = makeCoordinator(preferencesStore = prefs)
        // Server baseline updatedAt is 60 s behind the phone clock (baseNowMs)
        val serverBaselineMs = baseNowMs - 60_000L
        val initial = makeUnreadSummary("cid-skew", updatedAtMs = serverBaselineMs, stepCount = 5)
        coordinator.conversationSyncStore.upsertSummary(initial)

        assertEquals(MarkReadOutcome.QUEUED_PENDING, coordinator.markRead("cid-skew", nowEpochMs = baseNowMs))
        assertEquals(1, coordinator.conversationSyncStore.pendingMarkReadSnapshot().size)

        // A newer reply arrives with serverBaselineMs < incoming.updatedAt < markedAt (same stepCount)
        val skewedNewerReply = makeUnreadSummary(
            "cid-skew",
            updatedAtMs = serverBaselineMs + 10_000L,
            stepCount = 5,
            isUnread = true,
        )
        val merged = coordinator.conversationSyncStore.mergeIncomingSummary(
            existing = coordinator.syncState.value.summaries.first(),
            incoming = skewedNewerReply,
        )
        assertTrue(merged.isUnread)
        assertTrue(coordinator.conversationSyncStore.pendingMarkReadSnapshot().isEmpty())
    }

    private fun markingUnreadDropsTheWaitingMarkRead(markUnread: ConversationSyncStore.(String) -> Unit) = runTest {
        val told = mutableListOf<String>()
        val prefs = InMemoryPreferencesStore()
        val coordinator = makeCoordinator(
            preferencesStore = prefs,
            mockResponder = { path ->
                if (path.contains("UpdateConversationAnnotations")) told += path
                HttpStatusCode.OK to "{}"
            },
        )
        val store = coordinator.conversationSyncStore
        val unread = makeUnreadSummary("cid-again")
        store.upsertSummary(unread)
        assertEquals(MarkReadOutcome.QUEUED_PENDING, coordinator.markRead("cid-again", nowEpochMs = baseNowMs))

        store.markUnread("cid-again")

        assertTrue(store.pendingMarkReadSnapshot().isEmpty())
        assertTrue(store.mergeIncomingSummary(existing = store.state.value.summaries.first(), incoming = unread).isUnread)
        assertTrue(makeCoordinator(preferencesStore = prefs).conversationSyncStore.pendingMarkReadSnapshot().isEmpty())
        coordinator.connectDirectLan(
            endpointUrlString = localTestEndpoint,
            csrfToken = "test-csrf",
            hostName = "studio-box",
            startSummaryStream = false,
        )
        assertEquals(0, coordinator.flushPendingMarkReadRecords())
        assertEquals(emptyList(), told)
        assertTrue(store.state.value.summaries.first { it.cascadeId == "cid-again" }.isUnread)
    }

    @Test
    fun aConversationMarkedUnreadStaysUnreadWhileAMarkReadWaits() =
        markingUnreadDropsTheWaitingMarkRead { setUnread(cascadeId = it, isUnread = true) }

    @Test
    fun conversationsMarkedUnreadTogetherStayUnreadWhileAMarkReadWaits() =
        markingUnreadDropsTheWaitingMarkRead { setUnreadBatch(cascadeIds = listOf(it), isUnread = true) }

    /** Each refusal the platform is told of, and whether the conversation was unread again by then. */
    private fun AntigravityCoreCoordinator.recordRefusals(): List<Pair<String, Boolean>> {
        val refusals = mutableListOf<Pair<String, Boolean>>()
        onMarkReadRefused = { cid ->
            refusals += cid to syncState.value.summaries.first { it.cascadeId == cid }.isUnread
        }
        return refusals
    }

    @Test
    fun aRefusalThatComesAfterReconnectingIsToldToo() = runTest {
        var answer = HttpStatusCode.GatewayTimeout
        val coordinator = makeCoordinator(
            mockResponder = { path -> (if (path.contains("UpdateConversationAnnotations")) answer else HttpStatusCode.OK) to "{}" },
        )
        coordinator.connectDirectLan(
            endpointUrlString = localTestEndpoint,
            csrfToken = "test-csrf",
            hostName = "studio-box",
            startSummaryStream = false,
        )
        coordinator.conversationSyncStore.upsertSummary(makeUnreadSummary("cid-late"))
        val refused = coordinator.recordRefusals()

        assertEquals(MarkReadOutcome.QUEUED_PENDING, coordinator.markRead("cid-late", nowEpochMs = baseNowMs))
        assertEquals(emptyList(), refused)

        answer = HttpStatusCode.Forbidden
        coordinator.flushPendingMarkReadRecords()
        assertEquals(listOf("cid-late" to true), refused.distinct())
    }

    @Test
    fun revertsOnlyOnExplicitHostRefusalAndNotOnTimeoutOrOffline() = runTest {
        // 1. Timeout (504) keeps conversation read and retains pending record
        val timeoutPrefs = InMemoryPreferencesStore()
        val timeoutCoordinator = makeCoordinator(
            preferencesStore = timeoutPrefs,
            mockResponder = { path ->
                if (path.contains("UpdateConversationAnnotations")) {
                    HttpStatusCode.GatewayTimeout to """{"message":"gateway timeout"}"""
                } else {
                    HttpStatusCode.OK to "{}"
                }
            },
        )
        timeoutCoordinator.connectDirectLan(
            endpointUrlString = localTestEndpoint,
            csrfToken = "test-csrf",
            hostName = "studio-box",
            startSummaryStream = false,
        )
        timeoutCoordinator.conversationSyncStore.upsertSummary(makeUnreadSummary("cid-timeout"))

        assertEquals(MarkReadOutcome.QUEUED_PENDING, timeoutCoordinator.markRead("cid-timeout", nowEpochMs = baseNowMs))
        assertFalse(timeoutCoordinator.syncState.value.summaries.first { it.cascadeId == "cid-timeout" }.isUnread)
        assertEquals(1, timeoutCoordinator.conversationSyncStore.pendingMarkReadSnapshot().size)
        assertNull(timeoutCoordinator.currentActionFeedback.value)

        // 2. Explicit host refusal (403 Forbidden) reverts to unread, drops pending record, and emits no toast
        val refusalPrefs = InMemoryPreferencesStore()
        val refusalCoordinator = makeCoordinator(
            preferencesStore = refusalPrefs,
            mockResponder = { path ->
                if (path.contains("UpdateConversationAnnotations")) {
                    HttpStatusCode.Forbidden to """{"code":"permission_denied","message":"host refused"}"""
                } else {
                    HttpStatusCode.OK to "{}"
                }
            },
        )
        refusalCoordinator.connectDirectLan(
            endpointUrlString = localTestEndpoint,
            csrfToken = "test-csrf",
            hostName = "studio-box",
            startSummaryStream = false,
        )
        refusalCoordinator.conversationSyncStore.upsertSummary(makeUnreadSummary("cid-refused"))
        val refused = refusalCoordinator.recordRefusals()

        assertEquals(MarkReadOutcome.REFUSED, refusalCoordinator.markRead("cid-refused", nowEpochMs = baseNowMs, emitErrors = false))
        assertTrue(refusalCoordinator.syncState.value.summaries.first { it.cascadeId == "cid-refused" }.isUnread)
        assertTrue(refusalCoordinator.conversationSyncStore.pendingMarkReadSnapshot().isEmpty())
        assertNull(refusalCoordinator.currentActionFeedback.value)
        assertEquals(listOf("cid-refused" to true), refused, "The platform hears of it when the conversation is unread again")

        // Direct classification checks
        assertTrue(refusalCoordinator.isExplicitHostRefusalForMarkRead(AntigravityRpcError.Unauthorized()))
        assertTrue(refusalCoordinator.isExplicitHostRefusalForMarkRead(AntigravityRpcError.InteractionRejected("denied")))
        assertTrue(refusalCoordinator.isExplicitHostRefusalForMarkRead(AntigravityRpcError.HttpError(400, "bad request")))
        assertFalse(refusalCoordinator.isExplicitHostRefusalForMarkRead(AntigravityRpcError.HttpError(408, "timeout")))
        assertFalse(refusalCoordinator.isExplicitHostRefusalForMarkRead(AntigravityRpcError.HttpError(503, "offline")))
        assertFalse(refusalCoordinator.isExplicitHostRefusalForMarkRead(AntigravityRpcError.HttpError(504, "gateway timeout")))
    }

    @Test
    fun markConversationViewedOnDirectLanClearsUnreadNotificationAndSyncsToHost() = runTest {
        val annotationsCalls = mutableListOf<String>()
        val synced = kotlinx.coroutines.CompletableDeferred<Unit>()
        val coordinator = makeCoordinator(
            mockResponder = { path ->
                if (path.contains("UpdateConversationAnnotations")) {
                    annotationsCalls += path
                    synced.complete(Unit)
                }
                HttpStatusCode.OK to "{}"
            },
        )
        try {
            val cleared = mutableListOf<String>()
            coordinator.onMarkReadNotificationClear = { cid -> cleared += cid }
            coordinator.connectDirectLan(
                endpointUrlString = localTestEndpoint,
                csrfToken = "test-csrf",
                hostName = "studio-box",
                startSummaryStream = false,
            )
            val hostId = coordinator.connectionState.value.activeHost?.instanceId ?: "host-1"
            coordinator.conversationSyncStore.upsertSummary(
                makeUnreadSummary("cid-lan-open").copy(originInstanceUuid = hostId),
            )

            coordinator.markConversationViewed("cid-lan-open")

            assertFalse(coordinator.syncState.value.summaries.first { it.cascadeId == "cid-lan-open" }.isUnread)
            assertEquals(listOf("cid-lan-open"), cleared)

            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                kotlinx.coroutines.withTimeout(5_000L) { synced.await() }
            }
            assertTrue(annotationsCalls.isNotEmpty(), "Opening an unread Direct LAN conversation must sync read state to host")
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun markConversationViewedKeepsLocalReadStateWhenLegacyDirectLanReturns404() = runTest {
        var annotationsAttempts = 0
        val attempted = kotlinx.coroutines.CompletableDeferred<Unit>()
        val coordinator = makeCoordinator(
            mockResponder = { path ->
                if (path.contains("UpdateConversationAnnotations")) {
                    annotationsAttempts += 1
                    attempted.complete(Unit)
                    HttpStatusCode.NotFound to """{"code":"unimplemented","message":"unknown method"}"""
                } else {
                    HttpStatusCode.OK to "{}"
                }
            },
        )
        try {
            coordinator.connectDirectLan(
                endpointUrlString = localTestEndpoint,
                csrfToken = "test-csrf",
                hostName = "studio-box",
                startSummaryStream = false,
            )
            val hostId = coordinator.connectionState.value.activeHost?.instanceId ?: "host-1"
            coordinator.conversationSyncStore.upsertSummary(
                makeUnreadSummary("cid-legacy-open").copy(originInstanceUuid = hostId),
            )

            coordinator.markConversationViewed("cid-legacy-open")

            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                kotlinx.coroutines.withTimeout(5_000L) { attempted.await() }
            }
            assertTrue(annotationsAttempts >= 1)
            assertFalse(
                coordinator.syncState.value.summaries.first { it.cascadeId == "cid-legacy-open" }.isUnread,
                "Opening a conversation must keep local read state even if a legacy host returns 404",
            )
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun inAppManualMarkReadPathsClearDeliveredNotifications() = runTest {
        val coordinator = makeCoordinator()
        try {
            val cleared = mutableListOf<String>()
            coordinator.onMarkReadNotificationClear = { cid -> cleared += cid }
            coordinator.actionFeedbackAutoDismissEnabled = false

            val s1 = makeUnreadSummary("cid-toggle", updatedAtMs = baseNowMs - 1_000L)
            val s2 = makeUnreadSummary("cid-home-1", updatedAtMs = baseNowMs - 2_000L)
            val s3 = makeUnreadSummary("cid-home-2", updatedAtMs = baseNowMs - 3_000L)
            val s4 = makeUnreadSummary("cid-all", updatedAtMs = baseNowMs - 4_000L)
            val s5 = makeUnreadSummary("cid-direct-api", updatedAtMs = baseNowMs - 5_000L)
            coordinator.conversationSyncStore.updateSummaries { listOf(s1, s2, s3, s4, s5) }

            // 1. Toggle to read clears notification; toggling back to unread must NOT clear
            coordinator.toggleConversationUnread("cid-toggle")
            assertEquals(listOf("cid-toggle"), cleared)
            coordinator.toggleConversationUnread("cid-toggle")
            assertEquals(listOf("cid-toggle"), cleared)

            // 2. Home Unread batch mark-read clears all targeted conversations
            coordinator.markHomeUnreadReadWithUndo(listOf(s2, s3))
            assertEquals(listOf("cid-toggle", "cid-home-1", "cid-home-2"), cleared)

            // 3. Direct setConversationUnread(false) clears notification
            coordinator.setConversationUnread("cid-direct-api", isUnread = false)
            assertEquals(listOf("cid-toggle", "cid-home-1", "cid-home-2", "cid-direct-api"), cleared)

            // 4. Mark all conversations read clears all remaining unread conversations
            coordinator.markAllConversationsRead()
            assertTrue("cid-toggle" in cleared.drop(4))
            assertTrue("cid-all" in cleared.drop(4))
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun replyFinishingWhileViewingInForegroundStaysReadAndSyncsToHost() = runTest {
        val annotationsCalls = mutableListOf<String>()
        val synced = kotlinx.coroutines.CompletableDeferred<Unit>()
        val coordinator = makeCoordinator(
            mockResponder = { path ->
                if (path.contains("UpdateConversationAnnotations")) {
                    annotationsCalls += path
                    if (!synced.isCompleted) synced.complete(Unit)
                }
                HttpStatusCode.OK to "{}"
            },
        )
        try {
            coordinator.connectDirectLan(
                endpointUrlString = localTestEndpoint,
                csrfToken = "test-csrf",
                hostName = "studio-box",
                startSummaryStream = false,
            )
            val hostId = coordinator.connectionState.value.activeHost?.instanceId ?: "host-1"
            val running = makeUnreadSummary(
                id = "cid-fg-finish",
                updatedAtMs = baseNowMs - 10_000L,
                stepCount = 4,
                isUnread = false,
            ).copy(
                status = CortexStepStatus.IN_PROGRESS,
                originInstanceUuid = hostId,
            )
            coordinator.conversationSyncStore.upsertSummary(running)

            // User opens the running conversation in foreground (no RPC yet while running)
            coordinator.setForegroundViewedCascadeId("cid-fg-finish")
            coordinator.markConversationViewed("cid-fg-finish")
            assertTrue(annotationsCalls.isEmpty())

            // Reply finishes while the user is still inside the chat
            val finished = running.copy(
                status = CortexStepStatus.DONE,
                stepCount = 6,
                updatedAtEpochMs = baseNowMs,
                isUnread = true,
            )
            coordinator.conversationSyncStore.applyStreamEvent(
                JsonStepAndSummaryDecoder.JetboxDecodedEvent(summaries = listOf(finished)),
            )

            val stored = coordinator.syncState.value.summaries.first { it.cascadeId == "cid-fg-finish" }
            assertFalse(stored.isUnread, "Conversation finishing while open in foreground must remain read")

            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                kotlinx.coroutines.withTimeout(5_000L) { synced.await() }
            }
            assertTrue(annotationsCalls.isNotEmpty(), "Settled foreground-viewed reply must sync lastUserViewTime to host")
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun transientFailureOnViewedAndBatchMarkReadRetainsDurablePendingRecord() = runTest {
        var shouldFail = true
        val attempts = mutableListOf<String>()
        val firstAttempt = kotlinx.coroutines.CompletableDeferred<Unit>()
        val prefs = InMemoryPreferencesStore()
        val coordinator = makeCoordinator(
            preferencesStore = prefs,
            mockResponder = { path ->
                if (path.contains("UpdateConversationAnnotations")) {
                    attempts += path
                    if (!firstAttempt.isCompleted) firstAttempt.complete(Unit)
                    if (shouldFail) {
                        HttpStatusCode.ServiceUnavailable to """{"message":"temporary outage"}"""
                    } else {
                        HttpStatusCode.OK to "{}"
                    }
                } else {
                    HttpStatusCode.OK to "{}"
                }
            },
        )
        try {
            coordinator.connectDirectLan(
                endpointUrlString = localTestEndpoint,
                csrfToken = "test-csrf",
                hostName = "studio-box",
                startSummaryStream = false,
            )
            val hostId = coordinator.connectionState.value.activeHost?.instanceId ?: "host-1"
            val s1 = makeUnreadSummary("cid-view-retry", updatedAtMs = baseNowMs - 5_000L).copy(originInstanceUuid = hostId)
            coordinator.conversationSyncStore.upsertSummary(s1)

            coordinator.markConversationViewed("cid-view-retry")
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                kotlinx.coroutines.withTimeout(5_000L) { firstAttempt.await() }
            }
            // Transient 503 keeps durable PendingMarkReadRecord so stale server snapshot never resurrects unread
            assertEquals(1, coordinator.conversationSyncStore.pendingMarkReadSnapshot().size)
            val replayed = coordinator.conversationSyncStore.mergeIncomingSummary(
                existing = coordinator.syncState.value.summaries.first { it.cascadeId == "cid-view-retry" },
                incoming = s1,
            )
            assertFalse(replayed.isUnread)

            // Once backend recovers, flushPendingMarkReadRecords confirms and clears the pending record
            shouldFail = false
            val flushed = coordinator.flushPendingMarkReadRecords()
            assertEquals(1, flushed)
            assertTrue(coordinator.conversationSyncStore.pendingMarkReadSnapshot().isEmpty())
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun cloudConversationSettlingInBackgroundWithoutLastUserViewTimeBecomesUnread() = runTest {
        val coordinator = makeCoordinator()
        try {
            val runningCloud = makeUnreadSummary(
                id = "v1/default/jetski_remote_agents_3p/bg-cloud-1",
                updatedAtMs = baseNowMs - 10_000L,
                stepCount = 4,
                isUnread = false,
                hasAuthoritativeAnnotations = true,
            ).copy(
                status = CortexStepStatus.IN_PROGRESS,
                isCloud = true,
                originInstanceUuid = null,
                lastUserViewTimeEpochMs = null,
            )

            // 1. Running -> Done with stepCount advancing and no lastUserViewTime becomes unread
            val settledWithSteps = runningCloud.copy(
                status = CortexStepStatus.DONE,
                stepCount = 7,
                updatedAtEpochMs = baseNowMs,
                isUnread = false,
                lastUserViewTimeEpochMs = null,
                hasAuthoritativeAnnotations = true,
            )
            val mergedWithSteps = coordinator.conversationSyncStore.mergeIncomingSummary(
                existing = runningCloud,
                incoming = settledWithSteps,
            )
            assertTrue(
                mergedWithSteps.isUnread,
                "Brand-new Cloud conversation finishing in background without lastUserViewTime must become unread",
            )

            // 2. Running -> Done with identical stepCount/updatedAt (status flip only) also becomes unread
            val settledStatusOnly = runningCloud.copy(
                status = CortexStepStatus.DONE,
                stepCount = 4,
                updatedAtEpochMs = baseNowMs - 10_000L,
                isUnread = false,
                lastUserViewTimeEpochMs = null,
                hasAuthoritativeAnnotations = true,
            )
            val mergedStatusOnly = coordinator.conversationSyncStore.mergeIncomingSummary(
                existing = runningCloud,
                incoming = settledStatusOnly,
            )
            assertTrue(
                mergedStatusOnly.isUnread,
                "Running Cloud conversation settling with unchanged stepCount/updatedAt must become unread",
            )

            // 3. Running -> Done when already viewed on another device (lastUserViewTime >= updatedAt) stays read
            val settledViewedElsewhere = settledWithSteps.copy(
                lastUserViewTimeEpochMs = baseNowMs + 2_000L,
                isUnread = false,
            )
            val mergedViewedElsewhere = coordinator.conversationSyncStore.mergeIncomingSummary(
                existing = runningCloud,
                incoming = settledViewedElsewhere,
            )
            assertFalse(
                mergedViewedElsewhere.isUnread,
                "Cloud conversation already viewed elsewhere (lastUserViewTime >= updatedAt) must stay read",
            )

            // 4. Running -> Cancelled stays read
            val cancelledCloud = runningCloud.copy(
                status = CortexStepStatus.CANCELLED,
                stepCount = 5,
                updatedAtEpochMs = baseNowMs,
                isUnread = false,
            )
            val mergedCancelled = coordinator.conversationSyncStore.mergeIncomingSummary(
                existing = runningCloud,
                incoming = cancelledCloud,
            )
            assertFalse(mergedCancelled.isUnread, "Cancelled Cloud conversation must stay read")

            // 5. Already-read metadata refresh (updatedAt advanced, same stepCount, lastUserViewTime >= updatedAt) stays read
            val alreadyRead = settledViewedElsewhere.copy(
                updatedAtEpochMs = baseNowMs,
                lastUserViewTimeEpochMs = baseNowMs + 2_000L,
                isUnread = false,
            )
            val metadataRefresh = alreadyRead.copy(
                updatedAtEpochMs = baseNowMs + 10_000L,
                lastUserViewTimeEpochMs = baseNowMs + 12_000L,
                isUnread = false,
            )
            val mergedMetadata = coordinator.conversationSyncStore.mergeIncomingSummary(
                existing = alreadyRead,
                incoming = metadataRefresh,
            )
            assertFalse(mergedMetadata.isUnread, "Metadata refresh with lastUserViewTime >= updatedAt must stay read")
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun markConversationViewedSyncsWhenServerViewTimeMissingOrStaleEvenIfLocalRead() = runTest {
        val syncedPaths = mutableListOf<String>()
        val syncedSignal = kotlinx.coroutines.CompletableDeferred<Unit>()
        val coordinator = makeCoordinator(
            mockResponder = { path ->
                if (path.contains("UpdateConversationAnnotations")) {
                    syncedPaths += path
                    if (!syncedSignal.isCompleted) syncedSignal.complete(Unit)
                }
                HttpStatusCode.OK to "{}"
            },
        )
        try {
            coordinator.connectDirectLan(
                endpointUrlString = localTestEndpoint,
                csrfToken = "test-csrf",
                hostName = "studio-box",
                startSummaryStream = false,
            )
            val hostId = coordinator.connectionState.value.activeHost?.instanceId ?: "host-1"
            val settledWithoutServerView = makeUnreadSummary(
                id = "cid-local-read-no-server-view",
                updatedAtMs = baseNowMs,
                stepCount = 6,
                isUnread = false,
                hasAuthoritativeAnnotations = true,
            ).copy(
                originInstanceUuid = hostId,
                lastUserViewTimeEpochMs = null,
            )
            val runningWithoutServerView = settledWithoutServerView.copy(
                cascadeId = "cid-running-no-server-view",
                status = CortexStepStatus.IN_PROGRESS,
            )
            coordinator.conversationSyncStore.updateSummaries {
                listOf(settledWithoutServerView, runningWithoutServerView)
            }

            // Running chat must NOT prematurely sync viewed state on open
            coordinator.markConversationViewed("cid-running-no-server-view")
            // Settled chat with isUnread=false but lastUserViewTime=null MUST sync to server
            coordinator.markConversationViewed("cid-local-read-no-server-view")
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                kotlinx.coroutines.withTimeout(5_000L) { syncedSignal.await() }
            }
            assertEquals(1, syncedPaths.size)

            // Re-opening at the exact same (updatedAt, stepCount) must NOT dispatch a duplicate RPC
            coordinator.markConversationViewed("cid-local-read-no-server-view")
            kotlinx.coroutines.yield()
            assertEquals(1, syncedPaths.size)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun authoritativeCloudSummaryOverridesStaleLocalViewTimeAndPreservesMarkedAsUnread() = runTest {
        val coordinator = makeCoordinator()
        try {
            val staleCached = makeUnreadSummary(
                id = "v1/default/jetski_remote_agents_3p/cloud-stale",
                updatedAtMs = baseNowMs - 60_000L,
                stepCount = 6,
                isUnread = false,
                hasAuthoritativeAnnotations = true,
            ).copy(
                isCloud = true,
                originInstanceUuid = null,
                // Simulates legacy/stale cached local timestamp ahead of updatedAt
                lastUserViewTimeEpochMs = baseNowMs + 30_000L,
            )

            // 1. Server returns authoritative unread with null lastUserViewTime (never viewed on server)
            val serverNeverViewed = staleCached.copy(
                isUnread = true,
                lastUserViewTimeEpochMs = null,
                hasAuthoritativeAnnotations = true,
            )
            val mergedNeverViewed = coordinator.conversationSyncStore.mergeIncomingSummary(
                existing = staleCached,
                incoming = serverNeverViewed,
            )
            assertTrue(mergedNeverViewed.isUnread, "Authoritative server unread must recover even if local cache had a newer view time")
            assertNull(mergedNeverViewed.lastUserViewTimeEpochMs, "Authoritative null server view time must not be replaced by stale local view time")

            // 2. Server returns explicit markedAsUnread=true even though lastUserViewTime >= updatedAt
            val serverMarkedUnread = staleCached.copy(
                isUnread = true,
                lastUserViewTimeEpochMs = baseNowMs - 10_000L,
                hasAuthoritativeAnnotations = true,
            )
            val mergedMarkedUnread = coordinator.conversationSyncStore.mergeIncomingSummary(
                existing = staleCached,
                incoming = serverMarkedUnread,
            )
            assertTrue(mergedMarkedUnread.isUnread, "Authoritative markedAsUnread from server must remain unread")
            assertEquals(baseNowMs - 10_000L, mergedMarkedUnread.lastUserViewTimeEpochMs)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun localMarkReadDoesNotFabricateUnconfirmedLastUserViewTimeUntilServerConfirms() = runTest {
        val prefs = InMemoryPreferencesStore()
        val coordinator = makeCoordinator(preferencesStore = prefs)
        try {
            val cloudUnread = makeUnreadSummary(
                id = "v1/default/jetski_remote_agents_3p/cloud-unconfirmed",
                updatedAtMs = baseNowMs - 15_000L,
                stepCount = 5,
                isUnread = true,
                hasAuthoritativeAnnotations = true,
            ).copy(
                isCloud = true,
                originInstanceUuid = null,
                lastUserViewTimeEpochMs = null,
            )
            coordinator.conversationSyncStore.upsertSummary(cloudUnread)

            // Offline markRead marks locally read & queues PendingMarkReadRecord without fabricating lastUserViewTime
            assertEquals(MarkReadOutcome.QUEUED_PENDING, coordinator.markRead(cloudUnread.cascadeId, nowEpochMs = baseNowMs))
            val afterOfflineMark = coordinator.syncState.value.summaries.first { it.cascadeId == cloudUnread.cascadeId }
            assertFalse(afterOfflineMark.isUnread)
            assertNull(afterOfflineMark.lastUserViewTimeEpochMs, "Unconfirmed local markRead must not fabricate lastUserViewTimeEpochMs")

            // Confirming server view time commits the server-stamped timestamp
            val serverStampedMs = baseNowMs + 1_234L
            coordinator.conversationSyncStore.confirmServerViewedTime(cloudUnread.cascadeId, serverStampedMs)
            val afterConfirm = coordinator.syncState.value.summaries.first { it.cascadeId == cloudUnread.cascadeId }
            assertEquals(serverStampedMs, afterConfirm.lastUserViewTimeEpochMs)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun leavingIdleChatWithMissingServerViewTimeSyncsViewedStateToHost() = runTest {
        val syncedPaths = mutableListOf<String>()
        val syncedSignal = kotlinx.coroutines.CompletableDeferred<Unit>()
        val coordinator = makeCoordinator(
            mockResponder = { path ->
                if (path.contains("UpdateConversationAnnotations")) {
                    syncedPaths += path
                    if (!syncedSignal.isCompleted) syncedSignal.complete(Unit)
                }
                HttpStatusCode.OK to "{}"
            },
        )
        try {
            coordinator.connectDirectLan(
                endpointUrlString = localTestEndpoint,
                csrfToken = "test-csrf",
                hostName = "studio-box",
                startSummaryStream = false,
            )
            val hostId = coordinator.connectionState.value.activeHost?.instanceId ?: "host-1"
            val idleBehindServer = makeUnreadSummary(
                id = "cid-leave-behind",
                updatedAtMs = baseNowMs,
                stepCount = 4,
                isUnread = false,
                hasAuthoritativeAnnotations = true,
            ).copy(
                originInstanceUuid = hostId,
                lastUserViewTimeEpochMs = baseNowMs - 5_000L,
            )
            coordinator.conversationSyncStore.upsertSummary(idleBehindServer)

            coordinator.setForegroundViewedCascadeId("cid-leave-behind")
            assertTrue(syncedPaths.isEmpty())

            // Leaving the chat while server lastUserViewTime < updatedAt must sync viewed time
            coordinator.setForegroundViewedCascadeId(null)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                kotlinx.coroutines.withTimeout(5_000L) { syncedSignal.await() }
            }
            assertEquals(1, syncedPaths.size)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun confirmedReadGuardPreventsStalePollWriteEchoAndRestartBounceWhileYieldingToRealUnread() = runTest {
        val prefs = InMemoryPreferencesStore()
        val storage = InMemoryProjectionStorage()
        var fakeClockMs = baseNowMs
        val cid = "v1/default/jetski_remote_agents_3p/cloud-bounce-guard"
        val fourHoursAgoMs = baseNowMs - 4L * 3_600_000L

        val coordinator = makeCoordinator(preferencesStore = prefs, projectionStorage = storage)
        try {
            val store = coordinator.conversationSyncStore
            store.clockMsProvider = { fakeClockMs }

            val initialCloudUnread = makeUnreadSummary(
                id = cid,
                updatedAtMs = fourHoursAgoMs,
                stepCount = 20,
                isUnread = true,
                hasAuthoritativeAnnotations = true,
            ).copy(
                isCloud = true,
                originInstanceUuid = null,
                lastUserViewTimeEpochMs = null,
            )
            store.upsertSummary(initialCloudUnread)

            // Mark read locally and simulate server 200 OK confirmation at baseNowMs
            store.applyPendingMarkReadLocally(cid, nowMs = fakeClockMs)
            store.confirmServerViewedTime(cid, fakeClockMs)
            store.clearPendingMarkRead(cid)
            assertTrue(store.pendingMarkReadSnapshot().isEmpty())
            assertEquals(1, store.confirmedReadGuardSnapshot().size)

            // 1. Stale in-flight ListConversations poll returns lastUserViewTime=null, isUnread=true
            val stalePoll = initialCloudUnread.copy(isUnread = true, lastUserViewTimeEpochMs = null)
            val afterStalePoll = store.mergeIncomingSummary(
                existing = store.state.value.summaries.first(),
                incoming = stalePoll,
            )
            assertFalse(afterStalePoll.isUnread, "Stale in-flight Cloud poll must not flip confirmed-read chat back to unread")
            assertEquals(fakeClockMs, afterStalePoll.lastUserViewTimeEpochMs)
            assertFalse(store.isServerViewBehind(afterStalePoll))

            // 2. Backend write-echo bumps last_modified_time by +2s with same stepCount=20; 3 minutes later still read
            fakeClockMs = baseNowMs + 180_000L
            val writeEchoSummary = initialCloudUnread.copy(
                updatedAtEpochMs = baseNowMs + 2_000L,
                stepCount = 20,
                isUnread = true,
                lastUserViewTimeEpochMs = null,
                isMarkedAsUnread = false,
            )
            val afterWriteEcho = store.mergeIncomingSummary(
                existing = afterStalePoll,
                incoming = writeEchoSummary,
            )
            assertFalse(afterWriteEcho.isUnread, "Write-echo updatedAt bump without new steps must stay read even 3m later")
            assertFalse(store.isServerViewBehind(writeEchoSummary))

            // 3. Simulated app restart sharing preferencesStore preserves ConfirmedReadGuard
            val restarted = makeCoordinator(preferencesStore = prefs, projectionStorage = storage)
            try {
                restarted.conversationSyncStore.clockMsProvider = { fakeClockMs }
                restarted.conversationSyncStore.reloadPendingMarkReadsFromPreferences()
                val afterRestart = restarted.conversationSyncStore.mergeIncomingSummary(
                    existing = null,
                    incoming = writeEchoSummary,
                )
                assertFalse(afterRestart.isUnread, "Persisted ConfirmedReadGuard must prevent bounce after app restart")

                // 4. Remote explicit "Mark as unread" (isMarkedAsUnread=true) immediately recovers to unread
                val remoteMarkedUnread = writeEchoSummary.copy(
                    isUnread = true,
                    isMarkedAsUnread = true,
                )
                val afterRemoteUnread = restarted.conversationSyncStore.mergeIncomingSummary(
                    existing = afterRestart,
                    incoming = remoteMarkedUnread,
                )
                assertTrue(afterRemoteUnread.isUnread, "Explicit remote markedAsUnread=true must recover to unread")
                assertTrue(restarted.conversationSyncStore.confirmedReadGuardSnapshot().isEmpty())

                // Re-confirm read, then verify genuine new reply (stepCount advances) immediately supersedes guard
                restarted.conversationSyncStore.upsertSummary(afterRestart)
                restarted.conversationSyncStore.confirmServerViewedTime(cid, fakeClockMs)
                assertEquals(1, restarted.conversationSyncStore.confirmedReadGuardSnapshot().size)
                val newReply = writeEchoSummary.copy(
                    stepCount = 21,
                    updatedAtEpochMs = fakeClockMs + 3_000L,
                    isUnread = true,
                    isMarkedAsUnread = false,
                )
                val afterNewReply = restarted.conversationSyncStore.mergeIncomingSummary(
                    existing = afterRestart,
                    incoming = newReply,
                )
                assertTrue(afterNewReply.isUnread, "New reply advancing stepCount must immediately supersede ConfirmedReadGuard")
                assertTrue(restarted.conversationSyncStore.confirmedReadGuardSnapshot().isEmpty())

                // Re-confirm read, then verify explicit Undo / setUnread(true) clears guard
                restarted.conversationSyncStore.upsertSummary(afterRestart)
                restarted.conversationSyncStore.confirmServerViewedTime(cid, fakeClockMs)
                assertEquals(1, restarted.conversationSyncStore.confirmedReadGuardSnapshot().size)
                restarted.conversationSyncStore.setUnread(cid, isUnread = true, recordOverride = true)
                assertTrue(restarted.conversationSyncStore.confirmedReadGuardSnapshot().isEmpty())
            } finally {
                restarted.close()
            }
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun setConversationsUnreadBatchThrowsTransient503WhenOfflineInsteadOfSilentlyReturning() = runTest {
        val prefs = InMemoryPreferencesStore()
        val coordinator = makeCoordinator(preferencesStore = prefs)
        try {
            val cid = "v1/default/jetski_remote_agents_3p/batch-offline"
            coordinator.conversationSyncStore.upsertSummary(
                makeUnreadSummary(id = cid, isUnread = true).copy(isCloud = true, originInstanceUuid = null),
            )

            var caught: Throwable? = null
            try {
                coordinator.setConversationsUnreadBatch(cascadeIds = listOf(cid), isUnread = false)
            } catch (t: Throwable) {
                caught = t
            }
            val httpErr = caught as? AntigravityRpcError.HttpError
            assertEquals(503, httpErr?.statusCode, "Offline batch mark-read must throw transient 503 instead of returning silently")
            assertEquals(
                1,
                coordinator.conversationSyncStore.pendingMarkReadSnapshot().size,
                "PendingMarkReadRecord must stay persisted when batch write cannot reach a client",
            )
        } finally {
            coordinator.close()
        }
    }
}



