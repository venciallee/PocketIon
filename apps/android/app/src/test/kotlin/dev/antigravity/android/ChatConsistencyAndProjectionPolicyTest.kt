package dev.antigravity.android

import dev.antigravity.android.ui.chat.AndroidChatFloatingPillKind
import dev.antigravity.android.ui.chat.AndroidChatOpenStages
import dev.antigravity.android.ui.chat.AndroidChatSyncDeduplicator
import dev.antigravity.android.ui.chat.AndroidChatSyncKey
import dev.antigravity.android.ui.chat.AndroidChatSyncTriggerSource
import dev.antigravity.android.ui.chat.ChatLastValidProjectionCache
import dev.antigravity.android.ui.chat.ChatOpenVisibilityTracker
import dev.antigravity.android.ui.chat.ChatProjectionVersionKey
import dev.antigravity.android.ui.chat.ChatRemotePagingActionKind
import dev.antigravity.android.ui.chat.ChatRemotePagingInput
import dev.antigravity.android.ui.chat.ChatRemotePagingScopeKey
import dev.antigravity.android.ui.chat.ChatRemoteRelaySessionTracker
import dev.antigravity.android.ui.chat.ChatScrollDirection
import dev.antigravity.android.ui.chat.ChatScrollVelocityBand
import dev.antigravity.android.ui.chat.ChatHistoryPagingTriggerSource
import dev.antigravity.android.ui.chat.ChatQuantizedViewportSignal
import dev.antigravity.android.ui.chat.ConfirmedStepTrackState
import dev.antigravity.android.ui.chat.advanceConfirmedStepTrackState
import dev.antigravity.android.ui.chat.estimateContiguousHiddenLocalHeightDp
import dev.antigravity.android.ui.chat.evaluateAndroidChatBodyCompleteness
import dev.antigravity.android.ui.chat.evaluateAndroidChatSyncTrigger
import dev.antigravity.android.ui.chat.evaluateUnifiedRemoteHistoryPaging
import dev.antigravity.android.ui.chat.formatAnonymizedChatDiagnosticSummary
import dev.antigravity.android.ui.chat.isReadableBodyRow
import dev.antigravity.android.ui.chat.isReadableBodyStep
import dev.antigravity.android.ui.chat.resolveAndroidChatFloatingPillKind
import dev.antigravity.android.ui.chat.resolveBoundedRenderWindow
import dev.antigravity.android.ui.chat.resolveChatTailWindow
import dev.antigravity.android.ui.chat.resolveContiguousFloorAfterEarlierPage
import dev.antigravity.android.ui.chat.resolveEffectiveDisplayItems
import dev.antigravity.android.ui.chat.resolveHistoryPaginationTopState
import dev.antigravity.android.ui.chat.resolveNextAutoScrollPinnedState
import dev.antigravity.android.ui.chat.shouldOpenDemoChatAtInlineApproval
import dev.antigravity.android.ui.chat.shouldSnapListToBottomOnTailFollow
import dev.antigravity.shared.domain.HistoryPaginationPhase
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ErrorMessagePayload
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.protocol.NetworkQualityBudget
import dev.antigravity.shared.protocol.NetworkQualityTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic JVM verification suite for Android P0/P1 chat data consistency, visibility
 * completeness, projection preservation, mid-list invalidation, and sync deduplication.
 *
 * All fixtures are strictly synthetic.
 */
class ChatConsistencyAndProjectionPolicyTest {

    private val demoCascadeId = "cas-synthetic-218"

    private fun userStep(index: Int, text: String = "Synthetic prompt #$index", queued: Boolean = false): CascadeStep =
        CascadeStep(
            cascadeId = demoCascadeId,
            stepIndex = index,
            type = CortexStepType.USER_INPUT,
            status = if (queued) CortexStepStatus.PENDING else CortexStepStatus.DONE,
            userInput = text,
            isQueuedInOutbox = queued,
        )

    private fun replyStep(
        index: Int,
        text: String = "Synthetic reply #$index",
        status: CortexStepStatus = CortexStepStatus.DONE,
    ): CascadeStep = CascadeStep(
        cascadeId = demoCascadeId,
        stepIndex = index,
        type = CortexStepType.PLANNER_RESPONSE,
        status = status,
        plannerResponse = PlannerResponsePayload(response = text),
    )

    private fun toolStep(
        index: Int,
        cmd: String = "echo sample-$index",
        status: CortexStepStatus = CortexStepStatus.DONE,
        interaction: RequestedInteraction? = null,
    ): CascadeStep = CascadeStep(
        cascadeId = demoCascadeId,
        stepIndex = index,
        type = CortexStepType.RUN_COMMAND,
        status = status,
        runCommand = RunCommandPayload(
            commandId = "cmd-$index",
            commandLine = cmd,
            proposedCommandLine = cmd,
            cwd = "/Users/dev/sample-svc",
        ),
        requestedInteraction = interaction,
    )

    private fun build218TailSteps(endExclusive: Int = 218, step217Body: String = "Final reply at step 217"): List<CascadeStep> {
        val list = mutableListOf<CascadeStep>()
        for (idx in 198 until endExclusive) {
            list.add(
                when {
                    idx == 198 -> userStep(idx, "Synthetic turn 198")
                    idx == 217 -> replyStep(idx, step217Body)
                    idx == 218 -> replyStep(idx, "Concurrent live step 218")
                    idx % 4 == 0 -> userStep(idx, "Synthetic prompt #$idx")
                    idx % 4 == 3 -> replyStep(idx, "Synthetic reply #$idx")
                    else -> toolStep(idx)
                },
            )
        }
        return list
    }

    // -------------------------------------------------------------------------
    // P0-1: 218-Step Real Failure Model & Non-Adjacent Gap Preservation
    // -------------------------------------------------------------------------

