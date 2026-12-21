package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StepDisplayPathFormatterTest {

    @Test
    fun cleanDisplayPathMakesWorkspaceFilesRelative() {
        val workspace = "file:///Users/dev/code/sample-svc"
        val result = StepDisplayPathFormatter.cleanDisplayPath(
            raw = "file:///Users/dev/code/sample-svc/internal/middleware/ratelimit.go",
            workspacePath = workspace,
        )
        assertEquals("internal/middleware/ratelimit.go", result)
        assertFalse(result.contains("file://"))
        assertFalse(result.contains("/Users/dev"))
    }

    @Test
    fun cleanDisplayPathCollapsesHomeOutsideWorkspace() {
        val workspace = "/Users/dev/code/sample-svc"
        val result = StepDisplayPathFormatter.cleanDisplayPath(
            raw = "file:///Users/dev/.instruments-mcp/traces/profile-1797.trace",
            workspacePath = workspace,
        )
        assertEquals("~/.instruments-mcp/traces/profile-1797.trace", result)
        assertFalse(result.contains("file://"))
        assertFalse(result.contains("/Users/dev"))
    }

    @Test
    fun cleanDisplayPathHandlesLinuxHomeAndPercentEncoding() {
        val result = StepDisplayPathFormatter.cleanDisplayPath(
            raw = "file:///home/alex/My%20Projects/notes.md",
            workspacePath = null,
        )
        assertEquals("~/My Projects/notes.md", result)
    }

    @Test
    fun parsesAndFormatsAgentBrainStepFiles() {
        val uri = "file:///Users/dev/.gemini/antigravity/brain/3c61a2a6-9d89-4e11-a001-000000000001/.system_generated/steps/52/output.txt"
        val parsed = StepDisplayPathFormatter.parseAgentStepFile(uri)
        assertEquals(AgentStepFileReference(fileName = "output.txt", stepNumber = 52), parsed)

        assertEquals(
            "Read an earlier command’s output",
            StepDisplayPathFormatter.formatAgentStepFileLabel(uri, isChinese = false),
        )
        assertEquals(
            "读取之前命令的输出",
            StepDisplayPathFormatter.formatAgentStepFileLabel(uri, isChinese = true),
        )

        val parts = StepDisplayPathFormatter.formatReadStepParts(
            uri = uri,
            fallbackFileName = "output.txt",
            workspacePath = "/Users/dev/code/sample-svc",
            isChinese = false,
        )
        assertEquals("Read", parts.verb)
        assertEquals("an earlier command’s output", parts.objectText)
        assertEquals(null, parts.metaSuffix)
        assertTrue(parts.isAgentStepFile)
    }

    @Test
    fun parseAgentStepFileHandlesShortPathsNearBrainDirectory() {
        val nonStepBrainPaths = listOf(
            "file:///Users/dev/.gemini/antigravity/brain",
            "file:///Users/dev/.gemini/antigravity/brain/abc-123",
            "file:///Users/dev/.gemini/antigravity/brain/abc-123/implementation_plan.md",
            "file:///Users/dev/.gemini/antigravity/brain/abc-123/steps/52",
            "file:///Users/dev/code/sample-svc/brain/index.kt",
        )
        for (path in nonStepBrainPaths) {
            assertEquals(null, StepDisplayPathFormatter.parseAgentStepFile(path))
            assertEquals(null, StepDisplayPathFormatter.formatAgentStepFileLabel(path))
        }

        val planUri = "file:///Users/dev/.gemini/antigravity/brain/abc-123/implementation_plan.md"
        assertEquals(
            "~/.gemini/antigravity/brain/abc-123/implementation_plan.md",
            StepDisplayPathFormatter.sanitizeDisplayText(planUri, workspacePath = "/Users/dev/code/sample-svc"),
        )

        val planReadStep = CascadeStep(
            cascadeId = "cas-brain-plan",
            stepIndex = 1,
            type = CortexStepType.VIEW_FILE,
            status = CortexStepStatus.IN_PROGRESS,
            viewFile = ViewFilePayload(fileUri = planUri),
        )
        assertEquals(
            "Read ~/.gemini/antigravity/brain/abc-123/implementation_plan.md",
            planReadStep.stepSentence(workspacePath = "/Users/dev/code/sample-svc").text,
        )

        assertEquals(
            AgentStepFileReference(fileName = "output.txt", stepNumber = 52),
            StepDisplayPathFormatter.parseAgentStepFile("brain/abc-123/steps/52/output.txt"),
        )
    }

    @Test
    fun sanitizeDisplayTextRemovesRawFileUrlsAndHomePaths() {
        val workspace = "/Users/dev/code/sample-svc"
        assertEquals(
            "ls -la ~/.instruments-mcp/traces/profile-1797.trace",
            StepDisplayPathFormatter.sanitizeDisplayText(
                text = "ls -la /Users/dev/.instruments-mcp/traces/profile-1797.trace",
                workspacePath = workspace,
            ),
        )
        assertEquals(
            "Read an earlier command’s output",
            StepDisplayPathFormatter.sanitizeDisplayText(
                text = "file:///Users/dev/.gemini/antigravity/brain/abc-123/steps/52/output.txt",
                workspacePath = workspace,
            ),
        )
        assertEquals(
            "Opened src/main.kt for inspection",
            StepDisplayPathFormatter.sanitizeDisplayText(
                text = "Opened file:///Users/dev/code/sample-svc/src/main.kt for inspection",
                workspacePath = workspace,
            ),
        )
    }

    @Test
    fun stepSentenceCoversDesktopVerbsAndMonoFallback() {
        val workspace = "/Users/dev/code/sample-svc"

        val cmdWithSummary = CascadeStep(
            cascadeId = "cas-1",
            stepIndex = 1,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.DONE,
            runCommand = RunCommandPayload(
                commandId = "cmd-1",
                commandLine = "go test -race ./...",
                cwd = workspace,
                summary = "the race tests for middleware",
            ),
        )
        val cmdSentence = cmdWithSummary.stepSentence(workspacePath = workspace, isChinese = false)
        assertEquals("Ran the race tests for middleware", cmdSentence.text)
        assertEquals(null, cmdSentence.monoCommandFallback)
        assertEquals(
            "运行 the race tests for middleware",
            cmdWithSummary.stepSentence(workspacePath = workspace, isChinese = true).text,
        )

        val cmdNoSummary = CascadeStep(
            cascadeId = "cas-1",
            stepIndex = 2,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.DONE,
            runCommand = RunCommandPayload(
                commandId = "cmd-2",
                commandLine = "ls -la /Users/dev/.traces/out.log",
                cwd = workspace,
            ),
        )
        val fallbackSentence = cmdNoSummary.stepSentence(workspacePath = workspace, isChinese = false)
        assertEquals("Ran ls -la ~/.traces/out.log", fallbackSentence.text)
        assertEquals("ls -la ~/.traces/out.log", fallbackSentence.monoCommandFallback)

        val editStep = CascadeStep(
            cascadeId = "cas-1",
            stepIndex = 3,
            type = CortexStepType.CODE_ACTION,
            status = CortexStepStatus.DONE,
            codeAction = CodeActionPayload(
                targetFileUri = "file:///Users/dev/code/sample-svc/internal/router.go",
                description = "Update router",
                additions = 12,
                deletions = 2,
            ),
        )
        assertEquals("Edited internal/router.go", editStep.stepSentence(workspacePath = workspace).text)
        assertEquals("编辑 internal/router.go", editStep.stepSentence(workspacePath = workspace, isChinese = true).text)

        val brainReadStep = CascadeStep(
            cascadeId = "cas-1",
            stepIndex = 4,
            type = CortexStepType.VIEW_FILE,
            status = CortexStepStatus.DONE,
            viewFile = ViewFilePayload(
                fileUri = "file:///Users/dev/.gemini/antigravity/brain/abc-123/.system_generated/steps/52/output.txt",
            ),
        )
        assertEquals("Read an earlier command’s output", brainReadStep.stepSentence(workspacePath = workspace).text)
        assertEquals("读取之前命令的输出", brainReadStep.stepSentence(workspacePath = workspace, isChinese = true).text)

        val listDirStep = CascadeStep(
            cascadeId = "cas-1",
            stepIndex = 5,
            type = CortexStepType.LIST_DIRECTORY,
            status = CortexStepStatus.DONE,
            viewFile = ViewFilePayload(fileUri = "file:///Users/dev/code/sample-svc/internal"),
        )
        assertEquals("Explored internal", listDirStep.stepSentence(workspacePath = workspace).text)
        assertEquals("浏览 internal", listDirStep.stepSentence(workspacePath = workspace, isChinese = true).text)

        val searchStep = CascadeStep(
            cascadeId = "cas-1",
            stepIndex = 6,
            type = CortexStepType.SEARCH,
            status = CortexStepStatus.DONE,
            search = SearchPayload(query = "TestRetry", scopeDirectory = workspace, matchCount = 3),
        )
        assertEquals("Searched TestRetry", searchStep.stepSentence(workspacePath = workspace).text)
        assertEquals("搜索 TestRetry", searchStep.stepSentence(workspacePath = workspace, isChinese = true).text)

        val thoughtStep = CascadeStep(
            cascadeId = "cas-1",
            stepIndex = 7,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(
                response = "",
                thinking = "Checking retry loop",
                thinkingDurationSeconds = 12.0,
            ),
        )
        assertEquals("Thought for 12s", thoughtStep.stepSentence(workspacePath = workspace).text)
        assertEquals("思考 12s", thoughtStep.stepSentence(workspacePath = workspace, isChinese = true).text)
    }

    @Test
    fun turnStepPlanCarriesAcrossInterimAssistantMessageAndResetsOnUserInput() {
        val plan = StepPlanPayload(
            steps = listOf(
                StepPlanItem(title = "Inspect trace", status = StepPlanStatus.DONE),
                StepPlanItem(title = "Apply fix", status = StepPlanStatus.IN_PROGRESS),
            ),
        )
        val steps = listOf(
            CascadeStep(cascadeId = "cas-plan", stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Fix hitch"),
            CascadeStep(cascadeId = "cas-plan", stepIndex = 1, type = CortexStepType.EPHEMERAL_MESSAGE, status = CortexStepStatus.DONE, stepPlan = plan),
            CascadeStep(
                cascadeId = "cas-plan",
                stepIndex = 2,
                type = CortexStepType.VIEW_FILE,
                status = CortexStepStatus.DONE,
                viewFile = ViewFilePayload(fileUri = "file:///Users/dev/code/sample-svc/App.kt"),
            ),
            CascadeStep(
                cascadeId = "cas-plan",
                stepIndex = 3,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Found the cause; applying fix next."),
            ),
            CascadeStep(
                cascadeId = "cas-plan",
                stepIndex = 4,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.IN_PROGRESS,
                runCommand = RunCommandPayload(commandId = "cmd-4", commandLine = "./gradlew test", cwd = "/Users/dev/code/sample-svc"),
            ),
            CascadeStep(cascadeId = "cas-plan", stepIndex = 5, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Now check docs"),
            CascadeStep(
                cascadeId = "cas-plan",
                stepIndex = 6,
                type = CortexStepType.VIEW_FILE,
                status = CortexStepStatus.DONE,
                viewFile = ViewFilePayload(fileUri = "file:///Users/dev/code/sample-svc/README.md"),
            ),
        )

        val groups = CascadeDisplayItem.buildDisplayItems(steps).filterIsInstance<CascadeDisplayItem.EvidenceGroup>()
        assertEquals(3, groups.size)
        assertEquals(null, groups[0].stepPlan)
        assertEquals(plan, groups[1].stepPlan)
        assertEquals(null, groups[2].stepPlan)
    }
}
