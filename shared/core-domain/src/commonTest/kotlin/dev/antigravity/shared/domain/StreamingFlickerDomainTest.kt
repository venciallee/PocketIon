package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ErrorMessagePayload
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamingFlickerDomainTest {

    private fun makeSummary(
        cascadeId: String = "cas-flicker-domain",
        status: CortexStepStatus = CortexStepStatus.IN_PROGRESS,
        stepCount: Int = 8,
        originInstanceUuid: String = "inst-active",
        originHostName: String = "dev-host-a",
        hasExplicitStatus: Boolean = true,
        updatedAtEpochMs: Long = 1_700_000_000_000L,
    ): CascadeSummary = CascadeSummary(
        cascadeId = cascadeId,
        title = "Streaming Flicker Domain Test",
        projectSlug = "sample-repo",
        workspaceUri = "file:///Users/dev/sample-repo",
        branchName = "main",
        status = status,
        stepCount = stepCount,
        updatedAtEpochMs = updatedAtEpochMs,
        originInstanceUuid = originInstanceUuid,
        originHostName = originHostName,
        hasExplicitStatus = hasExplicitStatus,
    )

    private suspend fun makeCoordinator(
        initialSummary: CascadeSummary,
    ): Pair<AntigravityCoreCoordinator, HttpClient> {
        val mockHttp = HttpClient(
            MockEngine {
                respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val secrets = InMemorySecretStore()
        secrets.saveCredentials(
            SavedBackendCredentials(
                endpointUrlString = "http://localhost:42111",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                hostname = "dev-host-a",
                resolvedInstanceUuid = "inst-active",
            ),
        )
        val coordinator = AntigravityCoreCoordinator(
            secretStore = secrets,
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host.copy(isOnline = true),
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = mockHttp,
                )
            },
        )
        coordinator.restoreSavedSession(startSummaryStream = false)
        coordinator.conversationSyncStore.upsertSummary(initialSummary)
        coordinator.chatStore.setActiveCascade(initialSummary.cascadeId)
        return coordinator to mockHttp
    }

    @Test
    fun mergeIncomingSummaryProtectsAgainstPeerIdleAndOmittedStatus() = runTest {
        val syncStore = ConversationSyncStore(
            scope = this,
            projectionStorage = InMemoryProjectionStorage(),
        )
        val existing = makeSummary(
            status = CortexStepStatus.IN_PROGRESS,
            stepCount = 10,
            originInstanceUuid = "inst-active",
            originHostName = "dev-host-a",
            hasExplicitStatus = true,
        )

        // (a) Different-origin peer reporting IDLE/DONE at equal or lower stepCount must not clobber IN_PROGRESS.
        val peerIdle = makeSummary(
            status = CortexStepStatus.UNSPECIFIED,
            stepCount = 10,
            originInstanceUuid = "inst-peer",
            originHostName = "dev-host-b",
            hasExplicitStatus = true,
            updatedAtEpochMs = existing.updatedAtEpochMs + 1_000L,
        )
        val mergedPeer = syncStore.mergeIncomingSummary(existing, peerIdle)
        assertEquals(CortexStepStatus.IN_PROGRESS, mergedPeer.status)
        assertEquals("inst-active", mergedPeer.originInstanceUuid)
        assertEquals("dev-host-a", mergedPeer.originHostName)

        // (b) Partial summary delta omitting status (even from same origin) must not clobber IN_PROGRESS.
        val omittedStatus = makeSummary(
            status = CortexStepStatus.UNSPECIFIED,
            stepCount = 11,
            originInstanceUuid = "inst-active",
            originHostName = "dev-host-a",
            hasExplicitStatus = false,
            updatedAtEpochMs = existing.updatedAtEpochMs + 2_000L,
        )
        val mergedOmitted = syncStore.mergeIncomingSummary(existing, omittedStatus)
        assertEquals(CortexStepStatus.IN_PROGRESS, mergedOmitted.status)
        assertTrue(mergedOmitted.hasExplicitStatus)

        // Explicit DONE from same origin transitions cleanly to DONE.
        val sameOriginDone = makeSummary(
            status = CortexStepStatus.DONE,
            stepCount = 11,
            originInstanceUuid = "inst-active",
            originHostName = "dev-host-a",
            hasExplicitStatus = true,
            updatedAtEpochMs = existing.updatedAtEpochMs + 3_000L,
        )
        val mergedDone = syncStore.mergeIncomingSummary(existing, sameOriginDone)
        assertEquals(CortexStepStatus.DONE, mergedDone.status)
    }

    @Test
    fun midTurnFailedRunCommandKeepsStreamingActive() = runTest {
        val cid = "cas-midturn-failed-cmd-domain"
        val (coordinator, mockHttp) = makeCoordinator(makeSummary(cascadeId = cid, status = CortexStepStatus.IN_PROGRESS))
        try {
            val steps = listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Run tests",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.ERROR,
                    runCommand = RunCommandPayload(
                        commandId = "cmd-1",
                        commandLine = "gradle test",
                        cwd = "/Users/dev/sample-repo",
                        exitCode = 1,
                    ),
                ),
            )
            coordinator.chatStore.applyLiveSteps(cid, steps)
            assertTrue(coordinator.isCascadeActivelyStreaming(cid))
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))
        } finally {
            coordinator.close()
            mockHttp.close()
        }
    }

    @Test
    fun displayHysteresisReconcilesSynchronouslyWhileRawStreamingDropsImmediately() = runTest {
        val cid = "cas-hysteresis-domain"
        val (coordinator, mockHttp) = makeCoordinator(makeSummary(cascadeId = cid, status = CortexStepStatus.IN_PROGRESS))
        try {
            var fakeNowMs = 1_700_000_000_000L
            coordinator.streamingHysteresisClockMs = { fakeNowMs }
            coordinator.streamingIdleGraceDurationMs = 1_800L

            val midTurnEvidenceSteps = listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Inspect codebase",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.VIEW_FILE,
                    status = CortexStepStatus.DONE,
                ),
            )
            coordinator.chatStore.applyLiveSteps(cid, midTurnEvidenceSteps)

            // 1. Actively streaming while summary is IN_PROGRESS (no manual reconcile needed).
            assertTrue(coordinator.isCascadeActivelyStreaming(cid))
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))
            assertTrue(coordinator.isMidTurnStreamingForComposerDisplay(cid))

            // 2. Transient IDLE blip mid-turn:
            //    - Operational raw `isCascadeActivelyStreaming` drops immediately to `false`.
            //    - Display `isCascadeStreamingForDisplay` is synchronously armed (zero 1-frame flash)
            //      without any explicit LaunchedEffect / manual reconcile call.
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.DONE, stepCount = 9),
            )
            assertFalse(coordinator.isCascadeActivelyStreaming(cid))
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))
            assertTrue(coordinator.isMidTurnStreamingForComposerDisplay(cid))

            fakeNowMs += 900L
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))

            // 3. Past grace deadline -> display drops to false cleanly.
            fakeNowMs += 1_000L
            assertFalse(coordinator.isCascadeStreamingForDisplay(cid))
            assertFalse(coordinator.isMidTurnStreamingForComposerDisplay(cid))

            // 4. Re-enter streaming, then genuine completed PLANNER_RESPONSE -> ZERO-delay drop.
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.IN_PROGRESS, stepCount = 10),
            )
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))
            val completedSteps = midTurnEvidenceSteps + CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Done."),
            )
            coordinator.chatStore.applyLiveSteps(cid, completedSteps)
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.DONE, stepCount = 11),
            )
            assertFalse(coordinator.isCascadeStreamingForDisplay(cid))

            // 5. Re-enter streaming, then ERROR_MESSAGE -> ZERO-delay drop.
            coordinator.chatStore.applyAuthoritativeRollback(
                cascadeId = cid,
                truncatedSteps = midTurnEvidenceSteps,
                newTotalLength = midTurnEvidenceSteps.size,
            )
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.IN_PROGRESS, stepCount = 12),
            )
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))
            val errorSteps = midTurnEvidenceSteps + CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.ERROR_MESSAGE,
                status = CortexStepStatus.ERROR,
                errorMessage = ErrorMessagePayload(message = "Request failed"),
            )
            coordinator.chatStore.applyLiveSteps(cid, errorSteps)
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.ERROR, stepCount = 13),
            )
            assertFalse(coordinator.isCascadeStreamingForDisplay(cid))

            // 6. Re-enter streaming, then WAITING approval -> ZERO-delay drop.
            coordinator.chatStore.applyAuthoritativeRollback(
                cascadeId = cid,
                truncatedSteps = midTurnEvidenceSteps,
                newTotalLength = midTurnEvidenceSteps.size,
            )
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.IN_PROGRESS, stepCount = 14),
            )
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))
            val waitingSteps = midTurnEvidenceSteps + CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.WAITING,
            )
            coordinator.chatStore.applyLiveSteps(cid, waitingSteps)
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.WAITING, stepCount = 15),
            )
            assertFalse(coordinator.isCascadeStreamingForDisplay(cid))

            // 7. Re-enter streaming, then CANCELLED -> ZERO-delay drop.
            coordinator.chatStore.applyAuthoritativeRollback(
                cascadeId = cid,
                truncatedSteps = midTurnEvidenceSteps,
                newTotalLength = midTurnEvidenceSteps.size,
            )
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.IN_PROGRESS, stepCount = 16),
            )
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))
            val cancelledSteps = midTurnEvidenceSteps + CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.CANCELLED,
            )
            coordinator.chatStore.applyLiveSteps(cid, cancelledSteps)
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.CANCELLED, stepCount = 17),
            )
            assertFalse(coordinator.isCascadeStreamingForDisplay(cid))

            // 8. Re-enter streaming, arm grace, then switch active conversation -> ZERO-delay drop.
            coordinator.chatStore.applyAuthoritativeRollback(
                cascadeId = cid,
                truncatedSteps = midTurnEvidenceSteps,
                newTotalLength = midTurnEvidenceSteps.size,
            )
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.IN_PROGRESS, stepCount = 18),
            )
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = cid, status = CortexStepStatus.DONE, stepCount = 19),
            )
            assertTrue(coordinator.isCascadeStreamingForDisplay(cid))
            val otherCid = "cas-other-conversation"
            coordinator.conversationSyncStore.upsertSummary(
                makeSummary(cascadeId = otherCid, status = CortexStepStatus.DONE, stepCount = 2),
            )
            coordinator.chatStore.setActiveCascade(otherCid)
            assertFalse(coordinator.isCascadeStreamingForDisplay(otherCid))
        } finally {
            coordinator.close()
            mockHttp.close()
        }
    }
}
