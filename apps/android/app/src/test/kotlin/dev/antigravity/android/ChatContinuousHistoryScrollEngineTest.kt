package dev.antigravity.android

import androidx.compose.ui.text.AnnotatedString
import dev.antigravity.android.core.ui.components.AndroidHighlightedCodeCache
import dev.antigravity.android.core.ui.components.AndroidMarkdownTableWidthCache
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.ui.chat.AndroidChatHistoryPagingConstants
import dev.antigravity.android.ui.chat.CHAT_TOP_SENTINEL_KEY
import dev.antigravity.android.ui.chat.CHAT_TOP_STATUS_SLOT_KEY
import dev.antigravity.android.ui.chat.ChatAnchorCorrectionPlan
import dev.antigravity.android.ui.chat.ChatHistoryPagingInstrumentation
import dev.antigravity.android.ui.chat.ChatHistoryPagingTriggerSource
import dev.antigravity.android.ui.chat.ChatLocalExpandDelayTracker
import dev.antigravity.android.ui.chat.ChatQuantizedViewportSignal
import dev.antigravity.android.ui.chat.ChatRemotePagingActionKind
import dev.antigravity.android.ui.chat.ChatRemotePagingInput
import dev.antigravity.android.ui.chat.ChatRemotePagingScopeKey
import dev.antigravity.android.ui.chat.ChatRemotePrepLatencyTracker
import dev.antigravity.android.ui.chat.ChatRemoteRelaySessionTracker
import dev.antigravity.android.ui.chat.ChatScrollDirection
import dev.antigravity.android.ui.chat.ChatScrollLiveUpdateGate
import dev.antigravity.android.ui.chat.ChatScrollVelocityBand
import dev.antigravity.android.ui.chat.ChatViewportScrollTracker
import dev.antigravity.android.ui.chat.ChatViewportSnapshot
import dev.antigravity.android.ui.chat.ChatVisibleItemSnapshot
import dev.antigravity.android.ui.chat.ContiguousLocalPrefixMetrics
import dev.antigravity.android.ui.chat.LocalExpansionTriggerReason
import dev.antigravity.android.ui.chat.areActiveChatStatesEquivalentForScreen
import dev.antigravity.android.ui.chat.captureCommitTimeAnchor
import dev.antigravity.android.ui.chat.estimateContiguousHiddenLocalHeightDp
import dev.antigravity.android.ui.chat.evaluateLocalHistoryExpansion
import dev.antigravity.android.ui.chat.evaluatePostCommitAnchorCorrection
import dev.antigravity.android.ui.chat.evaluateUnifiedRemoteHistoryPaging
import dev.antigravity.android.ui.chat.expandOlderChatTailWindow
import dev.antigravity.android.ui.chat.resolveBoundedRenderWindow
import dev.antigravity.android.ui.chat.resolveChatTailWindow
import dev.antigravity.android.ui.chat.resolveEffectiveAdjacentPagePrefetchDepth
import dev.antigravity.android.ui.chat.resolveHistoryPaginationTopState
import dev.antigravity.android.ui.chat.shouldDeferStreamingChatStateDuringScroll
import dev.antigravity.android.ui.review.AndroidDiffLineHighlightCache
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.domain.HistoryPaginationPhase
import dev.antigravity.shared.domain.HistoryPaginationTopState
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.protocol.NetworkQualityBudget
import dev.antigravity.shared.protocol.NetworkQualityTier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic JVM unit test suite for Android continuous-scroll history paging covering:
 * - Pure-local offline continuous expansion (0 / 1 / 59 / 60 / 61 / 300+ items, no stop/network/isLoadingSteps block)
 * - Velocity-aware thresholds (0.75H slow / 1.5H normal / 2.5-3.0H fast), hysteresis & quantization
 * - Exclusions (programmatic scroll, bottom-snap, pull-to-refresh, overscroll bounce, downward reversal)
 * - Commit-time anchor preservation (zero scrollToItem during fling when Compose holds stable key;
 *   fallback to nearest surviving visible item, NEVER snapping to bottom)
 * - Strict 3-unit separation & cache-hole boundary calculation
 * - Unified 3-trigger remote relay (1.2s idle, scroll ETA prefetch while hiddenPrefixCount > 0,
 *   explicit top/retry adoption, stop-no-sweep, reversal cancel, stale scope rejection, partial last page,
 *   failed boundary pause & recovery, Wi-Fi/cellular/weak/low-power/thermal/memory/circuit-breaker budgets)
 * - Bounded render window under 3701 / 10000 steps & top feedback states + instrumentation hooks
 */
class ChatContinuousHistoryScrollEngineTest {
    @Test
    fun viewportChangesAreThrottledPerConversation() {
        val tracker = ChatRemoteRelaySessionTracker()
        assertTrue(tracker.allowViewportChange(0))
        assertFalse(tracker.allowViewportChange(99))
        assertTrue(tracker.allowViewportChange(100))
        assertTrue(ChatRemoteRelaySessionTracker().allowViewportChange(101))
    }


    private fun makeStep(index: Int, type: CortexStepType = CortexStepType.USER_INPUT): CascadeStep =
        CascadeStep(
            cascadeId = "demo-cascade",
            stepIndex = index,
            type = type,
            status = CortexStepStatus.DONE,
            userInput = if (type == CortexStepType.USER_INPUT) "Synthetic prompt $index" else null,
        )

    private fun makeSignal(
        viewportHeightDp: Float = 800f,
        distanceToLocalTopDp: Float = 400f,
        signedUpwardVelocityDpPerSec: Float = 500f,
        isScrollInProgress: Boolean = true,
        isUserDragging: Boolean = false,
        firstVisibleContentRowIndex: Int = 5,
        firstVisibleContentRowKey: String? = "row-5",
        wasChromeAtIndexZero: Boolean = false,
        nearTopEdge: Boolean = distanceToLocalTopDp <= viewportHeightDp * 0.75f,
    ): ChatQuantizedViewportSignal {
        val dir = when {
            signedUpwardVelocityDpPerSec > AndroidChatHistoryPagingConstants.ZERO_VELOCITY_EPSILON_DP_PER_SEC ->
                ChatScrollDirection.UPWARD_TOWARD_OLDER
            signedUpwardVelocityDpPerSec < -AndroidChatHistoryPagingConstants.ZERO_VELOCITY_EPSILON_DP_PER_SEC ->
                ChatScrollDirection.DOWNWARD_TOWARD_NEWER
            else -> ChatScrollDirection.IDLE
        }
        val band = when {
            dir != ChatScrollDirection.UPWARD_TOWARD_OLDER -> ChatScrollVelocityBand.IDLE
            signedUpwardVelocityDpPerSec >= AndroidChatHistoryPagingConstants.LOCAL_FAST_VELOCITY_MIN_DP_PER_SEC ->
                ChatScrollVelocityBand.FAST
            signedUpwardVelocityDpPerSec > AndroidChatHistoryPagingConstants.LOCAL_SLOW_VELOCITY_MAX_DP_PER_SEC ->
                ChatScrollVelocityBand.NORMAL
            else -> ChatScrollVelocityBand.SLOW
        }
        return ChatQuantizedViewportSignal(
            viewportHeightDp = viewportHeightDp,
            density = 2f,
            distanceToLocalTopDp = distanceToLocalTopDp,
            distanceBandIndex = (distanceToLocalTopDp / 100f).toInt().coerceAtLeast(0),
            signedUpwardVelocityDpPerSec = signedUpwardVelocityDpPerSec,
            velocityBand = band,
            direction = dir,
            isScrollInProgress = isScrollInProgress,
            isUserDragging = isUserDragging,
            isDecelerating = isScrollInProgress && !isUserDragging,
            estimatedRowHeightDp = 80f,
            firstVisibleContentRowIndex = firstVisibleContentRowIndex,
            firstVisibleContentRowKey = firstVisibleContentRowKey,
            firstVisibleContentRowOffsetPx = 0,
            wasChromeAtIndexZero = wasChromeAtIndexZero,
            nearTopEdge = nearTopEdge,
        )
    }

    private fun defaultScope(
        cascadeId: String = "demo-cascade",
        generation: Long = 1L,
        dataVersion: Long = 0L,
    ): ChatRemotePagingScopeKey = ChatRemotePagingScopeKey(
        accountKey = "acct-demo",
        channel = "CLOUD_RELAY",
        hostId = "sample-host",
        cascadeId = cascadeId,
        connectionGeneration = generation,
        dataVersion = dataVersion,
    )

    // -------------------------------------------------------------------------
    // 1. Pure-Local Offline Continuous Scroll (0 / 1 / 59 / 60 / 61 / 300 items)
    // -------------------------------------------------------------------------

    @Test
    fun offlineLocalTailWindowHandlesBoundaryItemCounts0_1_59_60_61_300() {
        val countsAndExpectedHidden = listOf(
            0 to 0,
            1 to 0,
            59 to 0,
            60 to 0,
            61 to 1,
            300 to 240,
        )
        for ((total, expectedHidden) in countsAndExpectedHidden) {
            val ids = (0 until total).map { "item-$it" }
            val resolved = resolveChatTailWindow(
                itemIds = ids,
                anchoredTopItemId = null,
                anchoredHiddenPrefixCount = 0,
                previousTotalCount = 0,
                pageSize = 60,
                disableWindowing = false,
            )
            assertEquals("total=$total", expectedHidden, resolved.hiddenPrefixCount)
        }
    }

    @Test
    fun offlineLocalContinuousScrollExpands300ItemsDuringActiveFlingWithoutStopping() {
        val ids = (0 until 300).map { "item-$it" }
        var hidden = 240
        var expansions = 0
        // Simulate continuous fast upward fling (`isScrollInProgress = true`, `firstVisibleContentRowIndex = 12` != 0)
        // completely offline and with zero pause/stop frames.
        while (hidden > 0) {
            val signal = makeSignal(
                viewportHeightDp = 800f,
                distanceToLocalTopDp = 1_500f, // 1.875H away from top — well before hitting item 0!
                signedUpwardVelocityDpPerSec = 1_800f, // fast fling -> threshold >= 2.5H (2000dp)
                isScrollInProgress = true,
                isUserDragging = false,
                firstVisibleContentRowIndex = 12,
                wasChromeAtIndexZero = false,
            )
            val decision = evaluateLocalHistoryExpansion(
                signal = signal,
                hiddenPrefixCount = hidden,
                hasSettledInitialScroll = true,
                isAutoScrollPinnedToBottom = false,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isPreparingLocalBatch = false,
            )
            assertTrue("Expected continuous expansion while hidden=$hidden during fling", decision.shouldExpand)
            assertEquals(LocalExpansionTriggerReason.FAST_UPWARD_SCROLL, decision.reason)
            val (nextHidden, _) = expandOlderChatTailWindow(ids, hidden, pageSize = 60)
            assertTrue(nextHidden < hidden)
            hidden = nextHidden
            expansions += 1
        }
        assertEquals(0, hidden)
        assertEquals(4, expansions) // 240 -> 180 -> 120 -> 60 -> 0
    }