    @Test
    fun model218_earlierPagePreservesStep217InProjectionAndAllowsReturnToLatestWithoutCompensation() {
        val tail198To218 = build218TailSteps(endExclusive = 218)
        val earlier193To198 = (193 until 198).map { idx ->
            if (idx == 193) userStep(idx, "Synthetic older prompt 193") else replyStep(idx, "Synthetic older reply #$idx")
        }
        // Combined contiguous interval [193, 218) with NO tail compensation or live push.
        val merged193To218 = earlier193To198 + tail198To218

        assertEquals(193, resolveContiguousFloorAfterEarlierPage(merged193To218, beforeStepIndex = 198))
        val displayItems = CascadeDisplayItem.buildDisplayItems(merged193To218)
        val flattened = CascadeTimelineRow.flatten(
            items = displayItems,
            expandedEvidenceGroupIds = emptySet(),
            trailingDisplayItemId = displayItems.lastOrNull()?.id,
        )

        // Step 217 readable body row MUST be intact in both display items and flattened Compose rows.
        val step217Row = flattened.filterIsInstance<CascadeTimelineRow.SingleStep>()
            .firstOrNull { it.step.stepIndex == 217 }
        assertNotNull("Step 217 must remain present after prepending [193,198)", step217Row)
        assertEquals("Final reply at step 217", step217Row!!.step.plannerResponse?.response)
        assertTrue(isReadableBodyRow(step217Row))

        // Even under resource pressure with bounded suffix trimming, scrolling to bottom / return-to-latest
        // restores step 217 immediately.
        val trimmedWindow = resolveBoundedRenderWindow(
            totalDisplayItemCount = displayItems.size,
            hiddenPrefixCount = 0,
            firstVisibleRenderedDisplayIndex = 0,
            isAutoScrollPinnedToBottom = false,
            disableWindowing = false,
            isUnderResourcePressure = true,
            maxItemsNormal = 360,
            maxItemsPressure = 10,
        )
        val returnedWindow = resolveBoundedRenderWindow(
            totalDisplayItemCount = displayItems.size,
            hiddenPrefixCount = trimmedWindow.hiddenPrefixCount,
            firstVisibleRenderedDisplayIndex = 0,
            isAutoScrollPinnedToBottom = true,
            disableWindowing = false,
            isUnderResourcePressure = true,
            maxItemsNormal = 360,
            maxItemsPressure = 10,
        )
        assertEquals(0, returnedWindow.trimmedSuffixCount)
        assertEquals(displayItems.size, returnedWindow.visibleEndIndexExclusive)
    }

    @Test
    fun model218_concurrentStep218AndInPlaceStep217GrowthPreservedWithEarlierPage() {
        val tail198To219 = build218TailSteps(
            endExclusive = 219,
            step217Body = "Final reply at step 217 — grown in-place with full verification details",
        )
        val earlier193To198 = (193 until 198).map { idx -> replyStep(idx, "Earlier #$idx") }
        val merged193To219 = earlier193To198 + tail198To219

        assertEquals(193, resolveContiguousFloorAfterEarlierPage(merged193To219, beforeStepIndex = 198))
        val displayItems = CascadeDisplayItem.buildDisplayItems(merged193To219)
        val rows = CascadeTimelineRow.flatten(displayItems, emptySet())
        val singleSteps = rows.filterIsInstance<CascadeTimelineRow.SingleStep>()
        val row217 = singleSteps.firstOrNull { it.step.stepIndex == 217 }
        val row218 = singleSteps.firstOrNull { it.step.stepIndex == 218 }
        assertNotNull(row217)
        assertNotNull(row218)
        assertTrue(row217!!.step.plannerResponse!!.response.contains("grown in-place"))
        assertEquals("Concurrent live step 218", row218!!.step.plannerResponse!!.response)
    }

    @Test
    fun model218_nonAdjacentEarlierPageNeverJumpsAcrossGap188To198() {
        val tail198To218 = build218TailSteps(endExclusive = 218)
        val nonAdjacent183To188 = (183 until 188).map { idx -> replyStep(idx, "Isolated #$idx") }
        val disjoint = nonAdjacent183To188 + tail198To218

        // Contiguous floor connected to 198 MUST remain 198 (NOT 183!), preserving gap [188, 198).
        assertEquals(198, resolveContiguousFloorAfterEarlierPage(disjoint, beforeStepIndex = 198))

        val displayItems = CascadeDisplayItem.buildDisplayItems(disjoint)
        val completeness = evaluateAndroidChatBodyCompleteness(
            steps = disjoint,
            displayItems = displayItems,
            summaryStatus = CortexStepStatus.DONE,
            knownStepCount = 218,
            pendingWaitingSteps = emptyList(),
            isLoadingSteps = false,
            isSyncingLatestSteps = false,
            isForegroundSyncInFlight = false,
            isAwaitingHistoricalPrefix = false,
            isCascadeStreaming = false,
        )
        assertEquals(listOf(StepInterval(183, 188), StepInterval(198, 218)), completeness.coveredIntervals)
        assertEquals(listOf(StepInterval(0, 183), StepInterval(188, 198)), completeness.missingGaps)
        assertEquals(217, completeness.lastConfirmedStepIndex)
        assertEquals(217, completeness.latestReadableBodyStepIndex)

        // Contiguous local prefix stops at the gap boundary 198, never hiding remote gap behind [183, 188).
        val hiddenBefore198 = displayItems.indexOfFirst { item ->
            item is CascadeDisplayItem.Single && item.step.stepIndex == 198
        }.coerceAtLeast(0)
        val prefixMetrics = estimateContiguousHiddenLocalHeightDp(
            allSteps = disjoint,
            displayItems = displayItems,
            hiddenPrefixCount = hiddenBefore198,
            estimatedRowHeightDp = 64f,
        )
        assertEquals(198, prefixMetrics.nextRemoteGapEndExclusive)
        assertTrue(prefixMetrics.hasRemoteGapBeforeContiguousLocal)
        assertEquals(0, prefixMetrics.contiguousHiddenDisplayItemCount)
    }

    @Test
    fun confirmedRollbackTrackingIgnoresOptimisticOutboxAndDetectsRealServerRollback() {
        val tail = build218TailSteps(endExclusive = 218)
        val s1 = advanceConfirmedStepTrackState(ConfirmedStepTrackState(), tail)
        assertEquals(20, s1.confirmedCount)
        assertEquals(217, s1.confirmedMaxStepIndex)
        assertEquals(0L, s1.dataVersion)

        // Adding and reconciling a queued/optimistic user bubble must NOT bump rollback dataVersion.
        val withQueued = tail + userStep(218, "Pending draft", queued = true)
        val s2 = advanceConfirmedStepTrackState(s1, withQueued)
        assertEquals(0L, s2.dataVersion)
        val s3 = advanceConfirmedStepTrackState(s2, tail)
        assertEquals(0L, s3.dataVersion)

        // Authoritative rollback removing confirmed tail steps MUST bump dataVersion!
        val rolledBack = tail.dropLast(5)
        val s4 = advanceConfirmedStepTrackState(s3, rolledBack)
        assertEquals(1L, s4.dataVersion)
        assertEquals(15, s4.confirmedCount)
    }

    // -------------------------------------------------------------------------
    // P0-3: Reading Anchor Preservation, Short-Viewport Pin Guard & Task Isolation
    // -------------------------------------------------------------------------

