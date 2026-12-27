package dev.antigravity.android.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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

    @Test
    fun `the model list opens and closes over the Home that is there`() {
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-composer-input").performClick()
        composeRule.waitForIdle()
        val before = numberOfTheBox()

        composeRule.onNodeWithTag("btn-model-picker").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        assertEquals(before, numberOfTheBox())

        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertDoesNotExist()
        assertEquals(before, numberOfTheBox())
    }
}
