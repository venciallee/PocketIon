package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackFeel
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.HostRemovalFailure
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NetworkReachabilityMonitoring
import dev.antigravity.shared.platform.NetworkReachabilityStatus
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
            val feedback = coordinator.currentActionFeedback.value
            assertEquals(ActionFeedbackKind.PIN, feedback?.kind)
            assertTrue(
                feedback?.textEn?.startsWith("Couldn’t pin \u00B7 ") == true,
                "Expected failure toast text starting with 'Couldn’t pin · ', got ${feedback?.textEn}",
            )
            assertEquals("Retry", feedback?.action?.labelEn)
        }
    }

    /** The toast says what didn't work and which computer it was, not "HTTP 500". */
    @Test
    fun aRenameTheComputerRefusesIsTakenBackAndSaysWhy() = runTest {
        withContext(Dispatchers.Default) {
            var isRefusing = false
            val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = json,
                    )
                    path.endsWith("/ProxyCommand") && isRefusing ->
                        respond(content = "", status = HttpStatusCode.InternalServerError)
                    path.endsWith("/ProxyCommand") -> respond(
                        content = """["e30=",[["content-type","application/json"]]]""",
                        status = HttpStatusCode.OK,
                        headers = json,
                    )
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }
            val cascadeId = "cas-live-refused-rename"
            val coordinator = createLiveCoordinatorWithMockEngine(engine = engine, cascadeId = cascadeId)
            isRefusing = true

            coordinator.renameConversation(cascadeId, "Another name")

            assertTrue(waitUntil { coordinator.currentActionFeedback.value != null }, "The refusal must be told")
            val said = coordinator.currentActionFeedback.value?.textEn.orEmpty()
            assertTrue(said.startsWith("Couldn’t rename the conversation \u00B7 "), said)
            assertFalse("HTTP" in said || "500" in said, said)
            assertEquals("Live test conversation", coordinator.syncState.value.summaries.first { it.cascadeId == cascadeId }.title)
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
    fun aNoticeIsAToastAndItsErrorGoesWithIt() = runTest {
        withContext(Dispatchers.Default) {
            val computer = RefusingComputer()
            val coordinator = createLiveCoordinatorWithMockEngine(engine = computer.engine, cascadeId = "cas-notice")
            computer.refuses = HttpStatusCode.InternalServerError
            val client = coordinator.connectionStore.activeClient()
            suspend fun failToStage() {
                coordinator.reviewStore.stageFile(client = client, cascadeId = "cas-notice", filePath = "api/a.go")
                assertEquals(ActionFeedbackKind.NOTICE, coordinator.currentActionFeedback.value?.kind)
                assertTrue(coordinator.reviewStore.state.value.lastCapabilityError != null)
            }

            failToStage()
            val toast = coordinator.currentActionFeedback.value
            assertEquals(ActionFeedback.AUTO_DISMISS_NOTICE_MS, toast?.autoDismissMs)
            assertTrue(toast?.textEn.orEmpty().startsWith("Couldn’t stage a.go"), "It names the file: ${toast?.textEn}")
            coordinator.dismissActionFeedback(id = toast?.id)
            assertNull(coordinator.reviewStore.state.value.lastCapabilityError)

            // The other way round.
            failToStage()
            coordinator.dismissCapabilityError()
            assertNull(coordinator.currentActionFeedback.value)
            assertNull(coordinator.reviewStore.state.value.lastCapabilityError)

            // Another toast in its place ends it too, and is itself left alone.
            failToStage()
            coordinator.notifyConversationIdCopied("cas-notice")
            assertNull(coordinator.reviewStore.state.value.lastCapabilityError)
            coordinator.dismissCapabilityError()
            assertEquals(ActionFeedbackKind.COPY_ID, coordinator.currentActionFeedback.value?.kind)

            // The next notice doesn't take its own error away.
            failToStage()
            failToStage()
        }
    }

    /** Answers everything until [refuses] is set, and then no command any more. */
    private class RefusingComputer {
        @kotlin.concurrent.Volatile
        var refuses: HttpStatusCode? = null
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val refusal = refuses
            val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = json,
                )
                path.endsWith("/ProxyCommand") && refusal != null -> respond(content = "refused", status = refusal)
                path.endsWith("/ProxyCommand") ->
                    respond(content = """["e30=",[["content-type","application/json"]]]""", status = HttpStatusCode.OK, headers = json)
                else -> respond(content = "{}", status = HttpStatusCode.OK)
            }
        }
    }

    private fun AntigravityCoreCoordinator.showOneChangedFile() = reviewStore.seedFixture(
        artifacts = emptyList(),
        planChanges = emptyList(),
        planComments = emptyList(),
        diffs = listOf(FilePatchDiff(filePath = CHANGED_FILE, additions = 2, deletions = 1, lines = emptyList())),
    )

    /** Asks for [CHANGED_FILE] back while the computer answers with [refusal]. */
    private suspend fun revertThatFails(refusal: HttpStatusCode): Pair<AntigravityCoreCoordinator, RefusingComputer> {
        val computer = RefusingComputer()
        val coordinator = createLiveCoordinatorWithMockEngine(engine = computer.engine, cascadeId = "cas-revert")
        coordinator.showOneChangedFile()
        computer.refuses = refusal
        coordinator.revertFileChanges(cascadeId = "cas-revert", filePath = CHANGED_FILE)
        assertTrue(waitUntil(timeoutMs = 10_000L) { coordinator.currentActionFeedback.value != null }, "Nobody said that it failed")
        assertEquals(1, coordinator.reviewStore.state.value.diffs.size, "The file is still changed")
        return coordinator to computer
    }

    @Test
    fun aFileThatIsNotRevertedSaysWhyOnceAndRetries() = runTest {
        withContext(Dispatchers.Default) {
            val (coordinator, computer) = revertThatFails(HttpStatusCode.BadRequest)
            val toast = coordinator.currentActionFeedback.value
            assertEquals("Couldn’t revert limiter.go \u00B7 demo-mac answered with an error.", toast?.textEn)
            assertEquals("Retry", toast?.action?.labelEn)
            assertNull(coordinator.reviewStore.state.value.lastCapabilityError)

            computer.refuses = null
            coordinator.invokeCurrentActionFeedbackAction()

            assertTrue(waitUntil(timeoutMs = 10_000L) { coordinator.reviewStore.state.value.diffs.isEmpty() }, "Retry reverts it")
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    @Test
    fun aFileThatNeedsASignInSaysSo() = runTest {
        withContext(Dispatchers.Default) {
            val (coordinator, _) = revertThatFails(HttpStatusCode.Unauthorized)
            assertEquals("Couldn’t revert limiter.go \u00B7 Google sign-in expired", coordinator.currentActionFeedback.value?.textEn)
        }
    }

    /** Paired, but nobody to ask. */
    private fun offlineCoordinator(cascadeId: String, isUnread: Boolean): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
        )
        coordinator.actionFeedbackAutoDismissEnabled = false
        val host = EsddVerificationFixtures.macHost.copy(isOnline = false)
        coordinator.connectionStore.seedVerificationConnection(activeHost = host, knownHosts = listOf(host))
        coordinator.conversationSyncStore.upsertSummary(
            EsddVerificationFixtures.summaries.first().copy(cascadeId = cascadeId, isUnread = isUnread),
        )
        return coordinator
    }

    @Test
    fun markAsReadWithoutTheComputerIsPutBackAndSaysWhy() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = offlineCoordinator("cas-offline-read", isUnread = true)

            coordinator.toggleConversationUnread("cas-offline-read")

            assertTrue(waitUntil { coordinator.currentActionFeedback.value?.tone == ActionFeedbackTone.ERROR })
            val toast = coordinator.currentActionFeedback.value
            assertEquals("Couldn’t mark as read \u00B7 ${EsddVerificationFixtures.macHost.hostname} is offline", toast?.textEn)
            assertEquals("Retry", toast?.action?.labelEn)
            assertTrue(coordinator.listed("cas-offline-read")!!.isUnread)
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
        pass(UeSpec.Toast.WITH_ACTION - 1L)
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

    @Test
    fun aPinThatKeepsFailingIsFeltOnce() = runTest {
        withContext(Dispatchers.Default) {
            val computer = RefusingComputer()
            val coordinator = createLiveCoordinatorWithMockEngine(engine = computer.engine, cascadeId = "cas-refused")
            computer.refuses = HttpStatusCode.BadRequest
            var lastId: String? = null
            suspend fun failed(): String {
                assertTrue(
                    waitUntil(timeoutMs = 10_000L) {
                        coordinator.currentActionFeedback.value?.let { it.tone == ActionFeedbackTone.ERROR && it.id != lastId } == true
                    },
                    "Nobody said that it failed",
                )
                return coordinator.currentActionFeedback.value!!.id.also { lastId = it }
            }

            coordinator.toggleConversationPinned("cas-refused")
            val first = failed()
            assertEquals(ActionFeedbackFeel.FAILED, coordinator.takeActionFeedbackFeel(first))
            assertNull(coordinator.takeActionFeedbackFeel(first), "A screen that is made again plays it again")

            repeat(3) {
                coordinator.invokeCurrentActionFeedbackAction()
                assertNull(coordinator.takeActionFeedbackFeel(failed()), "Its own Retry is the same act")
            }

            coordinator.toggleConversationPinned("cas-refused")
            assertEquals(ActionFeedbackFeel.FAILED, coordinator.takeActionFeedbackFeel(failed()), "Pinned from the menu: a new act")
        }
    }

    @Test
    fun withoutTheComputerAnActIsNoTryAndItsRetryIsTheFirstOne() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        coordinator.actionFeedbackAutoDismissEnabled = false
        fun failedPin(id: String) = ActionFeedback.failedPin(id, isPinning = true, reasonEn = "Retry", reasonZh = "重试")

        coordinator.postActionFeedback(failedPin("offline"))
        assertNull(coordinator.takeActionFeedbackFeel("offline"))

        val host = EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(activeHost = host, knownHosts = listOf(host))
        coordinator.postActionFeedback(failedPin("refused").copy(isAgain = true))
        assertEquals(ActionFeedbackFeel.FAILED, coordinator.takeActionFeedbackFeel("refused"))
        coordinator.postActionFeedback(failedPin("refused again").copy(isAgain = true))
        assertNull(coordinator.takeActionFeedbackFeel("refused again"))
    }

    @Test
    fun withoutANetworkOnlyWhatNeedsNoneCanFail() {
        val coordinator = AntigravityCoreCoordinator(
            networkMonitor = NoNetwork,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.actionFeedbackAutoDismissEnabled = false
        coordinator.startNetworkMonitoring()
        assertFalse(coordinator.connectionState.value.isDeviceNetworkReachable)

        coordinator.postActionFeedback(ActionFeedback.failedHostRemoval("host", "Mac mini", HostRemovalFailure.Unreachable))
        assertNull(coordinator.takeActionFeedbackFeel("host"))
        coordinator.postActionFeedback(ActionFeedback.failedAttachments("files", names = listOf("notes.pdf")))
        assertEquals(ActionFeedbackFeel.FAILED, coordinator.takeActionFeedbackFeel("files"))
    }

    @Test
    fun whatTakesThePlaceOfARingIsFelt() {
        val coordinator = verificationCoordinator()
        coordinator.postActionFeedback(ActionFeedback.confirmedPin("quick", isPinned = true))
        assertNull(coordinator.takeActionFeedbackFeel("quick"))

        coordinator.postActionFeedback(ActionFeedback.pendingPin("ring", isPinning = true))
        assertNull(coordinator.takeActionFeedbackFeel("ring"))
        coordinator.postActionFeedback(ActionFeedback.confirmedPin("done", isPinned = true))
        assertNull(coordinator.takeActionFeedbackFeel("ring"), "That one is gone")
        assertEquals(ActionFeedbackFeel.WORKED, coordinator.takeActionFeedbackFeel("done"))
        assertNull(coordinator.takeActionFeedbackFeel("done"))

        coordinator.postActionFeedback(ActionFeedback.pendingPin("another ring", isPinning = true))
        coordinator.postActionFeedback(ActionFeedback.idCopied("copied"))
        assertNull(coordinator.takeActionFeedbackFeel("copied"), "Copying was no wait")
    }

    private object NoNetwork : NetworkReachabilityMonitoring {
        override fun start(onChange: (NetworkReachabilityStatus) -> Unit) = onChange(NetworkReachabilityStatus.Unsatisfied)
        override fun stop() = Unit
    }

    private companion object {
        const val CHANGED_FILE = "/work/pocketion/internal/limiter.go"
    }
}
