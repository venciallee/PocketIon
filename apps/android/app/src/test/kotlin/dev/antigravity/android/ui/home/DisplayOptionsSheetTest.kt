package dev.antigravity.android.ui.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentDisplayOptions
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationSortField
import dev.antigravity.shared.model.DisplayGroupBy
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Display options: every change counts at once, so there is no Done, and Reset takes them all back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class DisplayOptionsSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
    private var dismissed = 0

    private fun open(language: AppLanguage = AppLanguage.ENGLISH) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = language) {
                DisplayOptionsSheet(coordinator = coordinator, onDismiss = { dismissed += 1 })
            }
        }
        composeRule.waitForIdle()
    }

    private fun options() = coordinator.workspaceStore.state.value.displayOptions

    @Test
    fun `a change counts at once, and Back keeps it`() {
        coordinator.workspaceStore.resetDisplayOptions()
        open()
        composeRule.onNodeWithText("Done").assertDoesNotExist()
        composeRule.onNodeWithTag("option-group-by-host").performClick()
        composeRule.onNodeWithTag("option-sort-by-title").performClick()
        composeRule.onNodeWithTag("switch-auto-pin").performClick().assertIsOn()
        val changed = options()
        assertEquals(DisplayGroupBy.HOST, changed.groupBy)
        assertEquals(ConversationSortField.TITLE, changed.sortBy)
        assertEquals(true, changed.autoPinOnMessage)

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(1, dismissed)
        assertEquals(changed, options())
    }

    @Test
    fun `Reset takes all of them back and leaves the sheet open`() {
        coordinator.workspaceStore.updateDisplayOptions { it.copy(groupBy = DisplayGroupBy.NONE, archivedOnly = true) }
        open()
        composeRule.onNodeWithTag("sheet-reset-btn").performClick()
        composeRule.waitForIdle()
        assertEquals(AgentDisplayOptions(), options())
        assertEquals(0, dismissed)
    }

    @Test
    fun `it speaks Chinese`() {
        open(AppLanguage.ZH_HANS)
        listOf("显示选项", "重置", "分组方式", "排序方式").forEach { composeRule.onNodeWithText(it).assertIsDisplayed() }
    }
}
