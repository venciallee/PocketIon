package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActionFeedbackCoordinatorTest {

    private suspend fun waitUntil(
        timeoutMs: Long = 2_000L,
        pollIntervalMs: Long = 10L,
        condition: () -> Boolean,
    ): Boolean {
        var elapsed = 0L
        while (!condition()) {
            if (elapsed >= timeoutMs) return false
            delay(pollIntervalMs)
            elapsed += pollIntervalMs
        }
        return true
    }

    private suspend fun createLiveCoordinatorWithMockEngine(
        engine: MockEngine,
        cascadeId: String,
    ): AntigravityCoreCoordinator {
        val storage = InMemoryProjectionStorage()
        val initialSummary = CascadeSummary(
            cascadeId = cascadeId,
            title = "Live test conversation",
            projectSlug = "pocketion",
            workspaceUri = "file:///Users/dev/pocketion",
            branchName = "main",
            status = CortexStepStatus.DONE,
            stepCount = 4,
            updatedAtEpochMs = 1_794_406_100_000L,
            isPinned = false,
            isArchived = false,
            isUnread = false,
            originInstanceUuid = "uuid-online",
            originHostName = "demo-mac",
        )
        val secrets = InMemorySecretStore()
        secrets.saveCredentials(
            SavedBackendCredentials(
                endpointUrlString = "https://antigravity.google.com/r/uuid-online",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                hostname = "demo-mac",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = "uuid-online",
                relayApiKey = "AI" + "zaSyTESTACTIONFEEDBACK00000000000000",
            ),
        )
        val coordinator = AntigravityCoreCoordinator(
            secretStore = secrets,
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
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
        coordinator.actionFeedbackAutoDismissEnabled = false
        coordinator.restoreSavedSession(startSummaryStream = false)
        coordinator.conversationSyncStore.upsertSummary(initialSummary)
        return coordinator
    }

    @Test
    fun pinAndUnpinPostExpectedToastsWithoutTopBanner() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.actionFeedbackAutoDismissEnabled = false

        val target = coordinator.syncState.value.summaries.first { !it.isPinned }
        coordinator.toggleConversationPinned(target.cascadeId)

        assertTrue(coordinator.syncState.value.summaries.first { it.cascadeId == target.cascadeId }.isPinned)
        assertEquals("Pinned to the top", coordinator.currentActionFeedback.value?.textEn)
        assertEquals("已置顶", coordinator.currentActionFeedback.value?.textZh)
        assertNull(coordinator.capabilityNotice.value)

        coordinator.toggleConversationPinned(target.cascadeId)
        assertFalse(coordinator.syncState.value.summaries.first { it.cascadeId == target.cascadeId }.isPinned)
        assertEquals("Unpinned", coordinator.currentActionFeedback.value?.textEn)
        assertEquals("已取消置顶", coordinator.currentActionFeedback.value?.textZh)
    }

    @Test
    fun delayedHostConfirmationPostsNothingUntilHostConfirmsThenPinnedToTheTop() = runTest {
        withContext(Dispatchers.Default) {
            val pinGate = CompletableDeferred<Unit>()
            var gatePinProxy = false
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        if (gatePinProxy) {
                            pinGate.await()
                        }
                        respond(
                            content = """["e30=",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }

            val cascadeId = "cas-live-delayed-pin"
            val coordinator = createLiveCoordinatorWithMockEngine(engine = engine, cascadeId = cascadeId)
            gatePinProxy = true

            coordinator.toggleConversationPinned(cascadeId)

            // Optimistic state flips immediately, but no toast is posted before the host confirms.
            assertTrue(coordinator.syncState.value.summaries.first { it.cascadeId == cascadeId }.isPinned)
            assertNull(coordinator.currentActionFeedback.value)

            delay(20L)
            assertNull(coordinator.currentActionFeedback.value)

            // Release the host confirmation gate -> posts "Pinned to the top".
            pinGate.complete(Unit)
            val confirmed = waitUntil {
                coordinator.currentActionFeedback.value?.tone == ActionFeedbackTone.SUCCESS
            }
            assertTrue(confirmed, "Expected confirmed pin toast after host confirmation")
            assertEquals(ActionFeedbackKind.PIN, coordinator.currentActionFeedback.value?.kind)
            assertEquals("Pinned to the top", coordinator.currentActionFeedback.value?.textEn)
            assertEquals("已置顶", coordinator.currentActionFeedback.value?.textZh)
            assertNull(coordinator.capabilityNotice.value)
        }
    }

    @Test
    fun failedPinRollsBackAndPostsToastWithTryAgainAndNoTopBanner() = runTest {
        withContext(Dispatchers.Default) {
            var failPinProxy = false
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        if (failPinProxy) {
                            respond(
                                content = "server error",
                                status = HttpStatusCode.InternalServerError,
                            )
                        } else {
                            respond(
                                content = """["e30=",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                            )
                        }
                    }
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }

            val cascadeId = "cas-live-failed-pin"
            val coordinator = createLiveCoordinatorWithMockEngine(engine = engine, cascadeId = cascadeId)
            failPinProxy = true

            coordinator.toggleConversationPinned(cascadeId)

            val rolledBack = waitUntil {
                val summary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == cascadeId }
                summary?.isPinned == false && coordinator.currentActionFeedback.value?.tone == ActionFeedbackTone.ERROR
            }
            assertTrue(rolledBack, "Expected failed pin to roll back and post error toast")
            assertFalse(coordinator.syncState.value.summaries.first { it.cascadeId == cascadeId }.isPinned)
            assertNull(coordinator.capabilityNotice.value)
            val feedback = coordinator.currentActionFeedback.value
            assertTrue(
                feedback?.textEn?.startsWith("Couldn't pin \u00B7 ") == true,
                "Expected failure toast text starting with 'Couldn't pin · ', got ${feedback?.textEn}",
            )
            assertEquals("Try again", feedback?.action?.labelEn)
        }
    }

    @Test
    fun archiveUndoRestoresConversationAndPostsMovedBackToast() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.actionFeedbackAutoDismissEnabled = false

        val target = coordinator.syncState.value.summaries.first { !it.isArchived }
        coordinator.setConversationArchived(target.cascadeId, isArchived = true)

        assertTrue(coordinator.syncState.value.summaries.first { it.cascadeId == target.cascadeId }.isArchived)
        assertEquals("Archived", coordinator.currentActionFeedback.value?.textEn)
        assertEquals("Undo", coordinator.currentActionFeedback.value?.action?.labelEn)

        coordinator.invokeCurrentActionFeedbackAction()

        assertFalse(coordinator.syncState.value.summaries.first { it.cascadeId == target.cascadeId }.isArchived)
        assertEquals("Moved back to the list", coordinator.currentActionFeedback.value?.textEn)
        assertNull(coordinator.currentActionFeedback.value?.action)
    }

    @Test
    fun copyIdPostsToastAndSingleToastReplacesPrevious() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.actionFeedbackAutoDismissEnabled = false

        coordinator.notifyConversationIdCopied("cas-123")
        val first = coordinator.currentActionFeedback.value
        assertEquals(ActionFeedbackKind.COPY_ID, first?.kind)
        assertEquals("ID copied", first?.textEn)
        assertEquals("已复制 ID", first?.textZh)

        coordinator.postActionFeedback(ActionFeedback.confirmedPin(id = "pin-next", isPinned = true))
        val second = coordinator.currentActionFeedback.value
        assertNotEquals(first?.id, second?.id)
        assertEquals(ActionFeedbackTone.SUCCESS, second?.tone)
        assertEquals("Pinned to the top", second?.textEn)
    }

    private fun verificationCoordinator(): AntigravityCoreCoordinator =
        AntigravityCoreCoordinator.createEsddVerificationCoordinator().also { it.actionFeedbackAutoDismissEnabled = false }

    private fun AntigravityCoreCoordinator.listed(cascadeId: String): CascadeSummary? =
        syncState.value.summaries.firstOrNull { it.cascadeId == cascadeId }

    @Test
    fun pinHasUndoAndUndoStillUnpinsAfterTheListHasRefreshed() {
        val coordinator = verificationCoordinator()
        val target = coordinator.syncState.value.summaries.first { !it.isPinned }

        coordinator.toggleConversationPinned(target.cascadeId)
        assertEquals("Undo", coordinator.currentActionFeedback.value?.action?.labelEn)

        // A list from before the pin arrives. Undo unpins, it doesn't toggle.
        coordinator.conversationSyncStore.setPinned(target.cascadeId, isPinned = false, recordOverride = false)
        coordinator.invokeCurrentActionFeedbackAction()

        assertFalse(coordinator.listed(target.cascadeId)!!.isPinned)
        assertEquals("Unpinned", coordinator.currentActionFeedback.value?.textEn)
        assertNull(coordinator.currentActionFeedback.value?.action)
    }

    @Test
    fun markAsReadHasUndoAndMarkAsUnreadSaysNothing() {
        val coordinator = verificationCoordinator()
        val target = coordinator.syncState.value.summaries.first()
        coordinator.conversationSyncStore.setUnread(target.cascadeId, isUnread = true)

        coordinator.toggleConversationUnread(target.cascadeId)
        assertFalse(coordinator.listed(target.cascadeId)!!.isUnread)
        assertEquals("Marked as read", coordinator.currentActionFeedback.value?.textEn)
        assertEquals("已标为已读", coordinator.currentActionFeedback.value?.textZh)
        assertEquals("Undo", coordinator.currentActionFeedback.value?.action?.labelEn)

        coordinator.invokeCurrentActionFeedbackAction()
        assertTrue(coordinator.listed(target.cascadeId)!!.isUnread)
        assertNull(coordinator.currentActionFeedback.value)
    }

    @Test
    fun undoOfArchiveBringsBackAConversationTheRefreshedListLeftOut() {
        val coordinator = verificationCoordinator()
        val target = coordinator.syncState.value.summaries.first { !it.isArchived }
        coordinator.conversationSyncStore.setPinned(target.cascadeId, isPinned = true)

        coordinator.setConversationArchived(target.cascadeId, isArchived = true)
        coordinator.conversationSyncStore.updateSummaries { list -> list.filterNot { it.cascadeId == target.cascadeId } }
        assertNull(coordinator.listed(target.cascadeId))

        coordinator.invokeCurrentActionFeedbackAction()

        val restored = coordinator.listed(target.cascadeId)
        assertEquals(target.title, restored?.title)
        assertEquals(false, restored?.isArchived)
        assertEquals(true, restored?.isPinned)
        assertEquals("Moved back to the list", coordinator.currentActionFeedback.value?.textEn)
    }

    @Test
    fun aListFromBeforeUndoDoesNotArchiveAgain() {
        val coordinator = verificationCoordinator()
        val target = coordinator.syncState.value.summaries.first { !it.isArchived }
        coordinator.setConversationArchived(target.cascadeId, isArchived = true)
        coordinator.invokeCurrentActionFeedbackAction()

        val store = coordinator.conversationSyncStore
        val late = target.copy(isArchived = true, hasAuthoritativeAnnotations = true)
        assertFalse(store.mergeIncomingSummary(coordinator.listed(target.cascadeId), late).isArchived)

        // Once the computer has said the same, it decides again.
        store.mergeIncomingSummary(coordinator.listed(target.cascadeId), late.copy(isArchived = false))
        assertTrue(store.mergeIncomingSummary(coordinator.listed(target.cascadeId), late).isArchived)
    }

    @Test
    fun undoOfArchiveReachesTheComputerAfterTheListHasRefreshed() = runTest {
        withContext(Dispatchers.Default) {
            val proxied = MutableStateFlow(0)
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        proxied.update { it + 1 }
                        respond(
                            content = """["e30=",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }
            val cascadeId = "cas-live-archive-undo"
            val coordinator = createLiveCoordinatorWithMockEngine(engine = engine, cascadeId = cascadeId)

            coordinator.setConversationArchived(cascadeId, isArchived = true)
            assertTrue(waitUntil { coordinator.currentActionFeedback.value?.textEn == "Archived" })
            coordinator.conversationSyncStore.updateSummaries { list -> list.filterNot { it.cascadeId == cascadeId } }
            val before = proxied.value

            coordinator.invokeCurrentActionFeedbackAction()

            assertTrue(waitUntil { coordinator.currentActionFeedback.value?.textEn == "Moved back to the list" })
            assertTrue(proxied.value > before, "Undo has to tell the computer")
            assertEquals(false, coordinator.listed(cascadeId)?.isArchived)
        }
    }

    @Test
    fun withAScreenReaderAToastWithAButtonStays() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = verificationCoordinator()
            coordinator.actionFeedbackAutoDismissEnabled = true
            val withButton = ActionFeedback.markedRead("read").copy(autoDismissMs = 40L)

            coordinator.setScreenReaderOn(true)
            coordinator.postActionFeedback(withButton)
            delay(200L)
            assertEquals("read", coordinator.currentActionFeedback.value?.id)

            // One without a button goes by itself all the same.
            coordinator.postActionFeedback(ActionFeedback.idCopied("copy").copy(autoDismissMs = 40L))
            assertTrue(waitUntil { coordinator.currentActionFeedback.value == null })

            // Switched off while the toast shows: its time starts now.
            coordinator.postActionFeedback(withButton)
            coordinator.setScreenReaderOn(false)
            assertTrue(waitUntil { coordinator.currentActionFeedback.value == null })
        }
    }

    @Test
    fun aNoticeIsAToastAndClosingItClearsTheNotice() = runTest {
        withContext(Dispatchers.Default) {
            val engine = MockEngine { respond(content = "{}", status = HttpStatusCode.OK) }
            val coordinator = createLiveCoordinatorWithMockEngine(engine = engine, cascadeId = "cas-notice")

            coordinator.presentCapabilityNotice("MacBook Pro needs a newer Antigravity to share a page.")
            val toast = coordinator.currentActionFeedback.value
            assertEquals(ActionFeedbackKind.NOTICE, toast?.kind)
            assertEquals(ActionFeedback.AUTO_DISMISS_NOTICE_MS, toast?.autoDismissMs)
            assertEquals(toast?.textEn, coordinator.capabilityNotice.value?.message)

            coordinator.dismissActionFeedback(id = toast?.id)
            assertNull(coordinator.capabilityNotice.value)
            assertNull(coordinator.capabilityErrorBanner.value)

            // The other way round, and a newer toast is left alone.
            coordinator.presentCapabilityNotice("Something else went wrong.")
            coordinator.dismissCapabilityError()
            assertNull(coordinator.currentActionFeedback.value)
            coordinator.presentCapabilityNotice("Something else went wrong.")
            coordinator.notifyConversationIdCopied("cas-notice")
            coordinator.dismissCapabilityError()
            assertEquals(ActionFeedbackKind.COPY_ID, coordinator.currentActionFeedback.value?.kind)
        }
    }

    @Test
    fun aHeldToastWaitsAndThenHasItsWholeTime() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
            val toast = ActionFeedback.confirmedArchive(id = "archive-held", isArchived = true).copy(autoDismissMs = 150L)
            var undone = 0

            coordinator.setActionFeedbackHeld(true)
            coordinator.postActionFeedback(toast, onAction = { undone += 1 })
            delay(500L)
            assertEquals("archive-held", coordinator.currentActionFeedback.value?.id, "Its time ran while a sheet covered it")

            coordinator.setActionFeedbackHeld(false)
            assertEquals("archive-held", coordinator.currentActionFeedback.value?.id)
            assertTrue(waitUntil { coordinator.currentActionFeedback.value == null }, "It never went away")

            coordinator.setActionFeedbackHeld(true)
            coordinator.postActionFeedback(toast, onAction = { undone += 1 })
            coordinator.setActionFeedbackHeld(false)
            coordinator.invokeCurrentActionFeedbackAction()
            assertEquals(1, undone, "Undo works after the sheet too")
        }
    }
}
