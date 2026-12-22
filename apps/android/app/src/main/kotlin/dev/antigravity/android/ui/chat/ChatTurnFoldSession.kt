package dev.antigravity.android.ui.chat

import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.TurnFoldPolicy

/**
 * Display items before folding, with identity equality: a `remember` keyed on it never compares two
 * thousand-step lists element by element.
 */
internal class ChatRawDisplayItems(val items: List<CascadeDisplayItem>)

/**
 * Folds the finished turns of ONE open conversation (`TurnFoldPolicy`) and remembers what "nothing jumps" needs:
 *
 * - A turn folds when it ends. If the reader has a part of its work open, or has scrolled up, it stays as it is until
 *   the conversation is opened again.
 * - When a background task wakes the agent in the same turn, what was folded stays folded; new work shows below.
 * - A dropped connection doesn't end a turn.
 *
 * The raw items are rebuilt on every streaming tick, so each turn's result is kept and reused while the turn still
 * holds the same steps: a tick only folds the turn that changed. What doesn't fit in [syncItemBudget], counted from the
 * end (a long conversation, just opened, or one very long turn), is left to [pendingTurns], for a background thread.
 * Until then such a turn shows its previous fold, or its items as they are.
 *
 * UI-framework-free. Create one per open conversation and call it from the main thread only; [PendingTurn.fold] is
 * pure and may run anywhere.
 */
internal class ChatTurnFoldSession(private val syncItemBudget: Int = DEFAULT_SYNC_ITEM_BUDGET) {

    /** The items `start until end`, beginning with the question ([key]) that opened the turn. */
    private class TurnRange(val key: String, val start: Int, val end: Int)

    /** The fold of one turn (or of its ended part) and the items it was made from. */
    internal class FoldedTurn(
        val key: String,
        val raw: List<CascadeDisplayItem>,
        val folded: List<CascadeDisplayItem>,
    ) {
        fun isMadeFrom(items: List<CascadeDisplayItem>): Boolean =
            items.size == raw.size && items.indices.all { holdsSameSteps(items[it], raw[it]) }
    }

    internal class PendingTurn(private val key: String, private val raw: List<CascadeDisplayItem>) {
        fun fold(): FoldedTurn = FoldedTurn(
            key = key,
            raw = raw,
            folded = TurnFoldPolicy.fold(items = raw, isTrailingTurnActive = false),
        )
    }

    /** Turns the last [resolve] left for a background thread. Give the results to [install], then resolve again. */
    var pendingTurns: List<PendingTurn> = emptyList()
        private set

    private val foldedTurns = HashMap<String, FoldedTurn>()

    /** Turns left as they are, oldest first, each with the step index it was folded through before ([NOTHING]: not at all). */
    private val heldTurns = LinkedHashMap<String, Int>()

    /** The last turn was running at some moment since the conversation was opened. */
    var didTrailingTurnRunHere: Boolean = false
        private set

    private var trailingKey: String? = null
    private var isTrailingActive = false
    private var trailingFoldedThrough = NOTHING

    /** What the screen shows, and where its last turn begins. */
    private var shownItems: List<CascadeDisplayItem> = emptyList()
    private var shownTrailingStart = 0

    /** Last step of a turn whose question isn't loaded yet: finds the turn again once it is. */
    private var headTurnLastStepIndex: Int? = null

