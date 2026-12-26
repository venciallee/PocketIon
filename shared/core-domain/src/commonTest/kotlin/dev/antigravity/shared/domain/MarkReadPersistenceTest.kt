package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.MarkReadOutcome
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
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
}
