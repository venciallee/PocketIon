package dev.antigravity.android.ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Add Context: at once there, one sheet for everything it opens, and Back goes one step back in it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AddContextSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var dismissed = 0

    private fun open(
        coordinator: AntigravityCoreCoordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
        language: AppLanguage = AppLanguage.ENGLISH,
    ) = composeRule.setContent {
        AntigravityTheme(darkTheme = true, language = language) {
            AddContextSheetScreen(coordinator = coordinator, onDismiss = { dismissed += 1 }, showHomeBackdrop = false)
        }
    }

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun back() {
        Espresso.pressBack()
        composeRule.waitForIdle()
    }

    @Test
    fun `there are never grey rows, not even at first`() {
        val host = AutomationLiveHost(name = "MacBook Pro")
        try {
            composeRule.mainClock.autoAdvance = false
            open(host.coordinator)
            repeat(40) {
                composeRule.mainClock.advanceTimeByFrame()
                assertEquals("frame $it", 0, count("sheet-skeleton"))
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
            host.close()
        }
    }

    @Test
    fun `files open in the same sheet, and Back returns to the first page`() {
        open()
        composeRule.onNodeWithTag("ctx-menu-files").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add-context-picker-sheet").assertIsDisplayed()
        assertEquals("a second sheet", 1, count("sheet-handle"))
        repeat(MAX_FOLDERS_DEEP) { if (count("add-context-picker-sheet") > 0) back() }
        composeRule.onNodeWithTag("ctx-menu-files").assertIsDisplayed()
        assertEquals("Back went out", 0, dismissed)
        back()
        assertEquals(1, dismissed)
    }

    @Test
    fun `the permission opens in the same sheet, and Back returns to the first page`() {
        open()
        composeRule.onNodeWithTag("ctx-menu-permission").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        assertEquals("a second sheet", 1, count("sheet-handle"))
        composeRule.onNodeWithTag("btn-add-context-back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ctx-menu-permission").assertIsDisplayed()
        assertEquals("Back went out", 0, dismissed)
    }

    @Test
    fun `it speaks Chinese`() {
        open(language = AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("添加上下文").assertIsDisplayed()
        composeRule.onNodeWithText("项目文件").assertIsDisplayed()
    }

    private companion object {
        const val MAX_FOLDERS_DEEP = 4
    }
}
