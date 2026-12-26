package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConversationActivityModelsTest {
    @Test
    fun tasksOnlySessionHidesTabSwitcherAndOrdersWaitingRunningFinished() {
        val steps = listOf(
            CascadeStep(
                cascadeId = "cas-1",
                stepIndex = 1,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.DONE,
                runCommand = RunCommandPayload(
                    commandId = "cmd-done",
                    commandLine = "curl -sL https://example.com | python3 parse.py",
                    cwd = "/tmp/demo",
                    exitCode = 0,
                    outputPreview = "ok",
                    durationMs = 4_200,
                ),
                fallbackSummary = "Fetch product metadata",
            ),
            CascadeStep(
                cascadeId = "cas-1",
                stepIndex = 2,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.IN_PROGRESS,
                runCommand = RunCommandPayload(
                    commandId = "cmd-running",
                    commandLine = "./gradlew :shared:core-model:jvmTest",
                    cwd = "/Users/dev/project",
                    durationMs = 18_000,
                ),
            ),
            CascadeStep(
                cascadeId = "cas-1",
                stepIndex = 3,
                type = CortexStepType.SUBAGENT_INVOCATION,
                status = CortexStepStatus.WAITING,
                subagent = SubagentPayload(
                    subagentId = "sub-wait",
                    role = "Build Verifier",
                    typeName = "self",
                    modelLabel = "Gemini 4 Flash",
                    status = CortexStepStatus.WAITING,
                    waitingApprovalTitle = "Allow running lintDebug?",
                ),
            ),
        )

        val snapshot = ConversationActivitySnapshot.build(steps = steps)
        assertTrue(snapshot.hasAnyActivity)
        assertTrue(snapshot.hasTasks)
        assertFalse(snapshot.hasSwarm)
        assertFalse(snapshot.showsTabSwitcher)
        assertEquals(ConversationActivityTab.TASKS, snapshot.defaultTab)
        assertEquals(3, snapshot.badgeCount)
        assertEquals(2, snapshot.activeCount)
        assertEquals(1, snapshot.waitingCount)
        assertEquals(listOf("sub-sub-wait", "cmd-cmd-running", "cmd-cmd-done"), snapshot.tasks.map { it.id })
        assertEquals("Fetch product metadata", snapshot.tasks.last().title)
        assertEquals("4s", snapshot.tasks.last().durationText(AppLanguage.ENGLISH))
        assertEquals("4 秒", snapshot.tasks.last().durationText(AppLanguage.ZH_HANS))
        assertEquals("Shell · Running", snapshot.tasks[1].subtitleLine(AppLanguage.ENGLISH))
        assertEquals("Shell · 运行中", snapshot.tasks[1].subtitleLine(AppLanguage.ZH_HANS))
        assertFalse(snapshot.tasks.first().canStop)
    }

    @Test
    fun aRunningCommandCountsFromItsStartWhenThatIsKnown() {
        val startMs = 1_773_135_000_000L
        fun startOf(createdAtMs: Long, asked: RequestedInteraction? = null): Long = ConversationActivitySnapshot.build(
            steps = listOf(
                CascadeStep(
                    cascadeId = "cas-1", stepIndex = 1, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.IN_PROGRESS,
                    createdAtEpochMs = createdAtMs, requestedInteraction = asked,
                    runCommand = RunCommandPayload(commandId = "c1", commandLine = "swift test", cwd = ".", durationMs = 18_000),
                ),
            ),
        ).tasks.single().startedAtEpochMs
        assertEquals(startMs, startOf(startMs))
        assertEquals(0L, startOf(0L))
        // The step is older than the answer to its ask, so it can't say when the command began.
        assertEquals(0L, startOf(startMs, RequestedInteraction(kind = RequestedInteraction.MemberKind.RUN_COMMAND)))
    }

    @Test
    fun swarmAndTasksCoexistenceShowsTabSwitcherAndPrioritizesWaitingSwarm() {
        val board = SwarmBoardPayload(
            swarmId = "swarm-1",
            title = "Release Audit",
            members = listOf(
                SwarmMemberItem(name = "ios-dev", role = "iOS UI", status = CortexStepStatus.IN_PROGRESS, currentTask = "Update sheet"),
                SwarmMemberItem(name = "android-dev", role = "Android UI", status = CortexStepStatus.WAITING, currentTask = "Verify lint"),
                SwarmMemberItem(name = "qa-bot", role = "QA", status = CortexStepStatus.DONE),
            ),
            posts = listOf(
                SwarmBoardPost(id = "p1", author = "coordinator", body = "@ios-dev @android-dev align on 28dp circles"),
            ),
        )
        val steps = listOf(
            CascadeStep(
                cascadeId = "cas-2",
                stepIndex = 1,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.DONE,
                runCommand = RunCommandPayload(commandId = "c1", commandLine = "swift test", cwd = ".", exitCode = 0, durationMs = 65_000),
            ),
            CascadeStep(
                cascadeId = "cas-2",
                stepIndex = 2,
                type = CortexStepType.SWARM_BOARD,
                status = CortexStepStatus.IN_PROGRESS,
                swarmBoard = board,
            ),
        )

        val snapshot = ConversationActivitySnapshot.build(steps = steps)
        assertTrue(snapshot.hasTasks)
        assertTrue(snapshot.hasSwarm)
        assertTrue(snapshot.showsTabSwitcher)
        assertEquals(ConversationActivityTab.SWARM, snapshot.defaultTab)
        assertEquals(1, snapshot.waitingSwarmMemberCount)
        assertEquals("1m", snapshot.tasks.single().durationText(AppLanguage.ENGLISH))
        assertEquals(listOf("ios-dev", "android-dev"), ConversationActivitySnapshot.extractMentions(board.posts.single().body))
    }

    @Test
    fun deduplicatesOverviewTasksAndRespectsStopCapabilities() {
        val steps = listOf(
            CascadeStep(
                cascadeId = "cas-3",
                stepIndex = 1,
                type = CortexStepType.SUBAGENT_INVOCATION,
                status = CortexStepStatus.IN_PROGRESS,
                subagent = SubagentPayload(subagentId = "sub-1", role = "Researcher", typeName = "research", status = CortexStepStatus.IN_PROGRESS),
            ),
        )
        val overview = ConversationOverviewSnapshot(
            activeSubagents = listOf(
                SubagentPayload(subagentId = "sub-1", role = "Researcher", typeName = "research", status = CortexStepStatus.IN_PROGRESS),
            ),
            backgroundTasks = listOf(
                BackgroundTaskItem(id = "bg-1", title = "Watch CI", commandOrKind = "gh run watch", status = CortexStepStatus.IN_PROGRESS, elapsedLabel = "30s"),
            ),
        )

        val gated = ConversationActivitySnapshot.build(
            steps = steps,
            overview = overview,
            supportsStopSubagent = true,
            supportsCancelBackgroundTask = false,
        )
        assertEquals(2, gated.tasks.size)
        val subTask = gated.tasks.first { it.id == "sub-sub-1" }
        val bgTask = gated.tasks.first { it.id == "bg-bg-1" }
        assertTrue(subTask.canStop)
        assertFalse(bgTask.canStop)
    }
}
