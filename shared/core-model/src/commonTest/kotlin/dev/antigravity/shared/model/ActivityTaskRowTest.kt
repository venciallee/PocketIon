package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActivityTaskRowTest {
    private val now = 1_773_135_000_000L
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    private fun task(
        status: CortexStepStatus,
        title: String = "Run the race tests",
        kind: ActivityTaskKind = ActivityTaskKind.SHELL,
        command: String? = "go test ./... -race -count=20",
        exitCode: Int? = null,
    ) = ConversationActivityTask(
        id = "cmd-1",
        kind = kind,
        title = title,
        status = status,
        commandText = command,
        exitCode = exitCode,
        startedAtEpochMs = now - 161_000L,
        finishedAtEpochMs = now - 4 * 60_000L,
    )

    private fun ConversationActivityTask.line(offline: Boolean = false, language: AppLanguage = en) = rowLine(offline, language)
    private fun ConversationActivityTask.time(offline: Boolean = false, language: AppLanguage = en) = timeText(offline, now, 0, language)

    @Test
    fun aRunningTaskShowsItsCommandAndCounts() {
        val task = task(CortexStepStatus.IN_PROGRESS)
        assertEquals(ActivityTaskMark.RUNNING, task.mark(isOffline = false))
        assertEquals(SheetRowLine("go test ./... -race -count=20", SheetRowLine.Tone.COMMAND), task.line())
        assertEquals("2:41", task.time())
        assertEquals("2:41", task.time(language = zh))
    }

    @Test
    fun offlineWhatWasRunningOrWaitingIsNotLiveAndHasNoTime() {
        for (status in listOf(CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING, CortexStepStatus.WAITING)) {
            val task = task(status)
            assertEquals(ActivityTaskMark.NOT_LIVE, task.mark(isOffline = true))
            assertEquals(SheetRowLine("Not live"), task.line(offline = true))
            assertEquals(SheetRowLine("未实时同步"), task.line(offline = true, language = zh))
            assertNull(task.time(offline = true))
        }
    }

    @Test
    fun offlineAFinishedTaskStaysAsItWas() {
        val task = task(CortexStepStatus.DONE, exitCode = 0)
        assertEquals(ActivityTaskMark.DONE, task.mark(isOffline = true))
        assertEquals(task.line(), task.line(offline = true))
        assertEquals("4m", task.time(offline = true))
        assertEquals("4 分钟前", task.time(offline = true, language = zh))
    }

    @Test
    fun anExitCodeSaysFailedAlsoWhenTheStepItselfIsDone() {
        for (status in listOf(CortexStepStatus.DONE, CortexStepStatus.ERROR)) {
            val task = task(status, exitCode = 1)
            assertTrue(task.hasFailed)
            assertEquals(ActivityTaskMark.FAILED, task.mark(isOffline = false))
            assertEquals(SheetRowLine("Failed · exit 1", SheetRowLine.Tone.FAILED), task.line())
            assertEquals(SheetRowLine("失败 · 退出码 1", SheetRowLine.Tone.FAILED), task.line(language = zh))
        }
        assertEquals("Failed", task(CortexStepStatus.ERROR).line()?.text)
        assertEquals("Failed", task(CortexStepStatus.ERROR, exitCode = 0).line()?.text)
    }

    @Test
    fun aStoppedTaskHasNotFailed() {
        val task = task(CortexStepStatus.CANCELLED, exitCode = 130)
        assertFalse(task.hasFailed)
        assertEquals(ActivityTaskMark.DONE, task.mark(isOffline = false))
        assertEquals(SheetRowLine("Stopped"), task.line())
        assertEquals("已停止", task.line(language = zh)?.text)
    }

    @Test
    fun aWaitingTaskSaysSoInAmberThenWhatItAsks() {
        val task = task(CortexStepStatus.WAITING).copy(waitingApprovalTitle = "Allow running lintDebug?")
        assertEquals(
            listOf(
                SheetRowLine.Part("Needs approval", SheetRowLine.Tone.NEEDS_YOU),
                SheetRowLine.Part("Allow running lintDebug?"),
            ),
            task.line()?.parts,
        )
        assertEquals("需要确认 · Allow running lintDebug?", task.line(language = zh)?.text)
        assertNull(task.time())
        assertEquals("Needs approval", task(CortexStepStatus.WAITING).line()?.text)
    }

    @Test
    fun theSameThingIsNotSaidTwice() {
        assertNull(task(CortexStepStatus.DONE, title = "git status", command = "git status").line())
        val long = "echo " + "a".repeat(200)
        val cut = ConversationActivitySnapshot.formatCommandTitle(null, long)
        assertNull(task(CortexStepStatus.DONE, title = cut, command = long).line())
        assertNull(task(CortexStepStatus.DONE, command = null).line())
    }

    @Test
    fun onlyTheFirstRealLineOfAScriptIsShown() {
        val task = task(CortexStepStatus.DONE, command = "\n# build it\n  ./gradlew assembleDebug\n./gradlew test")
        assertEquals("./gradlew assembleDebug", task.line()?.text)
    }

    @Test
    fun aSubagentAndAWorkflowSayWhatPeopleCanRead() {
        val subagent = task(
            CortexStepStatus.IN_PROGRESS,
            kind = ActivityTaskKind.SUBAGENT,
            command = "invoke_subagent(type=\"self\", role=\"Verifier\")",
        ).copy(modelLabel = "Gemini 4 Flash")
        assertEquals(SheetRowLine("Gemini 4 Flash"), subagent.line())
        assertEquals(SheetRowLine("Checks the build"), subagent.copy(outputText = "Checks the build\nand more").line())

        val workflow = task(CortexStepStatus.IN_PROGRESS, kind = ActivityTaskKind.WORKFLOW, command = "print(1)").copy(durationLabel = "3/5")
        assertEquals(SheetRowLine("3/5 agents"), workflow.line())
        assertEquals("3/5 个 Agent", workflow.line(language = zh)?.text)
        assertNull(workflow.copy(startedAtEpochMs = 0L).time())
    }

    @Test
    fun aTimeNobodyKnowsIsNotShown() {
        val running = task(CortexStepStatus.IN_PROGRESS)
        assertNull(running.copy(startedAtEpochMs = 0L).time())
        assertEquals("2m 41s", running.copy(startedAtEpochMs = 0L, durationLabel = "2m 41s").time())
        assertNull(running.copy(startedAtEpochMs = 0L, durationLabel = "running").time())
        assertNull(running.copy(startedAtEpochMs = now + 3_600_000L).time())
        assertEquals("0:00", running.copy(startedAtEpochMs = now + 5_000L).time())
        assertNull(task(CortexStepStatus.DONE).copy(finishedAtEpochMs = 0L).time())
    }

    @Test
    fun readAloudItHasTheKindAndTheStateInWords() {
        val running = task(CortexStepStatus.IN_PROGRESS).copy(startedAtEpochMs = now - 161_000L)
        assertEquals("Run the race tests, Shell, Running, go test ./... -race -count=20, 2 minutes", running.rowVoice(false, now, 0, en))
        assertEquals("Run the race tests, Shell, Not live", running.rowVoice(true, now, 0, en))
        val failed = task(CortexStepStatus.DONE, exitCode = 1)
        assertEquals("Run the race tests, Shell, Failed · exit 1, 4 minutes ago", failed.rowVoice(false, now, 0, en))
        assertEquals("Run the race tests，Shell，失败 · 退出码 1，4 分钟前", failed.rowVoice(false, now, 0, zh))
        assertEquals("Run the race tests, Shell, Stopped, 4 minutes ago", task(CortexStepStatus.CANCELLED).rowVoice(false, now, 0, en))
        assertEquals("Run the race tests, Shell, Done, go test ./... -race -count=20, 4 minutes ago", task(CortexStepStatus.DONE).rowVoice(false, now, 0, en))
        assertEquals("Run the race tests，Shell，已完成，go test ./... -race -count=20，4 分钟前", task(CortexStepStatus.DONE).rowVoice(false, now, 0, zh))
    }

    @Test
    fun sectionTitles() {
        assertEquals(listOf("Needs you · 1", "Running · 1", "Finished · 5"), ActivityTaskSection.entries.zip(listOf(1, 1, 5)) { s, n -> s.title(n, en) })
        assertEquals(listOf("需要确认 · 1", "运行中 · 1", "已完成 · 5"), ActivityTaskSection.entries.zip(listOf(1, 1, 5)) { s, n -> s.title(n, zh) })
    }

    @Test
    fun theListKnowsWhenAStepBeganAndEnded() {
        fun step(index: Int, completedAt: Long, durationMs: Int?) = CascadeStep(
            cascadeId = "cas-1",
            stepIndex = index,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.DONE,
            runCommand = RunCommandPayload(commandId = "c$index", commandLine = "make $index", cwd = "/tmp", exitCode = 0, durationMs = durationMs),
            createdAtEpochMs = now - 60_000L,
            completedAtEpochMs = completedAt,
        )
        val tasks = ConversationActivitySnapshot.build(
            steps = listOf(step(1, now - 1_000L, 4_000), step(2, 0L, 4_000), step(3, 0L, null)),
        ).tasks.associateBy { it.id }
        assertEquals(now - 60_000L, tasks.getValue("cmd-c1").startedAtEpochMs)
        assertEquals(now - 1_000L, tasks.getValue("cmd-c1").finishedAtEpochMs)
        assertEquals(now - 56_000L, tasks.getValue("cmd-c2").finishedAtEpochMs)
        assertEquals(0L, tasks.getValue("cmd-c3").finishedAtEpochMs)
    }
}
