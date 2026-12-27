package dev.antigravity.shared.model

/**
 * One stretch inside a folded turn, in the order it happened (`v2-ds-chat-type`, "When a turn ends").
 * Kept in [CascadeDisplayItem.EvidenceGroup.segments]; empty for a plain work group.
 */
public sealed interface EvidenceSegment {
    public val firstStep: CascadeStep
    public val lastStep: CascadeStep

    /** Commands, edits, reads and other tool steps between two notes. Never empty. */
    public data class Work(public val steps: List<CascadeStep>) : EvidenceSegment {
        override val firstStep: CascadeStep get() = steps.first()
        override val lastStep: CascadeStep get() = steps.last()
    }

    /** A short message the agent wrote between two stretches of work, shown where it was said. */
    public data class Note(public val step: CascadeStep) : EvidenceSegment {
        override val firstStep: CascadeStep get() = step
        override val lastStep: CascadeStep get() = step
    }
}

/**
 * Folds a finished turn into one line of work plus its answer.
 *
 * A second pure pass over [CascadeDisplayItem.buildDisplayItems]: O(n) in the number of items and steps, no
 * regular expressions, no shared state. It returns the SAME list instance when nothing folds, so callers can
 * memoise on identity. Mirrors Swift `TurnFoldPolicy` (AntigravityData) case for case.
 */
public object TurnFoldPolicy {
    /**
     * Longest note that may fold, counted in Unicode code points after trimming. Code points (not UTF-16 units,
     * bytes or grapheme clusters) are the one unit Kotlin and Swift count the same way: a Chinese character is 1,
     * a plain emoji is 1, a joined emoji is the number of its parts.
     */
    public const val MAX_NOTE_CHARACTERS: Int = 240

    /** [turnKey] of a turn whose question is not loaded (the top of a partly loaded conversation). */
    public const val HEAD_TURN_KEY: String = "head"

    /**
     * Returns `true` when [step] is a note that may fold into the work around it: a completed agent message of one
     * plain paragraph, at most [MAX_NOTE_CHARACTERS] long, that asks for nothing and carries no file, picture or card.
     */
    public fun isFoldableNote(step: CascadeStep): Boolean {
        if (step.type != CortexStepType.PLANNER_RESPONSE && step.type != CortexStepType.NOTIFY_USER) return false
        if (step.status != CortexStepStatus.DONE && step.status != CortexStepStatus.UNSPECIFIED) return false
        if (step.isQueuedInOutbox || step.requestedInteraction != null || step.isErrorMessageStep) return false
        if (step.voiceSummary != null || step.subagent != null || step.dynamicWorkflow != null ||
            step.swarmBoard != null || step.mcpToolCall != null || step.attachedMedia.isNotEmpty()
        ) {
            return false
        }
        val payload = step.plannerResponse ?: return false
        // Files to review render as a card or as pills under the message.
        if (payload.referencedFiles.isNotEmpty()) return false
        return isShortPlainParagraph(payload.response)
    }

    /**
     * Stable key of the turn that contains `items[index]`: the `displayId` of the turn's confirmed `USER_INPUT`
     * (kept from the optimistic send to the confirmed message), or [HEAD_TURN_KEY] when it is not loaded.
     */
    public fun turnKey(items: List<CascadeDisplayItem>, index: Int): String {
        for (i in index.coerceAtMost(items.lastIndex) downTo 0) {
            turnBoundaryStep(items[i])?.let { return it.displayId }
        }
        return HEAD_TURN_KEY
    }

    /** [turnKey] of the last turn. */
    public fun trailingTurnKey(items: List<CascadeDisplayItem>): String = turnKey(items, items.lastIndex)

    /**
     * Last step index of the last turn, or `null` when it holds no agent step yet. Remember it when a turn ends and
     * pass it to [fold] as `foldedThroughStepIndex` if a background task wakes the agent in the same turn.
     */
    public fun trailingTurnLastStepIndex(items: List<CascadeDisplayItem>): Int? {
        for (i in items.lastIndex downTo 0) {
            val item = items[i]
            if (turnBoundaryStep(item) != null) return null
            if (item is CascadeDisplayItem.Single && item.step.isQueuedInOutbox) continue
            item.lastStepIndex?.let { return it }
        }
        return null
    }

