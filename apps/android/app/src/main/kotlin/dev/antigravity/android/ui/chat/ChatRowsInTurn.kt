package dev.antigravity.android.ui.chat

import androidx.compose.runtime.snapshotFlow
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What one list of rows is made from, taken when it was asked for. Two are the same only when they are one object. */
internal class ChatRowsRequest(
    private val items: List<CascadeDisplayItem>,
    private val expandedGroupIds: Set<String>,
    private val collapsedLiveGroupIds: Set<String>,
    private val additionalStepsByGroup: Map<String, Int>,
    private val trailingItemId: String?,
    private val waitingStep: CascadeStep?,
    /** Items of the whole conversation, also those that aren't drawn. */
    private val conversationItemCount: Int,
) {
    fun makeRows(): List<CascadeTimelineRow> = CascadeTimelineRow.flatten(
        items = items,
        expandedEvidenceGroupIds = expandedGroupIds,
        trailingDisplayItemId = trailingItemId,
        additionalEvidenceStepsByGroup = additionalStepsByGroup,
        initialExpandedStepLimit = CascadeTimelineRow.DEFAULT_INITIAL_EXPANDED_STEP_LIMIT,
        autoExpandTrailingRunning = false,
        trailingWaitingStep = waitingStep,
        collapsedLiveEvidenceGroupIds = collapsedLiveGroupIds,
    )

    /** `false` when something was taken away since, by an undo for example: it must not come back for a moment. */
    fun isContinuedBy(newest: ChatRowsRequest): Boolean = newest.conversationItemCount >= conversationItemCount
}

/**
 * Makes the rows of a long conversation off the main thread, one list at a time. While one is made only the newest request
 * waits. New text never stops the one that runs: an answer that grows faster than its rows are made would show nothing until
 * it pauses. One after the other also means that an older list never replaces a newer one.
 * Swift twin: `AntigravitySessionStore+ChatProjection`.
 *
 * @param newest read again when a list is done; it has to be snapshot state
 */
internal suspend fun makeChatRowsInTurn(
    newest: () -> ChatRowsRequest,
    make: suspend (ChatRowsRequest) -> List<CascadeTimelineRow> = { withContext(Dispatchers.Default) { it.makeRows() } },
    show: (List<CascadeTimelineRow>) -> Unit,
) {
    // Whatever changes while collect is busy comes as one value, the newest.
    snapshotFlow(newest).collect { request ->
        val rows = make(request)
        if (request.isContinuedBy(newest())) show(rows)
    }
}