    /**
     * Returns [items] with every finished turn folded; the SAME instance when nothing folds.
     *
     * @param isTrailingTurnActive the last turn is streaming, or paused on an approval or a question.
     * @param isConnectionLost the host can't be reached: a turn that was running still counts as running.
     * @param isReaderAtTail the conversation follows its end (the reader hasn't scrolled up).
     * @param isGroupOpen `true` for the id of a work group whose steps or plan the reader has open.
     */
    fun resolve(
        items: List<CascadeDisplayItem>,
        isTrailingTurnActive: Boolean,
        isConnectionLost: Boolean,
        isReaderAtTail: Boolean,
        isGroupOpen: (String) -> Boolean,
    ): List<CascadeDisplayItem> {
        pendingTurns = emptyList()
        if (items.isEmpty()) return items
        val turns = splitTurns(items)
        followHeadTurn(items, turns)

        val trailing = turns.last()
        val isActive = isTrailingTurnActive ||
            (isConnectionLost && isTrailingActive && trailing.key == trailingKey)
        advanceTrailingTurn(
            key = trailing.key,
            lastStepIndex = TurnFoldPolicy.trailingTurnLastStepIndex(items) ?: NOTHING,
            isActive = isActive,
            isReaderAtTail = isReaderAtTail,
            isGroupOpen = isGroupOpen,
        )

        // Turn `i` is shown as folded[i], then the raw items from foldEnds[i] on (work that hasn't ended).
        val folded = arrayOfNulls<List<CascadeDisplayItem>>(turns.size)
        val foldEnds = IntArray(turns.size)
        val pending = ArrayList<PendingTurn>()
        var budget = syncItemBudget
        var didFold = false
        for (i in turns.indices.reversed()) {
            val turn = turns[i]
            val foldedThrough = heldTurns[turn.key]
                ?: if (isActive && turn === trailing) trailingFoldedThrough else EVERYTHING
            foldEnds[i] = endOfItemsThrough(foldedThrough, items, turn)
            val raw = items.subList(turn.start, foldEnds[i])
            if (raw.size < MIN_FOLDABLE_ITEMS) {
                folded[i] = raw
                continue
            }
            var entry = foldedTurns[turn.key]
            if (entry == null || !entry.isMadeFrom(raw)) {
                // A copy: the view would keep the whole list of an old tick in memory.
                val work = PendingTurn(key = turn.key, raw = ArrayList(raw))
                if (raw.size <= budget) {
                    budget -= raw.size
                    entry = work.fold().also { foldedTurns[turn.key] = it }
                } else {
                    // This one and all above it.
                    budget = 0
                    pending.add(work)
                }
            }
            folded[i] = entry?.folded ?: raw
            didFold = didFold || (entry != null && entry.folded !== entry.raw)
        }
        if (foldedTurns.size > turns.size + SPARE_TURNS) {
            foldedTurns.keys.retainAll(turns.mapTo(HashSet(turns.size)) { it.key })
        }
        pendingTurns = pending

        if (!didFold) {
            shownItems = items
            shownTrailingStart = trailing.start
            return items
        }
        val out = ArrayList<CascadeDisplayItem>(items.size)
        for (i in turns.indices) {
            if (i == turns.lastIndex) shownTrailingStart = out.size
            out.addAll(folded[i].orEmpty())
            out.addAll(items.subList(foldEnds[i], turns[i].end))
        }
        shownItems = out
        return out
    }

    fun install(turns: List<FoldedTurn>) {
        for (turn in turns) foldedTurns[turn.key] = turn
    }

    private fun advanceTrailingTurn(
        key: String,
        lastStepIndex: Int,
        isActive: Boolean,
        isReaderAtTail: Boolean,
        isGroupOpen: (String) -> Boolean,
    ) {
        val previousKey = trailingKey
        if (previousKey != key) {
            // A new question ended the turn that was still running.
            if (previousKey != null && isTrailingActive) holdIfRead(previousKey, isReaderAtTail, isGroupOpen)
            trailingFoldedThrough = NOTHING
        } else if (!isActive && (isTrailingActive || lastStepIndex > trailingFoldedThrough)) {
            holdIfRead(key, isReaderAtTail, isGroupOpen)
        }
        trailingFoldedThrough = when {
            !isActive && key !in heldTurns -> lastStepIndex
            // Steps taken back (a revert) must not count as folded when new ones get the same numbers.
            else -> minOf(trailingFoldedThrough, lastStepIndex)
        }
        didTrailingTurnRunHere = isActive || (didTrailingTurnRunHere && previousKey == key)
        trailingKey = key
        isTrailingActive = isActive
    }

    private fun holdIfRead(key: String, isReaderAtTail: Boolean, isGroupOpen: (String) -> Boolean) {
        if (key in heldTurns) return
        val isWorkOpen = (shownTrailingStart until shownItems.size).any {
            val item = shownItems[it]
            item is CascadeDisplayItem.EvidenceGroup && isGroupOpen(item.id)
        }
        if (isReaderAtTail && !isWorkOpen) return
        heldTurns[key] = trailingFoldedThrough
        if (heldTurns.size > MAX_HELD_TURNS) heldTurns.remove(heldTurns.keys.first())
    }

