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
            "Read output.txt · step 52",
            StepDisplayPathFormatter.formatAgentStepFileLabel(uri, isChinese = false),
        )
        assertEquals(
            "读取 output.txt · 第 52 步",
            StepDisplayPathFormatter.formatAgentStepFileLabel(uri, isChinese = true),
        )

        val parts = StepDisplayPathFormatter.formatReadStepParts(
            uri = uri,
            fallbackFileName = "output.txt",
            workspacePath = "/Users/dev/code/sample-svc",
            isChinese = false,
        )
        assertEquals("Read", parts.verb)
        assertEquals("output.txt", parts.objectText)
        assertEquals("step 52", parts.metaSuffix)
        assertTrue(parts.isAgentStepFile)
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
            "Read output.txt · step 52",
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
}