    /**
     * Folds every finished turn of [items] (raw or already folded display items).
     *
     * - A turn is what stands between two confirmed `USER_INPUT` items; queued outbox messages are no boundary.
     * - The last message of a turn is its answer: it never folds, and what follows it stays as it is.
     * - Before the answer, a run of work groups and foldable notes becomes one group, up to its last work group.
     *   Longer messages, approvals, questions, unrecovered errors, pictures and cards stay and end the run.
     *   In-turn auto-retried errors are already absorbed into work groups by [CascadeDisplayItem.buildDisplayItems].
     * - A run that is one single work group is kept as the same instance with the same id.
     *
     * @param isTrailingTurnActive the last turn is streaming or paused on an approval or a question: leave it alone.
     * @param foldedThroughStepIndex in an active last turn, fold up to this step exactly as the finished turn did
     *   (a background task woke the agent: what was folded stays folded, new work shows below).
     * @param heldTurnKeys [turnKey]s to leave alone (part of the work was open, or the reader had scrolled up).
     */
    public fun fold(
        items: List<CascadeDisplayItem>,
        isTrailingTurnActive: Boolean,
        foldedThroughStepIndex: Int? = null,
        heldTurnKeys: Set<String> = emptySet(),
    ): List<CascadeDisplayItem> {
        // `out` stays null until the first merge; `copied` is how much of `items` it already holds.
        var out: ArrayList<CascadeDisplayItem>? = null
        var copied = 0

        var turnStart = 0
        var key = HEAD_TURN_KEY
        while (turnStart < items.size) {
            val boundary = turnBoundaryStep(items[turnStart])
            if (boundary != null) {
                key = boundary.displayId
                turnStart += 1
                continue
            }
            var turnEnd = turnStart
            while (turnEnd < items.size && turnBoundaryStep(items[turnEnd]) == null) turnEnd += 1

            val foldEnd = when {
                key in heldTurnKeys -> turnStart
                turnEnd < items.size || !isTrailingTurnActive -> turnEnd
                foldedThroughStepIndex == null -> turnStart
                else -> endOfItemsThrough(foldedThroughStepIndex, items, turnStart, turnEnd)
            }

            var answer = foldEnd - 1
            while (answer >= turnStart && !isAgentMessage(items[answer])) answer -= 1

            var i = turnStart
            while (i < answer) {
                if (!isRunMember(items[i])) {
                    i += 1
                    continue
                }
                val runStart = i
                var lastWork = -1
                while (i < answer && isRunMember(items[i])) {
                    if (items[i] is CascadeDisplayItem.EvidenceGroup) lastWork = i
                    i += 1
                }
                if (lastWork > runStart) {
                    val target = out ?: ArrayList<CascadeDisplayItem>(items.size).also { out = it }
                    for (j in copied until runStart) target.add(items[j])
                    target.add(merge(items, runStart, lastWork))
                    copied = lastWork + 1
                }
            }
            turnStart = turnEnd
        }

        val result = out ?: return items
        for (j in copied until items.size) result.add(items[j])
        return result
    }

    // ---- turns

    private fun turnBoundaryStep(item: CascadeDisplayItem): CascadeStep? =
        (item as? CascadeDisplayItem.Single)?.step
            ?.takeIf { it.type == CortexStepType.USER_INPUT && !it.isQueuedInOutbox }

