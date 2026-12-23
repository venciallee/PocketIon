package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SlashCommandCatalogTest {

    private fun item(
        command: String,
        scopeLabel: String? = null,
        definitionPath: String? = null,
        summary: String = "",
    ) = SlashCommandItem(
        command = command,
        title = command.removePrefix("/"),
        summary = summary,
        icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
        category = SlashCommandCategory.CUSTOM_SKILL,
        scopeLabel = scopeLabel,
        definitionPath = definitionPath,
    )

    @Test
    fun partialResultKeepsRowsInPlaceAndAppendsNewOnes() {
        val base = listOf(item("/a", definitionPath = "/x/a/SKILL.md"), item("/b"), item("/c"))
        val merged = SlashCommandCatalog.mergePartial(
            base = base,
            partial = listOf(item("/new"), item("/A", summary = "fresh")),
        )

        assertEquals(listOf("/A", "/b", "/c", "/new"), merged.map { it.command })
        assertEquals("fresh", merged[0].summary)
        assertEquals("/x/a/SKILL.md", merged[0].definitionPath, "An early result without a path must not drop the known one")
        assertEquals(base, SlashCommandCatalog.mergePartial(base = base, partial = emptyList()))
        assertEquals(base, SlashCommandCatalog.mergePartial(base = emptyList(), partial = base))
    }

    @Test
    fun otherWorkspaceReusesOnlyEntriesThatDoNotLiveInARepository() {
        val commands = listOf(
            item("/plan"),
            item("/global", scopeLabel = "Global", definitionPath = "/Users/dev/.gemini/config/skills/global/SKILL.md"),
            item("/plugin", scopeLabel = "mobile-use", definitionPath = "/Users/dev/plugins/mobile-use/SKILL.md"),
            item("/builtin", scopeLabel = "Skill", definitionPath = "/opt/app/builtin/skills/x/SKILL.md"),
            item("/prompt", scopeLabel = "MCP"),
            item("/repo", scopeLabel = "Workspace", definitionPath = "/Users/dev/repo-a/.agents/skills/repo/SKILL.md"),
            item("/repo-untyped", scopeLabel = "Skill", definitionPath = "/Users/dev/repo-a/.agents/skills/u/SKILL.md"),
            item("/repo-flow", scopeLabel = "Workflow", definitionPath = "/Users/dev/repo-a/.agents/workflows/f.md"),
        )
        assertEquals(
            listOf("/plan", "/global", "/plugin", "/builtin", "/prompt"),
            SlashCommandCatalog.reusableInOtherWorkspace(commands).map { it.command },
        )
    }

    @Test
    fun loadingRowKeepsThePopupOpenOnlyForATypedQueryWithoutMatches() {
        fun awaiting(draft: String, hasMatches: Boolean = false, isRefreshing: Boolean = true) =
            SlashCommandCatalog.isAwaitingMatches(draft = draft, hasMatches = hasMatches, isRefreshing = isRefreshing)

        assertTrue(awaiting("/my-skill"))
        assertTrue(awaiting("please run /my-skill"))
        assertFalse(awaiting("/my-skill", hasMatches = true))
        assertFalse(awaiting("/my-skill", isRefreshing = false))
        assertFalse(awaiting("/"))
        assertFalse(awaiting("/Users/dev"))
        assertFalse(awaiting("/my-skill "))
        assertFalse(awaiting("hello"))
    }
}