    @Test
    fun readingHistoryNeverSnapsToBottomOnShortViewportOrPendingInitialAnchorOrNewReply() {
        // 1. Short viewport (occluded = false) while actively loading earlier history: must stay unpinned!
        val whileLoadingEarlier = resolveNextAutoScrollPinnedState(
            currentlyPinnedToBottom = false,
            isContentOccludedBelowComposer = false,
            trimmedSuffixCount = 0,
            isScrolling = false,
            isUserDragging = false,
            isProgrammaticScroll = false,
            isLoadingEarlierServerHistory = true,
            isExplicitRemoteRevealPending = false,
            isPreparingLocalBatch = false,
            scrollDirection = ChatScrollDirection.IDLE,
        )
        assertFalse(whileLoadingEarlier.isPinnedToBottom)
        assertFalse(whileLoadingEarlier.shouldExpandTrimmedSuffix)

        // 2. Reaching bottom of a bounded render window with trimmedSuffixCount > 0 expands suffix instead of trapping user.
        val hitTrimmedBottom = resolveNextAutoScrollPinnedState(
            currentlyPinnedToBottom = false,
            isContentOccludedBelowComposer = false,
            trimmedSuffixCount = 24,
            isScrolling = true,
            isUserDragging = true,
            isProgrammaticScroll = false,
            isLoadingEarlierServerHistory = false,
            isExplicitRemoteRevealPending = false,
            isPreparingLocalBatch = false,
            scrollDirection = ChatScrollDirection.DOWNWARD_TOWARD_NEWER,
        )
        assertFalse(hitTrimmedBottom.isPinnedToBottom)
        assertTrue(hitTrimmedBottom.shouldExpandTrimmedSuffix)

        // 3. Even if isInitialAnchor is still true, unpinned user MUST NEVER be snapped to bottom!
        assertFalse(
            shouldSnapListToBottomOnTailFollow(
                isVerificationMode = false,
                hasRenderedRows = true,
                isInitialAnchor = true,
                didBackfillHistoryPrepend = true,
                isAutoScrollPinnedToBottom = false,
                isPreparingLocalBatch = false,
                isLoadingEarlierServerHistory = false,
                isExplicitRemoteRevealPending = false,
            ),
        )

        // 4. Small tail (6 items < 10) receiving prepended history while unpinned MUST NOT jump anchor to tail!
        val smallTail = (198 until 204).map { "item-$it" }
        val prepended = (188 until 198).map { "item-$it" }
        val window = resolveChatTailWindow(
            itemIds = prepended + smallTail,
            anchoredTopItemId = "item-198",
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = smallTail.size,
            pageSize = 60,
            disableWindowing = false,
            revealPrependedPrefix = false,
            isAutoScrollPinnedToBottom = false,
        )
        assertEquals(10, window.hiddenPrefixCount)
        assertEquals("item-198", window.nextAnchoredTopItemId)
        assertFalse(window.didBackfillHistoryPrepend)
    }