    @Test
    fun localVelocityThresholdsFollow075HSlow_150HNormal_250To300HFastAndManualTap() {
        val h = 800f

        // Slow upward scroll (200 dp/s <= 350): threshold = 0.75 * H = 600 dp
        val slowFar = evaluateLocalHistoryExpansion(
            signal = makeSignal(viewportHeightDp = h, distanceToLocalTopDp = 650f, signedUpwardVelocityDpPerSec = 200f),
            hiddenPrefixCount = 60,
            hasSettledInitialScroll = true,
            isAutoScrollPinnedToBottom = false,
            isProgrammaticScroll = false,
            isPullRefreshing = false,
            isPreparingLocalBatch = false,
        )
        assertEquals(600f, slowFar.enterThresholdDp, 0.5f)
        assertFalse(slowFar.shouldExpand)

        val slowNear = evaluateLocalHistoryExpansion(
            signal = makeSignal(viewportHeightDp = h, distanceToLocalTopDp = 580f, signedUpwardVelocityDpPerSec = 200f),
            hiddenPrefixCount = 60,
            hasSettledInitialScroll = true,
            isAutoScrollPinnedToBottom = false,
            isProgrammaticScroll = false,
            isPullRefreshing = false,
            isPreparingLocalBatch = false,
        )
        assertTrue(slowNear.shouldExpand)
        assertEquals(LocalExpansionTriggerReason.SLOW_UPWARD_OR_NEAR_EDGE_DRAG, slowNear.reason)

        // Normal upward scroll (800 dp/s in (350, 1400)): threshold = 1.5 * H = 1200 dp
        val normalInside = evaluateLocalHistoryExpansion(
            signal = makeSignal(viewportHeightDp = h, distanceToLocalTopDp = 1_150f, signedUpwardVelocityDpPerSec = 800f),
            hiddenPrefixCount = 60,
            hasSettledInitialScroll = true,
            isAutoScrollPinnedToBottom = false,
            isProgrammaticScroll = false,
            isPullRefreshing = false,
            isPreparingLocalBatch = false,
        )
        assertEquals(1_200f, normalInside.enterThresholdDp, 0.5f)
        assertTrue(normalInside.shouldExpand)
        assertEquals(LocalExpansionTriggerReason.NORMAL_UPWARD_SCROLL, normalInside.reason)

        // Fast upward fling (2800 dp/s >= 1400): threshold scales up to 3.0 * H = 2400 dp
        val fastInside = evaluateLocalHistoryExpansion(
            signal = makeSignal(viewportHeightDp = h, distanceToLocalTopDp = 2_300f, signedUpwardVelocityDpPerSec = 2_800f),
            hiddenPrefixCount = 60,
            hasSettledInitialScroll = true,
            isAutoScrollPinnedToBottom = false,
            isProgrammaticScroll = false,
            isPullRefreshing = false,
            isPreparingLocalBatch = false,
        )
        assertEquals(2_400f, fastInside.enterThresholdDp, 0.5f)
        assertTrue(fastInside.shouldExpand)
        assertEquals(LocalExpansionTriggerReason.FAST_UPWARD_SCROLL, fastInside.reason)

        // Low-speed near-edge drag (0 velocity, user holding finger near top) & manual tap still work!
        val nearEdgeDrag = evaluateLocalHistoryExpansion(
            signal = makeSignal(
                viewportHeightDp = h,
                distanceToLocalTopDp = 400f,
                signedUpwardVelocityDpPerSec = 0f,
                isScrollInProgress = true,
                isUserDragging = true,
            ),
            hiddenPrefixCount = 1,
            hasSettledInitialScroll = true,
            isAutoScrollPinnedToBottom = false,
            isProgrammaticScroll = false,
            isPullRefreshing = false,
            isPreparingLocalBatch = false,
        )
        assertTrue(nearEdgeDrag.shouldExpand)

        val manualTap = evaluateLocalHistoryExpansion(
            signal = makeSignal(viewportHeightDp = h, distanceToLocalTopDp = 3_000f, signedUpwardVelocityDpPerSec = 0f),
            hiddenPrefixCount = 1,
            hasSettledInitialScroll = false,
            isAutoScrollPinnedToBottom = true,
            isProgrammaticScroll = true,
            isPullRefreshing = false,
            isPreparingLocalBatch = false,
            isExplicitManualRequest = true,
        )
        assertTrue(manualTap.shouldExpand)
        assertEquals(LocalExpansionTriggerReason.MANUAL_TAP, manualTap.reason)
    }

    @Test
    fun trackerExcludesProgrammaticBottomSnapPullToRefreshAndPrependsFromVelocity() {
        val tracker = ChatViewportScrollTracker()
        val rowIds = (0 until 40).map { "row-$it" }.toSet()

        // Cold-start bottom snap (not settled / programmatic): velocity stays 0, direction IDLE
        val (s1, _) = tracker.sample(
            snapshot = ChatViewportSnapshot(
                viewportHeightPx = 1_600,
                density = 2f,
                totalItemsCount = 41,
                firstVisibleItemIndex = 30,
                firstVisibleItemScrollOffsetPx = 0,
                visibleItems = listOf(ChatVisibleItemSnapshot(30, "row-29", 0, 160)),
                isScrollInProgress = true,
                isUserDragging = false,
                isProgrammaticScroll = true,
                isPullRefreshing = false,
                isPinnedToBottom = true,
                hasSettledInitialScroll = false,
                monotonicNowMs = 1_000L,
            ),
            renderedRowIdSet = rowIds,
            topChromeCount = 1,
        )
        assertEquals(0f, s1.upwardVelocityDpPerSec, 0.01f)
        assertEquals(ChatScrollDirection.IDLE, s1.direction)

        // Settled normal drag upward: row-20 moves DOWN on screen from offset 100 -> 300 in 100ms
        // deltaPx = +200px = +100dp in 0.1s -> instant 1000 dp/s upward
        tracker.sample(
            snapshot = ChatViewportSnapshot(
                viewportHeightPx = 1_600,
                density = 2f,
                totalItemsCount = 41,
                firstVisibleItemIndex = 20,
                firstVisibleItemScrollOffsetPx = 0,
                visibleItems = listOf(
                    ChatVisibleItemSnapshot(20, "row-19", 100, 160),
                    ChatVisibleItemSnapshot(21, "row-20", 260, 160),
                ),
                isScrollInProgress = true,
                isUserDragging = true,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isPinnedToBottom = false,
                hasSettledInitialScroll = true,
                monotonicNowMs = 1_100L,
            ),
            renderedRowIdSet = rowIds,
            topChromeCount = 1,
        )
        val (s3, changed3) = tracker.sample(
            snapshot = ChatViewportSnapshot(
                viewportHeightPx = 1_600,
                density = 2f,
                totalItemsCount = 41,
                firstVisibleItemIndex = 19,
                firstVisibleItemScrollOffsetPx = 0,
                visibleItems = listOf(
                    ChatVisibleItemSnapshot(19, "row-18", 140, 160),
                    ChatVisibleItemSnapshot(20, "row-19", 300, 160),
                ),
                isScrollInProgress = true,
                isUserDragging = true,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isPinnedToBottom = false,
                hasSettledInitialScroll = true,
                monotonicNowMs = 1_200L,
            ),
            renderedRowIdSet = rowIds,
            topChromeCount = 1,
        )
        assertTrue(changed3)
        assertEquals(ChatScrollDirection.UPWARD_TOWARD_OLDER, s3.direction)
        assertTrue(s3.upwardVelocityDpPerSec > 200f)

        // Prepend 60 rows above viewport: row-19's index shifts from 20 -> 80, offset stays 300!
        // Because tracker uses shared content row key offset delta (300 - 300 = 0), NO synthetic spike!
        val expandedRowIds = ((-60 until 40).map { "row-$it" }).toSet()
        val (sAfterPrepend, _) = tracker.sample(
            snapshot = ChatViewportSnapshot(
                viewportHeightPx = 1_600,
                density = 2f,
                totalItemsCount = 101,
                firstVisibleItemIndex = 79,
                firstVisibleItemScrollOffsetPx = 0,
                visibleItems = listOf(
                    ChatVisibleItemSnapshot(79, "row-18", 140, 160),
                    ChatVisibleItemSnapshot(80, "row-19", 300, 160),
                ),
                isScrollInProgress = true,
                isUserDragging = true,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isPinnedToBottom = false,
                hasSettledInitialScroll = true,
                monotonicNowMs = 1_216L,
            ),
            renderedRowIdSet = expandedRowIds,
            topChromeCount = 1,
        )
        assertTrue(sAfterPrepend.upwardVelocityDpPerSec <= s3.upwardVelocityDpPerSec)

        // Pull-to-refresh active: velocity immediately zeroed, direction IDLE
        val (sRefresh, _) = tracker.sample(
            snapshot = ChatViewportSnapshot(
                viewportHeightPx = 1_600,
                density = 2f,
                totalItemsCount = 101,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffsetPx = 0,
                visibleItems = listOf(ChatVisibleItemSnapshot(1, "row--60", 40, 160)),
                isScrollInProgress = true,
                isUserDragging = true,
                isProgrammaticScroll = false,
                isPullRefreshing = true,
                isPinnedToBottom = false,
                hasSettledInitialScroll = true,
                monotonicNowMs = 1_250L,
            ),
            renderedRowIdSet = expandedRowIds,
            topChromeCount = 1,
        )
        assertEquals(0f, sRefresh.upwardVelocityDpPerSec, 0.01f)
        assertEquals(ChatScrollDirection.IDLE, sRefresh.direction)
    }

