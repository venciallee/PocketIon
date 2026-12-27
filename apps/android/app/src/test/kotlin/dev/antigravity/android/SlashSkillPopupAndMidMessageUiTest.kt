package dev.antigravity.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.MentionAutocompletePopup
import dev.antigravity.android.ui.chat.SlashCommandAutocompletePopup
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.SemanticIcon
import dev.antigravity.shared.model.SlashCommandCategory
import dev.antigravity.shared.model.SlashCommandItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies Android v4 composer autocomplete popups (`v2-ds-composer-budget`, `v2-and-composer-mention`):
 * - `/` renders hint line, right-aligned kind labels (`Command` / `Skill` / `PocketIon`), desktop skills,
 *   and mid-message selection.
 * - `@` renders hint line (no filter pills), right-aligned kind labels, and plain-word host offline notice
 *   with Retry (never raw `"HTTP 503: ..."`).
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

        var topObserved: SlashCommandItem? = null
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                SlashCommandAutocompletePopup(
                    commands = liveSkills,
                    onSelectCommand = { selected ->
                        draft = SlashCommandItem.applySelection(selected, draft)
                    },
                    onTopCommandChanged = { topObserved = it },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-hint").assertIsDisplayed()
        composeRule.onNodeWithText("Commands and skills").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-gemini-app").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-generative_ui").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-codex-computer-use").assertIsDisplayed()
        assertEquals("/gemini-app", topObserved?.command)
        assertTrue(composeRule.onAllNodesWithText("Skill").fetchSemanticsNodes().size >= 3)

        composeRule.onNodeWithTag("composer-slash-item-gemini-app").performClick()
        assertEquals("check /gemini-app ", draft)
    }

    @Test
    fun mentionPopupShowsPlainOfflineNoticeKindLabelsAndNoFilterPills() {
        var retried = false
        var topObserved: ContextCandidateItem? = null
        val candidates = listOf(
            ContextCandidateItem(
                id = "conv:cas-1",
                category = ContextCandidateCategory.MENTIONS,
                title = "Add rate limiter",
                subtitle = "ledger-svc",
                chipLabel = "@Add rate limiter",
                updatedAtEpochMs = System.currentTimeMillis() - 2 * 3_600_000L,
                targetUri = "cas-1",
            ),
            ContextCandidateItem(
                id = "plugin:github",
                category = ContextCandidateCategory.PLUGINS,
                title = "GitHub",
                subtitle = "Issues, pull requests",
                chipLabel = "@GitHub",
                targetUri = "plugin://github",
            ),
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                MentionAutocompletePopup(
                    query = "",
                    candidates = candidates,
                    isCloudSession = false,
                    isSearchingHostFiles = false,
                    hostSearchUnsupportedMessage = null,
                    hostSearchErrorMessage = "HTTP 503: Selected Antigravity Desktop host is offline",
                    hostDisplayName = "MacBook Pro",
                    onSelectCandidate = {},
                    onDismiss = {},
                    onRetryHostSearch = { retried = true },
                    onTopCandidateChanged = { topObserved = it },
                )
            }
        }

        composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-mention-hint").assertIsDisplayed()
        composeRule.onNodeWithText("Search files, conversations, rules, plugins").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("All").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("HTTP 503", substring = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("mention-host-error-banner").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro is offline · files and rules aren’t searchable").assertIsDisplayed()
        composeRule.onNodeWithTag("mention-host-retry-button").assertIsDisplayed().performClick()
        assertTrue(retried)
        composeRule.onNodeWithText("Conversation").assertIsDisplayed()
        composeRule.onNodeWithText("ledger-svc · 2h ago", useUnmergedTree = true)
            .assertIsDisplayed().assertContentDescriptionEquals("ledger-svc · 2 hours ago")
        composeRule.onNodeWithText("Issues, pull requests").assertIsDisplayed()
        composeRule.onNodeWithText("Plugin").assertIsDisplayed()
        assertEquals("conv:cas-1", topObserved?.id)
    }

    @Test
    fun slashPopupPreservesQueryRelevanceRankingForSkillsAndShowsRetry() {
        val liveCatalog = listOf(
            SlashCommandItem(
                command = "/goal",
                title = "Autonomous Goal Loop",
                summary = "Keep working autonomously until complete",
                icon = SemanticIcon.COMMAND_GOAL,
                category = SlashCommandCategory.FEATURED,
            ),
            SlashCommandItem(
                command = "/teamwork",
                title = "Collaborative Agent Team",
                summary = "Tackle large projects with a team of autonomous agents",
                icon = SemanticIcon.COMMAND_TEAMWORK,
                category = SlashCommandCategory.FEATURED,
            ),
            SlashCommandItem(
                command = "/mobile-use",
                title = "mobile-use",
                summary = "Operate iOS and Android simulators",
                icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
                category = SlashCommandCategory.CUSTOM_SKILL,
                scopeLabel = "Plugin",
                slashCommandType = "SLASH_COMMAND_TYPE_SKILL",
                definitionPath = "/Users/dev/.gemini/config/plugins/mobile-use/skills/mobile-use/SKILL.md",
                wireName = "mobile-use",
            ),
        )
        val filtered = SlashCommandItem.filterForDraft(
            draft = "用 /mo",
            isRemoteAgent = false,
            liveCommands = liveCatalog,
        )
        assertEquals("/mobile-use", filtered.first().command)

        var topObserved: SlashCommandItem? = null
        var retried = false
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                SlashCommandAutocompletePopup(
                    commands = filtered,
                    query = "mo",
                    isLoading = false,
                    onRetry = { retried = true },
                    onSelectCommand = {},
                    onTopCommandChanged = { topObserved = it },
                    onDismiss = {},
                )
            }
        }

        // Prefix-matched `/mobile-use` (Skill) must remain row #1 ahead of summary-matched `/goal` (Command).
        assertEquals("/mobile-use", topObserved?.command)
        composeRule.onNodeWithTag("composer-slash-item-mobile-use").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-retry").assertIsDisplayed().performClick()
        assertTrue(retried)
    }

    @Test
    fun slashPopupShowsGreyRowsOnlyWhileNothingFitsYetAndStaysOpenWhenNothingMatches() {
        var isLoading by mutableStateOf(true)
        var query by mutableStateOf("zzz")
        var commands by mutableStateOf(emptyList<SlashCommandItem>())
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                SlashCommandAutocompletePopup(
                    commands = commands,
                    query = query,
                    isLoading = isLoading,
                    onSelectCommand = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-awaiting").assertIsDisplayed().assertContentDescriptionEquals("Loading skills")
        composeRule.onNodeWithTag("composer-slash-loading").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-slash-empty").assertDoesNotExist()

        // Once something fits, only a small ring says that more is on its way.
        composeRule.runOnIdle {
            commands = listOf(
                SlashCommandItem(
                    command = "/goal",
                    title = "Goal",
                    summary = "Set a goal",
                    icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
                    category = SlashCommandCategory.CUSTOM_SKILL,
                ),
            )
        }
        composeRule.onNodeWithTag("composer-slash-item-goal").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-awaiting").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-slash-loading").assertContentDescriptionEquals("Loading skills")

        composeRule.runOnIdle {
            commands = emptyList()
            isLoading = false
        }
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-awaiting").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-slash-loading").assertDoesNotExist()
        composeRule.onNodeWithText("No matches for “zzz”").assertIsDisplayed()

        composeRule.runOnIdle { query = "zzzy" }
        composeRule.onNodeWithTag("composer-slash-empty").assertIsDisplayed().assertTextContains("No matches for “zzzy”")
    }
}