    @Test
    fun explicitEarlierDemandSupersedesIncompatibleSpeculativePrefetchWithoutBlocking() {
        val scope = ChatRemotePagingScopeKey("acct-demo", "CLOUD_RELAY", "host-1", demoCascadeId, 1L, 0L)
        val signal = ChatQuantizedViewportSignal(
            viewportHeightDp = 800f,
            density = 2f,
            distanceToLocalTopDp = 0f,
            distanceBandIndex = 0,
            signedUpwardVelocityDpPerSec = 0f,
            velocityBand = ChatScrollVelocityBand.IDLE,
            direction = ChatScrollDirection.IDLE,
            isScrollInProgress = false,
            isUserDragging = false,
            isDecelerating = false,
            estimatedRowHeightDp = 64f,
            firstVisibleContentRowIndex = 0,
            firstVisibleContentRowKey = "row-0",
            firstVisibleContentRowOffsetPx = 0,
            wasChromeAtIndexZero = true,
            nearTopEdge = true,
        )
        val tail = build218TailSteps(endExclusive = 218)
        val display = CascadeDisplayItem.buildDisplayItems(tail)
        val prefix = estimateContiguousHiddenLocalHeightDp(tail, display, 0, 64f)

        val decision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                signal = signal,
                contiguousLocalPrefix = prefix,
                hasSettledInitialScroll = true,
                hasUnloadedServerHistoryPrefix = true,
                isAutoScrollPinnedToBottom = false,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isAwaitingHistoricalPrefix = false,
                isCascadeStreaming = false,
                isCloudSession = false,
                isVerificationMode = false,
                isNetworkReachable = true,
                isNetworkingSuspended = false,
                isHostOnline = true,
                networkBudget = NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI),
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = true,
                // Obsolete speculative prefetch targeting an older boundary 150 while user needs 198!
                inFlightBeforeStepIndex = 150,
                inFlightIsSpeculative = true,
                inFlightScopeKey = scope,
                prefetchedAheadPagesCount = 0,
                estimatedPrepTimeMs = 500L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.EXPLICIT_LOAD, decision.action)
        assertEquals(198, decision.beforeStepIndex)
        assertEquals("supersede_incompatible_speculative", decision.reason)
    }

    @Test
    fun relaySessionErrorTimeoutAndCancelPauseBoundaryWithoutCorruptingTail() {
        val tracker = ChatRemoteRelaySessionTracker()
        val scope = ChatRemotePagingScopeKey("acct-demo", "CLOUD_RELAY", "host-1", demoCascadeId, 1L, 0L)

        // Empty server response (newOldestContiguousStepIndex == beforeStepIndex) pauses boundary safely.
        tracker.beginRequest(scope, beforeStepIndex = 198, isSpeculative = false, fromIdlePreload = false)
        assertTrue(tracker.completeSuccess(scope, beforeStepIndex = 198, newOldestContiguousStepIndex = 198))
        assertEquals(198, tracker.failedBoundaryStepIndex)
        assertNotNull(tracker.errorMessage)

        // Timeout / failure records error for explicit demand and clears in-flight state.
        tracker.clearFailureBoundary()
        tracker.beginRequest(scope, beforeStepIndex = 198, isSpeculative = false, fromIdlePreload = false)
        assertTrue(tracker.completeFailure(scope, beforeStepIndex = 198, formattedError = "Request timed out"))
        assertEquals(198, tracker.failedBoundaryStepIndex)
        assertEquals("Request timed out", tracker.errorMessage)
        assertNull(tracker.inFlightBeforeStepIndex)

        // Cancel clears in-flight state without setting a permanent failure boundary.
        tracker.clearFailureBoundary()
        tracker.beginRequest(scope, beforeStepIndex = 198, isSpeculative = true, fromIdlePreload = false)
        tracker.completeCancelled(scope, beforeStepIndex = 198)
        assertNull(tracker.inFlightBeforeStepIndex)
        assertNull(tracker.failedBoundaryStepIndex)
    }

    // -------------------------------------------------------------------------
    // P0-4: Separated Completeness Predicates, Process-Only No-Loop & Timeline Milestones
    // -------------------------------------------------------------------------

    @Test
    fun legitimateProcessOnlySessionShowsRealStateAndNeverLoopsNetworkSync() {
        val processOnlySteps = listOf(
            userStep(0, "Run lint check"),
            toolStep(1, "echo lint-ok", status = CortexStepStatus.DONE),
            toolStep(2, "echo verify-ok", status = CortexStepStatus.DONE),
        )
        val displayItems = CascadeDisplayItem.buildDisplayItems(processOnlySteps)
        val completeness = evaluateAndroidChatBodyCompleteness(
            steps = processOnlySteps,
            displayItems = displayItems,
            summaryStatus = CortexStepStatus.DONE,
            knownStepCount = 3,
            pendingWaitingSteps = emptyList(),
            isLoadingSteps = false,
            isSyncingLatestSteps = false,
            isForegroundSyncInFlight = false,
            isAwaitingHistoricalPrefix = false,
            isCascadeStreaming = false,
        )
        assertTrue(completeness.hasAnyDisplayRow)
        assertTrue(completeness.hasReadableBody) // User prompt is readable
        assertFalse(completeness.hasCurrentTurnAgentReply) // No assistant reply prose!
        assertTrue(completeness.hasTerminalOutcome)
        assertFalse(completeness.hasPendingInteraction)
        assertTrue(completeness.isRemoteCaughtUp)
        assertTrue(completeness.isLegitimateProcessOnlySession)

        // Summary advance MUST NOT loop syncSteps on a caught-up DONE process-only session!
        val syncDecision = evaluateAndroidChatSyncTrigger(
            source = AndroidChatSyncTriggerSource.SUMMARY_ADVANCE,
            cascadeId = demoCascadeId,
            isVerificationMode = false,
            isUnsentLocalNewConversation = false,
            hasFailedSendForLocalPlaceholder = false,
            canReachBackend = true,
            isForegroundSyncInFlight = false,
            isLoadingSteps = false,
            loadedSteps = processOnlySteps,
            summaryStepCount = 3,
            summaryStatus = CortexStepStatus.DONE,
        )
        assertFalse("Legitimate process-only DONE session must NOT loop sync", syncDecision.shouldSync)
        assertEquals("done_and_caught_up", syncDecision.reason)
    }

    @Test
    fun processOnlyFirstFrameRecordsFirstRowVisibleNotLatestReplyAndTracksProcessOnlyDuration() {
        val toolOnlySteps = listOf(toolStep(0, "echo working", status = CortexStepStatus.IN_PROGRESS))
        val toolDisplay = CascadeDisplayItem.buildDisplayItems(toolOnlySteps)
        val toolRows = CascadeTimelineRow.flatten(toolDisplay, emptySet())
        val headerRow = toolRows.filterIsInstance<CascadeTimelineRow.EvidenceGroupHeader>().first()

        val tracker = ChatOpenVisibilityTracker(cascadeId = demoCascadeId, openedAtMonotonicMs = 1_000L)
        val completenessFrame1 = evaluateAndroidChatBodyCompleteness(
            steps = toolOnlySteps,
            displayItems = toolDisplay,
            summaryStatus = CortexStepStatus.IN_PROGRESS,
            knownStepCount = 2,
            pendingWaitingSteps = emptyList(),
            isLoadingSteps = false,
            isSyncingLatestSteps = true,
            isForegroundSyncInFlight = false,
            isAwaitingHistoricalPrefix = false,
            isCascadeStreaming = true,
        )

        // Frame 1 at +120ms: only EvidenceGroupHeader is visible.
        val stages1 = tracker.observeFrame(
            nowMonotonicMs = 1_120L,
            visibleRowKeys = setOf(headerRow.id),
            renderedRows = toolRows,
            completeness = completenessFrame1,
        )
        assertTrue(AndroidChatOpenStages.FIRST_ROW_VISIBLE in stages1)
        assertTrue(AndroidChatOpenStages.LEGACY_VISIBLE in stages1)
        assertFalse(AndroidChatOpenStages.FIRST_READABLE_BODY_VISIBLE in stages1)
        assertFalse(AndroidChatOpenStages.LATEST_REPLY_VISIBLE in stages1)
        assertEquals(120L, tracker.snapshot().firstRowVisibleMs)
        assertNull(tracker.snapshot().firstReadableBodyVisibleMs)
        assertNull(tracker.snapshot().latestReplyVisibleMs)

        // Frame 2 at +670ms: assistant reply arrives and renders in viewport (550ms process-only duration!).
        val completeSteps = listOf(
            toolStep(0, "echo working", status = CortexStepStatus.DONE),
            replyStep(1, "All checks passed.", status = CortexStepStatus.DONE),
        )
        val completeDisplay = CascadeDisplayItem.buildDisplayItems(completeSteps)
        val completeRows = CascadeTimelineRow.flatten(completeDisplay, emptySet())
        val replyRow = completeRows.filterIsInstance<CascadeTimelineRow.SingleStep>().first()
        val completenessFrame2 = evaluateAndroidChatBodyCompleteness(
            steps = completeSteps,
            displayItems = completeDisplay,
            summaryStatus = CortexStepStatus.DONE,
            knownStepCount = 2,
            pendingWaitingSteps = emptyList(),
            isLoadingSteps = false,
            isSyncingLatestSteps = false,
            isForegroundSyncInFlight = false,
            isAwaitingHistoricalPrefix = false,
            isCascadeStreaming = false,
        )
        val stages2 = tracker.observeFrame(
            nowMonotonicMs = 1_670L,
            visibleRowKeys = setOf(headerRow.id, replyRow.id),
            renderedRows = completeRows,
            completeness = completenessFrame2,
        )
        assertTrue(AndroidChatOpenStages.FIRST_READABLE_BODY_VISIBLE in stages2)
        assertTrue(AndroidChatOpenStages.LATEST_REPLY_VISIBLE in stages2)
        assertTrue(AndroidChatOpenStages.REMOTE_CONFIRMED_CAUGHT_UP in stages2)

        val snap = tracker.snapshot()
        assertEquals(120L, snap.firstRowVisibleMs)
        assertEquals(670L, snap.firstReadableBodyVisibleMs)
        assertEquals(670L, snap.latestReplyVisibleMs)
        assertEquals(550L, snap.processOnlyDurationMs)
        assertTrue(tracker.isFullyObserved)
    }

    @Test
    fun leavingDuringProcessOnlyFrameMarksUnobservedInsteadOfZeroMs() {
        val toolOnlySteps = listOf(toolStep(0, "echo working", status = CortexStepStatus.IN_PROGRESS))
        val toolDisplay = CascadeDisplayItem.buildDisplayItems(toolOnlySteps)
        val toolRows = CascadeTimelineRow.flatten(toolDisplay, emptySet())
        val headerRow = toolRows.filterIsInstance<CascadeTimelineRow.EvidenceGroupHeader>().first()
        val tracker = ChatOpenVisibilityTracker(cascadeId = demoCascadeId, openedAtMonotonicMs = 5_000L)
        val completeness = evaluateAndroidChatBodyCompleteness(
            steps = toolOnlySteps,
            displayItems = toolDisplay,
            summaryStatus = CortexStepStatus.IN_PROGRESS,
            knownStepCount = 2,
            pendingWaitingSteps = emptyList(),
            isLoadingSteps = false,
            isSyncingLatestSteps = true,
            isForegroundSyncInFlight = false,
            isAwaitingHistoricalPrefix = false,
            isCascadeStreaming = true,
        )
        tracker.observeFrame(5_150L, setOf(headerRow.id), toolRows, completeness)

        val leaveStages = tracker.recordLeave()
        assertEquals(listOf(AndroidChatOpenStages.LEAVE), leaveStages)
        val snap = tracker.snapshot()
        assertTrue(snap.wasLeftBeforeCompletion)
        assertNull("Unobserved processOnlyDurationMs must be null, NEVER 0ms", snap.processOnlyDurationMs)
        assertTrue(AndroidChatOpenStages.FIRST_READABLE_BODY_VISIBLE in snap.unobservedMilestones)
        assertTrue(AndroidChatOpenStages.LATEST_REPLY_VISIBLE in snap.unobservedMilestones)
        assertTrue(AndroidChatOpenStages.REMOTE_CONFIRMED_CAUGHT_UP in snap.unobservedMilestones)
    }

    @Test
    fun leavingCompletedProcessOnlySessionDoesNotMarkLeftBeforeCompletion() {
        val processOnlyDoneSteps = listOf(
            toolStep(0, "echo lint-ok", status = CortexStepStatus.DONE),
            toolStep(1, "echo test-ok", status = CortexStepStatus.DONE),
        )
        val display = CascadeDisplayItem.buildDisplayItems(processOnlyDoneSteps)
        val rows = CascadeTimelineRow.flatten(display, emptySet())
        val headerRow = rows.filterIsInstance<CascadeTimelineRow.EvidenceGroupHeader>().first()
        val completeness = evaluateAndroidChatBodyCompleteness(
            steps = processOnlyDoneSteps,
            displayItems = display,
            summaryStatus = CortexStepStatus.DONE,
            knownStepCount = 2,
            pendingWaitingSteps = emptyList(),
            isLoadingSteps = false,
            isSyncingLatestSteps = false,
            isForegroundSyncInFlight = false,
            isAwaitingHistoricalPrefix = false,
            isCascadeStreaming = false,
        )
        assertTrue(completeness.isLegitimateProcessOnlySession)

        val tracker = ChatOpenVisibilityTracker(cascadeId = demoCascadeId, openedAtMonotonicMs = 8_000L)
        val stages = tracker.observeFrame(
            nowMonotonicMs = 8_140L,
            visibleRowKeys = setOf(headerRow.id),
            renderedRows = rows,
            completeness = completeness,
        )
        assertTrue(AndroidChatOpenStages.FIRST_ROW_VISIBLE in stages)
        assertTrue(AndroidChatOpenStages.TERMINAL_OUTCOME_VISIBLE in stages)
        assertTrue(AndroidChatOpenStages.REMOTE_CONFIRMED_CAUGHT_UP in stages)
        assertFalse(AndroidChatOpenStages.LATEST_REPLY_VISIBLE in stages)
        assertTrue(tracker.isFullyObserved)

        // Leaving after a legitimate process-only DONE session completed must NOT emit "leave" or mark incomplete!
        val leaveStages = tracker.recordLeave()
        assertTrue(leaveStages.isEmpty())
        val snap = tracker.snapshot()
        assertFalse(snap.wasLeftBeforeCompletion)
        assertTrue(snap.unobservedMilestones.isEmpty())
        assertNull(snap.latestReplyVisibleMs)
    }

    // -------------------------------------------------------------------------
    // P1-1: Mid-List Mutation Invalidation (39/40/41, 63/64/65, 218, 1000 Steps)
    //       & Last-Valid Projection Preservation / Isolation
    // -------------------------------------------------------------------------

    @Test
    fun midListBodyAndApprovalMutationsInvalidateAndUpdateAt39_40_41_63_64_65_218_1000Steps() {
        val sizes = listOf(39, 40, 41, 63, 64, 65, 218, 1_000)
        for (count in sizes) {
            val midIndex = count / 2
            val initialSteps = (0 until count).map { idx ->
                when {
                    idx == 0 -> userStep(0, "First prompt unchanged")
                    idx == count - 1 -> replyStep(idx, "Last reply unchanged")
                    idx == midIndex -> replyStep(idx, "Original mid-body $idx")
                    idx % 2 == 0 -> userStep(idx, "Prompt $idx")
                    else -> replyStep(idx, "Reply $idx")
                }
            }
            val initialDisplay = CascadeDisplayItem.buildDisplayItems(initialSteps)
            val keyBefore = ChatProjectionVersionKey.of(
                cascadeId = demoCascadeId,
                dataVersion = 0L,
                timelineRevision = 1L,
                steps = initialSteps,
                displayItems = initialDisplay,
            )

            // Mutate ONLY the middle step's body text — count, first step, and last step are IDENTICAL!
            val mutatedBodySteps = initialSteps.toMutableList().apply {
                this[midIndex] = replyStep(midIndex, "Mutated mid-body $midIndex updated")
            }
            val mutatedBodyDisplay = CascadeDisplayItem.buildDisplayItems(mutatedBodySteps)
            val keyAfterBody = ChatProjectionVersionKey.of(
                cascadeId = demoCascadeId,
                dataVersion = 0L,
                timelineRevision = 2L,
                steps = mutatedBodySteps,
                displayItems = mutatedBodyDisplay,
            )
            assertEquals("size=$count count unchanged", initialSteps.size, mutatedBodySteps.size)
            assertEquals("size=$count first unchanged", initialSteps.first(), mutatedBodySteps.first())
            assertEquals("size=$count last unchanged", initialSteps.last(), mutatedBodySteps.last())
            assertNotEquals("size=$count body mutation must invalidate O(1) version key", keyBefore, keyAfterBody)

            val flattenedBody = CascadeTimelineRow.flatten(mutatedBodyDisplay, emptySet())
            val updatedMidRow = flattenedBody.filterIsInstance<CascadeTimelineRow.SingleStep>()
                .firstOrNull { it.step.stepIndex == midIndex }
            assertNotNull("size=$count mid row must exist", updatedMidRow)
            assertEquals("Mutated mid-body $midIndex updated", updatedMidRow!!.step.plannerResponse?.response)

            // Mutate ONLY the middle step into a waiting approval step — count, first, last still identical!
            val approvalInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec(
                    proposedCommandLine = "echo approved-$midIndex",
                    cwd = "/Users/dev/sample-svc",
                ),
            )
            val mutatedApprovalSteps = initialSteps.toMutableList().apply {
                this[midIndex] = toolStep(
                    index = midIndex,
                    cmd = "echo approved-$midIndex",
                    status = CortexStepStatus.WAITING,
                    interaction = approvalInteraction,
                )
            }
            val mutatedApprovalDisplay = CascadeDisplayItem.buildDisplayItems(mutatedApprovalSteps)
            val keyAfterApproval = ChatProjectionVersionKey.of(
                cascadeId = demoCascadeId,
                dataVersion = 0L,
                timelineRevision = 3L,
                steps = mutatedApprovalSteps,
                displayItems = mutatedApprovalDisplay,
            )
            assertNotEquals("size=$count approval mutation must invalidate O(1) version key", keyAfterBody, keyAfterApproval)
            val flattenedApproval = CascadeTimelineRow.flatten(mutatedApprovalDisplay, emptySet())
            val approvalRow = flattenedApproval.filterIsInstance<CascadeTimelineRow.SingleStep>()
                .firstOrNull { it.step.stepIndex == midIndex }
            assertNotNull("size=$count waiting approval row must render as top-level SingleStep", approvalRow)
            assertTrue("size=$count waiting approval must be active", approvalRow!!.step.isWaitingForUser)
            assertEquals(
                "echo approved-$midIndex",
                approvalRow.step.effectiveRequestedInteraction?.runCommand?.proposedCommandLine,
            )
        }
    }

    @Test
    fun lastValidProjectionPreservesRowsAcrossAsyncFlattenAndIsolatesOnSwitchOrRollback() {
        val cache = ChatLastValidProjectionCache()
        val stepsA = (0 until 120).map { replyStep(it, "Chat A reply #$it") }
        val rowsA = CascadeTimelineRow.flatten(CascadeDisplayItem.buildDisplayItems(stepsA), emptySet())

        // Publish 120-item synchronous projection for Chat A (dataVersion = 0).
        val publishedA = cache.publish(cascadeId = "chat-A", dataVersion = 0L, rows = rowsA)
        assertEquals(120, publishedA.size)

        // Crossing 120 -> 121 triggers async flatten (`asyncRowsForCurrentKey = null` while computing):
        // MUST preserve Chat A's last valid 120 rows instead of flashing empty []!
        val duringAsyncA = cache.resolveForPendingAsyncFlatten(
            cascadeId = "chat-A",
            dataVersion = 0L,
            asyncRowsForCurrentKey = null,
            hasExpectedItems = true,
        )
        assertEquals(120, duringAsyncA.size)

        // Conversation rollback (dataVersion 0 -> 1) MUST isolate immediately (never show pre-rollback rows).
        val afterRollbackA = cache.resolveForPendingAsyncFlatten(
            cascadeId = "chat-A",
            dataVersion = 1L,
            asyncRowsForCurrentKey = null,
            hasExpectedItems = true,
        )
        assertTrue(afterRollbackA.isEmpty())

        // Re-publish Chat A v1, then switch to Chat B: MUST isolate immediately (zero cross-chat leak!).
        cache.publish(cascadeId = "chat-A", dataVersion = 1L, rows = rowsA)
        val afterSwitchToB = cache.resolveForPendingAsyncFlatten(
            cascadeId = "chat-B",
            dataVersion = 0L,
            asyncRowsForCurrentKey = null,
            hasExpectedItems = true,
        )
        assertTrue(afterSwitchToB.isEmpty())

        // Evicted displayItems fallback rebuilds from activeSteps without flashing empty.
        val rebuilt = resolveEffectiveDisplayItems(steps = stepsA, storeDisplayItems = emptyList())
        assertEquals(120, rebuilt.size)
    }

    // -------------------------------------------------------------------------
    // P1-2: Duplicate Tail-Read Elimination & Anonymized Diagnostics
    // -------------------------------------------------------------------------

    @Test
    fun syncDeduplicatorCoalescesSameFrameOpenAndSummaryAdvanceWhileAllowingManualRetry() {
        val dedup = AndroidChatSyncDeduplicator(dedupWindowMs = 1_500L)
        val key = AndroidChatSyncKey(
            cascadeId = demoCascadeId,
            summaryStepCount = 218,
            summaryStatus = CortexStepStatus.DONE,
            summaryUpdatedAtEpochMs = 1_750_000_000_000L,
        )

        assertTrue(dedup.shouldIssue(key, AndroidChatSyncTriggerSource.DEEP_LINK, nowMonotonicMs = 10_000L))
        // Overlapping OPEN_CHAT and SUMMARY_ADVANCE on the same frame are deduplicated!
        assertFalse(dedup.shouldIssue(key, AndroidChatSyncTriggerSource.OPEN_CHAT, nowMonotonicMs = 10_020L))
        assertFalse(dedup.shouldIssue(key, AndroidChatSyncTriggerSource.SUMMARY_ADVANCE, nowMonotonicMs = 10_050L))
        // Explicit MANUAL_RETRY and HOST_RECOVERED always bypass deduplication!
        assertTrue(dedup.shouldIssue(key, AndroidChatSyncTriggerSource.MANUAL_RETRY, nowMonotonicMs = 10_100L))
        assertTrue(dedup.shouldIssue(key, AndroidChatSyncTriggerSource.HOST_RECOVERED, nowMonotonicMs = 10_120L))
    }

    @Test
    fun anonymizedDiagnosticSummaryNeverLeaksMessageBodyOrErrorText() {
        val secretPrompt = "PRIVATE_PROMPT_TOKEN_999"
        val secretReply = "PRIVATE_REPLY_SECRET_888"
        val steps = listOf(
            userStep(0, secretPrompt),
            CascadeStep(
                cascadeId = demoCascadeId,
                stepIndex = 1,
                type = CortexStepType.ERROR_MESSAGE,
                status = CortexStepStatus.ERROR,
                errorMessage = ErrorMessagePayload(message = secretReply),
            ),
        )
        val display = CascadeDisplayItem.buildDisplayItems(steps)
        assertTrue(isReadableBodyStep(steps[0]))
        assertTrue(isReadableBodyStep(steps[1]))
        val completeness = evaluateAndroidChatBodyCompleteness(
            steps = steps,
            displayItems = display,
            summaryStatus = CortexStepStatus.ERROR,
            knownStepCount = 2,
            pendingWaitingSteps = emptyList(),
            isLoadingSteps = false,
            isSyncingLatestSteps = false,
            isForegroundSyncInFlight = false,
            isAwaitingHistoricalPrefix = false,
            isCascadeStreaming = false,
        )
        val summary = formatAnonymizedChatDiagnosticSummary(
            cascadeTag = "c-demo01",
            completeness = completeness,
            visibility = null,
            hiddenPrefixCount = 0,
            trimmedSuffixCount = 0,
            isPinnedToBottom = true,
            lastSyncSource = AndroidChatSyncTriggerSource.OPEN_CHAT,
        )
        assertFalse(summary.contains(secretPrompt))
        assertFalse(summary.contains(secretReply))
        assertTrue(summary.contains("covered=[0,2)"))
        assertTrue(summary.contains("lastConfirmed=1"))
        assertTrue(summary.contains("procOnlyMs=unobserved"))
        assertTrue(summary.contains("src=OPEN_CHAT"))
    }

    // -------------------------------------------------------------------------
    // P0 Top Loading Feedback: Independent Initial / Latest / Earlier Paging States & Step 217 Safety
    // -------------------------------------------------------------------------

    @Test
    fun delayedReadIsNotAnOfflineStateAndNeverCoversAnEmptyChatFailure() {
        fun pill(online: Boolean, hasRows: Boolean) = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = false,
            isOfflineReconnectingTopLevel = !online,
            hasPendingDraft = false,
            isVerificationMode = false,
            isUnsentLocalDraft = false,
            hasPairedOrConnectedBackend = true,
            isConnected = online,
            isConnecting = false,
            isLoadingInitialChat = false,
            isSyncingLatestSteps = false,
            isCascadeStreaming = false,
            hasPendingWaitingStep = false,
            hasDisplayItems = hasRows,
            isAwaitingHistoricalPrefix = false,
            isReadDelayed = true,
        )
        assertEquals(AndroidChatFloatingPillKind.DELAYED_READ, pill(online = true, hasRows = true))
        assertEquals(AndroidChatFloatingPillKind.NONE, pill(online = false, hasRows = true))
        assertEquals(AndroidChatFloatingPillKind.NONE, pill(online = true, hasRows = false))
    }

    @Test
    fun initialLoadLatestSyncAndEarlierHistoryPaginationRemainStrictlyIndependent() {
        // 1. Initial chat open loading -> floating LOADING_INITIAL_CONVERSATION pill only;
        //    top earlier-pagination state stays IDLE (never masquerades as earlier paging!).
        val initialPill = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = false,
            isOfflineReconnectingTopLevel = false,
            hasPendingDraft = false,
            isVerificationMode = false,
            isUnsentLocalDraft = false,
            hasPairedOrConnectedBackend = true,
            isConnected = true,
            isConnecting = false,
            isLoadingInitialChat = true,
            isSyncingLatestSteps = false,
            isCascadeStreaming = false,
            hasPendingWaitingStep = false,
            hasDisplayItems = false,
            isAwaitingHistoricalPrefix = false,
        )
        assertEquals(AndroidChatFloatingPillKind.LOADING_INITIAL_CONVERSATION, initialPill)
        val topDuringInitial = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = false,
            isExplicitRemoteLoadInFlight = false,
            isSilentPrefetchInFlight = false,
        )
        assertEquals(HistoryPaginationPhase.IDLE, topDuringInitial.phase)

        // 2. Latest message sync + concurrent earlier history pagination -> BOTH channels report
        //    their own independent state without clobbering or suppressing each other!
        val latestSyncPill = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = false,
            isOfflineReconnectingTopLevel = false,
            hasPendingDraft = false,
            isVerificationMode = false,
            isUnsentLocalDraft = false,
            hasPairedOrConnectedBackend = true,
            isConnected = true,
            isConnecting = false,
            isLoadingInitialChat = false,
            isSyncingLatestSteps = true,
            isCascadeStreaming = false,
            hasPendingWaitingStep = false,
            hasDisplayItems = true,
            isAwaitingHistoricalPrefix = false,
        )
        assertEquals(AndroidChatFloatingPillKind.SYNCING_LATEST, latestSyncPill)

        val topDuringEarlierRemote = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            isExplicitRemoteLoadInFlight = true,
            oldestLoadedStepIndex = 198,
            knownTotalStepCount = 218,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 20,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.LOADING_REMOTE, topDuringEarlierRemote.phase)

        // 3. Earlier history pagination alone (when initial load & latest sync are false) ->
        //    floating pill MUST remain NONE while top slot shows LOADING_REMOTE!
        val pillDuringEarlierOnly = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = false,
            isOfflineReconnectingTopLevel = false,
            hasPendingDraft = false,
            isVerificationMode = false,
            isUnsentLocalDraft = false,
            hasPairedOrConnectedBackend = true,
            isConnected = true,
            isConnecting = false,
            isLoadingInitialChat = false,
            isSyncingLatestSteps = false,
            isCascadeStreaming = false,
            hasPendingWaitingStep = false,
            hasDisplayItems = true,
            isAwaitingHistoricalPrefix = false,
        )
        assertEquals(AndroidChatFloatingPillKind.NONE, pillDuringEarlierOnly)
    }

    @Test
    fun promotedSilentPrefetchAndTopLoadingTransitionsPreserveLatestConfirmedReplyStep217() {
        // Initial hydrated tail [198, 218) with latest confirmed reply at step 217.
        val tail = build218TailSteps(endExclusive = 218, step217Body = "Final confirmed answer at step 217")
        val earlierPage = (148 until 198).map { idx ->
            if (idx % 2 == 0) userStep(idx, "Prompt $idx") else replyStep(idx, "Reply $idx")
        }
        val mergedAfterPromotedPrefetch = earlierPage + tail
        val mergedDisplay = CascadeDisplayItem.buildDisplayItems(mergedAfterPromotedPrefetch)

        assertEquals(
            148,
            resolveContiguousFloorAfterEarlierPage(
                stepsAfterLoad = mergedAfterPromotedPrefetch,
                beforeStepIndex = 198,
            ),
        )
        val completeness = evaluateAndroidChatBodyCompleteness(
            steps = mergedAfterPromotedPrefetch,
            displayItems = mergedDisplay,
            summaryStatus = CortexStepStatus.DONE,
            knownStepCount = 218,
            pendingWaitingSteps = emptyList(),
            isLoadingSteps = false,
            isSyncingLatestSteps = false,
            isForegroundSyncInFlight = false,
            isAwaitingHistoricalPrefix = false,
            isCascadeStreaming = false,
        )
        // Step 217 latest confirmed reply MUST survive promoted silent prefetch intact!
        assertEquals(217, completeness.lastConfirmedStepIndex)
        assertEquals(217, completeness.latestReadableBodyStepIndex)
        assertTrue(completeness.hasCurrentTurnAgentReply)
        assertEquals("Final confirmed answer at step 217", mergedAfterPromotedPrefetch.last().plannerResponse?.response)
        // Gap [0, 148) still exists -> top state MUST NOT emit EXHAUSTED_EARLIEST!
        assertEquals(listOf(StepInterval(0, 148)), completeness.missingGaps)
        val topStateWithGap = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            oldestLoadedStepIndex = 148,
            knownTotalStepCount = 218,
            hasConfirmedBeginningOfHistory = false,
            missingGaps = completeness.missingGaps,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = mergedDisplay.size,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, topStateWithGap.phase)
        assertFalse(topStateWithGap.shouldShowExhaustedEarliest)
    }

    @Test
    fun floatingPillSuppressedDuringActiveSendOrSteerWhenMessagesVisible() {
        val pillWhileSending = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = false,
            isOfflineReconnectingTopLevel = false,
            hasPendingDraft = false,
            isVerificationMode = false,
            isUnsentLocalDraft = false,
            hasPairedOrConnectedBackend = true,
            isConnected = true,
            isConnecting = false,
            isLoadingInitialChat = true,
            isSyncingLatestSteps = true,
            isCascadeStreaming = true,
            hasPendingWaitingStep = false,
            hasDisplayItems = true,
            isAwaitingHistoricalPrefix = false,
            isSendingActiveMessage = true,
        )
        assertEquals(AndroidChatFloatingPillKind.NONE, pillWhileSending)
    }

    @Test
    fun sendingFollowUpWhileHistoryPrefixLoadsPrefersLoadingOlderMessagesOverLoadingConversation() {
        val pill = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = false,
            isOfflineReconnectingTopLevel = false,
            hasPendingDraft = false,
            isVerificationMode = false,
            isUnsentLocalDraft = false,
            hasPairedOrConnectedBackend = true,
            isConnected = true,
            isConnecting = false,
            isLoadingInitialChat = true,
            isSyncingLatestSteps = false,
            isCascadeStreaming = false,
            hasPendingWaitingStep = false,
            hasDisplayItems = true,
            isAwaitingHistoricalPrefix = true,
        )
        assertEquals(
            "When user message is visible and earlier history prefix is loading, show Loading older messages rather than Loading conversation",
            AndroidChatFloatingPillKind.AWAITING_HISTORICAL_PREFIX,
            pill,
        )
    }

    @Test
    fun demoChatOpensAtBottomOnlyForAPendingInlineApproval() {
        assertTrue(shouldOpenDemoChatAtInlineApproval(isVerificationMode = true, hasPendingApproval = true, hasRenderedRows = true))
        assertFalse(shouldOpenDemoChatAtInlineApproval(isVerificationMode = false, hasPendingApproval = true, hasRenderedRows = true))
        assertFalse(shouldOpenDemoChatAtInlineApproval(isVerificationMode = true, hasPendingApproval = false, hasRenderedRows = true))
        assertFalse(shouldOpenDemoChatAtInlineApproval(isVerificationMode = true, hasPendingApproval = true, hasRenderedRows = false))
    }

    @Test
    fun coldOpenStreamingConversationWithEmptyItemsIsLoading() {
        val coldStreamingPill = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = false,
            isOfflineReconnectingTopLevel = false,
            hasPendingDraft = false,
            isVerificationMode = false,
            isUnsentLocalDraft = false,
            hasPairedOrConnectedBackend = true,
            isConnected = true,
            isConnecting = false,
            isLoadingInitialChat = true,
            isSyncingLatestSteps = false,
            isCascadeStreaming = true,
            hasPendingWaitingStep = false,
            hasDisplayItems = false,
            isAwaitingHistoricalPrefix = false,
        )
        assertEquals(
            "Cold-opening a running conversation before steps arrive must count as loading rather than flash the empty-history card",
            AndroidChatFloatingPillKind.LOADING_INITIAL_CONVERSATION,
            coldStreamingPill,
        )

        val visibleStreamingPill = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = false,
            isOfflineReconnectingTopLevel = false,
            hasPendingDraft = false,
            isVerificationMode = false,
            isUnsentLocalDraft = false,
            hasPairedOrConnectedBackend = true,
            isConnected = true,
            isConnecting = false,
            isLoadingInitialChat = true,
            isSyncingLatestSteps = false,
            isCascadeStreaming = true,
            hasPendingWaitingStep = false,
            hasDisplayItems = true,
            isAwaitingHistoricalPrefix = false,
        )
        assertEquals(
            "Once messages are visible, active streaming suppresses the floating loading pill",
            AndroidChatFloatingPillKind.NONE,
            visibleStreamingPill,
        )

        val internalOnlyStreamingLoadedPill = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = false,
            isOfflineReconnectingTopLevel = false,
            hasPendingDraft = false,
            isVerificationMode = false,
            isUnsentLocalDraft = false,
            hasPairedOrConnectedBackend = true,
            isConnected = true,
            isConnecting = false,
            isLoadingInitialChat = false,
            isSyncingLatestSteps = false,
            isCascadeStreaming = true,
            hasPendingWaitingStep = false,
            hasDisplayItems = false,
            isAwaitingHistoricalPrefix = false,
        )
        assertEquals(
            "Once initial load finished with only internal running steps, live Working indicator owns the state without chat-loading-steps",
            AndroidChatFloatingPillKind.NONE,
            internalOnlyStreamingLoadedPill,
        )
    }

    @Test
    fun openScreenFillKeepsBottomAnchoredAndShortCompleteConversationHidesBeginning() {
        assertTrue(
            shouldSnapListToBottomOnTailFollow(
                isVerificationMode = false,
                hasRenderedRows = true,
                isInitialAnchor = false,
                didBackfillHistoryPrepend = false,
                isAutoScrollPinnedToBottom = true,
                isPreparingLocalBatch = false,
                isLoadingEarlierServerHistory = true,
                isExplicitRemoteRevealPending = true,
                isOpenScreenFillActive = true,
            ),
        )
        assertFalse(
            shouldSnapListToBottomOnTailFollow(
                isVerificationMode = false,
                hasRenderedRows = true,
                isInitialAnchor = false,
                didBackfillHistoryPrepend = false,
                isAutoScrollPinnedToBottom = true,
                isPreparingLocalBatch = false,
                isLoadingEarlierServerHistory = true,
                isExplicitRemoteRevealPending = true,
                isOpenScreenFillActive = false,
            ),
        )
        val shortComplete = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            oldestLoadedStepIndex = 0,
            knownTotalStepCount = 4,
            hasConfirmedBeginningOfHistory = true,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 4,
            hasExploredHistory = true,
            isContentScrollable = false,
        )
        assertEquals(HistoryPaginationPhase.IDLE, shortComplete.phase)
        assertFalse(shortComplete.shouldShowExhaustedEarliest)
    }
}