    @Test
    fun quantizerSuppressesSubBandJitterSpam() {
        val tracker = ChatViewportScrollTracker()
        val rowIds = (0 until 50).map { "row-$it" }.toSet()

        val (_, firstEmit) = tracker.sample(
            snapshot = ChatViewportSnapshot(
                viewportHeightPx = 1_600,
                density = 2f,
                totalItemsCount = 50,
                firstVisibleItemIndex = 20,
                firstVisibleItemScrollOffsetPx = 10,
                visibleItems = listOf(ChatVisibleItemSnapshot(20, "row-20", -10, 160)),
                isScrollInProgress = false,
                isUserDragging = false,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isPinnedToBottom = false,
                hasSettledInitialScroll = true,
                monotonicNowMs = 100L,
            ),
            renderedRowIdSet = rowIds,
            topChromeCount = 0,
        )
        assertTrue(firstEmit)

        // Tiny 4px jitter within the exact same quantized band -> should NOT spam policy!
        val (_, jitterEmit) = tracker.sample(
            snapshot = ChatViewportSnapshot(
                viewportHeightPx = 1_600,
                density = 2f,
                totalItemsCount = 50,
                firstVisibleItemIndex = 20,
                firstVisibleItemScrollOffsetPx = 14,
                visibleItems = listOf(ChatVisibleItemSnapshot(20, "row-20", -14, 160)),
                isScrollInProgress = false,
                isUserDragging = false,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isPinnedToBottom = false,
                hasSettledInitialScroll = true,
                monotonicNowMs = 116L,
            ),
            renderedRowIdSet = rowIds,
            topChromeCount = 0,
        )
        assertFalse(jitterEmit)
    }

    // -------------------------------------------------------------------------
    // 2. Commit-Time Anchor Preservation & Fallback (Never Snap To Bottom)
    // -------------------------------------------------------------------------

    @Test
    fun commitTimeAnchorSkipsScrollToItemWhenComposeHoldsStableKeyDuringFling() {
        val visibleBefore = listOf(
            ChatVisibleItemSnapshot(index = 6, key = "row-60", offsetPx = -42, sizePx = 180),
            ChatVisibleItemSnapshot(index = 7, key = "row-61", offsetPx = 138, sizePx = 220),
        )
        val anchor = captureCommitTimeAnchor(
            visibleItems = visibleBefore,
            renderedRowIdSet = setOf("row-60", "row-61", "row-62"),
            monotonicNowMs = 5_000L,
        )
        assertNotNull(anchor)
        assertEquals("row-60", anchor!!.rowKey)
        assertEquals(-42, anchor.viewportOffsetPx)
        assertFalse(anchor.wasChromeAtIndexZero)

        // After prepending 60 older rows, LazyColumn's stable-key tracking automatically moved row-60
        // to index 66 with offset -41 (1px <= 2px tolerance).
        val newRowIds = (0 until 120).map { "row-$it" }
        val postVisible = listOf(
            ChatVisibleItemSnapshot(index = 66, key = "row-60", offsetPx = -41, sizePx = 180),
            ChatVisibleItemSnapshot(index = 67, key = "row-61", offsetPx = 139, sizePx = 220),
        )
        val plan = evaluatePostCommitAnchorCorrection(
            anchor = anchor,
            postCommitVisibleItems = postVisible,
            newRenderedRowIds = newRowIds,
            topChromeCount = 1,
        )
        assertTrue(plan is ChatAnchorCorrectionPlan.NoCorrectionNeeded)
        assertEquals(1, (plan as ChatAnchorCorrectionPlan.NoCorrectionNeeded).measuredDriftPx)
    }

    @Test
    fun commitTimeAnchorCompensatesWhenChromeWasAtIndexZeroAndFallsBackWithoutBottomSnap() {
        // Case A: User hit sentinel at index 0 -> captureCommitTimeAnchor skips chrome & anchors on row-60.
        val visibleWithSentinel = listOf(
            ChatVisibleItemSnapshot(index = 0, key = CHAT_TOP_SENTINEL_KEY, offsetPx = 0, sizePx = 24),
            ChatVisibleItemSnapshot(index = 1, key = "row-60", offsetPx = 24, sizePx = 180),
            ChatVisibleItemSnapshot(index = 2, key = "row-61", offsetPx = 204, sizePx = 160),
        )
        val anchor = captureCommitTimeAnchor(
            visibleItems = visibleWithSentinel,
            renderedRowIdSet = setOf("row-60", "row-61"),
            monotonicNowMs = 6_000L,
        )!!
        assertEquals("row-60", anchor.rowKey)
        assertEquals(24, anchor.viewportOffsetPx)
        assertTrue(anchor.wasChromeAtIndexZero)
        assertEquals(listOf("row-61"), anchor.fallbackRowKeys)

        // Compose kept sentinel at index 0 so row-60 jumped off-screen -> plan adjusts directly to row-60!
        val newRowIds = (0 until 120).map { "row-$it" }
        val planA = evaluatePostCommitAnchorCorrection(
            anchor = anchor,
            postCommitVisibleItems = listOf(
                ChatVisibleItemSnapshot(index = 0, key = CHAT_TOP_SENTINEL_KEY, offsetPx = 0, sizePx = 24),
                ChatVisibleItemSnapshot(index = 1, key = "row-0", offsetPx = 24, sizePx = 140),
            ),
            newRenderedRowIds = newRowIds,
            topChromeCount = 1,
        )
        assertTrue(planA is ChatAnchorCorrectionPlan.AdjustToItem)
        val adjustA = planA as ChatAnchorCorrectionPlan.AdjustToItem
        assertEquals(61, adjustA.targetListIndex) // topChromeCount(1) + row-60 index(60)
        assertEquals(-24f, adjustA.scrollByPx, 0.01f)
        assertFalse(adjustA.usedFallback)

        // Case B: Primary anchor row-60 disappeared (e.g. merged/deleted evidence group) ->
        // falls back to nearest surviving visible item row-61, NEVER snapping to bottom!
        val mutatedRowIds = newRowIds.filterNot { it == "row-60" }
        val planB = evaluatePostCommitAnchorCorrection(
            anchor = anchor,
            postCommitVisibleItems = listOf(
                ChatVisibleItemSnapshot(index = 61, key = "row-61", offsetPx = 0, sizePx = 160),
            ),
            newRenderedRowIds = mutatedRowIds,
            topChromeCount = 1,
        )
        assertTrue(planB is ChatAnchorCorrectionPlan.AdjustToItem)
        val adjustB = planB as ChatAnchorCorrectionPlan.AdjustToItem
        assertTrue(adjustB.usedFallback)
        assertEquals(1 + mutatedRowIds.indexOf("row-61"), adjustB.targetListIndex)
    }

    // -------------------------------------------------------------------------
    // 3. Strict 3-Unit Separation & Cache Hole Boundary
    // -------------------------------------------------------------------------

    @Test
    fun contiguousHiddenLocalHeightStopsAtFirstCacheHoleAndCountsExpandedEvidenceRows() {
        // Cached steps have a hole [3574, 3651): cached [0, 20) and [3651, 3671)
        val oldCachedSteps = (0 until 20).map { makeStep(it) }
        val tailSteps = (3651 until 3671).map { makeStep(it) }
        val allSteps = oldCachedSteps + tailSteps

        // Build display items: 20 items from [0, 20), plus 1 expanded evidence group (5 steps) + 15 singles in tail
        val oldDisplayItems = oldCachedSteps.map { CascadeDisplayItem.Single(it) }
        val tailGroup = CascadeDisplayItem.EvidenceGroup(
            id = "group-3651",
            steps = tailSteps.subList(0, 5), // steps 3651..3655
        )
        val tailSingles = tailSteps.drop(5).map { CascadeDisplayItem.Single(it) } // steps 3656..3670
        val allDisplayItems = oldDisplayItems + listOf(tailGroup) + tailSingles

        // Currently rendered starts at tailSingles[5] -> hiddenPrefixCount = 20 (old) + 1 (group) + 5 (tail singles) = 26
        val metrics = estimateContiguousHiddenLocalHeightDp(
            allSteps = allSteps,
            displayItems = allDisplayItems,
            hiddenPrefixCount = 26,
            estimatedRowHeightDp = 60f,
            expandedEvidenceGroupIds = setOf("group-3651"),
        )
        // Must STOP at the cache hole [3574, 3651): only counts 1 expanded group (1+5=6 rows) + 5 singles = 11 rows!
        // Must NOT count the 20 oldDisplayItems on the far side of the hole!
        assertEquals(0, metrics.oldestLoadedStepIndex)
        assertEquals(3651, metrics.oldestContiguousCachedStepIndex)
        assertEquals(3651, metrics.nextRemoteGapEndExclusive)
        assertTrue(metrics.hasRemoteGapBeforeContiguousLocal)
        assertEquals(6, metrics.contiguousHiddenDisplayItemCount) // 5 singles + 1 evidence group
        assertEquals(11, metrics.contiguousHiddenRowEstimate) // 5 + (1 header + 5 steps)
        assertEquals(660f, metrics.estimatedHiddenPrefixHeightDp, 0.5f)
    }

    // -------------------------------------------------------------------------
    // 4. Unified Remote Relay, Dedup, Stop-No-Sweep, Budgets & 3701/10000 Steps
    // -------------------------------------------------------------------------

