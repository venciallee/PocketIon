package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.UeSpec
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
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

    @Test
    fun withAScreenReaderAToastWithAButtonStays() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
            val withButton = ActionFeedback.confirmedArchive("archive", isArchived = true).copy(autoDismissMs = 40L)

            coordinator.setScreenReaderOn(true)
            coordinator.postActionFeedback(withButton)
            delay(200L)
            assertEquals("archive", coordinator.currentActionFeedback.value?.id)

            // One without a button goes by itself all the same.
            coordinator.postActionFeedback(ActionFeedback.idCopied("copy").copy(autoDismissMs = 40L))
            assertTrue(waitUntil { coordinator.currentActionFeedback.value == null })

            // Switched off while the toast shows: its time starts now.
            coordinator.postActionFeedback(withButton)
            coordinator.setScreenReaderOn(false)
            assertTrue(waitUntil { coordinator.currentActionFeedback.value == null })
        }
    }

    /** Everything on the clock of the test, and nothing on the network. */
    private fun TestScope.coordinatorOnTheTestClock() = AntigravityCoreCoordinator(
        secretStore = InMemorySecretStore(),
        scope = backgroundScope,
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
    )

    private fun TestScope.pass(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun whatIsOverQuicklyShowsNoRing() = runTest {
        val coordinator = coordinatorOnTheTestClock()
        coordinator.schedulePendingActionFeedback("pin", ActionFeedback.pendingPin("ring", isPinning = true))
        pass(UeSpec.Wait.SHOW - 1L)
        assertNull(coordinator.currentActionFeedback.value)

        coordinator.cancelPendingActionFeedback("pin")
        coordinator.postActionResult(ActionFeedback.confirmedPin("done", isPinned = true))
        assertEquals("done", coordinator.currentActionFeedback.value?.id)
        pass(UeSpec.Toast.PLAIN - 1L)
        assertEquals("done", coordinator.currentActionFeedback.value?.id)
        pass(1L)
        assertNull(coordinator.currentActionFeedback.value)
    }

    @Test
    fun aRingThatShowsStaysForHalfASecond() = runTest {
        val coordinator = coordinatorOnTheTestClock()
        coordinator.schedulePendingActionFeedback("pin", ActionFeedback.pendingPin("ring", isPinning = true))
        pass(UeSpec.Wait.SHOW)
        assertEquals("ring", coordinator.currentActionFeedback.value?.id)

        pass(100L)
        backgroundScope.launch {
            coordinator.cancelPendingActionFeedback("pin")
            coordinator.postActionResult(ActionFeedback.confirmedPin("done", isPinned = true))
        }
        pass(UeSpec.Wait.HOLD - 101L)
        assertEquals("ring", coordinator.currentActionFeedback.value?.id)
        pass(1L)
        assertEquals("done", coordinator.currentActionFeedback.value?.id)
    }
}
