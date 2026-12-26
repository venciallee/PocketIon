package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MissingSkillTest {
    private fun skill(name: String) = SlashCommandItem(
        command = "/$name",
        title = name,
        summary = "A skill of the user",
        icon = SemanticIcon.COMMAND_GUIDE,
        category = SlashCommandCategory.CUSTOM_SKILL,
    )

    private val known = listOf(skill("release-notes"), skill("go-testing")) + SlashCommandItem.allCommands

    @Test
    fun onlySkillsOfTheUserAreLookedFor() {
        fun names(message: String) = MissingSkill.namesIn(message, emptyList(), known)
        assertEquals(listOf("/release-notes"), names("/release-notes for two"))
        assertEquals(listOf("/go-testing"), names("/plan /go-testing run"))
        assertEquals(emptyList(), names("/plan this"), "A command of Antigravity is always there")
        assertEquals(emptyList(), names("/tmp is full"), "The phone never knew it, so it was typed by hand")
        assertEquals(listOf("/release-notes"), names("Check it with /release-notes, please"))
        assertEquals(emptyList(), names("Look in /tmp and /docs/release-notes"))
    }

    @Test
    fun aSkillOnAChipIsLookedForEvenWhenThePhoneDoesNotKnowIt() {
        val chip = ComposerAttachmentChip(id = "s1", label = "@go-lint", kind = ComposerAttachmentChip.Kind.SKILL)
        assertEquals(listOf("go-lint"), MissingSkill.namesIn("Check this", listOf(chip), known = emptyList()))
    }

    @Test
    fun aNameIsKnownWithOrWithoutItsSlash() {
        assertTrue(MissingSkill.isKnown("Release-Notes", known))
        assertTrue(MissingSkill.isKnown("/release-notes", known))
        assertFalse(MissingSkill.isKnown("/release", known))
    }

    @Test
    fun aSkillThatWentAwayIsRemembered() {
        val gone = MissingSkill.goneFrom(before = known, now = listOf(skill("go-testing")))
        assertEquals(listOf("/release-notes"), gone.map { it.command })
    }

    @Test
    fun theNameComesOutOfTheKeptReason() {
        assertEquals("/release-notes", MissingSkill.nameIn(MissingSkill.reason("/release-notes")))
        assertNull(MissingSkill.nameIn("dev-mac is offline"))
        assertNull(MissingSkill.nameIn(null))
        assertEquals("没有找到 /release-notes", UeWords.couldntFind("/release-notes", AppLanguage.ZH_HANS))
    }
}
