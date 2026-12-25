package dev.antigravity.android.ui.chat

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.UeSpec

/**
 * Scenario-tiered timeline transition classification for `CascadeChatScreen`.
 * Mirrors iOS `ChatTimelineTransitionMode` so smooth sync transitions never interfere with
 * top-prepend anchor preservation, 120Hz fling inertia, streaming ticks, or verification tests.
 */
internal sealed interface ChatTimelineTransitionMode {
    /** Strict 0ms atomic commit (top prepend, cascade switch, streaming delta, Reduce Motion, or verification). */
    data object AtomicNoAnimation : ChatTimelineTransitionMode

    /** First non-empty content arriving onto an empty canvas: anchor bottom first, then fade in gently. */
    data object ColdContentFadeIn : ChatTimelineTransitionMode

    /** 1..5 newly appended tail rows while pinned to bottom: GPU fade-in + smooth scroll glide. */
    data class TailAppend(val insertedIds: List<String>) : ChatTimelineTransitionMode

    /** >5 newly appended tail rows while pinned to bottom: subtle cross-dissolve without spring stacking. */
    data object BatchCrossDissolve : ChatTimelineTransitionMode

    companion object {
        const val MAX_INDIVIDUAL_TAIL_ANIMATED_ITEMS: Int = 5

        fun classify(
            didSwitchCascade: Boolean,
            isTopPrepend: Boolean,
            previousContentIds: List<String>,
            newContentIds: List<String>,
            isAutoScrollPinnedToBottom: Boolean,
            isUserDragging: Boolean,
            isActivelyStreamingTailGrowth: Boolean,
            isVerificationMode: Boolean,
            reducedMotion: Boolean,
        ): ChatTimelineTransitionMode {
            if (isVerificationMode || isTopPrepend || isUserDragging) {
                return AtomicNoAnimation
            }
            if (previousContentIds.isEmpty() && newContentIds.isNotEmpty()) {
                return ColdContentFadeIn
            }
            if (didSwitchCascade || reducedMotion || !isAutoScrollPinnedToBottom || isActivelyStreamingTailGrowth) {
                return AtomicNoAnimation
            }
            if (previousContentIds.isEmpty() || newContentIds.isEmpty()) {
                return AtomicNoAnimation
            }

            val prevSet = previousContentIds.toHashSet()
            val insertedTailIds = newContentIds.filter { it !in prevSet }
            if (insertedTailIds.isEmpty()) {
                return AtomicNoAnimation
            }

            val lastSurvivingOldIdx = newContentIds.indexOfLast { it in prevSet }
            val firstInsertedIdx = newContentIds.indexOfFirst { it !in prevSet }
            if (firstInsertedIdx <= lastSurvivingOldIdx) {
                return AtomicNoAnimation
            }

            return if (insertedTailIds.size <= MAX_INDIVIDUAL_TAIL_ANIMATED_ITEMS) {
                TailAppend(insertedTailIds)
            } else {
                BatchCrossDissolve
            }
        }
    }
}

/**
 * Board 154 hysteresis rules for the chat top floating sync pill (`AntigravityFloatingLoadingPill`).
 * Mirrors iOS `ChatFloatingPillHysteresisPolicy`: a sync shorter than `Wait.SHOW` stays silent when cached
 * messages are already visible; once shown, the pill dwells for at least `Wait.HOLD` to prevent flicker.
 */
internal object ChatFloatingPillHysteresisPolicy {
    const val SHOW_DELAY_MS: Long = UeSpec.Wait.SHOW
    const val MIN_VISIBLE_MS: Long = UeSpec.Wait.HOLD

    fun shouldDelayShow(
        hasVisibleContent: Boolean,
        isVerificationMode: Boolean,
    ): Boolean = hasVisibleContent && !isVerificationMode

    fun shouldEnforceMinDwell(
        hasVisibleContent: Boolean,
        isVerificationMode: Boolean,
    ): Boolean = hasVisibleContent && !isVerificationMode

    fun <T> effectivePill(
        targetPill: T,
        hysteresisDisplayedPill: T,
        hasVisibleContent: Boolean,
        isVerificationMode: Boolean,
    ): T = if (!shouldDelayShow(hasVisibleContent = hasVisibleContent, isVerificationMode = isVerificationMode)) {
        targetPill
    } else {
        hysteresisDisplayedPill
    }
}

/**
 * Counts newly arrived readable conversational messages at the tail while the user is reading
 * earlier history (`!isAutoScrollPinnedToBottom`), ignoring internal tool-call / thinking steps.
 * Mirrors iOS `ChatUnreadTailCounter`.
 */
internal object ChatUnreadTailCounter {
    const val MAX_DISPLAY_COUNT: Int = 9

    fun isReadableConversationalMessage(step: CascadeStep): Boolean = when (step.type) {
        CortexStepType.USER_INPUT ->
            !step.userInput.isNullOrBlank() ||
                step.attachedMedia.isNotEmpty() ||
                step.attachedMentions.isNotEmpty()
        CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER ->
            !step.plannerResponse?.response.isNullOrBlank()
        CortexStepType.ERROR_MESSAGE -> true
        else -> step.isErrorMessageStep || step.showsStepError
    }

    fun readableMessageKeys(steps: List<CascadeStep>): List<String> =
        steps.mapNotNull { step ->
            if (isReadableConversationalMessage(step)) step.displayId else null
        }

    fun computeUnreadTailDelta(
        previousSteps: List<CascadeStep>,
        newSteps: List<CascadeStep>,
        isPinnedToBottom: Boolean,
        isSameCascade: Boolean,
    ): Int {
        if (!isSameCascade || isPinnedToBottom || previousSteps.isEmpty() || newSteps.isEmpty()) {
            return 0
        }
        val prevMaxStepIndex = previousSteps.maxOfOrNull { it.stepIndex } ?: -1
        val prevReadableIds = readableMessageKeys(previousSteps).toHashSet()
        var delta = 0
        for (step in newSteps) {
            if (!isReadableConversationalMessage(step)) continue
            if (step.displayId in prevReadableIds) continue
            if (step.stepIndex >= prevMaxStepIndex) {
                delta += 1
            }
        }
        return delta
    }

    fun formattedBadgeLabel(count: Int, isChinese: Boolean): String? {
        if (count <= 0) return null
        val display = if (count > MAX_DISPLAY_COUNT) "$MAX_DISPLAY_COUNT+" else count.toString()
        return if (isChinese) "$display 条新消息" else "$display new"
    }
}
