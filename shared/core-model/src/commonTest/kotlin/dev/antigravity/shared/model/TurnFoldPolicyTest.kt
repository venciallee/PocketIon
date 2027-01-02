package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Turn folding (`v2-ds-chat-type`, "When a turn ends"). Mirrors Swift `TurnFoldPolicyTests` case for case.
 *
 * A conversation is written as one letter per step, see [step]. [shape] prints display items the same way:
 * `(cc)` is a plain work group, `{cc n e}` a folded turn with its notes and the work between them.
 */
class TurnFoldPolicyTest {
    private val cid = "cas-demo"
    private val t0 = 1_800_000_000_000L

    private fun step(kind: Char, index: Int): CascadeStep {
        fun make(type: CortexStepType, status: CortexStepStatus = CortexStepStatus.DONE) =
            CascadeStep(cid, index, type, status, createdAtEpochMs = t0 + index * 10_000L)
        fun message(text: String) =
            make(CortexStepType.PLANNER_RESPONSE).copy(plannerResponse = PlannerResponsePayload(response = text))
        fun command(exit: Int?) = make(CortexStepType.RUN_COMMAND)
            .copy(runCommand = RunCommandPayload(commandId = "$index", commandLine = "make test", cwd = "/demo", exitCode = exit))
        val question = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.ASK_QUESTION,
            askQuestion = AskQuestionInteractionSpec(question = "Which branch?", options = listOf("main")),
        )
        return when (kind) {
            'u' -> make(CortexStepType.USER_INPUT).copy(userInput = "Question $index")
            'q' -> make(CortexStepType.USER_INPUT).copy(userInput = "Queued $index", isQueuedInOutbox = true)
            'c' -> command(0)
            'x' -> command(1)
            'o' -> command(null).copy(status = CortexStepStatus.IN_PROGRESS)
            'e' -> make(CortexStepType.CODE_ACTION).copy(codeAction = CodeActionPayload("file:///demo/$index.go", "$index.go", 3, 1))
            'r' -> make(CortexStepType.VIEW_FILE).copy(viewFile = ViewFilePayload("file:///demo/$index.go"))
            's' -> make(CortexStepType.SEARCH).copy(search = SearchPayload("refill", "/demo", 2))
            'n' -> message("Note $index.")
            'a' -> message("Answer $index.\n\nSecond paragraph.")
            'l' -> message("Findings:\n- one\n- two")
            'm' -> message("Reading $index").copy(status = CortexStepStatus.IN_PROGRESS)
            'w' -> command(null).copy(status = CortexStepStatus.WAITING)
            'k' -> make(CortexStepType.NOTIFY_USER, CortexStepStatus.WAITING)
                .copy(plannerResponse = PlannerResponsePayload("Which branch?"), requestedInteraction = question)
            'd' -> make(CortexStepType.NOTIFY_USER)
                .copy(plannerResponse = PlannerResponsePayload("Which branch?"), requestedInteraction = question)
            'E' -> make(CortexStepType.ERROR_MESSAGE, CortexStepStatus.ERROR).copy(errorMessage = ErrorMessagePayload("Quota exhausted"))
            'X' -> command(null).copy(status = CortexStepStatus.CANCELLED)
            'i' -> make(CortexStepType.GENERATE_IMAGE)
                .copy(plannerResponse = PlannerResponsePayload("![Chart](file:///demo/a.png)", referencedFiles = listOf("file:///demo/a.png")))
            't' -> make(CortexStepType.TASK_BOUNDARY).copy(taskBoundary = TaskBoundaryPayload("Task", "Running", "Demo", 1, 3, "1m"))
            'p' -> make(CortexStepType.EPHEMERAL_MESSAGE).copy(stepPlan = StepPlanPayload(listOf(StepPlanItem("Plan $index"))))
            else -> error("Unknown step '$kind'")
        }
    }

    private fun steps(script: String, from: Int = 0): List<CascadeStep> =
        script.mapIndexed { i, kind -> step(kind, from + i) }

    private fun items(script: String, from: Int = 0): List<CascadeDisplayItem> =
        CascadeDisplayItem.buildDisplayItems(steps(script, from))

    private fun shape(items: List<CascadeDisplayItem>, script: String, from: Int = 0): String {
        fun letter(step: CascadeStep) = script[step.stepIndex - from].toString()
        return items.joinToString("") { item ->
            when (item) {
                is CascadeDisplayItem.Single -> letter(item.step)
                is CascadeDisplayItem.EvidenceGroup -> if (item.segments.isEmpty()) {
                    item.steps.joinToString("", "(", ")") { letter(it) }
                } else {
                    item.segments.joinToString(" ", "{", "}") { segment ->
                        when (segment) {
                            is EvidenceSegment.Note -> letter(segment.step)
                            is EvidenceSegment.Work -> segment.steps.joinToString("") { letter(it) }
                        }
                    }
                }
            }
        }
    }

    private fun folded(script: String, active: Boolean = false, through: Int? = null, held: Set<String> = emptySet()): String =
        shape(TurnFoldPolicy.fold(items(script), active, through, held), script)

    private fun note(text: String) =
        CascadeStep(cid, 1, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE, plannerResponse = PlannerResponsePayload(text))

    private fun foldable(text: String) = TurnFoldPolicy.isFoldableNote(note(text))

    // ---- which notes fold

    @Test
    fun aNoteIsOneShortPlainParagraph() {
        for (text in listOf(
            "Tests pass. Pushing the branch.",
            "先看 `bucket.go` 的加锁顺序。",
            "**Found it**: two requests call `refill()` at once, see [PR #42](https://example.com/pull/42).",
            "One line\nand the rest of the same paragraph",
            "One line\r\nand the rest of the same paragraph",
            "  \n Trimmed first. \n\n",
            "p99 is 3.1 ms, limit 5 ms",
            "3.1 ms is fine; 2 < 3 and a > b",
            "#42 is merged",
            "-1 is the exit code",
            "See <https://example.com/run/7> or <mailto:dev@example.com>",
            "`List<String>` and `![x](y)` stay inside code",
            "`a|b` or c | d",
            "Escaped \\<b> and \\`",
            "```inline``` code",
        )) {
            assertTrue(foldable(text), text)
        }
    }

    @Test
    fun otherContentStaysAMessage() {
        for (text in listOf(
            "",
            " \n\t ",
            "First.\n\nSecond.",
            "First.\r\n\r\nSecond.",
            "First.\n  \nSecond.",
            "Done:\n- one\n- two",
            "* one",
            "+ one",
            "- [ ] open",
            "1. one\n2. two",
            "2) two",
            "Steps:\n  1. nested",
            "# Title",
            "###### Small title",
            "Title\n===",
            "Title\n---",
            "> quoted",
            "Look:\n> quoted",
            "```go\nfunc main() {}\n```",
            "Run:\n~~~\nmake\n~~~",
            "| a | b |\n| --- | --- |\n| 1 | 2 |",
            "a | b\n:-- | --:\n1 | 2",
            "***",
            "$$\nx^2\n$$",
            "\\[ x^2 \\]",
            "[^1]: a footnote",
            "Here: ![chart](file:///demo/a.png)",
            "Here: ![chart][ref]",
            "<agent-embed src=\"file:///demo/a.html\"></agent-embed>",
            "Press <kbd>K</kbd>",
            "<!-- hidden --> text",
        )) {
            assertFalse(foldable(text), text)
        }
    }

    @Test
    fun lengthIsCountedInCodePoints() {
        assertTrue(foldable("字".repeat(240)))
        assertFalse(foldable("字".repeat(241)))
        assertTrue(foldable("a".repeat(240) + "\n  "))
        assertTrue(foldable("\n " + "a".repeat(240)))
        assertFalse(foldable("a".repeat(239) + " b"))
        // A plain emoji is one code point (two UTF-16 units).
        assertTrue(foldable("🚀".repeat(240)))
        assertFalse(foldable("🚀".repeat(241)))
        // A joined emoji counts its parts: 5 code points here.
        assertTrue(foldable("👩‍👩‍👧".repeat(48)))
        assertFalse(foldable("👩‍👩‍👧".repeat(49)))
    }

    @Test
    fun onlyACompletedMessageThatAsksForNothingFolds() {
        val note = note("Tests pass.")
        assertTrue(TurnFoldPolicy.isFoldableNote(note))
        assertTrue(TurnFoldPolicy.isFoldableNote(note.copy(type = CortexStepType.NOTIFY_USER)))
        for (status in listOf(
            CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING, CortexStepStatus.WAITING,
            CortexStepStatus.BLOCKED, CortexStepStatus.ERROR, CortexStepStatus.CANCELLED,
        )) {
            assertFalse(TurnFoldPolicy.isFoldableNote(note.copy(status = status)), status.name)
        }
        for (other in listOf('d', 'k', 'i', 'E', 'u', 'c', 't', 'a', 'l', 'm')) {
            assertFalse(TurnFoldPolicy.isFoldableNote(step(other, 1)), other.toString())
        }
        assertFalse(TurnFoldPolicy.isFoldableNote(note.copy(errorMessage = ErrorMessagePayload("Failed"))))
        assertFalse(
            TurnFoldPolicy.isFoldableNote(
                note.copy(plannerResponse = PlannerResponsePayload("Ready for review.", referencedFiles = listOf("/demo/plan.md"))),
            ),
        )
    }

    // ---- which work folds

    @Test
    fun aFinishedTurnIsOneLineAndItsAnswer() {
        assertEquals("u{cce n c}a", folded("uccenca"))
        assertEquals("u{n r n ecc n xxcc n cc}a", folded("unrneccnxxccncca"))
        // Every finished turn, not only the last one.
        assertEquals("u{c n c}au{c n c}au{c n c}a", folded("ucncaucncaucnca"))
    }

    @Test
    fun theAnswerNeverFoldsWhateverItsLength() {
        // The last message is short and has work before and after it: it is still the answer.
        assertEquals("u{c n c}n", folded("ucncn"))
        assertEquals("u(c)n(c)", folded("ucnc"))
        assertEquals("u{c n c}n(cc)", folded("ucncncc"))
        assertEquals("u(c)n", folded("ucn"))
    }

    @Test
    fun aLongMessageStaysAndSplitsTheLine() {
        assertEquals("u{c n c}l{c n c}a", folded("ucnclcnca"))
        assertEquals("u(c)l(c)a", folded("uclca"))
        // A note at the end of a run has no work after it: it stays with the message it leads to.
        assertEquals("u(c)nl(c)a", folded("ucnlca"))
        assertEquals("u{c n c}nnl{n c}a", folded("ucncnnlnca"))
        assertEquals("unna", folded("unna"))
    }

    @Test
    fun approvalsQuestionsPicturesAndCardsStayAndEndTheRun() {
        for (kind in listOf('d', 'i', 't')) {
            assertEquals("u{c n c}$kind{c n c}a", folded("ucnc${kind}cnca"), kind.toString())
        }
        assertEquals("u{c n c}q{c n c}a", folded("ucncqcnca"))
    }

    @Test
    fun inTurnAutoRetriedErrorsFoldIntoWorkWithoutSplittingOrFailingTheTurn() {
        // Mid-turn transient error recovered by further work + answer folds cleanly into ONE Completed turn.
        val midRetry = TurnFoldPolicy.fold(items("ucncEcnca"), isTrailingTurnActive = false)
        assertEquals("u{c n cEc n c}a", shape(midRetry, "ucncEcnca"))
        val midGroup = midRetry[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals(CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED, midGroup.outcome)
        assertTrue(midGroup.formatFoldTitle().startsWith("Worked for "))
        assertEquals(1, midGroup.failedStepsCount)

        // Consecutive transient retries recovered inside an active turn stay one continuous Completed group.
        val liveRetries = TurnFoldPolicy.fold(items("ucEEc"), isTrailingTurnActive = true)
        assertEquals("u(cEEc)", shape(liveRetries, "ucEEc"))
        val liveGroup = liveRetries[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals(CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED, liveGroup.outcome)
        assertEquals(2, liveGroup.failedStepsCount)

        // Transient error right before final answer stays Completed ("Worked for"), not "Failed after".
        val recovered = TurnFoldPolicy.fold(items("ucncEa"), isTrailingTurnActive = false)
        assertEquals("u{c n cE}a", shape(recovered, "ucncEa"))
        val recoveredGroup = recovered[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals(CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED, recoveredGroup.outcome)
        assertTrue(recoveredGroup.formatFoldTitle().startsWith("Worked for "))
    }

    @Test
    fun aTurnThatEndsWithAQuestionKeepsIt() {
        // Answered or superseded: the turn is over, the question is its last message.
        assertEquals("u{c n c}k", folded("ucnck"))
        assertEquals("u{c n c}d", folded("ucncd"))
        assertEquals("u{c n c}ku", folded("ucncku"))
        // Paused on it: the trailing turn is active and nothing moves.
        assertEquals("u(c)n(c)k", folded("ucnck", active = true))
        assertEquals("u(c)n(c)w", folded("ucncw", active = true))
    }

    @Test
    fun aFailedOrStoppedTurnKeepsItsOutcome() {
        val failed = TurnFoldPolicy.fold(items("ucncncE"), isTrailingTurnActive = false)
        assertEquals("u{c n c}n(c)E", shape(failed, "ucncncE"))
        assertEquals(CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED, (failed[1] as CascadeDisplayItem.EvidenceGroup).outcome)
        assertEquals(CascadeDisplayItem.EvidenceGroupOutcome.FAILED, (failed[3] as CascadeDisplayItem.EvidenceGroup).outcome)

        val stopped = TurnFoldPolicy.fold(items("ucncnX"), isTrailingTurnActive = false)
        assertEquals("u{c n c}n(X)", shape(stopped, "ucncnX"))
        assertEquals(CascadeDisplayItem.EvidenceGroupOutcome.STOPPED, (stopped.last() as CascadeDisplayItem.EvidenceGroup).outcome)

        // Consecutive errors with no recovery at turn end keep the turn FAILED and leave errors visible.
        val doubleFailed = TurnFoldPolicy.fold(items("ucEE"), isTrailingTurnActive = false)
        assertEquals("u(c)EE", shape(doubleFailed, "ucEE"))
        assertEquals(CascadeDisplayItem.EvidenceGroupOutcome.FAILED, (doubleFailed[1] as CascadeDisplayItem.EvidenceGroup).outcome)

        // A historical failed turn followed by a new user turn still keeps its FAILED outcome and error visible.
        val failedThenNextTurn = TurnFoldPolicy.fold(items("ucncncEua"), isTrailingTurnActive = false)
        assertEquals("u{c n c}n(c)Eua", shape(failedThenNextTurn, "ucncncEua"))
        assertEquals(CascadeDisplayItem.EvidenceGroupOutcome.FAILED, (failedThenNextTurn[3] as CascadeDisplayItem.EvidenceGroup).outcome)
        assertTrue((failedThenNextTurn[3] as CascadeDisplayItem.EvidenceGroup).formatFoldTitle().startsWith("Failed after "))
    }

    @Test
    fun aPartlyLoadedTurnAtTheTopFoldsAndKeepsItsId() {
        val script = "ucncncca"
        val whole = TurnFoldPolicy.fold(items(script), isTrailingTurnActive = false)
        assertEquals("u{c n c n cc}a", shape(whole, script))
        val id = whole[1].id
        assertEquals("$cid-turn-6", id)
        // Only the end of the turn is loaded; older pages arrive in any size.
        for (from in 1..3) {
            val part = TurnFoldPolicy.fold(items(script.substring(from), from), isTrailingTurnActive = false)
            assertEquals(id, part.first().id, "from $from")
        }
        assertEquals("(cc)a", shape(TurnFoldPolicy.fold(items("cca", 5), false), "cca", 5))
        assertEquals("head", TurnFoldPolicy.turnKey(items("cca", 5), 1))
    }

    @Test
    fun theRunningTurnIsLeftAlone() {
        assertEquals("u{c n c}au(c)n(c)n", folded("ucncaucncn", active = true))
        assertEquals("u(c)n(o)", folded("ucno", active = true))
        // Queued messages are no boundary: the turn in front of them is still the running one.
        assertEquals("u(c)n(c)nq", folded("ucncnq", active = true))
        assertEquals("u{c n c}nq", folded("ucncnq"))
        // The next question makes the turn before it a finished one.
        assertEquals("u{c n c}nu", folded("ucncnu", active = true))
    }

    @Test
    fun whatWasFoldedStaysFoldedWhenABackgroundTaskWakesTheAgent() {
        val first = "ucncn"
        val settled = TurnFoldPolicy.fold(items(first), isTrailingTurnActive = false)
        assertEquals("u{c n c}n", shape(settled, first))
        val through = TurnFoldPolicy.trailingTurnLastStepIndex(settled)
        assertEquals(4, through)

        val woken = first + "cnco"
        val awake = TurnFoldPolicy.fold(items(woken), isTrailingTurnActive = true, foldedThroughStepIndex = through)
        assertEquals("u{c n c}n(c)n(co)", shape(awake, woken))
        assertEquals(settled, awake.take(settled.size))

        val done = first + "cncca"
        val again = TurnFoldPolicy.fold(items(done), isTrailingTurnActive = false, foldedThroughStepIndex = through)
        assertEquals("u{c n c n c n cc}a", shape(again, done))

        // A group that grew past the point was still open then: it is not part of what had folded.
        assertEquals("u{c n c}n(cco)", folded("ucncncco", active = true, through = 5))
        assertEquals("u(c)n(cco)", folded("ucncco", active = true, through = 3))
        assertEquals("u(c)n(c)n", folded("ucncn", active = true, through = 0))
    }

    @Test
    fun aHeldTurnWaits() {
        val script = "ucncaucnca"
        val all = items(script)
        val first = TurnFoldPolicy.turnKey(all, 2)
        val last = TurnFoldPolicy.trailingTurnKey(all)
        assertEquals("$cid-0", first)
        assertEquals("$cid-5", last)
        assertEquals("u(c)n(c)au{c n c}a", folded(script, held = setOf(first)))
        assertEquals("u{c n c}au(c)n(c)a", folded(script, held = setOf(last)))
        assertEquals("(c)n(c)a", folded("cnca", held = setOf(TurnFoldPolicy.HEAD_TURN_KEY)))
        assertEquals("u(c)n(c)n(o)", folded("ucncno", active = true, through = 4, held = setOf("$cid-0")))
    }

    @Test
    fun turnKeysFollowTheQuestionThroughItsConfirmation() {
        val sent = step('u', 3).copy(localDisplayId = "local-1", isOptimisticLocal = true)
        val confirmed = step('u', 4).copy(localDisplayId = "local-1")
        fun key(step: CascadeStep) = TurnFoldPolicy.trailingTurnKey(listOf(CascadeDisplayItem.Single(step)))
        assertEquals("local-1", key(sent))
        assertEquals(key(sent), key(confirmed))
        assertEquals("head", TurnFoldPolicy.trailingTurnKey(emptyList()))
        assertEquals("$cid-0", TurnFoldPolicy.trailingTurnKey(items("uaq")))
        assertNull(TurnFoldPolicy.trailingTurnLastStepIndex(items("uau")))
        assertEquals(1, TurnFoldPolicy.trailingTurnLastStepIndex(items("uaq")))
    }

    @Test
    fun nothingToFoldReturnsTheSameInstance() {
        for (script in listOf("", "u", "ua", "uca", "ucn", "uclca", "ucnlca", "nna", "ucnca")) {
            val raw = items(script)
            val active = script == "ucnca"
            assertSame(raw, TurnFoldPolicy.fold(raw, isTrailingTurnActive = active), script)
        }
        val raw = items("ucncauca")
        val folded = TurnFoldPolicy.fold(raw, isTrailingTurnActive = false)
        // Untouched items keep their instances, single groups included; folding again changes nothing.
        assertSame(raw.last(), folded.last())
        assertSame(raw[raw.lastIndex - 1], folded[folded.lastIndex - 1])
        assertSame(folded, TurnFoldPolicy.fold(folded, isTrailingTurnActive = false))
    }

    // ---- what the line says

    private fun timed(kind: Char, index: Int, startSec: Long, seconds: Long): CascadeStep =
        step(kind, index).copy(createdAtEpochMs = t0 + startSec * 1000, completedAtEpochMs = t0 + (startSec + seconds) * 1000)

    @Test
    fun theLineAddsUpTheWorkAndNeverCountsFailures() {
        val steps = buildList {
            add(step('u', 0))
            add(timed('c', 1, 10, 20))
            add(timed('c', 2, 30, 20))
            add(timed('x', 3, 50, 12))
            add(step('n', 4))
            add(timed('e', 5, 100, 48))
            for (i in 6..16) add(timed(if (i < 8) 'x' else 'c', i, 148L + (i - 6) * 30, if (i == 16) 0 else 30))
            add(step('a', 17))
        }
        val raw = CascadeDisplayItem.buildDisplayItems(steps)
        assertEquals("Worked for 52s · 3 commands", (raw[1] as CascadeDisplayItem.EvidenceGroup).formatFoldTitle())
        assertEquals("Worked for 5m · 1 edit, 11 commands", (raw[3] as CascadeDisplayItem.EvidenceGroup).formatFoldTitle())

        val items = TurnFoldPolicy.fold(raw, isTrailingTurnActive = false)
        assertEquals(3, items.size)
        val group = assertIs<CascadeDisplayItem.EvidenceGroup>(items[1])
        assertEquals("$cid-turn-16", group.id)
        assertEquals("Worked for 6m · 1 edit, 14 commands", group.formatFoldTitle())
        assertEquals("工作了 6 分钟 · 编辑 1 个文件，运行 14 条命令", group.formatFoldTitle(isChinese = true))
        assertEquals("Worked for 6m so far · 1 edit, 14 commands", group.formatFoldTitle(isUnfinished = true))
        assertEquals("已工作 6 分钟 · 编辑 1 个文件，运行 14 条命令", group.formatFoldTitle(isUnfinished = true, isChinese = true))
        assertEquals(
            "Worked for 36m so far · 1 edit, 14 commands",
            group.formatFoldTitle(overrideSeconds = 36 * 60, isUnfinished = true),
        )
        assertEquals(
            "Worked for 36m · 1 edit, 14 commands",
            group.copy(hasActiveWork = true).formatFoldTitle(overrideSeconds = 36 * 60, isUnfinished = false),
        )
        assertEquals("Failed after 6m · 1 edit, 14 commands", group.formatFoldTitle(CascadeDisplayItem.EvidenceGroupOutcome.FAILED))
        assertEquals("Failed after 6m · 1 edit, 14 commands", group.formatFoldTitle(CascadeDisplayItem.EvidenceGroupOutcome.FAILED, isUnfinished = true))
        assertEquals("运行失败 · 用时 6 分钟 · 编辑 1 个文件，运行 14 条命令", group.formatFoldTitle(CascadeDisplayItem.EvidenceGroupOutcome.FAILED, isChinese = true))
        assertEquals(" · 3 failed", group.formatFoldFailedSuffix())
        assertEquals(steps.filter { it.runCommand != null || it.codeAction != null }, group.steps)
        assertEquals(t0 + 10_000, group.startedAtEpochMs)
        assertEquals(t0 + 448_000, group.endedAtEpochMs)
        assertEquals(1, group.firstStepIndex)
        assertEquals(16, group.lastStepIndex)

        val rows = CascadeTimelineRow.flatten(items, setOf(group.id), initialExpandedStepLimit = 3)
        val work = rows.filterIsInstance<CascadeTimelineRow.EvidenceWorkRow>()
        assertEquals(listOf("Ran 3 commands", "Edited 1 file, ran 11 commands"), work.map { it.formatTitle() })
        assertEquals(listOf(" · 1 failed", " · 2 failed"), work.map { it.formatFailedSuffix() })
        assertEquals("编辑 1 个文件，运行 11 条命令", work[1].formatTitle(isChinese = true))
        assertEquals(" · 2 项失败", work[1].formatFailedSuffix(isChinese = true))
    }

    @Test
    fun aFileEditedInTwoStretchesIsOneEdit() {
        val edit = step('e', 1)
        val items = TurnFoldPolicy.fold(
            CascadeDisplayItem.buildDisplayItems(listOf(step('u', 0), edit, step('n', 2), edit.copy(stepIndex = 3), step('a', 4))),
            isTrailingTurnActive = false,
        )
        assertEquals(1, (items[1] as CascadeDisplayItem.EvidenceGroup).filesChangedCount)
    }

    @Test
    fun workRowTitlesNameTheTwoBiggestKinds() {
        fun row(edits: Int = 0, commands: Int = 0, reads: Int = 0, searches: Int = 0, subagents: Int = 0, failed: Int = 0, other: Int = 0) =
            CascadeTimelineRow.EvidenceWorkRow("g", "work-1", edits, commands, reads, searches, subagents, failed, expanded = false, otherTools = other)
        for ((row, en, zh) in listOf(
            Triple(row(edits = 1, commands = 2), "Edited 1 file, ran 2 commands", "编辑 1 个文件，运行 2 条命令"),
            Triple(row(commands = 3), "Ran 3 commands", "运行 3 条命令"),
            Triple(row(reads = 4), "Read 4 files", "读取 4 个文件"),
            Triple(row(searches = 2), "Searched 2 times", "搜索 2 次"),
            Triple(row(subagents = 2), "Ran 2 subagents", "运行 2 个子 Agent"),
            Triple(row(edits = 2, commands = 1, reads = 9), "Edited 2 files, ran 1 command", "编辑 2 个文件，运行 1 条命令"),
            Triple(row(commands = 1, reads = 2, searches = 5), "Ran 1 command, searched 5 times", "运行 1 条命令，搜索 5 次"),
            Triple(row(reads = 1, searches = 1), "Read 1 file, searched 1 time", "读取 1 个文件，搜索 1 次"),
            Triple(row(other = 3), "Used 3 tools", "使用 3 个工具"),
        )) {
            assertEquals(en, row.formatTitle())
            assertEquals(zh, row.formatTitle(isChinese = true))
            assertNull(row.formatFailedSuffix())
        }
    }

    @Test
    fun thePlanOpensWithTheLine() {
        val script = "upcnpcnca"
        val group = TurnFoldPolicy.fold(items(script), isTrailingTurnActive = false)[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals("Plan 4", group.stepPlan?.steps?.single()?.title)
        assertEquals(CascadeDisplayItem.activeTurnStepPlan(items(script)), group.stepPlan)
        // A plan before the first note and no other work: one line, and it opens.
        val planOnly = TurnFoldPolicy.fold(items("upnpna"), isTrailingTurnActive = false)
        val line = planOnly[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals("$cid-turn-2", line.id)
        assertEquals(emptyList(), line.steps)
        assertTrue(line.hasExpandableRows)
        val rows = CascadeTimelineRow.flatten(planOnly, setOf(line.id))
        assertEquals(listOf("$cid-0-14", line.id, "$cid-turn-2-note-$cid-2", "$cid-4-15", "$cid-5-15"), rows.map { it.id })
    }

    // ---- the open line

    @Test
    fun theOpenLineShowsNotesAndWorkInOrder() {
        val script = "unrneccnxxccncca"
        val items = TurnFoldPolicy.fold(items(script), isTrailingTurnActive = false)
        val id = items[1].id
        assertEquals(3, CascadeTimelineRow.flatten(items, emptySet()).size)

        val rows = CascadeTimelineRow.flatten(items, setOf(id), initialExpandedStepLimit = 3)
        assertEquals(
            listOf(
                "$cid-0-14", id,
                "$id-note-$cid-1", "$id-step-$cid-2",
                "$id-note-$cid-3", "work-$cid-4",
                "$id-note-$cid-7", "work-$cid-8",
                "$id-note-$cid-12", "work-$cid-13",
                "$cid-15-15",
            ),
            rows.map { it.id },
        )
        assertEquals(EvidenceRowPosition.FIRST, (rows[2] as CascadeTimelineRow.EvidenceNoteRow).position)
        assertEquals(EvidenceRowPosition.MIDDLE, (rows[7] as CascadeTimelineRow.EvidenceWorkRow).position)
        assertEquals(EvidenceRowPosition.LAST, (rows[9] as CascadeTimelineRow.EvidenceWorkRow).position)
        assertEquals(2, (rows[7] as CascadeTimelineRow.EvidenceWorkRow).failed)
        assertEquals(rows.size, rows.map { it.id }.toSet().size)
    }

    @Test
    fun aStretchOfWorkOpensAndPagesOnItsOwn() {
        val script = "uc" + "n" + "c".repeat(40) + "a"
        val items = TurnFoldPolicy.fold(items(script), isTrailingTurnActive = false)
        val id = items[1].id
        val key = "work-$cid-3"
        fun rows(extra: Int, open: Boolean = true) = CascadeTimelineRow.flatten(
            items,
            if (open) setOf(id, key) else setOf(id),
            additionalEvidenceStepsByGroup = mapOf(key to extra),
            initialExpandedStepLimit = 3,
        )
        val closed = rows(0, open = false)
        assertEquals(6, closed.size)
        assertFalse((closed[4] as CascadeTimelineRow.EvidenceWorkRow).expanded)

        val open = rows(0)
        assertTrue((open[4] as CascadeTimelineRow.EvidenceWorkRow).expanded)
        val more = assertIs<CascadeTimelineRow.EvidenceShowMoreRow>(open[5])
        assertEquals(key, more.groupId)
        assertEquals(37, more.remainingCount)
        assertEquals(listOf(40, 41, 42), open.subList(6, 9).map { (it as CascadeTimelineRow.EvidenceStepRow).step.stepIndex })
        assertEquals(EvidenceRowPosition.LAST, (open[8] as CascadeTimelineRow.EvidenceStepRow).position)

        assertEquals(7, (rows(30)[5] as CascadeTimelineRow.EvidenceShowMoreRow).remainingCount)
        assertEquals(6 + 40, rows(60).size)
    }

    @Test
    fun aPlainGroupFlattensAsBefore() {
        val raw = items("urrca")
        val id = raw[1].id
        val rows = CascadeTimelineRow.flatten(TurnFoldPolicy.fold(raw, isTrailingTurnActive = false), setOf(id))
        assertEquals(CascadeTimelineRow.flatten(raw, setOf(id)), rows)
        assertTrue(rows.any { it is CascadeTimelineRow.ToolGroup })
        assertTrue(rows.none { it is CascadeTimelineRow.EvidenceWorkRow || it is CascadeTimelineRow.EvidenceNoteRow })
    }

    @Test
    fun aStepInsideTheLineIsFound() {
        val script = "ucnccna"
        val items = TurnFoldPolicy.fold(items(script), isTrailingTurnActive = false)
        assertEquals("u{c n cc}na", shape(items, script))
        val id = items[1].id
        val key = "work-$cid-3"
        fun row(index: Int, vararg open: String) = CascadeTimelineRow.rowIdForStepIndex(items, index, open.toSet())
        assertEquals(id, row(2))
        assertEquals(id, row(4))
        assertEquals("$id-note-$cid-2", row(2, id))
        assertEquals("$id-step-$cid-1", row(1, id))
        assertEquals(key, row(4, id))
        assertEquals("$id-step-$cid-4", row(4, id, key))
        assertEquals("$cid-6-15", row(6))
        assertNull(row(99))
        // Each answer is a row that flatten really draws.
        for (open in listOf(emptySet(), setOf(id), setOf(id, key))) {
            val drawn = CascadeTimelineRow.flatten(items, open).map { it.id }.toSet()
            for (index in script.indices) assertTrue(CascadeTimelineRow.rowIdForStepIndex(items, index, open) in drawn, "$index $open")
        }
    }

    // ---- everything else that reads display items

    @Test
    fun anyConversationKeepsItsStepsOrderFootersAndIds() {
        val letters = "uuccxernnnnalqdkEitpsm"
        var seed = 20261222L
        fun next(bound: Int): Int {
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            return ((seed shr 8) % bound).toInt()
        }
        repeat(400) {
            val script = buildString { repeat(4 + next(36)) { append(letters[next(letters.length)]) } }
            val raw = items(script)
            for (active in listOf(false, true)) {
                val folded = TurnFoldPolicy.fold(raw, active)
                assertEquals(allSteps(raw), allSteps(folded), script)
                // A turn cut off in the middle of its last message has no completed answer to put the footer under.
                val everyAnswerIsComplete = script.split('u').none { turn -> turn.lastOrNull { it in "naldmk" } in listOf('m', 'k') }
                if (everyAnswerIsComplete) {
                    assertEquals(
                        CascadeDisplayItem.assistantFooterEligibleStepIds(raw, active),
                        CascadeDisplayItem.assistantFooterEligibleStepIds(folded, active),
                        script,
                    )
                }
                assertEquals(CascadeDisplayItem.activeTurnStepPlan(raw), CascadeDisplayItem.activeTurnStepPlan(folded), script)
                assertEquals(CascadeDisplayItem.activeTurnLatestFocus(raw), CascadeDisplayItem.activeTurnLatestFocus(folded), script)
                assertSame(folded, TurnFoldPolicy.fold(folded, active), script)
                val open = folded.map { it.id }.toSet()
                assertEquals(folded.size, open.size, script)
                val ids = CascadeTimelineRow.flatten(folded, open).map { it.id }
                assertEquals(ids.size, ids.toSet().size, script)
            }
            // What had folded when the turn settled is still folded when the agent goes on.
            val cut = 1 + next(script.length)
            val before = TurnFoldPolicy.fold(items(script.substring(0, cut)), isTrailingTurnActive = false)
            val through = TurnFoldPolicy.trailingTurnLastStepIndex(before)
            if (through != null && 'u' !in script.substring(cut)) {
                val awake = TurnFoldPolicy.fold(raw, isTrailingTurnActive = true, foldedThroughStepIndex = through)
                val awakeIds = awake.map { it.id }
                for (item in before) if (item.id.contains("-turn-")) assertTrue(item.id in awakeIds, "$script | $cut")
                // Folding what is folded in part gives the same as folding from the start.
                assertEquals(TurnFoldPolicy.fold(raw, isTrailingTurnActive = false), TurnFoldPolicy.fold(awake, isTrailingTurnActive = false), script)
            }
        }
    }

    private fun allSteps(items: List<CascadeDisplayItem>): List<Int> = items.flatMap { item ->
        when (item) {
            is CascadeDisplayItem.Single -> listOf(item.step.stepIndex)
            is CascadeDisplayItem.EvidenceGroup -> if (item.segments.isEmpty()) {
                item.steps.map { it.stepIndex }
            } else {
                item.segments.flatMap { segment ->
                    when (segment) {
                        is EvidenceSegment.Note -> listOf(segment.step.stepIndex)
                        is EvidenceSegment.Work -> segment.steps.map { it.stepIndex }
                    }
                }.also { all ->
                    val work = item.segments.filterIsInstance<EvidenceSegment.Work>().flatMap { it.steps }
                    assertEquals(item.steps, work)
                    assertNotEquals(all.size, work.size)
                }
            }
        }
    }

    @Test
    fun theClockOfAWokenTurnCountsFromItsLastWork() {
        val woken = TurnFoldPolicy.fold(items("ucnca"), isTrailingTurnActive = true, foldedThroughStepIndex = 4)
        assertEquals(CascadeDisplayItem.activeTurnStartedAtEpochMs(items("ucnca")), CascadeDisplayItem.activeTurnStartedAtEpochMs(woken))
    }
}
