package dev.antigravity.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.chat.PocketIonSuggestionPanel
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.UeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The suggestions for `/` and `@`, as they are opened, kept open and closed on Home and in a conversation. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class SuggestionPanelUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun open(scene: EsddVerifySceneCase, language: AppLanguage = AppLanguage.ENGLISH) {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.settingsStore.setAppLanguage(language)
        composeRule.setContent { AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = scene) }
        composeRule.waitForIdle()
    }

    private fun type(input: String, text: String) {
        composeRule.onNodeWithTag(input).performTextReplacement(text)
        composeRule.waitForIdle()
    }

    private fun assertStaysOpenAndSaysThatNothingMatches(input: String, language: AppLanguage) {
        val chinese = language.isChinese
        type(input, "/")
        composeRule.onNodeWithTag(SLASH).assertIsDisplayed()
        type(input, "/zzz")
        composeRule.onNodeWithTag(SLASH).assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-empty")
            .assertIsDisplayed()
            .assertTextContains(if (chinese) "没有找到“zzz”" else "No matches for “zzz”")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        type(input, "/")
        composeRule.onNodeWithTag("composer-slash-empty").assertDoesNotExist()

        type(input, "@zzzqqq")
        composeRule.onNodeWithTag(MENTION).assertIsDisplayed()
        composeRule.onNodeWithTag("composer-mention-empty")
            .assertIsDisplayed()
            .assertTextContains(if (chinese) "没有找到“zzzqqq”" else "No matches for “zzzqqq”")
        type(input, "")
        composeRule.onNodeWithTag(MENTION).assertDoesNotExist()
        composeRule.onNodeWithTag(SLASH).assertDoesNotExist()
    }

    @Test
    fun `on Home it stays open and says that nothing matches`() {
        open(EsddVerifySceneCase.AGENTS_HOME)
        assertStaysOpenAndSaysThatNothingMatches(HOME_INPUT, AppLanguage.ENGLISH)
    }

    @Test
    fun `in a conversation it stays open and says that nothing matches, in Chinese`() {
        open(EsddVerifySceneCase.CHAT_AND_COMPOSER, AppLanguage.ZH_HANS)
        assertStaysOpenAndSaysThatNothingMatches(CHAT_INPUT, AppLanguage.ZH_HANS)
    }

    private fun assertCloses(leave: () -> Unit) {
        open(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        type(CHAT_INPUT, "/pl")
        composeRule.onNodeWithTag(SLASH).assertIsDisplayed()
        leave()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SLASH).assertDoesNotExist()
        composeRule.onNodeWithTag(CHAT_INPUT).assertTextContains("/pl")
    }

    @Test
    fun `Back closes it and keeps the text`() = assertCloses { Espresso.pressBack() }

    @Test
    fun `a pull down closes it`() = assertCloses {
        composeRule.onNodeWithTag("composer-slash-hint").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 200f)
        }
    }

    @Test
    fun `a tap outside closes it`() = assertCloses {
        composeRule.onNodeWithTag("chat-autocomplete-dismiss-backdrop").performTouchInput { click(topCenter.copy(y = 400f)) }
    }

    @Test
    fun `it stands 8 above the composer and 16 from the edges, with rows of at least 56`() {
        open(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        type(CHAT_INPUT, "/pl")
        val panel = composeRule.onNodeWithTag(SLASH).getUnclippedBoundsInRoot()
        val composer = composeRule.onNodeWithTag("chat-composer-shell").getUnclippedBoundsInRoot()
        assertEquals(16f, panel.left.value, 0.6f)
        assertEquals(412f - 16f, panel.right.value, 0.6f)
        assertEquals(8f, (composer.top - panel.bottom).value, 0.6f)
        val row = composeRule.onNodeWithTag("composer-slash-item-plan")
        assertTrue(row.getUnclippedBoundsInRoot().let { it.bottom - it.top } >= 56.dp)
        // One button for TalkBack: what it is called, what it is, what it does.
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        composeRule.onNode(hasTestTag("composer-slash-item-plan") and hasContentDescription("/plan, Command, ", substring = true))
            .assertIsDisplayed()
    }

    @Test
    fun `at 200 percent no word of a row is cut, and the kind stands below the others`() {
        RuntimeEnvironment.setFontScale(2f)
        open(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        type(CHAT_INPUT, "/pl")
        val texts = composeRule.onAllNodes(
            hasAnyAncestor(hasTestTag("composer-slash-item-plan")) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        texts.forEach { node ->
            val drawn = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(drawn)
            val layout = drawn.single()
            assertFalse("Cut: ${layout.layoutInput.text}", layout.multiParagraph.didExceedMaxLines)
        }
        val (kind, words) = texts.partition { node -> node.config[SemanticsProperties.Text].any { it.text == "Command" } }
        assertTrue(words.size >= 2)
        assertTrue(words.all { it.boundsInRoot.bottom <= kind.single().boundsInRoot.top })
    }

    @Test
    fun `TalkBack hears how many there are, once the typing pauses`() {
        var rowCount by mutableIntStateOf(12)
        var language by mutableStateOf(AppLanguage.ENGLISH)
        composeRule.setContent {
            AntigravityTheme(language = language) {
                PocketIonSuggestionPanel(
                    hint = "Commands",
                    hintTag = "hint",
                    tag = "panel",
                    maxHeight = 300.dp,
                    rowCount = rowCount,
                    onDismiss = {},
                ) {}
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { rowCount = 3 }
        composeRule.waitForIdle()
        composeRule.onNode(hasStateDescription("12 suggestions")).assertDoesNotExist()

        fun assertHears(count: String) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(UeSpec.Wait.HOLD + 100)
            composeRule.waitForIdle()
            composeRule.onNode(hasText("Commands") and hasStateDescription(count))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        }
        assertHears("3 suggestions")
        composeRule.runOnIdle { rowCount = 1 }
        assertHears("1 suggestion")
        composeRule.runOnIdle { language = AppLanguage.ZH_HANS }
        assertHears("1 条建议")
    }

    @Test
    fun `a tapped command becomes a chip in the box and closes it`() {
        open(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        type(CHAT_INPUT, "/pl")
        composeRule.onNodeWithTag("composer-slash-item-plan").performClick()
        composeRule.waitForIdle()
        val inputNode = composeRule.onNodeWithTag(CHAT_INPUT).fetchSemanticsNode()
        val desc = inputNode.config[SemanticsProperties.ContentDescription].joinToString(" ")
        assertTrue("Inline command spoken in composer: $desc", desc.contains("/plan, command"))
        val actions = inputNode.config[androidx.compose.ui.semantics.SemanticsActions.CustomActions].map { it.label }
        assertTrue("Remove /plan action in $actions", "Remove /plan" in actions)
        composeRule.onNodeWithTag(CHAT_INPUT).assert(hasText("/plan", substring = true))
        composeRule.onNodeWithTag(SLASH).assertDoesNotExist()
    }

    private companion object {
        const val SLASH = "composer-slash-popup"
        const val MENTION = "composer-mention-popup"
        const val HOME_INPUT = "home-composer-input"
        const val CHAT_INPUT = "composer-text-input"
    }
}
