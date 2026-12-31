package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.PendingAgentMessage
import dev.antigravity.shared.model.QueuedMessageEditOutcome
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerSyncedSteerAndQueueTest {

    private data class RecordedRpc(val method: String, val body: String)

    private fun makeConnectedCoordinator(
        storage: ProjectionStoragePort,
        onRpc: suspend (String, String) -> Unit = { _, _ -> },
    ): Pair<AntigravityCoreCoordinator, CoroutineScope> {
        val job = SupervisorJob()
        val coordScope = CoroutineScope(job + Dispatchers.Default)
        val engine = MockEngine { req ->
            val method = req.url.encodedPath.substringAfterLast('/')
            val body = req.body.toByteArray().decodeToString()
            onRpc(method, body)
            val reply = when (method) {
                "GetStatus" -> """{"status":{"version":"2.42.0"}}"""
                "GetUserStatus" -> """{"userStatus":{"email":"dev@example.com"}}"""
                else -> "{}"
            }
            respond(
                content = reply,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val host = RemoteHostInstance(
            instanceId = "lan-dev-box",
            hostname = "DevBox",
            endpointUrl = "http://127.0.0.1:42101",
            channel = RemoteConnectionChannel.DIRECT_HOST,
        )
        val client = AntigravityKmpRpcClient(
            host = host,
            csrfToken = "csrf-123",
            httpClientOverride = HttpClient(engine),
        )
        val coordinator = AntigravityCoreCoordinator(
            scope = coordScope,
            secretStore = InMemorySecretStore(),
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = storage,
            clientFactory = { _, _, _, _, _, _, _ -> client },
        )
        return coordinator to coordScope
    }

    @Test
    fun queuedMessagesPersistAcrossRestartAndReconcileWithServer() = runTest {
        val sharedStorage = InMemoryProjectionStorage()
        val cid = "srv-conv-restart-1"
        val rpcMutex = Mutex()
        val recorded = mutableListOf<RecordedRpc>()
        val sentWhenIdle = CompletableDeferred<Unit>()
        val deletedOnServer = CompletableDeferred<Unit>()

        val (coord1, scope1) = makeConnectedCoordinator(sharedStorage) { method, body ->
            rpcMutex.withLock { recorded.add(RecordedRpc(method, body)) }
            if (method == "SendUserCascadeMessage" && body.contains("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE")) {
                sentWhenIdle.complete(Unit)
            }
            if (method == "DeleteAgentMessage") {
                deletedOnServer.complete(Unit)
            }
        }
        try {
            coord1.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42101",
                csrfToken = "csrf-123",
                hostName = "DevBox",
            )
            coord1.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cid,
                    title = "Active Run",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 2,
                )
            )
            coord1.chatStore.setActiveCascade(cid)

            val enqueued = assertNotNull(
                coord1.enqueueFollowUpMessage(cascadeId = cid, text = "Run integration suite next")
            )
            withContext(Dispatchers.Default) { withTimeout(5_000L) { sentWhenIdle.await() } }

            // Wait until persistence writes the queued item
            var persisted = sharedStorage.loadQueuedMessages()
            var spins = 0
            while (persisted.isEmpty() && spins < 100) {
                withContext(Dispatchers.Default) { kotlinx.coroutines.delay(20L) }
                persisted = sharedStorage.loadQueuedMessages()
                spins += 1
            }
            assertEquals(1, persisted.size)
            assertEquals("Run integration suite next", persisted.first().text)

            // Verify WHEN_IDLE was sent immediately to PC with stable clientMessageId
            val sendCall = rpcMutex.withLock {
                recorded.firstOrNull { it.method == "SendUserCascadeMessage" }
            }
            assertNotNull(sendCall)
            val sendJson = Json.parseToJsonElement(sendCall.body).jsonObject
            assertEquals("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE", sendJson["deliveryStrategy"]?.jsonPrimitive?.content)
            assertEquals(enqueued.clientMessageId, sendJson["clientMessageId"]?.jsonPrimitive?.content)

            // Simulate full app restart with a brand-new coordinator sharing the same storage
            val (coord2, scope2) = makeConnectedCoordinator(sharedStorage) { method, body ->
                rpcMutex.withLock { recorded.add(RecordedRpc(method, body)) }
                if (method == "DeleteAgentMessage") {
                    deletedOnServer.complete(Unit)
                }
            }
            try {
                coord2.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42101",
                    csrfToken = "csrf-123",
                    hostName = "DevBox",
                )
                coord2.hydratePersistedDeliveryState()

                // Warm cache restored immediately on cold launch before stream arrives
                val restored = coord2.orchestrationStore.queuedMessagesFor(cid)
                assertEquals(1, restored.size)
                assertEquals("Run integration suite next", restored.first().text)

                // Server stream echoes real serverMessageId + another item queued on PC Desktop
                coord2.orchestrationStore.reconcileServerPendingQueuedMessages(
                    cascadeId = cid,
                    serverMessages = listOf(
                        PendingAgentMessage(
                            id = "srv-q-100",
                            cascadeId = cid,
                            text = "Run integration suite next",
                            deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
                            clientMessageId = enqueued.clientMessageId,
                        ),
                        PendingAgentMessage(
                            id = "srv-q-101",
                            cascadeId = cid,
                            text = "Queued from PC desktop",
                            deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
                        ),
                    ),
                )
                val synced = coord2.orchestrationStore.queuedMessagesFor(cid)
                assertEquals(2, synced.size)
                assertEquals("srv-q-100", synced[0].serverMessageId)
                assertEquals("srv-q-101", synced[1].serverMessageId)
                assertEquals("Queued from PC desktop", synced[1].text)

                // Server-backed items must NOT be double-sent by phone idle auto-flush!
                coord2.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "Now Idle",
                        workspaceUri = "file:///Users/dev/demo",
                        status = CortexStepStatus.DONE,
                        stepCount = 3,
                    )
                )
                assertNull(coord2.flushNextQueuedMessageIfIdle(cascadeId = cid))

                // Unsending a server-backed item calls DeleteAgentMessage with the server messageId
                val tombstone = coord2.unsendQueuedMessage(synced[1].id)
                assertNotNull(tombstone)
                withContext(Dispatchers.Default) { withTimeout(5_000L) { deletedOnServer.await() } }
                val deleteCall = rpcMutex.withLock {
                    recorded.lastOrNull { it.method == "DeleteAgentMessage" }
                }
                assertNotNull(deleteCall)
                val deleteJson = Json.parseToJsonElement(deleteCall.body).jsonObject
                assertEquals("srv-q-101", deleteJson["messageId"]?.jsonPrimitive?.content)
                assertEquals(cid, deleteJson["recipient"]?.jsonPrimitive?.content)
            } finally {
                scope2.cancel()
            }
        } finally {
            scope1.cancel()
        }
    }

    @Test
    fun serverPendingSteerProjectsAfterRestartAndDeduplicatesOnceConfirmed() = runTest {
        val storage = InMemoryProjectionStorage()
        val (coord, coordScope) = makeConnectedCoordinator(storage)
        try {
            val cid = "srv-conv-steer-1"
            val initialSteps = listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Fix build error",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.IN_PROGRESS,
                    fallbackSummary = "Running tests",
                ),
            )
            coord.chatStore.applyLiveSteps(cascadeId = cid, steps = initialSteps, isSnapshotComplete = true)

            // After app restart (no local optimistic turns in RAM), server stream reports pending Steer (field 20)
            val changed = coord.chatStore.applyServerPendingSteerMessages(
                cascadeId = cid,
                pendingSteers = listOf(
                    PendingAgentMessage(
                        id = "srv-steer-9",
                        cascadeId = cid,
                        text = "Also check dark mode",
                        deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
                        clientMessageId = "cli-steer-9",
                        createdAtEpochMs = 1_750_000_010_000L,
                    ),
                ),
            )
            assertTrue(changed)
            val stepsWithSteer = coord.chatStore.state.value.stepsByCascadeId[cid].orEmpty()
            assertEquals(3, stepsWithSteer.size)
            val steerBubble = stepsWithSteer.last()
            assertEquals(CortexStepType.USER_INPUT, steerBubble.type)
            assertEquals("Also check dark mode", steerBubble.userInput)
            assertEquals(MessageDeliveryStrategy.NEXT_INVOCATION, steerBubble.deliveryStrategy)
            assertEquals("srv-steer-9", steerBubble.serverMessageId)
            assertTrue(steerBubble.isOptimisticLocal)

            // Once server commits the Steer into trajectory.steps and clears pending_agent_messages, zero duplicates!
            val confirmedSteps = initialSteps + CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Also check dark mode",
                clientMessageId = "cli-steer-9",
                deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
                createdAtEpochMs = 1_750_000_012_000L,
            )
            coord.chatStore.applyLiveSteps(cascadeId = cid, steps = confirmedSteps, isSnapshotComplete = true)
            // Even before pending_agent_messages clears, clientMessageId prevents duplicate bubbles!
            val stepsBeforePendingClear = coord.chatStore.state.value.stepsByCascadeId[cid].orEmpty()
            assertEquals(3, stepsBeforePendingClear.size)
            assertFalse(stepsBeforePendingClear.last().isOptimisticLocal)

            coord.chatStore.applyServerPendingSteerMessages(cascadeId = cid, pendingSteers = emptyList())
            assertEquals(3, coord.chatStore.state.value.stepsByCascadeId[cid].orEmpty().size)
        } finally {
            coordScope.cancel()
        }
    }

    @Test
    fun editAndSteerPromotionSyncServerBackedQueueAndLocalFallbackFlushesWhenIdle() = runTest {
        val storage = InMemoryProjectionStorage()
        val cid = "srv-conv-edit-steer-1"
        val rpcMutex = Mutex()
        val recorded = mutableListOf<RecordedRpc>()
        val editDeletesDone = CompletableDeferred<Unit>()
        val editResendsDone = CompletableDeferred<Unit>()
        val steerDeleteDone = CompletableDeferred<Unit>()
        var deleteCount = 0
        var whenIdleSendCount = 0

        val (coord, coordScope) = makeConnectedCoordinator(storage) { method, body ->
            rpcMutex.withLock {
                recorded.add(RecordedRpc(method, body))
                if (method == "DeleteAgentMessage") {
                    deleteCount += 1
                    if (deleteCount >= 2) editDeletesDone.complete(Unit)
                    if (body.contains("srv-q-steer-target")) steerDeleteDone.complete(Unit)
                }
                if (method == "SendUserCascadeMessage" && body.contains("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE")) {
                    whenIdleSendCount += 1
                    if (whenIdleSendCount >= 2) editResendsDone.complete(Unit)
                }
            }
        }
        try {
            coord.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42101",
                csrfToken = "csrf-123",
                hostName = "DevBox",
            )
            coord.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cid,
                    title = "Busy Run",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 2,
                )
            )
            coord.chatStore.setActiveCascade(cid)
            coord.chatStore.applyLiveSteps(
                cascadeId = cid,
                steps = listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Start task",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = CortexStepType.RUN_COMMAND,
                        status = CortexStepStatus.IN_PROGRESS,
                    ),
                ),
                isSnapshotComplete = true,
            )

            // Seed two server-backed queued items from StreamAgentStateUpdates
            coord.orchestrationStore.reconcileServerPendingQueuedMessages(
                cascadeId = cid,
                serverMessages = listOf(
                    PendingAgentMessage(
                        id = "srv-q-1",
                        cascadeId = cid,
                        text = "First queued",
                        deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
                    ),
                    PendingAgentMessage(
                        id = "srv-q-2",
                        cascadeId = cid,
                        text = "Second queued",
                        deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
                    ),
                ),
            )
            val beforeEdit = coord.orchestrationStore.queuedMessagesFor(cid)
            assertEquals(2, beforeEdit.size)

            // Begin editing item 0 -> immediately withdraws srv-q-1 & srv-q-2 from server so PC/Cloud cannot preempt!
            coord.beginEditingQueuedMessage(beforeEdit[0].id)
            withContext(Dispatchers.Default) { withTimeout(5_000L) { editDeletesDone.await() } }
            val deletesWhileEditing = rpcMutex.withLock { recorded.filter { it.method == "DeleteAgentMessage" } }
            assertTrue(deletesWhileEditing.any { it.body.contains("srv-q-1") })
            assertTrue(deletesWhileEditing.any { it.body.contains("srv-q-2") })

            // Commit edit -> re-enqueues edited item 0 + trailing item 1 as WHEN_IDLE in exact order
            assertTrue(coord.commitEditingQueuedMessage("First edited") is QueuedMessageEditOutcome.Updated)
            withContext(Dispatchers.Default) { withTimeout(5_000L) { editResendsDone.await() } }

            val afterEditRpcs = rpcMutex.withLock { recorded.toList() }
            val whenIdleSends = afterEditRpcs.filter {
                it.method == "SendUserCascadeMessage" && it.body.contains("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE")
            }
            assertEquals(2, whenIdleSends.size)
            assertTrue(whenIdleSends[0].body.contains("First edited"))
            assertTrue(whenIdleSends[1].body.contains("Second queued"))

            // Re-seed one server-backed item and promote it via Send Now (Steer -> NEXT_INVOCATION + DeleteAgentMessage)
            coord.orchestrationStore.reconcileServerPendingQueuedMessages(
                cascadeId = cid,
                serverMessages = listOf(
                    PendingAgentMessage(
                        id = "srv-q-steer-target",
                        cascadeId = cid,
                        text = "Urgent steer",
                        deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
                    ),
                ),
            )
            val target = coord.orchestrationStore.queuedMessagesFor(cid).single()
            coord.steerQueuedMessage(queuedId = target.id)
            withContext(Dispatchers.Default) { withTimeout(5_000L) { steerDeleteDone.await() } }

            val steerRpcs = rpcMutex.withLock { recorded.toList() }
            assertTrue(
                steerRpcs.any {
                    it.method == "SendUserCascadeMessage" &&
                        it.body.contains("Urgent steer") &&
                        it.body.contains("MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION")
                }
            )
            assertTrue(
                steerRpcs.any {
                    it.method == "DeleteAgentMessage" && it.body.contains("srv-q-steer-target")
                }
            )

            // Verify a local-only offline queued item STILL flushes via flushNextQueuedMessageIfIdle once idle
            val idleCid = "srv-conv-offline-fallback-1"
            val localOnly = assertNotNull(
                coord.orchestrationStore.enqueueFollowUp(
                    cascadeId = idleCid,
                    text = "Offline fallback item",
                )
            )
            assertFalse(localOnly.isServerBacked)
            coord.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = idleCid,
                    title = "Idle Run",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                )
            )
            coord.chatStore.applyLiveSteps(
                cascadeId = idleCid,
                steps = listOf(
                    CascadeStep(
                        cascadeId = idleCid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Initial task",
                    ),
                    CascadeStep(
                        cascadeId = idleCid,
                        stepIndex = 1,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        fallbackSummary = "All done",
                    ),
                ),
                isSnapshotComplete = true,
            )
            val flushed = coord.flushNextQueuedMessageIfIdle(cascadeId = idleCid)
            assertNotNull(flushed)
            assertTrue(coord.orchestrationStore.queuedMessagesFor(idleCid).isEmpty())
            val finalRpcs = rpcMutex.withLock { recorded.toList() }
            assertTrue(
                finalRpcs.any {
                    it.method == "SendUserCascadeMessage" && it.body.contains("Offline fallback item")
                }
            )
        } finally {
            coordScope.cancel()
        }
    }

    @Test
    fun cancelAndUnsendDuringEditWithdrawsAndRestoresServerQueueOrder() = runTest {
        val storage = InMemoryProjectionStorage()
        val cid = "srv-conv-edit-cancel-1"
        val rpcMutex = Mutex()
        val recorded = mutableListOf<RecordedRpc>()
        val firstWithdrawDone = CompletableDeferred<Unit>()
        val cancelRestoreDone = CompletableDeferred<Unit>()
        val secondWithdrawDone = CompletableDeferred<Unit>()
        val unsendTrailingRestoreDone = CompletableDeferred<Unit>()
        var deleteCount = 0
        var whenIdleCount = 0

        val (coord, coordScope) = makeConnectedCoordinator(storage) { method, body ->
            rpcMutex.withLock {
                recorded.add(RecordedRpc(method, body))
                if (method == "DeleteAgentMessage") {
                    deleteCount += 1
                    if (deleteCount >= 2) firstWithdrawDone.complete(Unit)
                    if (deleteCount >= 4) secondWithdrawDone.complete(Unit)
                }
                if (method == "SendUserCascadeMessage" && body.contains("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE")) {
                    whenIdleCount += 1
                    if (whenIdleCount >= 2) cancelRestoreDone.complete(Unit)
                    if (whenIdleCount >= 3) unsendTrailingRestoreDone.complete(Unit)
                }
            }
        }
        try {
            coord.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42101",
                csrfToken = "csrf-123",
                hostName = "DevBox",
            )
            coord.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cid,
                    title = "Busy Run",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 2,
                )
            )
            coord.chatStore.setActiveCascade(cid)

            coord.orchestrationStore.reconcileServerPendingQueuedMessages(
                cascadeId = cid,
                serverMessages = listOf(
                    PendingAgentMessage(id = "srv-c-1", cascadeId = cid, text = "Alpha", deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE),
                    PendingAgentMessage(id = "srv-c-2", cascadeId = cid, text = "Beta", deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE),
                ),
            )
            val initial = coord.orchestrationStore.queuedMessagesFor(cid)
            assertEquals(2, initial.size)

            // 1. Begin editing Alpha -> withdraws both srv-c-1 and srv-c-2 from server immediately
            coord.beginEditingQueuedMessage(initial[0].id)
            withContext(Dispatchers.Default) { withTimeout(5_000L) { firstWithdrawDone.await() } }

            // 2. Cancel editing -> re-enqueues Alpha then Beta in exact original order
            coord.cancelEditingQueuedMessage()
            withContext(Dispatchers.Default) { withTimeout(5_000L) { cancelRestoreDone.await() } }
            val restoredSends = rpcMutex.withLock {
                recorded.filter { it.method == "SendUserCascadeMessage" && it.body.contains("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE") }
            }
            assertEquals(2, restoredSends.size)
            assertTrue(restoredSends[0].body.contains("Alpha"))
            assertTrue(restoredSends[1].body.contains("Beta"))

            // 3. Re-seed server IDs, begin editing Alpha again, then unsend Alpha -> only Beta is re-enqueued!
            coord.orchestrationStore.reconcileServerPendingQueuedMessages(
                cascadeId = cid,
                serverMessages = listOf(
                    PendingAgentMessage(id = "srv-c-3", cascadeId = cid, text = "Alpha", deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE, clientMessageId = coord.orchestrationStore.queuedMessagesFor(cid)[0].clientMessageId),
                    PendingAgentMessage(id = "srv-c-4", cascadeId = cid, text = "Beta", deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE, clientMessageId = coord.orchestrationStore.queuedMessagesFor(cid)[1].clientMessageId),
                ),
            )
            val beforeUnsend = coord.orchestrationStore.queuedMessagesFor(cid)
            coord.beginEditingQueuedMessage(beforeUnsend[0].id)
            withContext(Dispatchers.Default) { withTimeout(5_000L) { secondWithdrawDone.await() } }
            assertNotNull(coord.unsendQueuedMessage(beforeUnsend[0].id))
            withContext(Dispatchers.Default) { withTimeout(5_000L) { unsendTrailingRestoreDone.await() } }

            val allWhenIdle = rpcMutex.withLock {
                recorded.filter { it.method == "SendUserCascadeMessage" && it.body.contains("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE") }
            }
            assertEquals(3, allWhenIdle.size)
            assertTrue(allWhenIdle[2].body.contains("Beta"))
            assertEquals(listOf("Beta"), coord.orchestrationStore.queuedMessagesFor(cid).map { it.text })
        } finally {
            coordScope.cancel()
        }
    }

    @Test
    fun unsendBeforeServerEchoSurvivesInterveningEmptyFramesAndCrossCascadeUpdatesAndDeletesLateEchoWithoutClientId() = runTest {
        val storage = InMemoryProjectionStorage()
        val cid = "srv-conv-unsend-race-1"
        val otherCid = "srv-conv-other-2"
        val rpcMutex = Mutex()
        val deletedIds = mutableListOf<String>()
        val sentWhenIdle = CompletableDeferred<Unit>()
        val deletedLateEcho = CompletableDeferred<Unit>()

        val (coord, coordScope) = makeConnectedCoordinator(storage) { method, body ->
            if (method == "SendUserCascadeMessage" && body.contains("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE")) {
                sentWhenIdle.complete(Unit)
            }
            if (method == "DeleteAgentMessage") {
                val msgId = Json.parseToJsonElement(body).jsonObject["messageId"]?.jsonPrimitive?.content.orEmpty()
                rpcMutex.withLock { deletedIds.add(msgId) }
                if (msgId == "srv-late-echo-99") {
                    deletedLateEcho.complete(Unit)
                }
            }
        }
        try {
            coord.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42101",
                csrfToken = "csrf-123",
                hostName = "DevBox",
            )
            coord.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cid,
                    title = "Active Run",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 2,
                )
            )
            coord.chatStore.setActiveCascade(cid)

            val enqueued = assertNotNull(
                coord.enqueueFollowUpMessage(cascadeId = cid, text = "输入框残影是什么问题")
            )
            withContext(Dispatchers.Default) { withTimeout(5_000L) { sentWhenIdle.await() } }

            // User unsends BEFORE StreamAgentStateUpdates has echoed serverMessageId!
            assertNotNull(coord.unsendQueuedMessage(enqueued.id))
            assertTrue(coord.orchestrationStore.queuedMessagesFor(cid).isEmpty())

            // Intervening empty frame for the same cascade + frame for another cascade MUST NOT wipe the pending delete!
            val emptySame = coord.reconcilePendingAgentMessagesFromStream(
                cascadeId = cid,
                serverMessages = emptyList(),
                isCloud = false,
                instanceUuidOverride = null,
            )
            assertTrue(emptySame.visibleMessages.isEmpty())
            val emptyOther = coord.reconcilePendingAgentMessagesFromStream(
                cascadeId = otherCid,
                serverMessages = emptyList(),
                isCloud = false,
                instanceUuidOverride = null,
            )
            assertTrue(emptyOther.visibleMessages.isEmpty())

            // Server later echoes the item WITHOUT clientMessageId AND even classified as NEXT_INVOCATION (Steer):
            // it MUST be suppressed from both Steer and Queue AND deleted on the server via DeleteAgentMessage!
            val lateEcho = coord.reconcilePendingAgentMessagesFromStream(
                cascadeId = cid,
                serverMessages = listOf(
                    PendingAgentMessage(
                        id = "srv-late-echo-99",
                        cascadeId = cid,
                        text = "输入框残影是什么问题",
                        deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
                        clientMessageId = null,
                    )
                ),
                isCloud = false,
                instanceUuidOverride = null,
            )
            assertTrue(lateEcho.visibleMessages.isEmpty(), "Unsent message must not reappear as Steer or Queue")
            assertTrue(coord.orchestrationStore.queuedMessagesFor(cid).isEmpty())

            withContext(Dispatchers.Default) { withTimeout(5_000L) { deletedLateEcho.await() } }
            val recordedDeletes = rpcMutex.withLock { deletedIds.toList() }
            assertEquals(listOf("srv-late-echo-99"), recordedDeletes)
        } finally {
            coordScope.cancel()
        }
    }

    @Test
    fun deliberateIdenticalRequeueAfterUnsendIsNotFalselyDeletedByTextFallback() = runTest {
        val storage = InMemoryProjectionStorage()
        val cid = "srv-conv-requeue-same-text"
        val rpcMutex = Mutex()
        val deletedIds = mutableListOf<String>()
        val firstSent = CompletableDeferred<Unit>()
        val secondSent = CompletableDeferred<Unit>()
        var sendCount = 0

        val (coord, coordScope) = makeConnectedCoordinator(storage) { method, body ->
            if (method == "SendUserCascadeMessage" && body.contains("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE")) {
                sendCount += 1
                if (sendCount == 1) firstSent.complete(Unit) else secondSent.complete(Unit)
            }
            if (method == "DeleteAgentMessage") {
                val msgId = Json.parseToJsonElement(body).jsonObject["messageId"]?.jsonPrimitive?.content.orEmpty()
                rpcMutex.withLock { deletedIds.add(msgId) }
            }
        }
        try {
            coord.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42101",
                csrfToken = "csrf-123",
                hostName = "DevBox",
            )
            coord.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cid,
                    title = "Active Run",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 2,
                )
            )
            coord.chatStore.setActiveCascade(cid)

            val first = assertNotNull(coord.enqueueFollowUpMessage(cascadeId = cid, text = "Run lint"))
            withContext(Dispatchers.Default) { withTimeout(5_000L) { firstSent.await() } }
            assertNotNull(coord.unsendQueuedMessage(first.id))

            // User deliberately queues the exact same text again -> must disarm text-fallback on first!
            val second = assertNotNull(coord.enqueueFollowUpMessage(cascadeId = cid, text = "Run lint"))
            withContext(Dispatchers.Default) { withTimeout(5_000L) { secondSent.await() } }

            // Server echoes the second item without clientMessageId: it must survive and bind to `second`.
            val outcome = coord.reconcilePendingAgentMessagesFromStream(
                cascadeId = cid,
                serverMessages = listOf(
                    PendingAgentMessage(
                        id = "srv-second-1",
                        cascadeId = cid,
                        text = "Run lint",
                        deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
                        clientMessageId = null,
                    )
                ),
                isCloud = false,
                instanceUuidOverride = null,
            )
            assertEquals(1, outcome.visibleMessages.size)
            val queuedNow = coord.orchestrationStore.queuedMessagesFor(cid)
            assertEquals(1, queuedNow.size)
            assertEquals(second.id, queuedNow[0].id)
            assertEquals("srv-second-1", queuedNow[0].serverMessageId)
            assertTrue(rpcMutex.withLock { deletedIds.isEmpty() })
        } finally {
            coordScope.cancel()
        }
    }
}
