package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.BrowserUploadInteractionSpec
import dev.antigravity.shared.model.DownloadUrlInteractionSpec
import dev.antigravity.shared.model.FilePermissionInteractionSpec
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.McpToolCallPayload
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.SearchPayload
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ConnectEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** A decision that names a step may only ever act on that step. */
class ApprovalStepIdentityTest {

    @Test
    fun decisionForAnotherStepIsRefusedAndNothingIsSent() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3))

            listOf(InteractionDecision.AllowOnce, InteractionDecision.Reject).forEach { decision ->
                assertFailsWith<AntigravityRpcError.InteractionRejected> {
                    coordinator.resolveWaitingInteraction(CASCADE_ID, stepIndex = 4, decision = decision)
                }
            }

            assertEquals(0, writes.value, "Step 4 was named, so waiting step 3 must stay untouched")
        }
    }

    @Test
    fun decisionForAnotherStepNeverReachesAWaitingSubagent() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3, sourceCascadeId = "subagent-1"))

            assertFailsWith<AntigravityRpcError.InteractionRejected> {
                coordinator.resolveWaitingInteraction(CASCADE_ID, stepIndex = 4, decision = InteractionDecision.Reject)
            }

            assertEquals(0, writes.value)
        }
    }

    @Test
    fun decisionForTheWaitingStepIsSent() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3))

            val payload = coordinator.resolveWaitingInteraction(
                cascadeId = CASCADE_ID,
                stepIndex = 3,
                decision = InteractionDecision.Reject,
            )

            assertEquals(3, payload.stepIndex)
            assertEquals(1, writes.value)
        }
    }

    @Test
    fun decisionIsRefusedWhenMainAgentAndSubagentWaitAtTheSameNumber() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(
                coordinator,
                waitingStep(stepIndex = 5),
                waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1"),
            )

            assertFailsWith<AntigravityRpcError.InteractionRejected> {
                coordinator.resolveWaitingInteraction(CASCADE_ID, stepIndex = 5, decision = InteractionDecision.AllowOnce)
            }

            assertEquals(0, writes.value, "The number alone cannot tell the two requests apart")
        }
    }

    @Test
    fun allowIsSentPromptlyWhenTheConfirmationReadHangs() = runTest {
        withConnectedCoordinator(stepReadDelayMs = 20_000L) { coordinator, writes ->
            val step = waitingStep(stepIndex = 3)
            seedWaitingSteps(coordinator, step)

            val elapsed = measureTime {
                coordinator.resolveWaitingInteraction(
                    cascadeId = CASCADE_ID,
                    stepIndex = 3,
                    decision = InteractionDecision.AllowOnce,
                    stepOverride = step,
                )
            }

            assertEquals(1, writes.value)
            assertTrue(elapsed < 5.seconds, "A hanging read must not hold the decision back (took $elapsed)")
        }
    }

    @Test
    fun homeDecisionForAnotherStepIsNotApplied() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3))

            assertFalse(coordinator.resolveHomeApproval(CASCADE_ID, allow = true, preferredStepIndex = 4))

            assertEquals(0, writes.value)
        }
    }

    @Test
    fun homeDecisionIsRefusedWhenMainAgentAndSubagentWaitAtTheSameNumber() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(
                coordinator,
                waitingStep(stepIndex = 5),
                waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1"),
            )

            assertFailsWith<AntigravityRpcError.InteractionRejected> {
                coordinator.resolveHomeApproval(CASCADE_ID, allow = true, preferredStepIndex = 5)
            }

            assertEquals(0, writes.value)
        }
    }

    @Test
    fun shownRequestIsTheOnlyOneDecided() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            val main = waitingStep(stepIndex = 5)
            val subagent = waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1")
            seedWaitingSteps(coordinator, main, subagent)

            val payload = coordinator.resolveShownApproval(
                cascadeId = CASCADE_ID,
                requestId = ApprovalRequestReference.of(subagent).encoded,
                decision = InteractionDecision.Reject,
            )

            assertEquals("subagent-1", payload.cascadeId)
            assertEquals(1, writes.value)
        }
    }

    @Test
    fun shownRequestIsRefusedWhenAnotherCommandNowWaitsAtItsStep() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            val shown = ApprovalRequestReference.of(waitingStep(stepIndex = 3)).encoded
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3, command = "make clean"))

            listOf(shown, "", null, "$CASCADE_ID||3|short").forEach { requestId ->
                listOf(InteractionDecision.AllowOnce, InteractionDecision.Reject).forEach { decision ->
                    assertFailsWith<AntigravityRpcError> {
                        coordinator.resolveShownApproval(CASCADE_ID, requestId, decision)
                    }
                }
            }

            assertEquals(0, writes.value)
        }
    }

    /** A rewind reuses step numbers, so reading the number again says nothing about the request shown before. */
    @Test
    fun aRecentReadOfAnotherRequestDoesNotConfirmTheShownOne() = runTest {
        listOf(
            permissionStep("read") to permissionStep("delete"),
            waitingStep(stepIndex = 3) to waitingStep(stepIndex = 3, command = "make clean"),
        ).forEach { (shown, waitingNow) ->
            withConnectedCoordinator { coordinator, writes ->
                seedShownAndRead(coordinator, shown = shown, readFromHost = listOf(shown, waitingNow))

                assertFailsWith<AntigravityRpcError> { coordinator.allowShown(shown) }

                assertEquals(0, writes.value)
            }
        }
    }

    @Test
    fun aSlowFailedReadDoesNotLetTheShownCommandThroughOnceAnotherOneWaits() = runTest {
        withConnectedCoordinator(stepReadDelayMs = 4_000L) { coordinator, writes ->
            val shown = waitingStep(stepIndex = 3)
            val waitingNow = waitingStep(stepIndex = 3, command = "make clean")
            seedShownAndRead(coordinator, shown = shown, readFromHost = listOf(shown, waitingNow))

            assertFailsWith<AntigravityRpcError.InteractionRejected> { coordinator.allow(shown) }

            assertEquals(0, writes.value)
        }
    }

    @Test
    fun aStaleCopyOfTheShownRequestDecidesNothingOnceTheListNamesAnotherOne() = runTest {
        listOf(null, "subagent-1").forEach { asker ->
            val shown = waitingStep(stepIndex = 3, sourceCascadeId = asker)
            val waitingNow = waitingStep(stepIndex = 3, sourceCascadeId = asker, command = "make clean")
            withConnectedCoordinator(liveStep = waitingNow) { coordinator, writes ->
                seedStaleCopy(coordinator, stale = shown, listed = waitingNow)

                listOf(InteractionDecision.AllowOnce, InteractionDecision.Reject).forEach { decision ->
                    assertFailsWith<AntigravityRpcError.InteractionRejected> {
                        coordinator.resolveShownApproval(CASCADE_ID, ApprovalRequestReference.of(shown).encoded, decision)
                    }
                }

                assertEquals(0, writes.value, "asked by ${asker ?: "the main agent"}")
            }
        }
    }

    @Test
    fun theShownRequestIsDecidedWhenTheHostStillAsksForItDespiteAStaleCopyOfAnother() = runTest {
        listOf(null, "subagent-1").forEach { asker ->
            val shown = waitingStep(stepIndex = 3, sourceCascadeId = asker)
            val stale = waitingStep(stepIndex = 3, sourceCascadeId = asker, command = "make clean")
            withConnectedCoordinator(liveStep = shown) { coordinator, writes ->
                seedStaleCopy(coordinator, stale = stale, listed = shown)

                val payload = coordinator.allowShown(shown)

                assertEquals(asker ?: CASCADE_ID, payload.cascadeId)
                assertEquals(1, writes.value)
            }
        }
    }

    @Test
    fun aCopyFromBeforeTheStepWaitedDoesNotHoldAllowBack() = runTest {
        withConnectedCoordinator(stepReadDelayMs = 20_000L) { coordinator, writes ->
            val shown = waitingStep(stepIndex = 3)
            seedStaleCopy(coordinator, stale = shown.copy(status = CortexStepStatus.IN_PROGRESS), listed = shown)

            val elapsed = measureTime { coordinator.allowShown(shown) }

            assertEquals(1, writes.value)
            assertTrue(elapsed < 5.seconds, "A step that was still running says nothing about the request (took $elapsed)")
        }
    }

    @Test
    fun aFolderTheListLeftOutDoesNotRefuseTheCommand() = runTest {
        val shown = waitingStep(stepIndex = 3, cwd = "/workspace")
        withConnectedCoordinator(liveStep = waitingStep(stepIndex = 3, cwd = "/demo")) { coordinator, writes ->
            coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(shown))) }

            coordinator.allowShown(shown)

            assertEquals(1, writes.value)
        }
    }

    @Test
    fun aRecentReadOfTheShownCommandNeedsNoFurtherCheck() = runTest {
        val shown = waitingStep(stepIndex = 3)
        withConnectedCoordinator { coordinator, writes ->
            seedShownAndRead(coordinator, shown = shown, readFromHost = listOf(shown))

            coordinator.allowShown(shown)

            assertEquals(1, writes.value)
        }
    }

    /** Nothing on the phone knows about the rewind yet, so only the host can tell the two requests apart. */
    @Test
    fun allowForAFileNeverReachesWhateverWaitsAtItsStepNow() = runTest {
        val shown = fileStep("file:///demo/a.txt")
        val waitingNow = listOf(
            fileStep("file:///demo/b.txt"),
            waitingStep(stepIndex = 5, command = "make clean"),
            permissionStep("write_file"),
        )
        listOf(false, true).forEach { onWeakLink ->
            waitingNow.forEach { live ->
                withConnectedCoordinator(liveStep = live) { coordinator, writes ->
                    if (onWeakLink) coordinator.weakenLink()
                    coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(shown))) }

                    assertFailsWith<AntigravityRpcError> { coordinator.allowShown(shown) }
                    if (!onWeakLink) assertFailsWith<AntigravityRpcError> { coordinator.allow(shown) }

                    assertEquals(0, writes.value, "weak link: $onWeakLink, waiting now: ${live.effectiveRequestedInteraction}")
                }
            }
        }
    }

    @Test
    fun allowForAFileIsSentWhenTheHostStillAsksForIt() = runTest {
        listOf(false, true).forEach { onWeakLink ->
            listOf(null, "subagent-1").forEach { asker ->
                val shown = fileStep("file:///demo/a.txt", sourceCascadeId = asker)
                withConnectedCoordinator(liveStep = shown) { coordinator, writes ->
                    if (onWeakLink) coordinator.weakenLink()
                    coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(shown))) }

                    assertEquals(asker ?: CASCADE_ID, coordinator.allowShown(shown).cascadeId)

                    assertEquals(1, writes.value)
                }
            }
        }
    }

    @Test
    fun aSubagentsFileIsNotAllowedOnceAnotherOneWaits() = runTest {
        val shown = fileStep("file:///demo/a.txt", sourceCascadeId = "subagent-1")
        val waitingNow = fileStep("file:///demo/b.txt", sourceCascadeId = "subagent-1")
        withConnectedCoordinator(liveStep = waitingNow) { coordinator, writes ->
            coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(shown))) }
            assertFailsWith<AntigravityRpcError> { coordinator.allowShown(shown) }

            seedStaleCopy(coordinator, stale = shown, listed = waitingNow)
            assertFailsWith<AntigravityRpcError> { coordinator.allow(shown) }

            assertEquals(0, writes.value)
        }
    }

    /** The host confirmed the request a moment ago; an old copy on the phone must not make it answer twice. */
    @Test
    fun oneAnswerFromTheHostIsEnough() = runTest {
        listOf(waitingStep(stepIndex = 3), fileStep("file:///demo/a.txt")).forEach { shown ->
            withConnectedCoordinator(liveStep = shown, liveReads = 1) { coordinator, writes ->
                seedStaleCopy(coordinator, stale = shown.copy(status = CortexStepStatus.DONE), listed = shown)

                coordinator.allowShown(shown)

                assertEquals(1, writes.value)
            }
        }
    }

    /** The answer is for the tap it was asked for: by the next one the agent may have moved on. */
    @Test
    fun anAnswerFromTheHostCountsForOneDecision() = runTest {
        val shown = fileStep("file:///demo/a.txt")
        withConnectedCoordinator(liveStep = shown, laterLiveStep = fileStep("file:///demo/b.txt")) { coordinator, writes ->
            fun list() = coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(shown))) }
            list()
            coordinator.allow(shown)
            list()
            assertFailsWith<AntigravityRpcError> { coordinator.allow(shown) }

            assertEquals(1, writes.value)
        }
    }

    /** The chat read the request a moment ago, but the host does not compare files, so it has to be asked again. */
    @Test
    fun aRecentReadDoesNotConfirmAFile() = runTest {
        listOf(null, "subagent-1").forEach { asker ->
            val shown = fileStep("file:///demo/a.txt", asker)
            withConnectedCoordinator(liveStep = fileStep("file:///demo/b.txt", asker)) { coordinator, writes ->
                if (asker == null) {
                    seedShownAndRead(coordinator, shown, readFromHost = listOf(shown))
                } else {
                    seedStaleCopy(coordinator, stale = shown, listed = shown)
                }

                assertFailsWith<AntigravityRpcError> { coordinator.allow(shown) }

                assertEquals(0, writes.value, "asked by: $asker")
            }
        }
    }

    /** The finger was already on its way when the sync put another request under it. */
    @Test
    fun aRequestThatTheSyncReplacedIsNotAllowedAtOnce() = runTest {
        listOf(
            fileStep("file:///demo/a.txt") to fileStep("file:///demo/b.txt"),
            fileStep("file:///demo/a.txt", "subagent-1") to fileStep("file:///demo/b.txt", "subagent-1"),
            waitingStep(stepIndex = 5) to waitingStep(stepIndex = 5, command = "make clean"),
        ).map { (shown, waitingNow) ->
            launch {
                withConnectedCoordinator(liveStep = waitingNow) { coordinator, writes ->
                    seedStaleCopy(coordinator, stale = shown, listed = shown)
                    seedStaleCopy(coordinator, stale = waitingNow, listed = waitingNow)

                    assertFailsWith<AntigravityRpcError> { coordinator.allow(waitingNow) }
                    assertEquals(0, writes.value, "${waitingNow.effectiveRequestedInteraction}")

                    delay(AntigravityCoreCoordinator.UNREAD_REQUEST_HOLD_MS)
                    coordinator.allow(waitingNow)
                    assertEquals(1, writes.value)
                }
            }
        }.joinAll()
    }

    /** The conversation list replaces the requests of subagents too, and other conversations change meanwhile. */
    @Test
    fun aSubagentsRequestThatTheListReplacedIsNotAllowedAtOnce() = runTest {
        val shown = fileStep("file:///demo/a.txt", "subagent-1")
        val waitingNow = fileStep("file:///demo/b.txt", "subagent-1")
        withConnectedCoordinator(liveStep = waitingNow) { coordinator, writes ->
            listOf(shown, waitingNow).forEach { step ->
                val listed = summary(stepCount = 6, waiting = listOf(step))
                coordinator.conversationSyncStore.updateSummaries { listOf(listed) }
                coordinator.chatStore.syncSubagentWaitingStepsFromSummaries(listOf(listed))
                coordinator.chatStore.applyLiveSteps("another-conversation", listOf(step.copy(cascadeId = "another-conversation", sourceCascadeId = null)))
            }

            assertFailsWith<AntigravityRpcError> { coordinator.allow(waitingNow) }

            assertEquals(0, writes.value)
        }
    }

    /** The list can lack the owner of a conversation, but the decision still goes to the connected host. */
    @Test
    fun aFileCanBeAllowedWhenTheListDoesNotNameTheHost() = runTest {
        val shown = fileStep("file:///demo/a.txt")
        listOf(shown to 1, fileStep("file:///demo/b.txt") to 0).forEach { (live, expectedWrites) ->
            withConnectedCoordinator(liveStep = live) { coordinator, writes ->
                val listed = summary(stepCount = 6, waiting = listOf(shown)).copy(originInstanceUuid = null)
                coordinator.conversationSyncStore.updateSummaries { listOf(listed) }

                val result = runCatching { coordinator.allow(shown) }

                assertEquals(expectedWrites, writes.value, "${result.exceptionOrNull()}")
            }
        }
    }

    @Test
    fun theSameRequestReadAgainCanBeAllowedAtOnce() = runTest {
        val shown = fileStep("file:///demo/a.txt")
        withConnectedCoordinator(liveStep = shown) { coordinator, writes ->
            seedStaleCopy(coordinator, stale = shown, listed = shown)
            seedStaleCopy(coordinator, stale = shown.copy(toolSummary = "Read again"), listed = shown)

            coordinator.allow(shown)

            assertEquals(1, writes.value)
        }
    }

    /** Being told to look again only helps when the screen then shows what the host waits for. */
    @Test
    fun aRefusalShowsTheRequestThatWaitsNow() = runTest {
        val fromOutside: suspend (AntigravityCoreCoordinator, CascadeStep) -> Unit = { it, shown -> it.allowShown(shown) }
        val inChat: suspend (AntigravityCoreCoordinator, CascadeStep) -> Unit = { it, shown -> it.allow(shown) }
        val command = waitingStep(stepIndex = 5)
        val otherCommand = waitingStep(stepIndex = 5, command = "make clean")
        listOf(
            Triple(fileStep("file:///demo/a.txt"), fileStep("file:///demo/b.txt"), fromOutside),
            Triple(fileStep("file:///demo/a.txt"), fileStep("file:///demo/b.txt"), inChat),
            Triple(fileStep("file:///demo/a.txt", "subagent-1"), fileStep("file:///demo/b.txt", "subagent-1"), fromOutside),
            Triple(command, otherCommand, inChat),
        ).map { (shown, waitingNow, allow) ->
            launch {
                withConnectedCoordinator(liveStep = waitingNow) { coordinator, writes ->
                    assertRefusalShowsTheCurrentRequest(coordinator, writes, shown, waitingNow, allow)
                }
            }
        }.joinAll()
    }

    private suspend fun assertRefusalShowsTheCurrentRequest(
        coordinator: AntigravityCoreCoordinator,
        writes: MutableStateFlow<Int>,
        shown: CascadeStep,
        waitingNow: CascadeStep,
        allow: suspend (AntigravityCoreCoordinator, CascadeStep) -> Unit,
    ) {
        seedStaleCopy(coordinator, stale = shown, listed = shown)
        assertFailsWith<AntigravityRpcError> { allow(coordinator, shown) }

        val listed = coordinator.syncState.value.summaries.single().pendingWaitingSteps.single()
        val current = assertNotNull(coordinator.waitingStepForConversation(CASCADE_ID, shown.stepIndex))
        listOf(listed, current).forEach {
            assertTrue(ApprovalRequestReference.of(waitingNow).matches(it), "${it.effectiveRequestedInteraction}")
        }
        // The second half of a double tap lands on a request that nobody has read yet.
        assertFailsWith<AntigravityRpcError> { allow(coordinator, current) }
        assertEquals(0, writes.value)
        val told = assertNotNull(coordinator.chatState.value.approvalFailureMessage(CASCADE_ID, current))
        assertTrue("changed" in told, told)

        delay(AntigravityCoreCoordinator.UNREAD_REQUEST_HOLD_MS)
        allow(coordinator, current)
        assertEquals(1, writes.value)
    }

    @Test
    fun aRequestThatJustReplacedAnotherCanBeDeniedAtOnce() = runTest {
        val shown = fileStep("file:///demo/a.txt")
        val waitingNow = fileStep("file:///demo/b.txt")
        withConnectedCoordinator(liveStep = waitingNow) { coordinator, writes ->
            seedStaleCopy(coordinator, stale = shown, listed = shown)
            assertFailsWith<AntigravityRpcError> { coordinator.allow(shown) }

            coordinator.resolveWaitingInteraction(CASCADE_ID, 5, InteractionDecision.Reject, stepOverride = waitingNow)

            assertEquals(1, writes.value)
        }
    }

    private suspend fun AntigravityCoreCoordinator.weakenLink() {
        val client = assertNotNull(connectionStore.activeClient())
        repeat(2) { client.networkQualityTracker.recordRequestOutcome(timedOut = true, targetId = HOST_ID) }
        assertTrue(client.isWeakNetworkLink(HOST_ID))
    }

    private suspend fun AntigravityCoreCoordinator.allowShown(shown: CascadeStep) =
        resolveShownApproval(CASCADE_ID, ApprovalRequestReference.of(shown).encoded, InteractionDecision.AllowOnce)

    /** The iOS app finds the shown request itself and hands the step over. */
    private suspend fun AntigravityCoreCoordinator.allow(shown: CascadeStep) =
        resolveWaitingInteraction(CASCADE_ID, shown.stepIndex, InteractionDecision.AllowOnce, stepOverride = shown)

    /** The open chat still holds [stale] while the newer conversation list names [listed]. */
    private fun seedStaleCopy(coordinator: AntigravityCoreCoordinator, stale: CascadeStep, listed: CascadeStep) {
        coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(listed))) }
        if (stale.isSubagentWaitingStep) {
            coordinator.chatStore.applySubagentWaitingSteps(CASCADE_ID, listOf(stale))
        } else {
            coordinator.chatStore.applyLiveSteps(CASCADE_ID, listOf(stale))
        }
    }

    /** The conversation list still names [shown] while the host was just read, newest answer last. */
    private fun seedShownAndRead(
        coordinator: AntigravityCoreCoordinator,
        shown: CascadeStep,
        readFromHost: List<CascadeStep>,
    ) {
        coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(shown))) }
        readFromHost.forEach { step ->
            coordinator.chatStore.applyLiveSteps(CASCADE_ID, listOf(step))
            coordinator.approvalSyncCoordinator.onStepPageReceived(
                hostId = HOST_ID,
                cascadeId = CASCADE_ID,
                steps = listOf(step),
                coveredStartIndex = step.stepIndex,
                coveredEndExclusive = step.stepIndex + 1,
                totalStepCount = 6,
                generation = 0L,
                source = ApprovalDiscoverySource.BOUNDED_CATCHUP,
            )
        }
    }

    @Test
    fun requestReferenceSurvivesEncodingAndTellsRequestsApart() {
        val main = waitingStep(stepIndex = 5)
        val subagent = waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1")
        val shown = assertNotNull(ApprovalRequestReference.decode(ApprovalRequestReference.of(subagent).encoded))

        assertTrue(shown.matches(subagent))
        assertFalse(shown.matches(main))
        assertFalse(shown.matches(subagent.copy(status = CortexStepStatus.DONE)))
        assertFalse(shown.matches(waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1", command = "make clean")))
        assertNull(ApprovalRequestReference.decode("not a reference"))
    }

    @Test
    fun requestReferenceCoversWhatThePreviewLeavesOut() {
        val command = waitingStep(stepIndex = 5)
        assertTellsApart(command, waitingStep(stepIndex = 5, cwd = "/production"))
        assertTellsApart(mcpStep("""{"table":"drafts"}"""), mcpStep("""{"table":"orders"}"""))
        assertTellsApart(permissionStep("read_file"), permissionStep("write_file"))
    }

    @Test
    fun everyKindOfRequestSaysWhatItIsFor() {
        val requests = listOf(
            waitingStep(stepIndex = 5),
            waitingStep(stepIndex = 5, command = "make clean"),
            permissionStep("read_file"),
            permissionStep("write_file"),
            mcpStep("""{"table":"drafts"}"""),
            mcpStep("""{"table":"orders"}"""),
            fileStep("file:///demo/a.txt"),
            fileStep("file:///demo/b.txt"),
            downloadStep("https://example.com/a.zip"),
            downloadStep("https://example.com/b.zip"),
            uploadStep("a.txt"),
            uploadStep("b.txt"),
            textStep("Type yes to continue"),
            textStep("Type yes to delete everything"),
        )
        requests.forEachIndexed { shownIndex, shown ->
            requests.forEachIndexed { liveIndex, live ->
                val isAnother = shownIndex != liveIndex
                val pair = "${shown.requestedInteraction} -> ${live.requestedInteraction}"
                assertEquals(isAnother, ApprovalRequestReference.isAnotherRequest(expected = shown, live = live), pair)
                assertEquals(isAnother, ApprovalRequestReference.of(shown).isContradictedBy(live), pair)
                assertEquals(!isAnother, ApprovalRequestReference.of(shown).matches(live), pair)
            }
        }
    }

    /** Refused before anything is sent, so only the card can say why the tap did nothing. */
    @Test
    fun anAllowThatIsNotSentSaysWhy() = runTest {
        val shown = fileStep("file:///demo/a.txt")
        withConnectedCoordinator(liveStep = shown, liveReads = 0) { coordinator, writes ->
            seedStaleCopy(coordinator, stale = shown, listed = shown)

            assertFailsWith<AntigravityRpcError> { coordinator.allow(shown) }

            assertEquals(0, writes.value)
            val state = coordinator.chatState.value
            assertNotNull(state.approvalFailureMessage(CASCADE_ID, shown))
            assertFalse(state.isSubmittingApproval(CASCADE_ID, shown))
        }
    }

    /** The computer is away and there is no link at all: the card says so, whichever of the answers was tapped. */
    @Test
    fun anAnswerWithoutALinkSaysWhy() = runTest {
        withContext(Dispatchers.Default) {
            val shown = mcpStep("""{"table":"drafts"}""")
            val computer = RemoteHostInstance(
                instanceId = HOST_ID,
                hostname = "Studio Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$HOST_ID",
                isOnline = false,
            )
            listOf(InteractionDecision.AllowInConversation, InteractionDecision.Reject).forEach { decision ->
                val coordinator = AntigravityCoreCoordinator(
                    autoPreloadConversations = false,
                    enableForegroundHeartbeatLoop = false,
                )
                try {
                    coordinator.isVerificationMode = false
                    coordinator.connectionStore.seedVerificationConnection(
                        activeHost = computer,
                        knownHosts = listOf(computer),
                        statusText = "Offline",
                    )
                    seedStaleCopy(coordinator, stale = shown, listed = shown)

                    assertFailsWith<AntigravityRpcError> {
                        coordinator.resolveWaitingInteraction(CASCADE_ID, shown.stepIndex, decision, stepOverride = shown)
                    }

                    val state = coordinator.chatState.value
                    assertNotNull(state.approvalFailureMessage(CASCADE_ID, shown), "$decision")
                    assertFalse(state.isSubmittingApproval(CASCADE_ID, shown))
                } finally {
                    coordinator.close()
                }
            }
        }
    }

    /** The iOS app hands over the request it made up itself, so both have to make up the same one. */
    @Test
    fun aSearchWithoutARequestIsAskedForLikeOnIos() {
        val live = CascadeStep(
            cascadeId = CASCADE_ID,
            stepIndex = 5,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            search = SearchPayload(query = "token", scopeDirectory = "/demo", matchCount = 0),
        )
        val handedOver = permissionStep("search").let { step ->
            val asked = step.requestedInteraction?.permission?.copy(target = "/demo", reason = "token")
            live.copy(search = null, requestedInteraction = step.requestedInteraction?.copy(permission = asked))
        }
        assertFalse(ApprovalRequestReference.isAnotherRequest(expected = handedOver, live = live))
        assertTrue(ApprovalRequestReference.isAnotherRequest(expected = handedOver, live = permissionStep("write_file")))
        val otherQuery = live.copy(search = SearchPayload(query = "password", scopeDirectory = "/demo", matchCount = 0))
        assertTrue(ApprovalRequestReference.isAnotherRequest(expected = handedOver, live = otherQuery))
    }

    /** Some hosts ask for a tool without naming it; then only the call itself does. */
    @Test
    fun toolsTheRequestDoesNotNameAreToldApart() {
        fun unnamed(tool: String) = mcpStep("{}").copy(
            mcpToolCall = McpToolCallPayload(serverName = "demo-db", toolName = tool),
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.MCP,
                mcpServerName = "mcp-server",
                mcpToolName = "invoke_tool",
            ),
        )
        assertTrue(ApprovalRequestReference.isAnotherRequest(expected = unnamed("list_tables"), live = unnamed("drop_table")))
        assertFalse(ApprovalRequestReference.isAnotherRequest(expected = mcpStep("{}"), live = unnamed("drop_table")))
    }

    @Test
    fun theSameFileWrittenAnotherWayIsTheSameRequest() {
        assertFalse(ApprovalRequestReference.isAnotherRequest(fileStep("/demo/dir"), fileStep("file:///demo/dir/")))
    }

    @Test
    fun aDetailTheHostLeftOutDoesNotMakeItAnotherRequest() {
        val full = waitingStep(stepIndex = 5)
        listOf("", "~", "/workspace").forEach { unknown ->
            val partial = waitingStep(stepIndex = 5, cwd = unknown)
            assertTrue(ApprovalRequestReference.of(partial).matches(full))
            assertTrue(ApprovalRequestReference.of(full).matches(partial))
        }
    }

    /** The iOS app hands over steps without the shown text, which must not block its approvals. */
    @Test
    fun aStepWithoutItsShownTextIsNotAnotherRequest() {
        val kinds = listOf(
            RequestedInteraction.MemberKind.SEND_COMMAND_INPUT,
            RequestedInteraction.MemberKind.READ_URL_CONTENT,
            RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
        )
        kinds.forEach { kind ->
            val live = CascadeStep(
                cascadeId = CASCADE_ID,
                stepIndex = 5,
                type = CortexStepType.GENERIC,
                status = CortexStepStatus.WAITING,
                requestedInteraction = RequestedInteraction(kind = kind, rawSummary = "Type yes to continue"),
            )
            val handedOver = live.copy(requestedInteraction = RequestedInteraction(kind = kind))
            assertFalse(ApprovalRequestReference.isAnotherRequest(expected = handedOver, live = live), "$kind")
        }
        assertFalse(ApprovalRequestReference.isAnotherRequest(mcpStep("{}"), mcpStep("""{"table":"orders"}""")))
    }

    @Test
    fun aDifferentActionIsAnotherRequest() {
        val command = waitingStep(stepIndex = 5)
        listOf(
            waitingStep(stepIndex = 5, command = "make clean"),
            waitingStep(stepIndex = 5, cwd = "/production"),
            permissionStep("write_file"),
            mcpStep("{}"),
        ).forEach { live ->
            assertTrue(ApprovalRequestReference.isAnotherRequest(expected = command, live = live), "$live")
        }
    }

    @Test
    fun onlyAMessageThatWaitsForAGoAheadCountsAsAReview() {
        val review = CascadeStep(
            cascadeId = CASCADE_ID,
            stepIndex = 5,
            type = CortexStepType.NOTIFY_USER,
            status = CortexStepStatus.WAITING,
        )
        assertTrue(review.asksOnlyForReview)

        val url = RequestedInteraction(kind = RequestedInteraction.MemberKind.EXECUTE_URL)
        val unknown = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
            rawMemberKey = "deployInteraction",
        )
        listOf(
            waitingStep(stepIndex = 5),
            mcpStep("{}"),
            permissionStep("write_file"),
            review.copy(type = CortexStepType.GENERIC),
            review.copy(requestedInteraction = url),
            review.copy(requestedInteraction = unknown),
            review.copy(status = CortexStepStatus.DONE),
        ).forEach { assertFalse(it.asksOnlyForReview, "$it") }
    }

    private fun assertTellsApart(shown: CascadeStep, other: CascadeStep) {
        val reference = assertNotNull(ApprovalRequestReference.decode(ApprovalRequestReference.of(shown).encoded))
        assertTrue(reference.matches(shown))
        assertFalse(reference.matches(other))
    }

    private fun mcpStep(arguments: String) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = 5,
        type = CortexStepType.MCP_TOOL_CALL,
        status = CortexStepStatus.WAITING,
        mcpToolCall = McpToolCallPayload(serverName = "demo-db", toolName = "drop_table", argumentsPreview = arguments),
    )

    private fun fileStep(path: String, sourceCascadeId: String? = null) = requestStep(
        RequestedInteraction(
            kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
            filePermission = FilePermissionInteractionSpec(absolutePathUri = path),
        ),
    ).copy(
        type = CortexStepType.VIEW_FILE,
        sourceCascadeId = sourceCascadeId,
        sourceTrajectoryId = sourceCascadeId?.let { "$it-trajectory" },
        sourceStepIndex = sourceCascadeId?.let { 5 },
    )

    private fun downloadStep(url: String) = requestStep(
        RequestedInteraction(
            kind = RequestedInteraction.MemberKind.DOWNLOAD_URL,
            downloadUrl = DownloadUrlInteractionSpec(url = url, origin = "example.com", fileName = "demo.zip"),
        ),
        fallbackSummary = "Download $url",
    )

    private fun uploadStep(fileName: String) = requestStep(
        RequestedInteraction(
            kind = RequestedInteraction.MemberKind.BROWSER_UPLOAD,
            browserUpload = BrowserUploadInteractionSpec(origin = "https://example.com", fileNames = listOf(fileName)),
        ),
        fallbackSummary = "Upload $fileName",
    )

    private fun textStep(text: String) = requestStep(
        RequestedInteraction(kind = RequestedInteraction.MemberKind.SEND_COMMAND_INPUT, rawSummary = text),
    )

    private fun requestStep(request: RequestedInteraction, fallbackSummary: String? = null) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = 5,
        type = CortexStepType.GENERIC,
        status = CortexStepStatus.WAITING,
        requestedInteraction = request,
        fallbackSummary = fallbackSummary,
    )

    private fun permissionStep(action: String) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = 5,
        type = CortexStepType.CODE_ACTION,
        status = CortexStepStatus.WAITING,
        requestedInteraction = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.PERMISSION,
            permission = PermissionInteractionSpec(action = action, target = "/demo/config", reason = "Update the config"),
        ),
    )

    @Test
    fun liveProgressNamesTheWaitingRequestInsteadOfTheProgressCount() = runTest {
        val waiting = waitingStep(stepIndex = 3)
        val snapshot = liveProgressFor(waiting)

        assertEquals(9, snapshot.currentStepIndex)
        assertEquals(ApprovalRequestReference.of(waiting).encoded, snapshot.pendingApprovalRequestId)
    }

    @Test
    fun liveProgressNamesNoRequestWhenTheWaitingStepIsUnknown() = runTest {
        assertNull(liveProgressFor().pendingApprovalRequestId)
    }

    @Test
    fun liveProgressTextAndItsDenyAreAboutTheSameRequest() = runTest {
        val subagent = waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1", command = "make subagent")
        val snapshot = liveProgressFor(subagent, pendingTitle = "make main")

        assertTrue(snapshot.pendingApprovalCommand.orEmpty().contains("make subagent"), snapshot.pendingApprovalCommand)
        assertEquals(ApprovalRequestReference.of(subagent).encoded, snapshot.pendingApprovalRequestId)
    }

    private suspend fun liveProgressFor(vararg steps: CascadeStep, pendingTitle: String? = null): LiveProgressSnapshot {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        try {
            seedWaitingSteps(coordinator, *steps, stepCount = 9, pendingTitle = pendingTitle)
            return assertNotNull(coordinator.liveProgressSnapshot())
        } finally {
            coordinator.close()
        }
    }

    private fun waitingStep(
        stepIndex: Int,
        sourceCascadeId: String? = null,
        command: String = "make step-$stepIndex",
        cwd: String = "/demo",
    ) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = stepIndex,
        type = CortexStepType.RUN_COMMAND,
        status = CortexStepStatus.WAITING,
        runCommand = RunCommandPayload(commandId = "cmd-$stepIndex", commandLine = command, cwd = cwd),
        requestedInteraction = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.RUN_COMMAND,
            runCommand = RunCommandInteractionSpec(proposedCommandLine = command, cwd = cwd),
        ),
        sourceCascadeId = sourceCascadeId,
        sourceTrajectoryId = sourceCascadeId?.let { "$it-trajectory" },
        sourceStepIndex = sourceCascadeId?.let { stepIndex },
    )

    private fun summary(
        stepCount: Int,
        waiting: List<CascadeStep> = emptyList(),
        pendingTitle: String? = null,
    ) = CascadeSummary(
        cascadeId = CASCADE_ID,
        title = "Demo approval",
        status = CortexStepStatus.WAITING,
        workspaceUri = "file:///demo",
        stepCount = stepCount,
        currentStepIndex = stepCount,
        pendingInteractionTitle = pendingTitle,
        pendingWaitingSteps = waiting,
        originInstanceUuid = HOST_ID,
        originHostName = "Demo-Mac",
    )

    private fun seedWaitingSteps(
        coordinator: AntigravityCoreCoordinator,
        vararg steps: CascadeStep,
        stepCount: Int = 6,
        pendingTitle: String? = null,
    ) {
        coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount, steps.toList(), pendingTitle)) }
        coordinator.chatStore.applyLiveSteps(CASCADE_ID, steps.filterNot { it.isSubagentWaitingStep })
    }

    private suspend fun withConnectedCoordinator(
        stepReadDelayMs: Long = 0L,
        liveStep: CascadeStep? = null,
        liveReads: Int = Int.MAX_VALUE,
        laterLiveStep: CascadeStep? = liveStep,
        block: suspend (AntigravityCoreCoordinator, MutableStateFlow<Int>) -> Unit,
    ) = withContext(Dispatchers.Default) {
        val writes = MutableStateFlow(0)
        val coordinator = coordinatorCountingWrites(writes, stepReadDelayMs, liveStep, liveReads, laterLiveStep)
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$HOST_ID",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                strictTargetMatch = false,
                // The background stream drops on this fake host, and a dropped stream rightly makes every read unverified.
                startSummaryStream = false,
            )
            block(coordinator, writes)
        } finally {
            coordinator.close()
        }
    }

    private fun coordinatorCountingWrites(
        writes: MutableStateFlow<Int>,
        stepReadDelayMs: Long,
        liveStep: CascadeStep?,
        liveReads: Int,
        laterLiveStep: CascadeStep?,
    ): AntigravityCoreCoordinator {
        val readsAnswered = MutableStateFlow(0)
        val jspb = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                path.endsWith("/ListInstances") -> respond(
                    """[[["$HOST_ID",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                    HttpStatusCode.OK,
                    jspb,
                )
                liveStep != null && path.endsWith("/StreamProxyCommand") && body.contains("StreamAgentStateUpdates") &&
                    readsAnswered.updateAndGet { it + 1 } <= liveReads ->
                    respond(
                        liveStepFrame(laterLiveStep?.takeIf { readsAnswered.value > 1 } ?: liveStep),
                        HttpStatusCode.OK,
                        jspb,
                    )
                path.endsWith("/ProxyCommand") -> {
                    val method = ((Json.parseToJsonElement(body) as JsonArray)[1] as JsonPrimitive).content.substringAfterLast('/')
                    if (method == "HandleCascadeUserInteraction") writes.update { it + 1 }
                    if (method == "GetCascadeTrajectorySteps") {
                        delay(stepReadDelayMs)
                        respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                    } else {
                        val payload = """{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray().encodeBase64()
                        respond("""["$payload",[["content-type","application/json"]]]""", HttpStatusCode.OK, jspb)
                    }
                }
                else -> {
                    delay(stepReadDelayMs)
                    respond("", HttpStatusCode.NotFound)
                }
            }
        }
        return AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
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
    }

    /** The host's answer to a read of one waiting step. */
    private fun liveStepFrame(step: CascadeStep): String {
        val request = step.requestedInteraction
        val command = step.runCommand?.commandLine
        val cwd = step.runCommand?.cwd
        val (type, content) = when (request?.kind) {
            RequestedInteraction.MemberKind.FILE_PERMISSION -> "VIEW_FILE" to
                """"requestedInteraction":{"filePermission":{"absolutePathUri":"${request.filePermission?.absolutePathUri}"}}"""
            RequestedInteraction.MemberKind.PERMISSION -> "CODE_ACTION" to
                """"requestedInteraction":{"permission":{"resource":{"action":"${request.permission?.action}",""" +
                """"target":"${request.permission?.target}"}}}"""
            else -> "RUN_COMMAND" to """"runCommand":{"commandLine":"$command","cwd":"$cwd"},""" +
                """"requestedInteraction":{"runCommand":{"confirm":false,"proposedCommandLine":"$command","cwd":"$cwd"}}"""
        }
        val json = """{"type":"CORTEX_STEP_TYPE_$type","status":"CORTEX_STEP_STATUS_WAITING",$content}"""
        val update = """{"cascadeId":"${step.sourceCascadeId ?: CASCADE_ID}","mainTrajectoryUpdate":{"stepsUpdate":""" +
            """{"indices":[${step.stepIndex}],"steps":[$json],"totalLength":6}}}"""
        val frame = ConnectEnvelope.encode(update.encodeToByteArray()).encodeBase64()
        return """[["$frame",[["content-type","application/connect+json"]]]]"""
    }

    private companion object {
        const val CASCADE_ID = "cascade-step-identity"
        const val HOST_ID = "host-step-identity"
    }
}
