package dev.antigravity.android

import dev.antigravity.android.ui.chat.expandOlderChatTailWindow
import dev.antigravity.android.ui.chat.resolveChatTailWindow
import dev.antigravity.android.ui.chat.resolveChatTopPrependAnchorId
import dev.antigravity.android.ui.chat.shouldAutoLoadEarlierServerHistory
import dev.antigravity.android.ui.chat.shouldIdlePreloadEarlierServerHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTailWindowPolicyTest {

    @Test
    fun initialOpenSlicesLastPageAndAppendsNeverEvictTopItem() {
        val initialIds = (0 until 80).map { "item-$it" }
        val initial = resolveChatTailWindow(
            itemIds = initialIds,
            anchoredTopItemId = null,
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = 0,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(20, initial.hiddenPrefixCount)
        assertEquals("item-20", initial.nextAnchoredTopItemId)
        assertEquals(20, initial.nextAnchoredHiddenPrefixCount)
        assertFalse(initial.didBackfillHistoryPrepend)

        val afterSendIds = (0 until 96).map { "item-$it" }
        val afterSend = resolveChatTailWindow(
            itemIds = afterSendIds,
            anchoredTopItemId = initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount = initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount = initialIds.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(20, afterSend.hiddenPrefixCount)
        assertEquals("item-20", afterSend.nextAnchoredTopItemId)
        assertEquals(20, afterSend.nextAnchoredHiddenPrefixCount)
        assertFalse(afterSend.didBackfillHistoryPrepend)
    }

    @Test
    fun historyBackfillPrependReanchorsToTailAndFlagsBackfill() {
        val optimisticOnly = listOf("cas-1-80-user")
        val initial = resolveChatTailWindow(
            itemIds = optimisticOnly,
            anchoredTopItemId = null,
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = 0,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(0, initial.hiddenPrefixCount)
        assertEquals("cas-1-80-user", initial.nextAnchoredTopItemId)
        assertFalse(initial.didBackfillHistoryPrepend)

        val hydrated = (0 until 80).map { "cas-1-$it-assistant" } + "cas-1-80-user"
        val afterBackfill = resolveChatTailWindow(
            itemIds = hydrated,
            anchoredTopItemId = initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount = initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount = optimisticOnly.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertTrue(afterBackfill.didBackfillHistoryPrepend)
        assertEquals(21, afterBackfill.hiddenPrefixCount)
        assertEquals("cas-1-21-assistant", afterBackfill.nextAnchoredTopItemId)
    }

    @Test
    fun expandOlderPagePullsAnchorEarlierAndSurvivesTailAppends() {
        val ids = (0 until 140).map { "item-$it" }
        val (hidden1, anchor1) = expandOlderChatTailWindow(
            itemIds = ids,
            currentHiddenPrefixCount = 80,
            pageSize = 60,
        )
        assertEquals(20, hidden1)
        assertEquals("item-20", anchor1)

        val (hidden2, anchor2) = expandOlderChatTailWindow(
            itemIds = ids,
            currentHiddenPrefixCount = hidden1,
            pageSize = 60,
        )
        assertEquals(0, hidden2)
        assertEquals("item-0", anchor2)

        val afterAppend = resolveChatTailWindow(
            itemIds = ids + listOf("item-140", "item-141"),
            anchoredTopItemId = anchor2,
            anchoredHiddenPrefixCount = hidden2,
            previousTotalCount = ids.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(0, afterAppend.hiddenPrefixCount)
        assertEquals("item-0", afterAppend.nextAnchoredTopItemId)
    }

    @Test
    fun revertShrinkingListReanchorsGracefully() {
        val fullIds = (0 until 90).map { "item-$it" }
        val revertedIds = (0 until 25).map { "item-$it" }
        val resolved = resolveChatTailWindow(
            itemIds = revertedIds,
            anchoredTopItemId = "item-30",
            anchoredHiddenPrefixCount = 30,
            previousTotalCount = fullIds.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(0, resolved.hiddenPrefixCount)
        assertEquals("item-0", resolved.nextAnchoredTopItemId)
        assertFalse(resolved.didBackfillHistoryPrepend)
    }

    @Test
    fun historyBackfillAbovePopulatedViewportPreservesAnchorWithoutJump() {
        val partialTail = (40 until 80).map { "item-$it" }
        val initial = resolveChatTailWindow(
            itemIds = partialTail,
            anchoredTopItemId = null,
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = 0,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(0, initial.hiddenPrefixCount)
        assertEquals("item-40", initial.nextAnchoredTopItemId)

        val fullHistory = (0 until 80).map { "item-$it" }
        val afterBackfill = resolveChatTailWindow(
            itemIds = fullHistory,
            anchoredTopItemId = initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount = initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount = partialTail.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertFalse(afterBackfill.didBackfillHistoryPrepend)
        assertEquals(40, afterBackfill.hiddenPrefixCount)
        assertEquals("item-40", afterBackfill.nextAnchoredTopItemId)
    }

    @Test
    fun revealPrependedPrefixShowsServerPagedItemsImmediatelyWithoutBottomSnap() {
        val sparseTail = (0 until 6).map { "tail-$it" }
        val prepended15 = (0 until 15).map { "old-$it" }
        val resolvedSparse = resolveChatTailWindow(
            itemIds = prepended15 + sparseTail,
            anchoredTopItemId = "tail-0",
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = sparseTail.size,
            pageSize = 60,
            disableWindowing = false,
            revealPrependedPrefix = true,
        )
        assertEquals(0, resolvedSparse.hiddenPrefixCount)
        assertEquals("old-0", resolvedSparse.nextAnchoredTopItemId)
        assertFalse(resolvedSparse.didBackfillHistoryPrepend)

        val mediumTail = (0 until 18).map { "tail-$it" }
        val prepended20 = (0 until 20).map { "old-$it" }
        val resolvedMedium = resolveChatTailWindow(
            itemIds = prepended20 + mediumTail,
            anchoredTopItemId = "tail-0",
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = mediumTail.size,
            pageSize = 60,
            disableWindowing = false,
            revealPrependedPrefix = true,
        )
        assertEquals(0, resolvedMedium.hiddenPrefixCount)
        assertEquals("old-0", resolvedMedium.nextAnchoredTopItemId)
        assertFalse(resolvedMedium.didBackfillHistoryPrepend)

        val prepended150 = (0 until 150).map { "old-$it" }
        val resolvedLarge = resolveChatTailWindow(
            itemIds = prepended150 + mediumTail,
            anchoredTopItemId = "tail-0",
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = mediumTail.size,
            pageSize = 60,
            disableWindowing = false,
            revealPrependedPrefix = true,
        )
        assertEquals(90, resolvedLarge.hiddenPrefixCount)
        assertEquals("old-90", resolvedLarge.nextAnchoredTopItemId)
        assertFalse(resolvedLarge.didBackfillHistoryPrepend)
    }

    @Test
    fun autoLoadEarlierServerHistoryGuardsPinnedBottomBusyAndFailureLoop() {
        assertTrue(
            shouldAutoLoadEarlierServerHistory(
                hasSettledInitialScroll = true,
                hiddenPrefixCount = 0,
                hasUnloadedServerHistoryPrefix = true,
                firstStepIndex = 252,
                isAutoScrollPinnedToBottom = false,
                firstVisibleItemIndex = 3,
                isLoadingSteps = false,
                isLoadingEarlierServerHistory = false,
                isLoadingOlderMessages = false,
                isPullRefreshing = false,
                isProgrammaticScroll = false,
                isAwaitingHistoricalPrefix = false,
                isNetworkReachable = true,
                failedBeforeStepIndex = null,
            ),
        )

        // Far from top threshold -> does not preload yet.
        assertFalse(
            shouldAutoLoadEarlierServerHistory(
                hasSettledInitialScroll = true,
                hiddenPrefixCount = 0,
                hasUnloadedServerHistoryPrefix = true,
                firstStepIndex = 252,
                isAutoScrollPinnedToBottom = false,
                firstVisibleItemIndex = 12,
                isLoadingSteps = false,
                isLoadingEarlierServerHistory = false,
                isLoadingOlderMessages = false,
                isPullRefreshing = false,
                isProgrammaticScroll = false,
                isAwaitingHistoricalPrefix = false,
                isNetworkReachable = true,
                failedBeforeStepIndex = null,
            ),
        )

        // Pinned to bottom on initial open -> never auto-loads.
        assertFalse(
            shouldAutoLoadEarlierServerHistory(
                hasSettledInitialScroll = true,
                hiddenPrefixCount = 0,
                hasUnloadedServerHistoryPrefix = true,
                firstStepIndex = 252,
                isAutoScrollPinnedToBottom = true,
                firstVisibleItemIndex = 1,
                isLoadingSteps = false,
                isLoadingEarlierServerHistory = false,
                isLoadingOlderMessages = false,
                isPullRefreshing = false,
                isProgrammaticScroll = false,
                isAwaitingHistoricalPrefix = false,
                isNetworkReachable = true,
                failedBeforeStepIndex = null,
            ),
        )

        // Failed for same stepIndex -> pauses auto-load until user taps retry.
        assertFalse(
            shouldAutoLoadEarlierServerHistory(
                hasSettledInitialScroll = true,
                hiddenPrefixCount = 0,
                hasUnloadedServerHistoryPrefix = true,
                firstStepIndex = 252,
                isAutoScrollPinnedToBottom = false,
                firstVisibleItemIndex = 0,
                isLoadingSteps = false,
                isLoadingEarlierServerHistory = false,
                isLoadingOlderMessages = false,
                isPullRefreshing = false,
                isProgrammaticScroll = false,
                isAwaitingHistoricalPrefix = false,
                isNetworkReachable = true,
                failedBeforeStepIndex = 252,
            ),
        )

        // Local hidden prefix must expand first before server paging triggers.
        assertFalse(
            shouldAutoLoadEarlierServerHistory(
                hasSettledInitialScroll = true,
                hiddenPrefixCount = 10,
                hasUnloadedServerHistoryPrefix = true,
                firstStepIndex = 252,
                isAutoScrollPinnedToBottom = false,
                firstVisibleItemIndex = 0,
                isLoadingSteps = false,
                isLoadingEarlierServerHistory = false,
                isLoadingOlderMessages = false,
                isPullRefreshing = false,
                isProgrammaticScroll = false,
                isAwaitingHistoricalPrefix = false,
                isNetworkReachable = true,
                failedBeforeStepIndex = null,
            ),
        )
    }

    @Test
    fun topPrependAnchorIgnoresMidListExpansionAndAnchorsServerPrepend() {
        val before = listOf("user-1", "group-1", "assistant-1")
        val afterMidExpand = listOf("user-1", "group-1", "group-1-step-0", "group-1-step-1", "assistant-1")
        assertNull(
            resolveChatTopPrependAnchorId(
                previousContentIds = before,
                newContentIds = afterMidExpand,
                visibleOrderedContentIds = listOf("user-1", "group-1", "assistant-1"),
                isAutoScrollPinnedToBottom = false,
            ),
        )

        val afterServerPrepend = listOf("old-0", "old-1", "old-2") + before
        assertEquals(
            "user-1",
            resolveChatTopPrependAnchorId(
                previousContentIds = before,
                newContentIds = afterServerPrepend,
                visibleOrderedContentIds = listOf("user-1", "group-1"),
                isAutoScrollPinnedToBottom = false,
            ),
        )
        assertNull(
            resolveChatTopPrependAnchorId(
                previousContentIds = before,
                newContentIds = afterServerPrepend,
                visibleOrderedContentIds = listOf("user-1", "group-1"),
                isAutoScrollPinnedToBottom = true,
            ),
        )
    }

    @Test
    fun idlePreloadEarlierServerHistoryGuardsStreamingLowPowerCloudAndRepeat() {
        assertTrue(
            shouldIdlePreloadEarlierServerHistory(
                hasSettledInitialScroll = true,
                hiddenPrefixCount = 0,
                hasUnloadedServerHistoryPrefix = true,
                firstStepIndex = 252,
                isCascadeStreaming = false,
                isLoadingSteps = false,
                isLoadingEarlierServerHistory = false,
                isLoadingOlderMessages = false,
                isPullRefreshing = false,
                isAwaitingHistoricalPrefix = false,
                isNetworkReachable = true,
                isLowPowerMode = false,
                isVerificationMode = false,
                isCloudSession = false,
                hasAlreadyIdlePreloaded = false,
                failedBeforeStepIndex = null,
            ),
        )

        // Streaming turn -> skip idle background preload.
        assertFalse(
            shouldIdlePreloadEarlierServerHistory(
                hasSettledInitialScroll = true,
                hiddenPrefixCount = 0,
                hasUnloadedServerHistoryPrefix = true,
                firstStepIndex = 252,
                isCascadeStreaming = true,
                isLoadingSteps = false,
                isLoadingEarlierServerHistory = false,
                isLoadingOlderMessages = false,
                isPullRefreshing = false,
                isAwaitingHistoricalPrefix = false,
                isNetworkReachable = true,
                isLowPowerMode = false,
                isVerificationMode = false,
                isCloudSession = false,
                hasAlreadyIdlePreloaded = false,
                failedBeforeStepIndex = null,
            ),
        )

        // Low Power Mode, Cloud session, or already preloaded once -> skip.
        assertFalse(
            shouldIdlePreloadEarlierServerHistory(
                hasSettledInitialScroll = true,
                hiddenPrefixCount = 0,
                hasUnloadedServerHistoryPrefix = true,
                firstStepIndex = 252,
                isCascadeStreaming = false,
                isLoadingSteps = false,
                isLoadingEarlierServerHistory = false,
                isLoadingOlderMessages = false,
                isPullRefreshing = false,
                isAwaitingHistoricalPrefix = false,
                isNetworkReachable = true,
                isLowPowerMode = true,
                isVerificationMode = false,
                isCloudSession = false,
                hasAlreadyIdlePreloaded = false,
                failedBeforeStepIndex = null,
            ),
        )
        assertFalse(
            shouldIdlePreloadEarlierServerHistory(
                hasSettledInitialScroll = true,
                hiddenPrefixCount = 0,
                hasUnloadedServerHistoryPrefix = true,
                firstStepIndex = 252,
                isCascadeStreaming = false,
                isLoadingSteps = false,
                isLoadingEarlierServerHistory = false,
                isLoadingOlderMessages = false,
                isPullRefreshing = false,
                isAwaitingHistoricalPrefix = false,
                isNetworkReachable = true,
                isLowPowerMode = false,
                isVerificationMode = false,
                isCloudSession = false,
                hasAlreadyIdlePreloaded = true,
                failedBeforeStepIndex = null,
            ),
        )
    }

    @Test
    fun streamingAndApprovalAppendsWhileReadingHistoryKeepTopAnchorPinned() {
        val initialIds = (0 until 180).map { "item-$it" }
        val expanded = expandOlderChatTailWindow(
            itemIds = initialIds,
            currentHiddenPrefixCount = 120,
            pageSize = 60,
        )
        assertEquals(60, expanded.first)
        assertEquals("item-60", expanded.second)

        // Streaming steps & an approval interaction card append at the tail while user reads around item-60
        val withStreamAndApproval = initialIds + listOf("stream-180", "approval-181", "stream-182")
        val resolved = resolveChatTailWindow(
            itemIds = withStreamAndApproval,
            anchoredTopItemId = expanded.second,
            anchoredHiddenPrefixCount = expanded.first,
            previousTotalCount = initialIds.size,
            pageSize = 60,
            disableWindowing = false,
            revealPrependedPrefix = false,
        )
        assertEquals(60, resolved.hiddenPrefixCount)
        assertEquals("item-60", resolved.nextAnchoredTopItemId)
        assertFalse(resolved.didBackfillHistoryPrepend)
    }

    @Test
    fun unpinnedSmallTailPrependDoesNotReanchorOrSnapToBottom() {
        val smallTail = (198 until 204).map { "item-$it" }
        val earlier = (193 until 198).map { "item-$it" }
        val resolved = resolveChatTailWindow(
            itemIds = earlier + smallTail,
            anchoredTopItemId = "item-198",
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = smallTail.size,
            pageSize = 60,
            disableWindowing = false,
            revealPrependedPrefix = false,
            isAutoScrollPinnedToBottom = false,
        )
        assertEquals(5, resolved.hiddenPrefixCount)
        assertEquals("item-198", resolved.nextAnchoredTopItemId)
        assertFalse(resolved.didBackfillHistoryPrepend)
    }
}