    private fun isAgentMessage(item: CascadeDisplayItem): Boolean {
        val step = (item as? CascadeDisplayItem.Single)?.step ?: return false
        return (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
            !step.isQueuedInOutbox &&
            step.plannerResponse?.response.orEmpty().any { !isSpace(it) }
    }

    private fun isRunMember(item: CascadeDisplayItem): Boolean = when (item) {
        is CascadeDisplayItem.EvidenceGroup -> true
        is CascadeDisplayItem.Single -> isFoldableNote(item.step)
    }

    /** End of the leading items of the turn that lie completely at or before [stepIndex]. */
    private fun endOfItemsThrough(
        stepIndex: Int,
        items: List<CascadeDisplayItem>,
        turnStart: Int,
        turnEnd: Int,
    ): Int {
        var end = turnStart
        for (i in turnStart until turnEnd) {
            // A group without steps (a plan alone) has no index: it belongs to whatever follows it.
            val last = items[i].lastStepIndex ?: continue
            if (last > stepIndex) break
            end = i + 1
        }
        return end
    }

    // ---- one line for a run

    /** Merges `items[from..through]` (work groups and notes; the last one is a work group). */
    private fun merge(items: List<CascadeDisplayItem>, from: Int, through: Int): CascadeDisplayItem.EvidenceGroup {
        val steps = ArrayList<CascadeStep>()
        val segments = ArrayList<EvidenceSegment>(through - from + 1)
        var hasNote = false
        var lastNote: CascadeStep? = null
        var thinkingSeconds = 0
        var workedSeconds = 0
        var startedAt = 0L
        var endedAt = 0L
        var plan: StepPlanPayload? = null
        var hasActiveWork = false
        for (i in from..through) {
            when (val item = items[i]) {
                is CascadeDisplayItem.Single -> {
                    segments.add(EvidenceSegment.Note(item.step))
                    hasNote = true
                    lastNote = item.step
                }
                is CascadeDisplayItem.EvidenceGroup -> {
                    steps.addAll(item.steps)
                    if (item.segments.isNotEmpty()) {
                        segments.addAll(item.segments)
                        hasNote = true
                    } else if (item.steps.isNotEmpty()) {
                        segments.add(EvidenceSegment.Work(item.steps))
                    }
                    thinkingSeconds += item.absorbedThinkingSeconds
                    workedSeconds += item.resolveWorkedDurationSeconds()
                    if (item.startedAtEpochMs > 0L && (startedAt == 0L || item.startedAtEpochMs < startedAt)) {
                        startedAt = item.startedAtEpochMs
                    }
                    if (item.endedAtEpochMs > endedAt) endedAt = item.endedAtEpochMs
                    item.stepPlan?.takeIf { it.steps.isNotEmpty() }?.let { plan = it }
                    hasActiveWork = hasActiveWork || item.hasActiveWork
                }
            }
        }
        val last = items[through] as CascadeDisplayItem.EvidenceGroup
        // The last work step is the one end of the run that older history can't move. A run whose groups hold a plan
        // and no steps is anchored on its last note instead.
        val anchor = steps.lastOrNull() ?: lastNote
        return CascadeDisplayItem.EvidenceGroup(
            id = if (anchor != null) "${anchor.cascadeId}-turn-${anchor.stepIndex}" else last.id,
            steps = steps,
            absorbedThinkingSeconds = thinkingSeconds,
            startedAtEpochMs = startedAt,
            endedAtEpochMs = endedAt,
            latestFocus = last.latestFocus,
            stepPlan = plan,
            hasActiveWork = hasActiveWork,
            cachedWorkedDurationSeconds = workedSeconds,
            outcome = last.outcome,
            segments = if (hasNote) segments else emptyList(),
        )
    }

    // ---- the shape of a note

    /**
     * `true` when [text] is one plain Markdown paragraph of 1..[MAX_NOTE_CHARACTERS] code points. Inline code, bold
     * and links are fine; a second paragraph, list, heading, code fence, table, quote, rule, display formula,
     * footnote, picture or HTML tag is not. Long texts stop at the limit instead of being read to the end.
     */
    internal fun isShortPlainParagraph(text: String): Boolean {
        var start = 0
        while (start < text.length && isSpace(text[start])) start += 1
        var end = start
        var count = 0
        var i = start
        while (i < text.length) {
            val c = text[i]
            // The second half of a surrogate pair belongs to the code point already counted.
            if (!c.isLowSurrogate()) count += 1
            if (!isSpace(c)) {
                if (count > MAX_NOTE_CHARACTERS) return false
                end = i + 1
            }
            i += 1
        }
        if (end == start) return false
        return !startsBlock(text, start, end) && !hasPictureOrHtml(text, start, end)
    }

    /** Looks at the head of each line for a paragraph break or a block marker. */
    private fun startsBlock(text: String, start: Int, end: Int): Boolean {
        var lineStart = start
        while (lineStart < end) {
            var lineEnd = lineStart
            while (lineEnd < end && text[lineEnd] != '\n' && text[lineEnd] != '\r') lineEnd += 1
            var head = lineStart
            while (head < lineEnd && isSpace(text[head])) head += 1
            var tail = lineEnd
            while (tail > head && isSpace(text[tail - 1])) tail -= 1
            if (head == tail || isBlockLine(text, head, tail)) return true
            lineStart = lineEnd + 1
            if (lineEnd + 1 < end && text[lineEnd] == '\r' && text[lineEnd + 1] == '\n') lineStart += 1
        }
        return false
    }

    /** [head] until [tail] is one line without its outer spaces, never empty. */
    private fun isBlockLine(text: String, head: Int, tail: Int): Boolean {
        fun at(i: Int): Char = if (i < tail) text[i] else '\n'
        val first = text[head]
        var run = head
        while (run < tail && text[run] == first) run += 1
        val length = run - head
        when (first) {
            '>' -> return true
            '#' -> if (length <= 6 && isSpace(at(run))) return true
            '-', '*', '+' -> if (tail - head > 1 && isSpace(at(head + 1))) return true
            '`' -> if (length >= 3 && (run until tail).none { text[it] == '`' }) return true
            '~' -> if (length >= 3) return true
            '$' -> if (length >= 2) return true
            '\\' -> if (at(head + 1) == '[') return true
            '[' -> if (at(head + 1) == '^') {
                var close = head + 2
                while (close < tail && text[close] != ']') close += 1
                if (at(close + 1) == ':') return true
            }
            in '0'..'9' -> {
                var digits = head
                while (digits < tail && digits - head < 9 && text[digits] in '0'..'9') digits += 1
                if ((at(digits) == '.' || at(digits) == ')') && digits + 1 < tail && isSpace(text[digits + 1])) return true
            }
            else -> Unit
        }
        return isRuleOrUnderline(text, head, tail) || isTableDelimiter(text, head, tail)
    }

    /** `---`, `***`, `___`, `- - -`, `===`: a rule, or the underline that makes the line above a heading. */
    private fun isRuleOrUnderline(text: String, head: Int, tail: Int): Boolean {
        val mark = text[head]
        if (mark != '-' && mark != '*' && mark != '_' && mark != '=') return false
        var marks = 0
        for (i in head until tail) {
            if (text[i] == mark) marks += 1 else if (!isSpace(text[i])) return false
        }
        return marks >= 3
    }

    /** The `| --- | :--: |` row that turns the lines around it into a table. */
    private fun isTableDelimiter(text: String, head: Int, tail: Int): Boolean {
        var bars = 0
        var dashes = 0
        for (i in head until tail) {
            when (val c = text[i]) {
                '|' -> bars += 1
                '-' -> dashes += 1
                ':' -> Unit
                else -> if (!isSpace(c)) return false
            }
        }
        return bars > 0 && dashes > 0
    }

    /** A Markdown picture or an HTML / embed tag outside inline code. `<https://…>` is a link, not a tag. */
    private fun hasPictureOrHtml(text: String, start: Int, end: Int): Boolean {
        var i = start
        while (i < end) {
            when (text[i]) {
                '\\' -> i += 2
                '`' -> {
                    var open = i
                    while (open < end && text[open] == '`') open += 1
                    i = endOfCodeSpan(text, open, end, open - i) ?: open
                }
                '!' -> {
                    if (i + 1 < end && text[i + 1] == '[') {
                        for (j in i + 2 until end - 1) {
                            if (text[j] == ']' && (text[j + 1] == '(' || text[j + 1] == '[')) return true
                        }
                    }
                    i += 1
                }
                '<' -> {
                    if (isTag(text, i + 1, end)) return true
                    i += 1
                }
                else -> i += 1
            }
        }
        return false
    }

    /** Index after the closing run of exactly [ticks] backticks, or `null` when the span never closes. */
    private fun endOfCodeSpan(text: String, from: Int, end: Int, ticks: Int): Int? {
        var i = from
        while (i < end) {
            if (text[i] != '`') {
                i += 1
                continue
            }
            var run = i
            while (run < end && text[run] == '`') run += 1
            if (run - i == ticks) return run
            i = run
        }
        return null
    }

    private fun isTag(text: String, from: Int, end: Int): Boolean {
        if (from >= end) return false
        val c = text[from]
        if (c !in 'a'..'z' && c !in 'A'..'Z' && c != '/' && c != '!' && c != '?') return false
        if (LINK_SCHEMES.any { text.startsWith(it, startIndex = from, ignoreCase = true) }) return false
        return (from until end).any { text[it] == '>' }
    }

    private val LINK_SCHEMES = arrayOf("https://", "http://", "mailto:")

    /** The white space both platforms trim: ASCII controls and blanks, and the Unicode space separators. */
    private fun isSpace(c: Char): Boolean = when (c.code) {
        in 0x09..0x0D, 0x20, 0x85, 0xA0, 0x1680, in 0x2000..0x200B, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        else -> false
    }
}
