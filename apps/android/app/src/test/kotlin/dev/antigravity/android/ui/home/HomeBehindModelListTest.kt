package dev.antigravity.android.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class HomeBehindModelListTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** Another number is another box, so Home was built again. */
    private fun numberOfTheBox() = composeRule.onNodeWithTag("home-composer-shell").fetchSemanticsNode().id

    private fun show(scene: EsddVerifySceneCase) {
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                initialVerifyScene = scene,
            )
        }
        composeRule.waitForIdle()
    }

    /** [open] starts on Home. Behind the sheet, and after Back, the same Home is there. */
    private fun opensAndClosesOverHome(sheetTag: String, open: () -> Unit) {
        show(EsddVerifySceneCase.AGENTS_HOME)
        composeRule.onNodeWithTag("home-composer-input").performClick()
        composeRule.waitForIdle()
        val before = numberOfTheBox()

        open()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(sheetTag).assertIsDisplayed()
        assertEquals(before, numberOfTheBox())

        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(sheetTag).assertDoesNotExist()
        assertEquals(before, numberOfTheBox())
    }

    @Test
    fun `the model list opens and closes over the Home that is there`() =
        opensAndClosesOverHome("model-picker-sheet") { composeRule.onNodeWithTag("btn-model-picker").performClick() }

    @Test
    fun `Add context opens and closes over the Home that is there`() =
        opensAndClosesOverHome("add-context-popover") { composeRule.onNodeWithTag("btn-add-context").performClick() }

    @Test
    fun `Permissions opens and closes over the Home that is there`() =
        opensAndClosesOverHome("permissions-preset-popover") {
            composeRule.onNodeWithTag("home-composer-input").performTextInput("/permissions")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-home-send").performClick()
        }

    /** Nothing on Home leads to it, so it is opened as the scene opens it. */
    @Test
    fun `the commands close over the one Home that is behind them`() {
        show(EsddVerifySceneCase.SLASH_MENU)
        composeRule.onNodeWithTag("slash-menu-card").assertIsDisplayed()
        val before = numberOfTheBox()

        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("slash-menu-card").assertDoesNotExist()
        assertEquals(before, numberOfTheBox())
    }
}
