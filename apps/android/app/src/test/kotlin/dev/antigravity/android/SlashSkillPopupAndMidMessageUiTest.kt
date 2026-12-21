package dev.antigravity.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.SlashCommandAutocompletePopup
import dev.antigravity.shared.model.SemanticIcon
import dev.antigravity.shared.model.SlashCommandCategory
import dev.antigravity.shared.model.SlashCommandItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies Android slash autocomplete popup renders desktop-installed skills (`/gemini-app`,
 * `/generative_ui`, `/codex-computer-use`) and applies mid-message `/` selections cleanly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class SlashSkillPopupAndMidMessageUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersDesktopSkillsAndAppliesMidMessageSelection() {
        val liveSkills = listOf(
            SlashCommandItem(
                command = "/gemini-app",
                title = "Gemini App",
                summary = "Delegate coding to desktop app",
                icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
                category = SlashCommandCategory.CUSTOM_SKILL,
                scopeLabel = "Global",
                slashCommandType = "SLASH_COMMAND_TYPE_SKILL",
                definitionPath = "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
                wireName = "gemini-app",
            ),
            SlashCommandItem(
                command = "/generative_ui",
                title = "Generative UI",
                summary = "Render interactive HTML widgets",
                icon = SemanticIcon.COMMAND_GENERATIVE_UI,
                category = SlashCommandCategory.CUSTOM_SKILL,
                scopeLabel = "Built-in",
                isBuiltInSkill = true,
                slashCommandType = "SLASH_COMMAND_TYPE_SKILL",
                definitionPath = "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md",
                wireName = "generative_ui",
            ),
            SlashCommandItem(
                command = "/codex-computer-use",
                title = "Codex Computer Use",
                summary = "Desktop automation backend",
                icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
                category = SlashCommandCategory.CUSTOM_SKILL,
                scopeLabel = "Global",
                slashCommandType = "SLASH_COMMAND_TYPE_SKILL",
                definitionPath = "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md",
                wireName = "codex-computer-use",
            ),
        )

        var draft = "check /gem"
        val matches = SlashCommandItem.filterForDraft(
            draft = draft,
            isRemoteAgent = false,
            liveCommands = liveSkills,
        )
        assertEquals(listOf("/gemini-app"), matches.map { it.command })

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                SlashCommandAutocompletePopup(
                    commands = liveSkills,
                    projectName = "PocketIon",
                    onSelectCommand = { selected ->
                        draft = SlashCommandItem.applySelection(selected, draft)
                    },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-gemini-app").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-generative_ui").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-codex-computer-use").assertIsDisplayed()

        composeRule.onNodeWithTag("composer-slash-item-gemini-app").performClick()
        assertEquals("check /gemini-app ", draft)
    }
}
