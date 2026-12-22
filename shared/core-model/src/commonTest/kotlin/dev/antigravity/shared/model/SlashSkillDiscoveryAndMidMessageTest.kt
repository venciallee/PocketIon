package dev.antigravity.shared.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SlashSkillDiscoveryAndMidMessageTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun skillSummaryAndSlashCommandItemRemainBackwardCompatibleWithLegacyJson() {
        val legacySkillJson = """{"name":"gemini-app","description":"Delegate coding","scope":"Global","isEnabled":true}"""
        val decodedSkill = json.decodeFromString(SkillSummary.serializer(), legacySkillJson)
        assertEquals("gemini-app", decodedSkill.name)
        assertNull(decodedSkill.path)
        assertFalse(decodedSkill.disableSlashCommand)

        val enrichedSkill = SkillSummary(
            name = "gemini-app",
            description = "Delegate coding",
            scope = "Global",
            isEnabled = true,
            path = "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
            disableSlashCommand = false,
        )
        val roundTrippedSkill = json.decodeFromString(
            SkillSummary.serializer(),
            json.encodeToString(SkillSummary.serializer(), enrichedSkill),
        )
        assertEquals(enrichedSkill, roundTrippedSkill)

        val legacySlashJson = """{"command":"/gemini-app","title":"gemini-app","summary":"Delegate coding","icon":"COMMAND_CUSTOM_SKILL","category":"CUSTOM_SKILL"}"""
        val decodedSlash = json.decodeFromString(SlashCommandItem.serializer(), legacySlashJson)
        assertEquals("/gemini-app", decodedSlash.command)
        assertNull(decodedSlash.slashCommandType)
        assertNull(decodedSlash.definitionPath)
        assertNull(decodedSlash.modelFacingText)
        assertNull(decodedSlash.wireName)
        assertNull(decodedSlash.resolvedModelFacingText())
    }

    @Test
    fun resolvedModelFacingTextUsesExplicitOrCanonicalLanguageServerSkillFormat() {
        val skillWithPathOnly = SlashCommandItem(
            command = "/gemini-app",
            title = "Gemini App",
            summary = "Delegate coding",
            icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
            category = SlashCommandCategory.CUSTOM_SKILL,
            slashCommandType = "SLASH_COMMAND_TYPE_SKILL",
            definitionPath = "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
            wireName = "gemini-app",
        )
        assertEquals(
            "<SKILL>The user requested you read and use the \"gemini-app\" skill. The path to the skill file is:\n/Users/dev/.gemini/config/skills/gemini-app/SKILL.md</SKILL>",
            skillWithPathOnly.resolvedModelFacingText(),
        )

        val skillWithExplicitText = skillWithPathOnly.copy(
            modelFacingText = "<SKILL>Custom server model text</SKILL>",
        )
        assertEquals("<SKILL>Custom server model text</SKILL>", skillWithExplicitText.resolvedModelFacingText())

        val systemCommandWithPath = SlashCommandItem(
            command = "/plan",
            title = "Plan",
            summary = "Draft plan",
            icon = SemanticIcon.COMMAND_PLAN,
            category = SlashCommandCategory.FEATURED,
            slashCommandType = "SLASH_COMMAND_TYPE_SYSTEM",
            definitionPath = "/Users/dev/.gemini/workflows/plan.md",
            wireName = "plan",
        )
        assertNull(systemCommandWithPath.resolvedModelFacingText())
    }

    @Test
    fun commandsCatalogPreservesSkillMetadataSkipsDisabledSlashAndEnrichesBuiltIns() {
        val customSkills = listOf(
            SkillSummary(
                name = "gemini-app",
                description = "Delegate coding to desktop app",
                scope = "Global",
                isEnabled = true,
                path = "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
                disableSlashCommand = false,
            ),
            SkillSummary(
                name = "codex-computer-use",
                description = "Desktop computer use backend",
                scope = "Global",
                isEnabled = true,
                path = "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md",
                disableSlashCommand = false,
            ),
            SkillSummary(
                name = "generative_ui",
                description = "Interactive widgets",
                scope = "Built-in",
                isEnabled = true,
                path = "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md",
                disableSlashCommand = false,
            ),
            SkillSummary(
                name = "internal-hidden-skill",
                description = "Hidden from slash menu",
                scope = "Workspace",
                isEnabled = true,
                path = "/Users/dev/repo/.agents/skills/internal-hidden-skill/SKILL.md",
                disableSlashCommand = true,
            ),
            SkillSummary(
                name = "switched-off",
                description = "Disabled skill",
                scope = "Workspace",
                isEnabled = false,
            ),
        )

        val commands = SlashCommandItem.commands(
            isRemoteAgent = false,
            customSkills = customSkills,
        )

        val gemini = commands.firstOrNull { it.command == "/gemini-app" }
        assertNotNull(gemini)
        assertEquals("SLASH_COMMAND_TYPE_SKILL", gemini.slashCommandType)
        assertEquals("/Users/dev/.gemini/config/skills/gemini-app/SKILL.md", gemini.definitionPath)
        assertEquals("gemini-app", gemini.wireName)
        assertTrue(gemini.resolvedModelFacingText().orEmpty().contains("/Users/dev/.gemini/config/skills/gemini-app/SKILL.md"))

        val genUi = commands.firstOrNull { it.command == "/generative_ui" }
        assertNotNull(genUi)
        assertEquals("/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md", genUi.definitionPath)
        assertEquals("SLASH_COMMAND_TYPE_SKILL", genUi.slashCommandType)

        assertFalse(commands.any { it.command == "/internal-hidden-skill" })
        assertFalse(commands.any { it.command == "/switched-off" })
    }

    @Test
    fun activeSlashContextSupportsMidMessageTriggerAndRejectsFilePathsAndUrls() {
        val midCtx = SlashCommandItem.activeSlashContext("check /gem")
        assertNotNull(midCtx)
        assertEquals("gem", midCtx.query)
        assertEquals(6, midCtx.tokenStartIndex)
        assertTrue(midCtx.precedingCommands.isEmpty())

        val bareMidCtx = SlashCommandItem.activeSlashContext("please use /")
        assertNotNull(bareMidCtx)
        assertEquals("", bareMidCtx.query)
        assertEquals(11, bareMidCtx.tokenStartIndex)

        val chainedMidCtx = SlashCommandItem.activeSlashContext("run /gemini-app /cod")
        assertNotNull(chainedMidCtx)
        assertEquals("cod", chainedMidCtx.query)
        assertEquals(16, chainedMidCtx.tokenStartIndex)
        assertEquals(setOf("/gemini-app"), chainedMidCtx.precedingCommands)

        // File paths, multi-segment slash tokens, URLs, and trailing spaces must NOT trigger.
        assertNull(SlashCommandItem.activeSlashContext("apps/ios/App"))
        assertNull(SlashCommandItem.activeSlashContext("fix apps/ios/App"))
        assertNull(SlashCommandItem.activeSlashContext("/Users/dev/foo"))
        assertNull(SlashCommandItem.activeSlashContext("inspect /Users/dev/foo/bar"))
        assertNull(SlashCommandItem.activeSlashContext("see https://example.com/docs"))
        assertNull(SlashCommandItem.activeSlashContext("check /gem "))

        val skills = listOf(
            SkillSummary(
                name = "gemini-app",
                description = "Delegate coding",
                scope = "Global",
                path = "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
            ),
            SkillSummary(
                name = "codex-computer-use",
                description = "Desktop computer use",
                scope = "Global",
                path = "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md",
            ),
        )
        val midMatches = SlashCommandItem.filterForDraft(
            draft = "check /gem",
            isRemoteAgent = false,
            customSkills = skills,
        )
        assertEquals("/gemini-app", midMatches.firstOrNull()?.command)
        assertEquals("check /gemini-app ", SlashCommandItem.applySelection(midMatches.first(), "check /gem"))

        // Mid-message slash autocomplete suppresses destructive client-action commands like /new or /model.
        val midModelMatches = SlashCommandItem.filterForDraft(
            draft = "check /mod",
            isRemoteAgent = false,
            customSkills = skills,
        )
        assertFalse(midModelMatches.any { it.executionKind == SlashCommandExecutionKind.CLIENT_ACTION })
    }
}
