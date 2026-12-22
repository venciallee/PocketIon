package dev.antigravity.android

import dev.antigravity.android.ui.chat.ChatFloatingPillHysteresisPolicy
import dev.antigravity.android.ui.chat.ChatTimelineTransitionMode
import dev.antigravity.android.ui.chat.ChatUnreadTailCounter
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RunCommandPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSyncTransitionPolicyTest {

    private val demoCascadeId = "cas-sync-transition-demo"

    private fun userStep(index: Int, text: String = "Synthetic prompt"): CascadeStep =
        CascadeStep(
            cascadeId = demoCascadeId,
            stepIndex = index,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = text,
        )

    private fun replyStep(index: Int, response: String, thinking: String? = null): CascadeStep =
        CascadeStep(
            cascadeId = demoCascadeId,
            stepIndex = index,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(
                response = response,
                thinking = thinking,
            ),
        )

    private fun toolStep(index: Int): CascadeStep =
        CascadeStep(
            cascadeId = demoCascadeId,
            stepIndex = index,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.DONE,
            runCommand = RunCommandPayload(commandId = "cmd-$index", commandLine = "echo ok", cwd = "/Users/dev/demo"),
        )

    @Test
    fun classifyReturnsColdFadeInWhenFirstContentArrivesOnEmptyCanvas() {
        val mode = ChatTimelineTransitionMode.classify(
            didSwitchCascade = false,
            isTopPrepend = false,
            previousContentIds = emptyList(),
            newContentIds = listOf("row-0", "row-1"),
            isAutoScrollPinnedToBottom = true,
            isUserDragging = false,
            isActivelyStreamingTailGrowth = false,
            isVerificationMode = false,
            reducedMotion = false,
        )
        assertEquals(ChatTimelineTransitionMode.ColdContentFadeIn, mode)
    }

    @Test
    fun classifyDistinguishesTailAppendAndBatchCrossDissolve() {
        val smallAppend = ChatTimelineTransitionMode.classify(
            didSwitchCascade = false,
            isTopPrepend = false,
            previousContentIds = listOf("row-0", "row-1"),
            newContentIds = listOf("row-0", "row-1", "row-2", "row-3"),
            isAutoScrollPinnedToBottom = true,
            isUserDragging = false,
            isActivelyStreamingTailGrowth = false,
            isVerificationMode = false,
            reducedMotion = false,
        )
        assertEquals(ChatTimelineTransitionMode.TailAppend(listOf("row-2", "row-3")), smallAppend)

        val batchAppend = ChatTimelineTransitionMode.classify(
            didSwitchCascade = false,
            isTopPrepend = false,
            previousContentIds = listOf("row-0"),
            newContentIds = listOf("row-0", "row-1", "row-2", "row-3", "row-4", "row-5", "row-6"),
            isAutoScrollPinnedToBottom = true,
            isUserDragging = false,
            isActivelyStreamingTailGrowth = false,
            isVerificationMode = false,
            reducedMotion = false,
        )
        assertEquals(ChatTimelineTransitionMode.BatchCrossDissolve, batchAppend)
    }

    @Test
    fun classifyEnforcesZeroAnimationRedlines() {
        assertEquals(
            ChatTimelineTransitionMode.AtomicNoAnimation,
            ChatTimelineTransitionMode.classify(
                didSwitchCascade = false,
                isTopPrepend = true,
                previousContentIds = listOf("row-10", "row-11"),
                newContentIds = listOf("row-8", "row-9", "row-10", "row-11"),
                isAutoScrollPinnedToBottom = false,
                isUserDragging = false,
                isActivelyStreamingTailGrowth = false,
                isVerificationMode = false,
                reducedMotion = false,
            ),
        )
        assertEquals(
            ChatTimelineTransitionMode.AtomicNoAnimation,
            ChatTimelineTransitionMode.classify(
                didSwitchCascade = false,
                isTopPrepend = false,
                previousContentIds = listOf("row-0", "group-1", "row-2"),
                newContentIds = listOf("row-0", "group-1", "group-1-step-1", "row-2"),
                isAutoScrollPinnedToBottom = true,
                isUserDragging = false,
                isActivelyStreamingTailGrowth = false,
                isVerificationMode = false,
                reducedMotion = false,
            ),
        )
        assertEquals(
            ChatTimelineTransitionMode.AtomicNoAnimation,
            ChatTimelineTransitionMode.classify(
                didSwitchCascade = false,
                isTopPrepend = false,
                previousContentIds = listOf("row-0"),
                newContentIds = listOf("row-0", "row-1"),
                isAutoScrollPinnedToBottom = true,
                isUserDragging = false,
                isActivelyStreamingTailGrowth = true,
                isVerificationMode = false,
                reducedMotion = false,
            ),
        )
        assertEquals(
            ChatTimelineTransitionMode.AtomicNoAnimation,
            ChatTimelineTransitionMode.classify(
                didSwitchCascade = false,
                isTopPrepend = false,
                previousContentIds = listOf("row-0"),
                newContentIds = listOf("row-0", "row-1"),
                isAutoScrollPinnedToBottom = true,
                isUserDragging = false,
                isActivelyStreamingTailGrowth = false,
                isVerificationMode = false,
                reducedMotion = true,
            ),
        )
        assertEquals(
            ChatTimelineTransitionMode.AtomicNoAnimation,
            ChatTimelineTransitionMode.classify(
                didSwitchCascade = false,
                isTopPrepend = false,
                previousContentIds = emptyList(),
                newContentIds = listOf("row-0"),
                isAutoScrollPinnedToBottom = true,
                isUserDragging = false,
                isActivelyStreamingTailGrowth = false,
                isVerificationMode = true,
                reducedMotion = false,
            ),
        )
    }

    @Test
    fun floatingPillHysteresisOnlyDelaysWhenCachedContentIsVisible() {
        assertTrue(ChatFloatingPillHysteresisPolicy.shouldDelayShow(hasVisibleContent = true, isVerificationMode = false))
        assertTrue(ChatFloatingPillHysteresisPolicy.shouldEnforceMinDwell(hasVisibleContent = true, isVerificationMode = false))
        assertFalse(ChatFloatingPillHysteresisPolicy.shouldDelayShow(hasVisibleContent = false, isVerificationMode = false))
        assertFalse(ChatFloatingPillHysteresisPolicy.shouldEnforceMinDwell(hasVisibleContent = false, isVerificationMode = false))
        assertFalse(ChatFloatingPillHysteresisPolicy.shouldDelayShow(hasVisibleContent = true, isVerificationMode = true))

        assertEquals(
            "Loading conversation...",
            ChatFloatingPillHysteresisPolicy.effectivePill(
                targetPill = "Loading conversation...",
                hysteresisDisplayedPill = null,
                hasVisibleContent = false,
                isVerificationMode = false,
            ),
        )
        assertNull(
            ChatFloatingPillHysteresisPolicy.effectivePill(
                targetPill = "Syncing latest messages...",
                hysteresisDisplayedPill = null,
                hasVisibleContent = true,
                isVerificationMode = false,
            ),
        )
        assertEquals(
            "Syncing latest messages...",
            ChatFloatingPillHysteresisPolicy.effectivePill(
                targetPill = "Syncing latest messages...",
                hysteresisDisplayedPill = "Syncing latest messages...",
                hasVisibleContent = true,
                isVerificationMode = false,
            ),
        )
    }

    @Test
    fun unreadTailCounterCountsOnlyReadableTailMessagesAndIgnoresToolsAndPrepends() {
        val initial = listOf(
            userStep(index = 10, text = "Check sync flicker"),
            replyStep(index = 11, response = "", thinking = "Inspecting code..."),
        )
        val updated = listOf(
            userStep(index = 5, text = "Earlier message"),
            userStep(index = 10, text = "Check sync flicker"),
            replyStep(index = 11, response = "Found 4 root causes.", thinking = "Inspecting code..."),
            toolStep(index = 12),
            replyStep(index = 13, response = "Ready to implement."),
        )

        assertEquals(
            2,
            ChatUnreadTailCounter.computeUnreadTailDelta(
                previousSteps = initial,
                newSteps = updated,
                isPinnedToBottom = false,
                isSameCascade = true,
            ),
        )
        assertEquals(
            0,
            ChatUnreadTailCounter.computeUnreadTailDelta(
                previousSteps = initial,
                newSteps = updated,
                isPinnedToBottom = true,
                isSameCascade = true,
            ),
        )
        assertEquals(
            0,
            ChatUnreadTailCounter.computeUnreadTailDelta(
                previousSteps = initial,
                newSteps = updated,
                isPinnedToBottom = false,
                isSameCascade = false,
            ),
        )
    }

    @Test
    fun unreadBadgeLabelFormatsLocalizedCountsWithNinePlusCap() {
        assertNull(ChatUnreadTailCounter.formattedBadgeLabel(count = 0, isChinese = false))
        assertEquals("1 new", ChatUnreadTailCounter.formattedBadgeLabel(count = 1, isChinese = false))
        assertEquals("9+ new", ChatUnreadTailCounter.formattedBadgeLabel(count = 12, isChinese = false))
        assertEquals("2 条新消息", ChatUnreadTailCounter.formattedBadgeLabel(count = 2, isChinese = true))
        assertEquals("9+ 条新消息", ChatUnreadTailCounter.formattedBadgeLabel(count = 10, isChinese = true))
    }
}