    /** Older history arrived and brought the question of the turn that was known as [TurnFoldPolicy.HEAD_TURN_KEY]. */
    private fun followHeadTurn(items: List<CascadeDisplayItem>, turns: List<TurnRange>) {
        val head = TurnFoldPolicy.HEAD_TURN_KEY
        val lastStep = headTurnLastStepIndex
        if (lastStep != null && (trailingKey == head || head in heldTurns)) {
            val owner = turns.lastOrNull { turn ->
                (turn.start until turn.end).any { items[it].containsStepIndex(lastStep) }
            }
            if (owner != null && owner.key != head) {
                if (trailingKey == head) trailingKey = owner.key
                heldTurns.remove(head)?.let { heldTurns[owner.key] = it }
            }
        }
        val first = turns.first()
        headTurnLastStepIndex = if (first.key == head) {
            TurnFoldPolicy.trailingTurnLastStepIndex(items.subList(first.start, first.end))
        } else {
            null
        }
    }

    internal companion object {
        /** Raw items folded at once on the main thread; the same limit as for `CascadeTimelineRow.flatten`. */
        const val DEFAULT_SYNC_ITEM_BUDGET: Int = 120
        const val MAX_HELD_TURNS: Int = 16
        private const val SPARE_TURNS = 16

        /** Two items of work and the answer after them. */
        private const val MIN_FOLDABLE_ITEMS = 3

        /** Values of a "folded through this step index" beside the real ones. */
        private const val NOTHING = -1
        private const val EVERYTHING = Int.MAX_VALUE

        private fun splitTurns(items: List<CascadeDisplayItem>): List<TurnRange> {
            val turns = ArrayList<TurnRange>()
            var start = 0
            var key = TurnFoldPolicy.HEAD_TURN_KEY
            for (i in items.indices) {
                val question = confirmedQuestion(items[i]) ?: continue
                if (i > start) turns.add(TurnRange(key, start, i))
                start = i
                key = question.displayId
            }
            turns.add(TurnRange(key, start, items.size))
            return turns
        }

        /** Same cut as `TurnFoldPolicy.fold(foldedThroughStepIndex = ...)`: the ended part of a turn, from its start. */
        private fun endOfItemsThrough(stepIndex: Int, items: List<CascadeDisplayItem>, turn: TurnRange): Int {
            if (stepIndex == EVERYTHING) return turn.end
            var end = turn.start
            for (i in turn.start until turn.end) {
                val last = when (val item = items[i]) {
                    is CascadeDisplayItem.Single -> item.step.stepIndex.takeIf { confirmedQuestion(item) == null }
                    is CascadeDisplayItem.EvidenceGroup -> item.steps.lastOrNull()?.stepIndex
                }
                // The question, and a plan without steps, belong to whatever follows them.
                if (last == null) continue
                if (last > stepIndex) break
                end = i + 1
            }
            return end
        }

        private fun confirmedQuestion(item: CascadeDisplayItem): CascadeStep? =
            (item as? CascadeDisplayItem.Single)?.step
                ?.takeIf { it.type == CortexStepType.USER_INPUT && !it.isQueuedInOutbox }

        /** The store builds new items for the same steps on every tick; the steps themselves are kept. */
        private fun holdsSameSteps(a: CascadeDisplayItem, b: CascadeDisplayItem): Boolean = when {
            a === b -> true
            a is CascadeDisplayItem.Single && b is CascadeDisplayItem.Single -> a.step === b.step
            a is CascadeDisplayItem.EvidenceGroup && b is CascadeDisplayItem.EvidenceGroup ->
                a.id == b.id &&
                    a.steps.size == b.steps.size &&
                    a.hasActiveWork == b.hasActiveWork &&
                    a.outcome == b.outcome &&
                    a.absorbedThinkingSeconds == b.absorbedThinkingSeconds &&
                    a.cachedWorkedDurationSeconds == b.cachedWorkedDurationSeconds &&
                    a.startedAtEpochMs == b.startedAtEpochMs &&
                    a.endedAtEpochMs == b.endedAtEpochMs &&
                    a.latestFocus == b.latestFocus &&
                    a.stepPlan == b.stepPlan &&
                    a.steps.indices.all { a.steps[it] === b.steps[it] }
            else -> false
        }
    }
}
