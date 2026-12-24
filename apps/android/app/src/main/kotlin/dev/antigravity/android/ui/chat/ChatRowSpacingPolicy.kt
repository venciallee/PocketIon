package dev.antigravity.android.ui.chat

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType

/**
 * Space above each message of the conversation, in dp (`v2-ds-chat-type`, "Type and space").
 *
 * Worked out once for a list of rows, never in an item's body. The work line and the live line bring their own space
 * (20 above, 12 below) because all of it is their touch target, so only messages next to messages need a gap.
 */
internal object ChatRowSpacingPolicy {
    /** Two messages in a row; an opened work line and the answer under it. */
    const val MESSAGE_DP: Int = 16

    /** Your message and the first words after it: the same step the work line keeps. */
    const val AFTER_QUESTION_DP: Int = 20

    /** The end of a turn, then your message. */
    const val TURN_DP: Int = 32

    private enum class Above { NOTHING, QUESTION, MESSAGE, WORK_LINE, RAIL }

    /**
     * Returns the space above the row with each id. Rows that are not in the map get none.
     *
     * @param isDrawnElsewhere `true` for a step that leaves no trace in the conversation (an approval that waits in the
     *   dock above the composer): it takes no space and the next message is spaced as if it weren't there.
     */
    fun topGapsDp(
        rows: List<CascadeTimelineRow>,
        isDrawnElsewhere: (CascadeStep) -> Boolean = { false },
    ): Map<String, Int> {
        val gaps = HashMap<String, Int>()
        var above = Above.NOTHING
        for (row in rows) {
            if (row !is CascadeTimelineRow.SingleStep) {
                above = if (row is CascadeTimelineRow.EvidenceGroupHeader) Above.WORK_LINE else Above.RAIL
                continue
            }
            val step = row.step
            if (isDrawnElsewhere(step)) continue
            if (isWorkLine(step)) {
                above = Above.WORK_LINE
                continue
            }
            val isQuestion = step.type == CortexStepType.USER_INPUT
            val gap = when (above) {
                Above.NOTHING -> 0
                Above.QUESTION -> if (isQuestion) MESSAGE_DP else AFTER_QUESTION_DP
                Above.MESSAGE -> if (isQuestion) TURN_DP else MESSAGE_DP
                // 12 of it is the line's own.
                Above.WORK_LINE -> if (isQuestion) TURN_DP - WORK_LINE_BOTTOM_DP else 0
                Above.RAIL -> if (isQuestion) TURN_DP else MESSAGE_DP
            }
            if (gap > 0) gaps[row.id] = gap
            above = if (isQuestion) Above.QUESTION else Above.MESSAGE
        }
        return gaps
    }

    /** A command outside a work group is drawn as a work line of its own. */
    fun isWorkLine(step: CascadeStep): Boolean =
        step.type == CortexStepType.RUN_COMMAND &&
            step.runCommand != null &&
            !step.isWaitingForUser &&
            step.status != CortexStepStatus.CANCELLED

    const val WORK_LINE_TOP_DP: Int = 20
    const val WORK_LINE_TEXT_DP: Int = 20
    const val WORK_LINE_BOTTOM_DP: Int = 12
}
