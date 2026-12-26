package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The same cases as `PromptCapsuleTests` in the Swift package. */
class PromptCapsuleTest {
    @Test
    fun onlyTheGlyphSaysWhatAChipIs() {
        fun glyph(label: String, scope: ContextScopeKind? = null) =
            PromptCapsule(PromptCapsuleKind.SLASH_COMMAND, label, scopeKind = scope).glyph
        assertEquals(PromptCapsuleGlyph.AUTOMATION, glyph("/automation"))
        assertEquals(PromptCapsuleGlyph.BROWSER, glyph("/Browser"))
        assertEquals(PromptCapsuleGlyph.COMMAND, glyph("/plan"))
        assertEquals(PromptCapsuleGlyph.SKILL, glyph("/release-notes"))
        assertEquals(PromptCapsuleGlyph.COMMAND, glyph("/release-notes", ContextScopeKind.SLASH_COMMAND))
        assertEquals(PromptCapsuleGlyph.SKILL, PromptCapsule(PromptCapsuleKind.SKILL, "go-testing").glyph)
        assertEquals(PromptCapsuleGlyph.PLUGIN, PromptCapsule(PromptCapsuleKind.PLUGIN, "GitHub").glyph)
        assertEquals(PromptCapsuleGlyph.BROWSER, PromptCapsule(PromptCapsuleKind.BROWSER, "Docs").glyph)
        assertEquals(PromptCapsuleGlyph.FILE, PromptCapsule(PromptCapsuleKind.FILE, "main.go").glyph)
        assertEquals(PromptCapsuleGlyph.FILE, PromptCapsule(PromptCapsuleKind.FOLDER, "docs").glyph)
        assertEquals(PromptCapsuleGlyph.OTHER, PromptCapsule(PromptCapsuleKind.CONVERSATION, "Earlier").glyph)
    }

    @Test
    fun aChipSaysItsNameThenWhatItIs() {
        val command = PromptCapsule(PromptCapsuleKind.SLASH_COMMAND, "/automation")
        assertEquals("/automation, command", command.spokenName(AppLanguage.ENGLISH))
        assertEquals("/automation，命令", command.spokenName(AppLanguage.ZH_HANS))
        assertEquals("Remove /automation", UeWords.removeWhat("/automation", AppLanguage.ENGLISH))
        assertEquals("移除 /automation", UeWords.removeWhat("/automation", AppLanguage.ZH_HANS))
        assertEquals("Earlier", PromptCapsule(PromptCapsuleKind.CONVERSATION, "Earlier").spokenName(AppLanguage.ENGLISH))
    }

    @Test
    fun aPickedCommandIsAChipWithOrWithoutItsSlash() {
        assertEquals("/automation", PromptCapsule.ofCommand("automation")?.label)
        assertEquals("/browser", PromptCapsule.ofCommand(" /browser ")?.label)
        assertNull(PromptCapsule.ofCommand("  "))
        assertNull(PromptCapsule.ofCommand(null))

        assertEquals("/automation" to "Every morning", PromptCapsule.splitPickedCommand("/automation  Every morning"))
        assertEquals("/browser" to "", PromptCapsule.splitPickedCommand("/browser"))
        assertEquals(null to "/release-notes for two", PromptCapsule.splitPickedCommand("/release-notes for two"))
    }

    @Test
    fun whatIsTypedAfterSlashAndAtIsFound() {
        val cases = mapOf(
            "/" to listOf("/"),
            "/pl" to listOf("/pl"),
            "/plan /grill-me go" to listOf("/plan", "/grill-me"),
            "ask @" to listOf("@"),
            "/plan with @docs/README.md now" to listOf("/plan", "@docs/README.md"),
            "see 说明 @main.go，谢谢" to listOf("@main.go"),
            "mail me@example.com" to emptyList(),
            "either / or" to emptyList(),
            "" to emptyList(),
        )
        cases.forEach { (draft, expected) ->
            assertEquals(expected, UserPromptCapsuleParser.typedTokenRanges(draft).map(draft::substring), draft)
        }
    }
}
