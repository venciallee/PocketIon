package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImReliabilityAndPriorityTest {

    @Test
    fun ambiguousOnlineSendTimeoutMarksUnknownAndReconcilesWithoutDuplicateExecutionOnRetry() = runTest {
        withContext(Dispatchers.Default) {
        val cid = "cas-ambiguous-504"
        var sendRpcCount = 0
        var desktopActuallyExecuted = false
        val initialStepsJson = """{"steps":[
            {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Initial prompt"}]}},
            {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Done."}}
        ]}"""
        val executedStepsJson = """{"steps":[
            {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Initial prompt"}]}},
            {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Done."}},
            {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Delete temp artifacts"}]}},
            {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Removed."}}
        ]}"""
        val engine = MockEngine { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/SendUserCascadeMessage") -> {
                    sendRpcCount += 1
                    // Desktop received and executed it, but mobile gets a 504 timeout response.
                    desktopActuallyExecuted = true
                    respond("SendUserCascadeMessage timed out", HttpStatusCode.GatewayTimeout)
                }
                path.endsWith("/GetCascadeTrajectorySteps") -> {
                    val accept = req.headers[HttpHeaders.Accept].orEmpty()
                    if (accept.contains("protobuf")) {
                        respond("", HttpStatusCode.NotFound)
                    } else {
                        respond(
                            content = if (desktopActuallyExecuted) executedStepsJson else initialStepsJson,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-host",
                hostname = "demo-mac",
                version = "2.38.0",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42429",
                isOnline = true,
            ),
            csrfToken = "csrf-test",
            httpClientOverride = HttpClient(engine),
        )
        val store = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage())
        store.syncSteps(client = client, cascadeId = cid, knownStepCount = 2)

        val firstOutcome = store.sendMessage(
            client = client,
            cascadeId = cid,
            message = "Delete temp artifacts",
            workspaceUri = "file:///Users/dev/demo",
            isDeviceNetworkReachable = true,
        )
        assertFalse(firstOutcome.dispatchedLive)
        assertFalse(firstOutcome.queuedInOutbox)
        assertTrue(firstOutcome.deliveryOutcomeUnknown, "Mid-flight 504 timeout must mark deliveryOutcomeUnknown=true")
        assertEquals(1, sendRpcCount)
        val failedRecord = store.state.value.lastFailedSendByCascadeId[cid]
        assertEquals(SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION, failedRecord?.deliveryState)

        // User taps Retry -> bounded reconciliation probe discovers Desktop ALREADY executed it -> 0 duplicate sends!
        val retryOutcome = store.retryLastFailedSend(
            client = client,
            cascadeId = cid,
            isDeviceNetworkReachable = true,
        )
        assertTrue(retryOutcome?.dispatchedLive == true, "Reconciled send should resolve cleanly as delivered")
        assertEquals(1, sendRpcCount, "Must NOT re-send duplicate instruction when reconciliation finds it on Desktop")
        assertEquals(null, store.state.value.lastFailedSendByCascadeId[cid])
        client.close()
        }
    }

    @Test
    fun coalescedStreamingDiskPersistenceDefersNonTerminalWritesAndFlushesImmediatelyOnWaiting() = runTest {
        val cid = "cas-coalesce-disk"
        var saveCount = 0
        val delegate = InMemoryProjectionStorage()
        val countingStorage = object : ProjectionStoragePort by delegate {
            override suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>) {
                saveCount += 1
                delegate.saveSteps(cascadeId, steps)
            }
        }
        val store = CascadeChatDomainStore(projectionStorage = countingStorage)
        val runningSteps = listOf(
            CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Run build"),
            CascadeStep(cascadeId = cid, stepIndex = 1, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.IN_PROGRESS, plannerResponse = PlannerResponsePayload("Building...")),
        )
        repeat(5) {
            store.persistLiveStepsSnapshot(cascadeId = cid, steps = runningSteps, coalesceWindowMs = 5_000L)
        }
        assertEquals(0, saveCount, "Rapid non-terminal streaming writes should coalesce instead of writing synchronously 5x")

        // WAITING approval step MUST bypass coalescing and flush immediately.
        val waitingSteps = runningSteps + CascadeStep(
            cascadeId = cid,
            stepIndex = 2,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
        )
        store.persistLiveStepsSnapshot(cascadeId = cid, steps = waitingSteps, coalesceWindowMs = 5_000L)
        assertEquals(1, saveCount, "WAITING approval state must flush immediately to disk")
        store.clear()
    }

    @Test
    fun refetchCostWeightProtectsOfflineDesktopUnreadResultsAheadOfOnlineSessions() {
        val now = 1_800_000_000_000L
        val offlineUnread = ConversationCacheSignals(
            cascadeId = "cas-offline-mac-unread",
            isCompletedUnread = true,
            isOriginHostOffline = true,
            lastRealUserAccessEpochMs = now - 60_000L,
            stepCount = 40,
            estimatedMemoryBytes = 200_000L,
        )
        val onlineUnread = ConversationCacheSignals(
            cascadeId = "cas-online-mac-unread",
            isCompletedUnread = true,
            isOriginHostOffline = false,
            lastRealUserAccessEpochMs = now - 10_000L,
            stepCount = 40,
            estimatedMemoryBytes = 200_000L,
        )
        assertTrue(
            CacheValueTierPolicy.refetchCostWeight(offlineUnread) > CacheValueTierPolicy.refetchCostWeight(onlineUnread),
            "Unread result from sleeping/offline Desktop must carry higher refetch-cost weight",
        )

        val offlineRead = ConversationCacheSignals(
            cascadeId = "cas-offline-read",
            isOriginHostOffline = true,
            lastRealUserAccessEpochMs = now - 3_600_000L,
            stepCount = 20,
            estimatedMemoryBytes = 100_000L,
        )
        val onlineRead = ConversationCacheSignals(
            cascadeId = "cas-online-read",
            isOriginHostOffline = false,
            lastRealUserAccessEpochMs = now - 3_500_000L,
            stepCount = 20,
            estimatedMemoryBytes = 100_000L,
        )
        val plan = CacheValueTierPolicy.planEviction(
            entries = listOf(offlineRead, onlineRead),
            budget = CacheBudgetConfig(
                maxConversations = 1,
                maxTotalEstimatedBytes = 1_000_000L,
                maxSingleSessionBytes = 1_000_000L,
                readSessionTrimSteps = 20,
                protectedSessionTrimSteps = 40,
            ),
            nowEpochMs = now,
        )
        assertEquals(listOf("cas-online-read"), plan.cascadeIdsToEvict)
    }
}