    @Test
    fun remotePrefetchTriggersWhileHiddenPrefixCountPositiveWhenApproachingGap() {
        val scope = defaultScope()
        val signal = makeSignal(
            viewportHeightDp = 800f,
            distanceToLocalTopDp = 300f,
            signedUpwardVelocityDpPerSec = 1_600f, // 1600 dp/s * 1.0s prep = 1600 dp threshold (2.0H)
        )
        // hiddenPrefixCount > 0 (8 hidden local items = 640dp), total distance to remote gap = 300 + 640 = 940dp <= 1600dp!
        val prefix = ContiguousLocalPrefixMetrics(
            oldestLoadedStepIndex = 3651,
            oldestContiguousCachedStepIndex = 3651,
            contiguousHiddenDisplayItemCount = 8,
            contiguousHiddenRowEstimate = 8,
            estimatedHiddenPrefixHeightDp = 640f,
            hasRemoteGapBeforeContiguousLocal = true,
        )
        val decision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.SCROLL_PROGRESS,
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
                networkBudget = NetworkQualityBudget.forTier(NetworkQualityTier.EXCELLENT_WIFI),
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = true,
                inFlightBeforeStepIndex = null,
                inFlightIsSpeculative = false,
                inFlightScopeKey = null,
                prefetchedAheadPagesCount = 0,
                estimatedPrepTimeMs = 1_000L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.PREFETCH_TO_CACHE, decision.action)
        assertEquals(StepInterval(3531, 3651), decision.targetRange)
        assertEquals(3651, decision.beforeStepIndex)
        assertEquals(940f, decision.distanceToRemoteGapDp, 0.5f)
        assertEquals(1_600f, decision.remotePrefetchThresholdDp, 0.5f)
    }

    @Test
    fun concurrentIdleScrollAndExplicitTriggersDedupAndAdoptInFlightRequest() {
        val scope = defaultScope()
        val tracker = ChatRemoteRelaySessionTracker()
        tracker.syncScope(scope)

        val prefix = ContiguousLocalPrefixMetrics(
            oldestLoadedStepIndex = 3651,
            oldestContiguousCachedStepIndex = 3651,
            contiguousHiddenDisplayItemCount = 0,
            contiguousHiddenRowEstimate = 0,
            estimatedHiddenPrefixHeightDp = 0f,
            hasRemoteGapBeforeContiguousLocal = true,
        )
        val wifiBudget = NetworkQualityBudget.forTier(NetworkQualityTier.EXCELLENT_WIFI)

        // 1) 1.2s post-entry idle prefetch fires first
        val idleDecision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE,
                signal = makeSignal(distanceToLocalTopDp = 800f, signedUpwardVelocityDpPerSec = 0f, isScrollInProgress = false),
                contiguousLocalPrefix = prefix,
                hasSettledInitialScroll = true,
                hasUnloadedServerHistoryPrefix = true,
                isAutoScrollPinnedToBottom = true,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isAwaitingHistoricalPrefix = false,
                isCascadeStreaming = false,
                isCloudSession = false,
                isVerificationMode = false,
                isNetworkReachable = true,
                isNetworkingSuspended = false,
                isHostOnline = true,
                networkBudget = wifiBudget,
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = tracker.hasAlreadyIdlePreloaded,
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 700L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.PREFETCH_TO_CACHE, idleDecision.action)
        tracker.beginRequest(scope, beforeStepIndex = 3651, isSpeculative = true, fromIdlePreload = true)

        // 2) Scroll trigger while idle prefetch is in-flight -> deduped (NONE)
        val scrollDedup = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.SCROLL_PROGRESS,
                signal = makeSignal(distanceToLocalTopDp = 200f, signedUpwardVelocityDpPerSec = 900f),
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
                networkBudget = wifiBudget,
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = tracker.hasAlreadyIdlePreloaded,
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 700L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.NONE, scrollDedup.action)
        assertEquals("in_flight_dedup", scrollDedup.reason)

        // 3) User reaches top explicitly while same range is in-flight -> adopts in-flight without duplicate RPC!
        val explicitAdopt = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                signal = makeSignal(distanceToLocalTopDp = 0f, signedUpwardVelocityDpPerSec = 0f, wasChromeAtIndexZero = true),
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
                networkBudget = wifiBudget,
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = tracker.hasAlreadyIdlePreloaded,
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 700L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.ADOPT_IN_FLIGHT_AS_EXPLICIT, explicitAdopt.action)
        tracker.promoteInFlightToExplicit()
        assertTrue(tracker.pendingRevealOnExplicitCompletion)
        assertFalse(tracker.inFlightIsSpeculative)
    }

    @Test
    fun stopNoSweepBlocksSecondSpeculativePageUntilUserAdvancesAndCancelsOnFastReversal() {
        val scope = defaultScope()
        val tracker = ChatRemoteRelaySessionTracker()
        tracker.syncScope(scope)
        val wifiBudget = NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI)

        // Page 1 speculative prefetch completes [3601, 3651)
        tracker.beginRequest(scope, beforeStepIndex = 3651, isSpeculative = true, fromIdlePreload = false)
        assertTrue(tracker.completeSuccess(scope, beforeStepIndex = 3651, newOldestContiguousStepIndex = 3601))
        assertEquals(1, tracker.prefetchedAheadPagesCount)
        assertFalse(tracker.pendingRevealOnExplicitCompletion) // landed silently in cache!

        // Immediately after page 1 arrives, NO auto-loop to fetch [3551, 3601) without user consuming cached prefix!
        val prefixAfterP1 = ContiguousLocalPrefixMetrics(3601, 3601, 20, 20, 400f, true)
        val blockedAutoLoop = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.SCROLL_PROGRESS,
                signal = makeSignal(distanceToLocalTopDp = 100f, signedUpwardVelocityDpPerSec = 1_200f),
                contiguousLocalPrefix = prefixAfterP1,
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
                networkBudget = wifiBudget,
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = true,
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 900L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.NONE, blockedAutoLoop.action)
        assertEquals("lead_cap_reached", blockedAutoLoop.reason)

        // User advances upward and consumes cached prefix -> unlocks next exact page [3551, 3601)!
        tracker.onUserConsumedCachedPrefix()
        assertEquals(0, tracker.prefetchedAheadPagesCount)
        val unlockedPage2 = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.SCROLL_PROGRESS,
                signal = makeSignal(distanceToLocalTopDp = 100f, signedUpwardVelocityDpPerSec = 1_200f),
                contiguousLocalPrefix = prefixAfterP1,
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
                networkBudget = wifiBudget,
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = true,
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 900L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.PREFETCH_TO_CACHE, unlockedPage2.action)
        assertEquals(StepInterval(3511, 3601), unlockedPage2.targetRange)

        // Start page 2 speculative prefetch, then user reverses downward fast (-1200 dp/s <= -900 dp/s) -> CANCEL!
        tracker.beginRequest(scope, beforeStepIndex = 3601, isSpeculative = true, fromIdlePreload = false)
        val cancelDecision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.SCROLL_PROGRESS,
                signal = makeSignal(distanceToLocalTopDp = 900f, signedUpwardVelocityDpPerSec = -1_200f),
                contiguousLocalPrefix = prefixAfterP1,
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
                networkBudget = wifiBudget,
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = true,
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 900L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.CANCEL_SPECULATIVE, cancelDecision.action)
        assertEquals("fast_downward_reversal", cancelDecision.reason)
    }

    @Test
    fun partialLastPage_serverIgnoringRange_andStaleGenerationRejection() {
        val scopeV1 = defaultScope(generation = 1L, dataVersion = 1L)
        val tracker = ChatRemoteRelaySessionTracker()
        tracker.syncScope(scopeV1)

        // Partial last page: beforeStepIndex = 23, pageSize = 50 -> exact range [0, 23)
        val partialDecision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scopeV1,
                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                signal = makeSignal(distanceToLocalTopDp = 0f, signedUpwardVelocityDpPerSec = 0f),
                contiguousLocalPrefix = ContiguousLocalPrefixMetrics(23, 23, 0, 0, 0f, true),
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
                networkBudget = NetworkQualityBudget.forTier(NetworkQualityTier.EXCELLENT_WIFI),
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = true,
                inFlightBeforeStepIndex = null,
                inFlightIsSpeculative = false,
                inFlightScopeKey = null,
                prefetchedAheadPagesCount = 0,
                estimatedPrepTimeMs = 500L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.EXPLICIT_LOAD, partialDecision.action)
        assertEquals(StepInterval(0, 23), partialDecision.targetRange)

        // Server ignores range (returns oldest index still >= beforeStepIndex) -> pauses auto-retry at boundary
        tracker.beginRequest(scopeV1, beforeStepIndex = 23, isSpeculative = false, fromIdlePreload = false)
        assertTrue(tracker.completeSuccess(scopeV1, beforeStepIndex = 23, newOldestContiguousStepIndex = 23))
        assertEquals(23, tracker.failedBoundaryStepIndex)
        assertEquals("No earlier messages returned.", tracker.errorMessage)

        // Stale completion after switching conversation or bumping connectionGeneration is rejected!
        tracker.beginRequest(scopeV1, beforeStepIndex = 23, isSpeculative = false, fromIdlePreload = false)
        val scopeSwitched = defaultScope(cascadeId = "other-cascade", generation = 2L, dataVersion = 0L)
        assertTrue(tracker.syncScope(scopeSwitched))
        assertFalse(tracker.completeSuccess(scopeV1, beforeStepIndex = 23, newOldestContiguousStepIndex = 0))
        assertNull(tracker.errorMessage)
    }

    @Test
    fun networkPowerThermalMemoryCircuitBreakerBudgetsAndZeroVelocitySafety() {
        val excellent = NetworkQualityBudget.forTier(NetworkQualityTier.EXCELLENT_WIFI)
        val normalWifi = NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI)
        val cellular = NetworkQualityBudget.forTier(NetworkQualityTier.CELLULAR_5G)
        val weak = NetworkQualityBudget.forTier(NetworkQualityTier.WEAK)
        val veryWeak = NetworkQualityBudget.forTier(NetworkQualityTier.VERY_WEAK)

        fun depth(
            budget: NetworkQualityBudget,
            online: Boolean = true,
            foreground: Boolean = true,
            lowPower: Boolean = false,
            thermal: Boolean = false,
            memoryPressure: Boolean = false,
            circuitBreaker: Boolean = false,
            streaming: Boolean = false,
        ) = resolveEffectiveAdjacentPagePrefetchDepth(
            networkBudget = budget,
            isNetworkReachable = online,
            isNetworkingSuspended = false,
            isHostOnline = online,
            isAppInForeground = foreground,
            enableSpeculativePreload = true,
            isLowPowerMode = lowPower,
            isThermalThrottled = thermal,
            isMemoryUnderPressure = memoryPressure,
            isCircuitBreakerOpen = circuitBreaker,
            isCascadeStreaming = streaming,
            isVerificationMode = false,
        )

        assertEquals(2, depth(excellent))
        assertEquals(1, depth(normalWifi))
        assertEquals(1, depth(cellular))
        assertEquals(0, depth(weak))
        assertEquals(0, depth(veryWeak))
        assertEquals(0, depth(excellent, lowPower = true))
        assertEquals(0, depth(excellent, thermal = true))
        assertEquals(0, depth(excellent, memoryPressure = true))
        assertEquals(0, depth(excellent, circuitBreaker = true))
        assertEquals(0, depth(excellent, streaming = true))
        assertEquals(0, depth(excellent, foreground = false))
        assertEquals(0, depth(excellent, online = false))

        // On cellular (speculative depth = 0), explicit top/retry still works online!
        val explicitOnCellular = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = defaultScope(),
                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                signal = makeSignal(distanceToLocalTopDp = 0f, signedUpwardVelocityDpPerSec = 0f),
                contiguousLocalPrefix = ContiguousLocalPrefixMetrics(500, 500, 0, 0, 0f, true),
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
                networkBudget = cellular,
                isLowPowerMode = true,
                isThermalThrottled = true,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = true,
                inFlightBeforeStepIndex = null,
                inFlightIsSpeculative = false,
                inFlightScopeKey = null,
                prefetchedAheadPagesCount = 0,
                estimatedPrepTimeMs = 1_400L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.EXPLICIT_LOAD, explicitOnCellular.action)
        assertEquals(Long.MAX_VALUE, explicitOnCellular.etaToRemoteGapMs) // zero-velocity safety: no div-by-zero!

        // Zero velocity never auto-triggers speculative SCROLL_PROGRESS prefetch
        val zeroVelocityScroll = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = defaultScope(),
                triggerSource = ChatHistoryPagingTriggerSource.SCROLL_PROGRESS,
                signal = makeSignal(distanceToLocalTopDp = 10f, signedUpwardVelocityDpPerSec = 0f, isScrollInProgress = false),
                contiguousLocalPrefix = ContiguousLocalPrefixMetrics(500, 500, 0, 0, 0f, true),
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
                networkBudget = excellent,
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = true,
                inFlightBeforeStepIndex = null,
                inFlightIsSpeculative = false,
                inFlightScopeKey = null,
                prefetchedAheadPagesCount = 0,
                estimatedPrepTimeMs = 500L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.NONE, zeroVelocityScroll.action)
        assertEquals("zero_velocity_idle", zeroVelocityScroll.reason)
        assertEquals(Long.MAX_VALUE, zeroVelocityScroll.etaToRemoteGapMs)
    }

    @Test
    fun latencyTrackerComputesPerBucketP90AndSeparatesFailureCancelStats() {
        val tracker = ChatRemotePrepLatencyTracker()
        // Cold start defaults include overhead (60 + 40 + 180 = 280ms)
        val coldLan = tracker.estimatedPrepTimeMs("DIRECT", "host-1", NetworkQualityTier.EXCELLENT_WIFI)
        val coldRelay = tracker.estimatedPrepTimeMs("CLOUD_RELAY", "host-1", NetworkQualityTier.EXCELLENT_WIFI)
        assertTrue(coldRelay > coldLan)

        val samples = listOf(100L, 120L, 140L, 160L, 180L, 200L, 220L, 240L, 500L, 900L)
        samples.forEach { tracker.recordSuccess("CLOUD_RELAY", "host-1", NetworkQualityTier.EXCELLENT_WIFI, it) }
        tracker.recordFailure("CLOUD_RELAY", "host-1", NetworkQualityTier.EXCELLENT_WIFI)
        tracker.recordCancel("CLOUD_RELAY", "host-1", NetworkQualityTier.EXCELLENT_WIFI)
        tracker.recordCancel("CLOUD_RELAY", "host-1", NetworkQualityTier.EXCELLENT_WIFI)

        // P90 index = round((10-1)*0.9) = 8 -> 500ms + 280ms overhead = 780ms
        assertEquals(780L, tracker.estimatedPrepTimeMs("CLOUD_RELAY", "host-1", NetworkQualityTier.EXCELLENT_WIFI))
        assertEquals(1, tracker.failureCount("CLOUD_RELAY", "host-1", NetworkQualityTier.EXCELLENT_WIFI))
        assertEquals(2, tracker.cancelCount("CLOUD_RELAY", "host-1", NetworkQualityTier.EXCELLENT_WIFI))
    }

    // -------------------------------------------------------------------------
    // 5. Bounded Rendering (3701 / 10000 steps), Top Feedback & Instrumentation
    // -------------------------------------------------------------------------

    @Test
    fun boundedRenderWindowCapsMountedItemsUnderLargeHistoryAndPressureAndRestoresTail() {
        // 10,000-step conversation collapsed into 1,200 display items; user scrolled all the way to hiddenPrefix = 0
        val normalSlice = resolveBoundedRenderWindow(
            totalDisplayItemCount = 1_200,
            hiddenPrefixCount = 0,
            firstVisibleRenderedDisplayIndex = 10,
            isAutoScrollPinnedToBottom = false,
            disableWindowing = false,
            isUnderResourcePressure = false,
        )
        assertEquals(360, normalSlice.renderedCount)
        assertEquals(840, normalSlice.trimmedSuffixCount)

        val pressureSlice = resolveBoundedRenderWindow(
            totalDisplayItemCount = 1_200,
            hiddenPrefixCount = 0,
            firstVisibleRenderedDisplayIndex = 10,
            isAutoScrollPinnedToBottom = false,
            disableWindowing = false,
            isUnderResourcePressure = true,
        )
        assertEquals(180, pressureSlice.renderedCount)
        assertEquals(1_020, pressureSlice.trimmedSuffixCount)

        // Scrolling back down to bottom / pinning restores the entire tail seamlessly
        val restored = resolveBoundedRenderWindow(
            totalDisplayItemCount = 1_200,
            hiddenPrefixCount = 0,
            firstVisibleRenderedDisplayIndex = 1_190,
            isAutoScrollPinnedToBottom = true,
            disableWindowing = false,
            isUnderResourcePressure = true,
        )
        assertEquals(0, restored.trimmedSuffixCount)
        assertEquals(1_200, restored.visibleEndIndexExclusive)
    }

    @Test
    fun topPaginationStateCoversIdleLocalDelayedLoadingRetryOfflineAndConfirmedExhausted() {
        // Local folded prefix present -> stays IDLE (instant local expand, no offline/remote chrome).
        val withLocalPrefix = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 15,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            isNetworkReachable = false,
            isHostOnline = false,
            oldestLoadedStepIndex = 500,
            knownTotalStepCount = 600,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 80,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, withLocalPrefix.phase)
        assertFalse(withLocalPrefix.shouldShowTopLoading)

        // Active remote load at top -> LOADING_REMOTE.
        val loadingRemote = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            isExplicitRemoteLoadInFlight = true,
            oldestLoadedStepIndex = 500,
            knownTotalStepCount = 600,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 80,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.LOADING_REMOTE, loadingRemote.phase)
        assertTrue(loadingRemote.shouldShowTopLoading)

        // Paging failure at top -> RETRYABLE_ERROR (never EXHAUSTED_EARLIEST).
        val retryableError = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            failedBeforeStepIndex = 500,
            errorMessage = "Request timed out",
            oldestLoadedStepIndex = 500,
            knownTotalStepCount = 600,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 80,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.RETRYABLE_ERROR, retryableError.phase)
        assertTrue(retryableError.shouldShowRetry)
        assertFalse(retryableError.shouldShowExhaustedEarliest)

        // Offline at top while unloaded server history exists -> OFFLINE_CACHED_ONLY.
        val offlineCachedOnly = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            isNetworkReachable = false,
            isHostOnline = false,
            oldestLoadedStepIndex = 500,
            knownTotalStepCount = 600,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 80,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.OFFLINE_CACHED_ONLY, offlineCachedOnly.phase)
        assertTrue(offlineCachedOnly.shouldShowOfflineNotice)

        // Confirmed beginning of history (step 0, no gaps, no failure) -> EXHAUSTED_EARLIEST.
        val exhaustedEarliest = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            oldestLoadedStepIndex = 0,
            knownTotalStepCount = 80,
            hasConfirmedBeginningOfHistory = true,
            missingGaps = emptyList(),
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 80,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.EXHAUSTED_EARLIEST, exhaustedEarliest.phase)
        assertTrue(exhaustedEarliest.shouldShowExhaustedEarliest)

        // Brand-new short conversation (2 items, never explored history) -> IDLE (no extra noise).
        val shortNewChat = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            oldestLoadedStepIndex = 0,
            knownTotalStepCount = 2,
            hasConfirmedBeginningOfHistory = true,
            missingGaps = emptyList(),
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 2,
            hasExploredHistory = false,
        )
        assertEquals(HistoryPaginationPhase.IDLE, shortNewChat.phase)
    }

    @Test
    fun offlineIsSaidBeforeAnEarlierFailure() {
        fun phase(isNetworkReachable: Boolean, isHostOnline: Boolean) = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            failedBeforeStepIndex = 500,
            errorMessage = "Request timed out",
            isNetworkReachable = isNetworkReachable,
            isHostOnline = isHostOnline,
            oldestLoadedStepIndex = 500,
            knownTotalStepCount = 600,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 80,
            hasExploredHistory = true,
        ).phase
        assertEquals(HistoryPaginationPhase.OFFLINE_CACHED_ONLY, phase(isNetworkReachable = false, isHostOnline = true))
        assertEquals(HistoryPaginationPhase.OFFLINE_CACHED_ONLY, phase(isNetworkReachable = true, isHostOnline = false))
        assertEquals(HistoryPaginationPhase.RETRYABLE_ERROR, phase(isNetworkReachable = true, isHostOnline = true))

        // Stale failure boundary (180) is dropped once a wider tail advances oldestLoadedStepIndex to 159.
        val advanced = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            failedBeforeStepIndex = 180,
            errorMessage = "Request timed out",
            isNetworkReachable = true,
            isHostOnline = true,
            oldestLoadedStepIndex = 159,
            knownTotalStepCount = 209,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 50,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, advanced.phase)

        // When step 0 is passed while a failure boundary is still active, EXHAUSTED_EARLIEST stays forbidden.
        val stillBlockedAtZero = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            failedBeforeStepIndex = 180,
            errorMessage = "Request timed out",
            isNetworkReachable = true,
            isHostOnline = true,
            oldestLoadedStepIndex = 0,
            knownTotalStepCount = 209,
            hasConfirmedBeginningOfHistory = true,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 80,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.RETRYABLE_ERROR, stillBlockedAtZero.phase)
    }

    @Test
    fun slowNetworkSilentPrefetchStaysHiddenAwayFromTopAndPromotesWithoutDuplicateRpcAtTop() {
        val scope = defaultScope()
        val tracker = ChatRemoteRelaySessionTracker()
        val steps = (198 until 218).map { makeStep(it) }
        val items = CascadeDisplayItem.buildDisplayItems(steps)
        val prefix = estimateContiguousHiddenLocalHeightDp(steps, items, 0, 80f)
        val expectedRange = StepInterval(148, 198)
        var issuedRpcCount = 0

        // 1. User is scrolling upward away from top (distance 280dp): speculative prefetch starts silently.
        val prefetchDecision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.SCROLL_PROGRESS,
                signal = makeSignal(
                    distanceToLocalTopDp = 280f,
                    signedUpwardVelocityDpPerSec = 900f,
                    wasChromeAtIndexZero = false,
                ),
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
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 1_200L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.PREFETCH_TO_CACHE, prefetchDecision.action)
        issuedRpcCount += 1
        tracker.beginRequest(
            scopeKey = scope,
            beforeStepIndex = prefetchDecision.beforeStepIndex,
            isSpeculative = true,
            fromIdlePreload = false,
            targetRange = expectedRange,
        )

        // While user is NOT at top, top state MUST stay IDLE (silent, zero top spinner).
        val awayFromTopState = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = false,
            isSilentPrefetchInFlight = tracker.isSilentPrefetchInFlight,
            isExplicitRemoteLoadInFlight = tracker.isExplicitRemoteLoadInFlight,
            wasPromotedFromSilentPrefetch = tracker.wasPromotedFromSilentPrefetch,
            activeRequestRange = tracker.inFlightRange,
            oldestLoadedStepIndex = 198,
            knownTotalStepCount = 218,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = items.size,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, awayFromTopState.phase)
        assertTrue(awayFromTopState.isSilentPrefetchInFlight)
        assertFalse(awayFromTopState.shouldShowTopLoading)

        // 2. Slow network: user reaches top while silent prefetch is STILL in flight -> adopt & promote!
        val arriveTopDecision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                signal = makeSignal(
                    distanceToLocalTopDp = 0f,
                    signedUpwardVelocityDpPerSec = 0f,
                    wasChromeAtIndexZero = true,
                ).copy(isAtTopBoundary = true),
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
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 1_200L,
            ),
        )
        // Reuses in-flight request with ZERO duplicate RPC!
        assertEquals(ChatRemotePagingActionKind.ADOPT_IN_FLIGHT_AS_EXPLICIT, arriveTopDecision.action)
        assertTrue(tracker.promoteInFlightToExplicit())
        assertEquals(1, issuedRpcCount)
        assertTrue(tracker.pendingRevealOnExplicitCompletion)
        assertTrue(tracker.wasPromotedFromSilentPrefetch)

        // Top state immediately upgrades IDLE -> LOADING_REMOTE!
        val atTopPromotedState = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            isSilentPrefetchInFlight = tracker.isSilentPrefetchInFlight,
            isExplicitRemoteLoadInFlight = tracker.isExplicitRemoteLoadInFlight,
            wasPromotedFromSilentPrefetch = tracker.wasPromotedFromSilentPrefetch,
            activeRequestRange = tracker.inFlightRange,
            oldestLoadedStepIndex = 198,
            knownTotalStepCount = 218,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = items.size,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.LOADING_REMOTE, atTopPromotedState.phase)
        assertTrue(atTopPromotedState.shouldShowTopLoading)
        assertTrue(atTopPromotedState.wasPromotedFromSilentPrefetch)
        assertEquals(expectedRange, atTopPromotedState.activeRequestRange)

        // Even another top event while promoted request is still running issues ZERO duplicate RPC!
        val repeatedTopDecision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                signal = makeSignal(
                    distanceToLocalTopDp = 0f,
                    signedUpwardVelocityDpPerSec = 0f,
                    wasChromeAtIndexZero = true,
                ).copy(isAtTopBoundary = true),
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
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 1_200L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.NONE, repeatedTopDecision.action)
        assertEquals("already_explicit_in_flight", repeatedTopDecision.reason)
        assertEquals(1, issuedRpcCount)

        // 3. Promoted page finishes -> loading clears cleanly!
        assertTrue(tracker.completeSuccess(scope, beforeStepIndex = 198, newOldestContiguousStepIndex = 148))
        val afterCompleteState = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            isSilentPrefetchInFlight = tracker.isSilentPrefetchInFlight,
            isExplicitRemoteLoadInFlight = tracker.isExplicitRemoteLoadInFlight,
            wasPromotedFromSilentPrefetch = tracker.wasPromotedFromSilentPrefetch,
            activeRequestRange = tracker.inFlightRange,
            oldestLoadedStepIndex = 148,
            knownTotalStepCount = 218,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = items.size + 50,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, afterCompleteState.phase)
        assertFalse(afterCompleteState.shouldShowTopLoading)
    }

    @Test
    fun localExpandThresholdIsSilentUpTo150MsAndEmitsLoadingLocalDelayedAbove150MsAtTop() {
        val delayTracker = ChatLocalExpandDelayTracker()
        delayTracker.begin(nowMonotonicMs = 1_000L)

        // Fast local expand <= 150ms (100ms and exact 150ms boundary): zero loading flicker!
        assertFalse(delayTracker.poll(nowMonotonicMs = 1_100L, isAtTopBoundary = true))
        val at100ms = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 40,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            isPreparingLocalBatch = delayTracker.isPending,
            localExpandStartedAtMonotonicMs = delayTracker.startedAtMonotonicMs,
            nowMonotonicMs = 1_100L,
            totalDisplayItemCount = 120,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, at100ms.phase)
        assertFalse(at100ms.shouldShowTopLoading)

        assertFalse(delayTracker.poll(nowMonotonicMs = 1_150L, isAtTopBoundary = true))
        val atExact150ms = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 40,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            isPreparingLocalBatch = delayTracker.isPending,
            localExpandStartedAtMonotonicMs = delayTracker.startedAtMonotonicMs,
            nowMonotonicMs = 1_150L,
            totalDisplayItemCount = 120,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, atExact150ms.phase)

        // > 150ms while NOT at top boundary: still silent IDLE!
        assertFalse(delayTracker.poll(nowMonotonicMs = 1_220L, isAtTopBoundary = false))
        val delayedOffTop = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 40,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = false,
            isPreparingLocalBatch = delayTracker.isPending,
            localExpandStartedAtMonotonicMs = delayTracker.startedAtMonotonicMs,
            nowMonotonicMs = 1_220L,
            totalDisplayItemCount = 120,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, delayedOffTop.phase)

        // > 150ms while AT top boundary: emits LOADING_LOCAL_DELAYED!
        assertTrue(delayTracker.poll(nowMonotonicMs = 1_151L, isAtTopBoundary = true))
        val delayedAtTop = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 40,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            isPreparingLocalBatch = delayTracker.isPending,
            localExpandStartedAtMonotonicMs = delayTracker.startedAtMonotonicMs,
            nowMonotonicMs = 1_151L,
            totalDisplayItemCount = 120,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.LOADING_LOCAL_DELAYED, delayedAtTop.phase)
        assertTrue(delayedAtTop.shouldShowTopLoading)

        // Local commit completes -> clears cleanly back to IDLE!
        delayTracker.complete()
        val afterCommit = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            isPreparingLocalBatch = delayTracker.isPending,
            localExpandStartedAtMonotonicMs = delayTracker.startedAtMonotonicMs,
            nowMonotonicMs = 1_260L,
            oldestLoadedStepIndex = 60,
            knownTotalStepCount = 180,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 120,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, afterCommit.phase)
        assertFalse(afterCommit.shouldShowTopLoading)
    }

    @Test
    fun strictNeverExhaustedGuardsBlockUnknownTotalGapsAndFailuresAndAllowConfirmedBeginning() {
        // 1. Unknown total (knownTotalStepCount == 0) with unconfirmed start -> NEVER EXHAUSTED_EARLIEST!
        val unknownTotalOnline = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            isNetworkReachable = true,
            isHostOnline = true,
            oldestLoadedStepIndex = 0,
            knownTotalStepCount = 0,
            hasConfirmedBeginningOfHistory = false,
            missingGaps = emptyList(),
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 40,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, unknownTotalOnline.phase)
        assertFalse(unknownTotalOnline.shouldShowExhaustedEarliest)

        // Unknown total with unconfirmed start while offline -> OFFLINE_CACHED_ONLY (NEVER exhausted!).
        val unknownTotalOffline = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            isNetworkReachable = false,
            isHostOnline = false,
            oldestLoadedStepIndex = 0,
            knownTotalStepCount = 0,
            hasConfirmedBeginningOfHistory = false,
            missingGaps = emptyList(),
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 40,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.OFFLINE_CACHED_ONLY, unknownTotalOffline.phase)
        assertFalse(unknownTotalOffline.shouldShowExhaustedEarliest)

        // 2. Non-empty missingGaps even when oldestLoadedStepIndex == 0 -> NEVER EXHAUSTED_EARLIEST!
        val withGap = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            oldestLoadedStepIndex = 0,
            knownTotalStepCount = 218,
            hasConfirmedBeginningOfHistory = true,
            missingGaps = listOf(StepInterval(50, 100)),
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 120,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.IDLE, withGap.phase)
        assertFalse(withGap.shouldShowExhaustedEarliest)

        // 3. Paging failure -> RETRYABLE_ERROR, retry -> LOADING_REMOTE -> recovery to EXHAUSTED_EARLIEST!
        val failedState = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            failedBeforeStepIndex = 50,
            errorMessage = "Gateway timeout",
            oldestLoadedStepIndex = 0,
            knownTotalStepCount = 218,
            hasConfirmedBeginningOfHistory = true,
            missingGaps = emptyList(),
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 120,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.RETRYABLE_ERROR, failedState.phase)
        assertFalse(failedState.shouldShowExhaustedEarliest)

        val retryingState = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = true,
            isAtTopBoundary = true,
            isExplicitRemoteLoadInFlight = true,
            oldestLoadedStepIndex = 50,
            knownTotalStepCount = 218,
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 120,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.LOADING_REMOTE, retryingState.phase)

        val recoveredExhausted = resolveHistoryPaginationTopState(
            hiddenPrefixCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            isAtTopBoundary = true,
            oldestLoadedStepIndex = 0,
            knownTotalStepCount = 218,
            hasConfirmedBeginningOfHistory = true,
            missingGaps = emptyList(),
            loadedStepsNotEmpty = true,
            totalDisplayItemCount = 218,
            hasExploredHistory = true,
        )
        assertEquals(HistoryPaginationPhase.EXHAUSTED_EARLIEST, recoveredExhausted.phase)
        assertTrue(recoveredExhausted.shouldShowExhaustedEarliest)
    }

    @Test
    fun constantHeightTopSlotProducesZeroAnchorDriftAndEmitsTopBoundaryTransitionCleanly() {
        val tracker = ChatViewportScrollTracker()
        val renderedIds = (150 until 218).map { "row-$it" }
        val renderedSet = renderedIds.toHashSet()
        val slotPx = UeSpec.Top.PLACE * 2 // density = 2f

        // 1. User scrolling upward 60dp away from top (same coarse band as top, but NOT at top boundary).
        val (sigAway, changedAway) = tracker.sample(
            snapshot = ChatViewportSnapshot(
                viewportHeightPx = 1600,
                density = 2f,
                totalItemsCount = 1 + renderedIds.size,
                firstVisibleItemIndex = 1,
                firstVisibleItemScrollOffsetPx = 120, // 60dp hidden above
                visibleItems = listOf(
                    ChatVisibleItemSnapshot(index = 1, key = "row-150", offsetPx = -120, sizePx = 160),
                    ChatVisibleItemSnapshot(index = 2, key = "row-151", offsetPx = 40, sizePx = 160),
                ),
                isScrollInProgress = true,
                isUserDragging = true,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isPinnedToBottom = false,
                hasSettledInitialScroll = true,
                monotonicNowMs = 1_000L,
            ),
            renderedRowIdSet = renderedSet,
            topChromeCount = 1,
        )
        assertTrue(changedAway)
        assertFalse(sigAway.isAtTopBoundary)

        // 2. User reaches top boundary (constant-height top slot enters viewport): MUST emit quantized change!
        val (sigAtTop, changedAtTop) = tracker.sample(
            snapshot = ChatViewportSnapshot(
                viewportHeightPx = 1600,
                density = 2f,
                totalItemsCount = 1 + renderedIds.size,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffsetPx = 0,
                visibleItems = listOf(
                    ChatVisibleItemSnapshot(index = 0, key = CHAT_TOP_STATUS_SLOT_KEY, offsetPx = 0, sizePx = slotPx),
                    ChatVisibleItemSnapshot(index = 1, key = "row-150", offsetPx = slotPx, sizePx = 160),
                    ChatVisibleItemSnapshot(index = 2, key = "row-151", offsetPx = slotPx + 160, sizePx = 160),
                ),
                isScrollInProgress = true,
                isUserDragging = false,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isPinnedToBottom = false,
                hasSettledInitialScroll = true,
                monotonicNowMs = 1_060L,
            ),
            renderedRowIdSet = renderedSet,
            topChromeCount = 1,
        )
        assertTrue("Reaching top boundary must always emit quantized signal", changedAtTop)
        assertTrue(sigAtTop.isAtTopBoundary)

        // 3. Top slot transitions IDLE -> LOADING_REMOTE with identical key & constant height:
        //    0px drift, NoCorrectionNeeded, zero scrollToItem, active fling inertia untouched!
        val anchorBeforeTransition = captureCommitTimeAnchor(
            visibleItems = listOf(
                ChatVisibleItemSnapshot(index = 0, key = CHAT_TOP_STATUS_SLOT_KEY, offsetPx = 0, sizePx = slotPx),
                ChatVisibleItemSnapshot(index = 1, key = "row-150", offsetPx = slotPx, sizePx = 160),
                ChatVisibleItemSnapshot(index = 2, key = "row-151", offsetPx = slotPx + 160, sizePx = 160),
            ),
            renderedRowIdSet = renderedSet,
            monotonicNowMs = 1_060L,
        )
        assertNotNull(anchorBeforeTransition)
        assertEquals("row-150", anchorBeforeTransition!!.rowKey)
        val correctionPlan = evaluatePostCommitAnchorCorrection(
            anchor = anchorBeforeTransition,
            postCommitVisibleItems = listOf(
                ChatVisibleItemSnapshot(index = 0, key = CHAT_TOP_STATUS_SLOT_KEY, offsetPx = 0, sizePx = slotPx),
                ChatVisibleItemSnapshot(index = 1, key = "row-150", offsetPx = slotPx, sizePx = 160),
                ChatVisibleItemSnapshot(index = 2, key = "row-151", offsetPx = slotPx + 160, sizePx = 160),
            ),
            newRenderedRowIds = renderedIds,
            topChromeCount = 1,
        )
        assertTrue(correctionPlan is ChatAnchorCorrectionPlan.NoCorrectionNeeded)
        assertEquals(0, (correctionPlan as ChatAnchorCorrectionPlan.NoCorrectionNeeded).measuredDriftPx)
    }

    @Test
    fun instrumentationRecordsBenchmarkMetricsCleanly() {
        val metrics = ChatHistoryPagingInstrumentation(forceEnabled = true)
        metrics.recordLocalExpansion(
            triggerTopDistanceDp = 1_120f,
            prepLatencyMs = 2.4,
            preservedFlingWithoutScrollToItem = true,
            measuredAnchorDriftPx = 1,
        )
        metrics.recordLocalExpansion(
            triggerTopDistanceDp = 960f,
            prepLatencyMs = 4.8,
            preservedFlingWithoutScrollToItem = false,
            measuredAnchorDriftPx = 0,
        )
        metrics.recordTopStallStart(1_000L)
        metrics.recordTopStallEnd(1_180L)
        metrics.recordRemotePrefetchIssued()
        metrics.recordRemotePrefetchHit()
        metrics.recordRemotePrefetchCancelled(estimatedWastedBytes = 12_288L)

        assertEquals(1_120f, metrics.firstTriggerTopDistanceDp!!, 0.1f)
        assertEquals(2, metrics.localExpansionCount)
        assertEquals(1, metrics.flingPreservedExpandCount)
        assertEquals(1, metrics.anchorCorrectionAppliedCount)
        assertEquals(1, metrics.maxAnchorDriftPx())
        assertEquals(4.8, metrics.p90PrepLatencyMs(), 0.01)
        assertEquals(1, metrics.topStallCount)
        assertEquals(180L, metrics.totalTopStallDurationMs)
        assertEquals(1, metrics.remotePrefetchIssuedCount)
        assertEquals(1, metrics.remotePrefetchHitCount)
        assertEquals(1, metrics.remotePrefetchCancelledCount)
        assertEquals(12_288L, metrics.remotePrefetchWastedBytesEstimate)
    }

    @Test
    fun speculativeArrivalWithoutExplicitRevealLandsSilentlyInHiddenPrefix() {
        // User scrolled mid-chat (not pinned to bottom), anchored on item-60 with 0 hidden items
        val initialTail = (60 until 100).map { "item-$it" }
        val prefetchedOlder = (20 until 60).map { "item-$it" }
        val resolvedSpeculative = resolveChatTailWindow(
            itemIds = prefetchedOlder + initialTail,
            anchoredTopItemId = "item-60",
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = initialTail.size,
            pageSize = 60,
            disableWindowing = false,
            revealPrependedPrefix = false,
        )
        // Speculative arrival lands cleanly in hiddenPrefixCount = 40 without jumping or dumping!
        assertEquals(40, resolvedSpeculative.hiddenPrefixCount)
        assertEquals("item-60", resolvedSpeculative.nextAnchoredTopItemId)
        assertFalse(resolvedSpeculative.didBackfillHistoryPrepend)
    }

    @Test
    fun explicitDemandSupersedesIncompatibleSpeculativePrefetch() {
        val scope = defaultScope()
        val steps = (198 until 218).map { makeStep(it) }
        val items = CascadeDisplayItem.buildDisplayItems(steps)
        val prefix = estimateContiguousHiddenLocalHeightDp(steps, items, 0, 80f)
        val decision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                signal = makeSignal(distanceToLocalTopDp = 0f, signedUpwardVelocityDpPerSec = 0f, wasChromeAtIndexZero = true),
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
                inFlightBeforeStepIndex = 120,
                inFlightIsSpeculative = true,
                inFlightScopeKey = scope,
                prefetchedAheadPagesCount = 0,
                estimatedPrepTimeMs = 400L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.EXPLICIT_LOAD, decision.action)
        assertEquals(198, decision.beforeStepIndex)
        assertEquals("supersede_incompatible_speculative", decision.reason)
    }

    @Test
    fun activeChatStateEquivalenceIgnoresOtherConversationPreloadsAndTopPaginationWritebacks() {
        val activeSteps = listOf(makeStep(10), makeStep(11))
        val base = CascadeChatState(
            activeCascadeId = "cas-active",
            stepsByCascadeId = mapOf("cas-active" to activeSteps),
            timelineRevisionByCascadeId = mapOf("cas-active" to 1L),
        )
        // Background preload of another conversation MUST NOT trigger active chat recomposition.
        val afterOtherPreload = base.copy(
            stepsByCascadeId = base.stepsByCascadeId + ("cas-other" to listOf(makeStep(0))),
            timelineRevisionByCascadeId = base.timelineRevisionByCascadeId + ("cas-other" to 1L),
        )
        assertTrue(areActiveChatStatesEquivalentForScreen(base, afterOtherPreload))

        // Writeback to historyPaginationTopStateByCascadeId MUST NOT trigger self-recomposition loop.
        val afterTopStateWrite = base.copy(
            historyPaginationTopStateByCascadeId = mapOf(
                "cas-active" to HistoryPaginationTopState(phase = HistoryPaginationPhase.LOADING_REMOTE),
            ),
        )
        assertTrue(areActiveChatStatesEquivalentForScreen(base, afterTopStateWrite))

        // Real active timeline update MUST be detected.
        val afterActiveStream = base.copy(
            stepsByCascadeId = mapOf("cas-active" to (activeSteps + makeStep(12))),
            timelineRevisionByCascadeId = mapOf("cas-active" to 2L),
        )
        assertFalse(areActiveChatStatesEquivalentForScreen(base, afterActiveStream))
    }

    @Test
    fun scrollLiveUpdateGateDefersStreamingTailUpdatesDuringScrollAndFlushesOnSettle() = runTest {
        val tail1 = listOf(makeStep(100), makeStep(101))
        val tail2 = listOf(makeStep(100), makeStep(101), makeStep(102))
        val tail3 = listOf(makeStep(100), makeStep(101), makeStep(102), makeStep(103))
        val prepended = listOf(makeStep(80), makeStep(81)) + tail3

        val initial = CascadeChatState(
            activeCascadeId = "cas-stream",
            stepsByCascadeId = mapOf("cas-stream" to tail1),
            timelineRevisionByCascadeId = mapOf("cas-stream" to 1L),
        )
        val streamTick1 = initial.copy(
            stepsByCascadeId = mapOf("cas-stream" to tail2),
            timelineRevisionByCascadeId = mapOf("cas-stream" to 2L),
        )
        val streamTick2 = initial.copy(
            stepsByCascadeId = mapOf("cas-stream" to tail3),
            timelineRevisionByCascadeId = mapOf("cas-stream" to 3L),
        )
        val historyPrepend = streamTick2.copy(
            stepsByCascadeId = mapOf("cas-stream" to prepended),
            timelineRevisionByCascadeId = mapOf("cas-stream" to 4L),
        )

        // Policy checks:
        assertTrue(
            shouldDeferStreamingChatStateDuringScroll(
                current = initial,
                incoming = streamTick1,
                isScrollInProgress = true,
                isAutoScrollPinnedToBottom = false,
                isVerificationMode = false,
                isExplicitRemoteRevealPending = false,
            ),
        )
        // Never defer when pinned to bottom, in verification mode, or when older history prepends!
        assertFalse(
            shouldDeferStreamingChatStateDuringScroll(
                current = initial,
                incoming = streamTick1,
                isScrollInProgress = true,
                isAutoScrollPinnedToBottom = true,
                isVerificationMode = false,
                isExplicitRemoteRevealPending = false,
            ),
        )
        assertFalse(
            shouldDeferStreamingChatStateDuringScroll(
                current = streamTick2,
                incoming = historyPrepend,
                isScrollInProgress = true,
                isAutoScrollPinnedToBottom = false,
                isVerificationMode = false,
                isExplicitRemoteRevealPending = false,
            ),
        )

        // End-to-end gatedFlow test: coalesces ticks during scroll and flushes latest on settle.
        val source = MutableStateFlow(initial)
        val gate = ChatScrollLiveUpdateGate()
        gate.setPinnedToBottom(false)
        gate.setScrolling(true)

        val emitted = mutableListOf<Long>()
        val collector = launch {
            gate.gatedFlow(source = source, isVerificationMode = { false }).collect { state ->
                emitted.add(state.activeTimelineRevision)
            }
        }
        advanceUntilIdle()
        source.value = streamTick1
        advanceUntilIdle()
        source.value = streamTick2
        advanceUntilIdle()
        // Only what was stored when the listening began: zero mid-scroll emissions!
        assertEquals(listOf(1L), emitted)

        // Settling scroll flushes the latest coalesced revision (3L) immediately!
        gate.setScrolling(false)
        advanceUntilIdle()
        assertEquals(listOf(1L, 3L), emitted)
        collector.cancel()
    }

    @Test
    fun remoteRelayTrackerMarksSpeculativelyCachedBoundaryToPreventDuplicatePrefetchSpin() {
        val scope = defaultScope()
        val tracker = ChatRemoteRelaySessionTracker()
        tracker.beginRequest(
            scopeKey = scope,
            beforeStepIndex = 500,
            isSpeculative = true,
            fromIdlePreload = true,
            targetRange = StepInterval(380, 500),
        )
        assertTrue(tracker.completeSuccess(scope, beforeStepIndex = 500, newOldestContiguousStepIndex = 380))
        assertTrue(tracker.isBoundaryAlreadySpeculativelyCached(500))
        assertFalse(tracker.isBoundaryAlreadySpeculativelyCached(380))

        tracker.onUserConsumedCachedPrefix()
        assertFalse(tracker.isBoundaryAlreadySpeculativelyCached(500))
    }

    @Test
    fun diffLineHighlightCacheAndMarkdownCachesReuseEntriesAndClearOnMemoryTrim() {
        val darkColors = AntigravityDesignTokens.extendedColors(darkTheme = true)
        val diffLine = DiffLine(
            id = 42,
            kind = DiffLine.Kind.ADDITION,
            oldLineNumber = null,
            newLineNumber = 42,
            text = "fun computeFast(limit: Int): String = \"ok\"",
        )
        AndroidDiffLineHighlightCache.clearAll()
        assertEquals(null, AndroidDiffLineHighlightCache.peekForTesting(diffLine, darkColors))
        val first = AndroidDiffLineHighlightCache.getOrCompute(diffLine, darkColors)
        val second = AndroidDiffLineHighlightCache.getOrCompute(diffLine, darkColors)
        assertTrue(first === second)
        AndroidDiffLineHighlightCache.clearAll()
        assertEquals(null, AndroidDiffLineHighlightCache.peekForTesting(diffLine, darkColors))

        AndroidMarkdownTableWidthCache.clearAll()
        var widthComputations = 0
        val w1 = AndroidMarkdownTableWidthCache.getOrCompute("tbl-key-1") {
            widthComputations += 1
            listOf(96f, 140f)
        }
        val w2 = AndroidMarkdownTableWidthCache.getOrCompute("tbl-key-1") {
            widthComputations += 1
            listOf(96f, 140f)
        }
        assertEquals(1, widthComputations)
        assertEquals(w1, w2)
        AndroidMarkdownTableWidthCache.clearAll()
        assertEquals(null, AndroidMarkdownTableWidthCache.peekForTesting("tbl-key-1"))

        AndroidHighlightedCodeCache.clearAll()
        var codeComputations = 0
        val c1 = AndroidHighlightedCodeCache.getOrCompute("val x = 1", "kotlin", true) {
            codeComputations += 1
            AnnotatedString("val x = 1")
        }
        val c2 = AndroidHighlightedCodeCache.getOrCompute("val x = 1", "kotlin", true) {
            codeComputations += 1
            AnnotatedString("val x = 1")
        }
        assertEquals(1, codeComputations)
        assertTrue(c1 === c2)
        AndroidHighlightedCodeCache.clearAll()
    }

    @Test
    fun excellentWifiDepthTwoAllowsTwoIdleLeadPagesAndCapsAtTwo() {
        val scope = defaultScope(cascadeId = "cas-android-depth2")
        val tracker = ChatRemoteRelaySessionTracker()
        tracker.syncScope(scope)
        val excellentBudget = NetworkQualityBudget.forTier(NetworkQualityTier.EXCELLENT_WIFI)
        assertEquals(2, excellentBudget.adjacentPagePrefetchDepth)

        fun evalIdle(gapStep: Int) = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE,
                signal = makeSignal(distanceToLocalTopDp = 1_200f, signedUpwardVelocityDpPerSec = 0f, isScrollInProgress = false),
                contiguousLocalPrefix = ContiguousLocalPrefixMetrics(gapStep, gapStep, 0, 0, 0f, true),
                hasSettledInitialScroll = true,
                hasUnloadedServerHistoryPrefix = true,
                isAutoScrollPinnedToBottom = true,
                isProgrammaticScroll = false,
                isPullRefreshing = false,
                isAwaitingHistoricalPrefix = false,
                isCascadeStreaming = false,
                isCloudSession = false,
                isVerificationMode = false,
                isNetworkReachable = true,
                isNetworkingSuspended = false,
                isHostOnline = true,
                networkBudget = excellentBudget,
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = tracker.hasAlreadyIdlePreloaded,
                idlePrefetchedPagesCount = tracker.idlePrefetchedPagesCount,
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 1_480L,
            ),
        )

        val d1 = evalIdle(3651)
        assertEquals(ChatRemotePagingActionKind.PREFETCH_TO_CACHE, d1.action)
        tracker.beginRequest(scope, beforeStepIndex = 3651, isSpeculative = true, fromIdlePreload = true)
        tracker.completeSuccess(scope, beforeStepIndex = 3651, newOldestContiguousStepIndex = 3531)
        assertEquals(1, tracker.idlePrefetchedPagesCount)
        assertEquals(1, tracker.prefetchedAheadPagesCount)

        val d2 = evalIdle(3531)
        assertEquals(ChatRemotePagingActionKind.PREFETCH_TO_CACHE, d2.action)
        tracker.beginRequest(scope, beforeStepIndex = 3531, isSpeculative = true, fromIdlePreload = true)
        tracker.completeSuccess(scope, beforeStepIndex = 3531, newOldestContiguousStepIndex = 3411)
        assertEquals(2, tracker.idlePrefetchedPagesCount)
        assertEquals(2, tracker.prefetchedAheadPagesCount)

        val d3 = evalIdle(3411)
        assertEquals(ChatRemotePagingActionKind.NONE, d3.action)
        assertEquals("lead_cap_reached", d3.reason)
    }

    @Test
    fun cachedProcessOnlyRevealTriggersExplicitFollowUpAtPostRevealBoundary() {
        val scope = defaultScope()
        val tracker = ChatRemoteRelaySessionTracker()
        tracker.syncScope(scope)
        val wifiBudget = NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI)

        // Simulate idle prefetch caching [316, 406) of process-only steps, followed by 0-RTT cache reveal.
        tracker.beginRequest(scope, beforeStepIndex = 406, isSpeculative = true, fromIdlePreload = true)
        tracker.completeSuccess(scope, beforeStepIndex = 406, newOldestContiguousStepIndex = 316)
        tracker.onUserConsumedCachedPrefix()

        val revealedSteps = (316 until 486).map { idx ->
            CascadeStep(
                cascadeId = scope.cascadeId,
                stepIndex = idx,
                type = if (idx == 482) CortexStepType.PLANNER_RESPONSE else CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.DONE,
                plannerResponse = if (idx == 482) dev.antigravity.shared.model.PlannerResponsePayload(response = "Latest reply") else null,
            )
        }
        val nextProcessStart = dev.antigravity.shared.domain.ChatViewportHistory.processOnlyPrefix(
            steps = revealedSteps,
            before = 406,
            remaining = dev.antigravity.shared.domain.ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS,
        )
        assertEquals(316, nextProcessStart)

        // Explicit continuation at post-reveal boundary [before=316] dispatches EXPLICIT_LOAD immediately.
        val postRevealPrefix = ContiguousLocalPrefixMetrics(
            oldestLoadedStepIndex = nextProcessStart!!,
            oldestContiguousCachedStepIndex = nextProcessStart,
            contiguousHiddenDisplayItemCount = 0,
            contiguousHiddenRowEstimate = 0,
            estimatedHiddenPrefixHeightDp = 0f,
            hasRemoteGapBeforeContiguousLocal = true,
        )
        val decision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scope,
                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                signal = makeSignal(distanceToLocalTopDp = 120f, signedUpwardVelocityDpPerSec = 600f),
                contiguousLocalPrefix = postRevealPrefix,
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
                networkBudget = wifiBudget,
                isLowPowerMode = false,
                isThermalThrottled = false,
                isCircuitBreakerOpen = false,
                failedBoundaryStepIndex = null,
                hasAlreadyIdlePreloaded = tracker.hasAlreadyIdlePreloaded,
                idlePrefetchedPagesCount = tracker.idlePrefetchedPagesCount,
                inFlightBeforeStepIndex = tracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = tracker.inFlightIsSpeculative,
                inFlightScopeKey = tracker.inFlightScopeKey,
                prefetchedAheadPagesCount = tracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = 900L,
            ),
        )
        assertEquals(ChatRemotePagingActionKind.EXPLICIT_LOAD, decision.action)
        assertEquals(316, decision.beforeStepIndex)
    }
}
