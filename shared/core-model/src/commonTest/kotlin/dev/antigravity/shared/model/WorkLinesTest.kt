package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a line of the agent's work says, and what is a line at all. Swift has the same in `StepDisplayPathFormatterTests`. */
class WorkLinesTest {

    private fun tool(
        index: Int,
        summary: String? = null,
        isError: Boolean = false,
        status: CortexStepStatus = CortexStepStatus.DONE,
    ) = CascadeStep(
        cascadeId = "cas-tool",
        stepIndex = index,
        type = CortexStepType.MCP_TOOL_CALL,
        status = status,
        toolSummary = summary,
        mcpToolCall = McpToolCallPayload(serverName = "metrics", toolName = "query_p99", isError = isError),
    )

    private fun permission(action: String) = CascadeStep(
        cascadeId = "cas-ask",
        stepIndex = 1,
        type = CortexStepType.GENERIC,
        status = CortexStepStatus.WAITING,
        requestedInteraction = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.PERMISSION,
            permission = PermissionInteractionSpec(action = action, target = "sample"),
        ),
    )

    @Test
    fun aToolCallAndAReadPageAreLinesOfTheWorkAndNotCards() {
        val command = CascadeStep(
            cascadeId = "cas-tool",
            stepIndex = 1,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.DONE,
            runCommand = RunCommandPayload(commandId = "c-1", commandLine = "go test", cwd = "."),
        )
        val page = CascadeStep(
            cascadeId = "cas-tool",
            stepIndex = 2,
            type = CortexStepType.BROWSER_SUBAGENT,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "https://docs.example.dev/rate-limiting"),
        )

        val items = CascadeDisplayItem.buildDisplayItems(listOf(command, page, tool(3)))
        val work = assertIs<CascadeDisplayItem.EvidenceGroup>(items.single(), "One piece of work, not a card between two")
        assertEquals(listOf(1, 2, 3), work.steps.map { it.stepIndex })

        assertEquals("Ran query_p99 · metrics", tool(3).stepSentence().text)
        assertEquals("运行 query_p99 · metrics", tool(3).stepSentence(isChinese = true).text)
        assertEquals("Running query_p99 · metrics", tool(3, status = CortexStepStatus.IN_PROGRESS).stepSentence().text)
        assertEquals("Queried p99 latency · metrics", tool(3, summary = "Queried p99 latency").stepSentence().text)
        assertTrue(tool(3, isError = true).isRailFailed, "A tool that answers with an error didn't do its work")
        assertFalse(tool(3).isRailFailed)
    }

    @Test
    fun aToolThatWaitsForAnAnswerStaysOnItsOwn() {
        val items = CascadeDisplayItem.buildDisplayItems(listOf(tool(1), tool(2, status = CortexStepStatus.WAITING)))
        assertEquals(2, items.size)
        assertIs<CascadeDisplayItem.Single>(items.last())
    }

    @Test
    fun theNameInTheAgentsOwnSentenceStandsOut() {
        fun check(summary: String, verb: String, name: String, rest: String?) {
            val sentence = StepSentence.fromSummary(summary)
            assertEquals(summary, sentence.text, "The words stay")
            assertEquals(listOf(verb, name, rest), listOf(sentence.verb, sentence.objectText, sentence.metaSuffix))
        }
        check("Opened PR #42 on GitHub", "Opened", "PR #42", " on GitHub")
        check("Pushed feat/rate-limiter to origin", "Pushed", "feat/rate-limiter", " to origin")
        check("Pushed feat/rate-limiter", "Pushed", "feat/rate-limiter", null)
        listOf(
            "Checked the race tests",
            "PR #42 is open",
            "Looked at everything that has to do with the new limiter in bucket.go",
        ).forEach { plain ->
            assertNull(StepSentence.fromSummary(plain).objectText, plain)
            assertEquals(plain, StepSentence.fromSummary(plain).text)
        }
    }

    @Test
    fun theWaitingLineNamesWhatThePanelAsksFor() {
        fun title(action: String, isChinese: Boolean = false) =
            StepDisplayPathFormatter.waitingAskTitle(permission(action), isChinese = isChinese)
        assertEquals("Run a command", title("command"))
        assertEquals("Run a command", title("unsandboxed"))
        assertEquals("Write a file", title("write_file"))
        assertEquals("Read a file", title("read_file"))
        assertEquals("Open a URL", title("execute_url"))
        assertEquals("打开网页", title("execute_url", isChinese = true))
        listOf(RequestedInteraction.MemberKind.READ_URL_CONTENT, RequestedInteraction.MemberKind.OPEN_BROWSER_URL).forEach { kind ->
            val asking = permission("").copy(requestedInteraction = RequestedInteraction(kind = kind))
            assertEquals("Open a URL", StepDisplayPathFormatter.waitingAskTitle(asking), kind.name)
        }
        assertEquals("Run an MCP tool", title("mcp_tool_call"))
        assertEquals("Grant permission", title("something_new"))
    }

    @Test
    fun aMentionIsFoundByItsNameAndNotByLettersSpreadOverItsPath() {
        fun rank(query: String) = MentionContextEngine.matchRank(query, title = "ratelimit.go", subtitle = "internal/middleware/ratelimit.go")
        assertEquals(1, rank("rate"))
        assertEquals(3, rank("middle"))
        assertEquals(4, rank("rlgo"), "The letters of the name in order")
        assertNull(rank("ilgo"), "These letters are only in the path, one here and one there")
    }
}
