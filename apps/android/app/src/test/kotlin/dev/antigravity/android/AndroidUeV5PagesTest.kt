package dev.antigravity.android

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The nine pages of UE v5 in both themes, at the size of the boards (`docs/ue/android/v2-and-*.png`, 412x915 at 2x).
 * Menus and popovers are windows of their own, so the whole screen is captured, not one Compose root.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AndroidUeV5PagesTest(private val theme: String) {

    @get:Rule
    val composeRule = createComposeRule()

    private fun open(verify: EsddVerifySceneCase? = null, showcase: AndroidShowcaseScene? = null) {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = verify,
                initialShowcaseScene = showcase,
                darkThemeOverride = theme == DARK,
            )
        }
        composeRule.waitForIdle()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) {
        composeRule.waitForIdle()
        captureScreenRoboImage("build/outputs/android_ue_v5/$name-$theme.png")
    }

    @Test
    fun sidebar() {
        open(verify = EsddVerifySceneCase.SIDEBAR_DRAWER)
        capture("drawer")
    }

    @Test
    fun sidebarRowMenu() {
        open(verify = EsddVerifySceneCase.SIDEBAR_DRAWER)
        composeRule.onAllNodesWithTag("conversation-row-cas-rate-limiter").onFirst()
            .performTouchInput { longClick() }
        capture("menu-home")
    }

    @Test
    fun homeRowMenu() {
        open(verify = EsddVerifySceneCase.AGENTS_HOME)
        composeRule.onNodeWithTag("home-needs-approval-banner").performTouchInput { longClick() }
        capture("menu-home-row")
    }

    @Test
    fun newAutomation() {
        open(showcase = AndroidShowcaseScene.AUTOMATION_NEW)
        capture("automation-new")
    }

    @Test
    fun editAutomation() {
        open(verify = EsddVerifySceneCase.AUTOMATION_EDIT)
        capture("automation-edit")
    }

    @Test
    fun automations() {
        open(verify = EsddVerifySceneCase.AUTOMATIONS)
        capture("automations")
    }

    @Test
    fun plugins() {
        open(verify = EsddVerifySceneCase.SIDEBAR_DRAWER)
        composeRule.onNodeWithTag("drawer-customizations").performClick()
        capture("plugins")
    }

    @Test
    fun rulesAndSkills() {
        open(verify = EsddVerifySceneCase.RULES_AND_SKILLS)
        capture("rules-skills")
    }

    @Test
    fun settings() {
        open(verify = EsddVerifySceneCase.SETTINGS)
        capture("settings")
        // The row names the version and what to do about it; the versions that fit are in the sheet.
        composeRule.onNodeWithText("Antigravity 2.33.1", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Update PC", useUnmergedTree = true).assertExists()
    }

    @Test
    fun search() {
        open(showcase = AndroidShowcaseScene.GLOBAL_SEARCH)
        capture("search")
    }

    @Test
    fun addContext() {
        open(verify = EsddVerifySceneCase.ADD_CONTEXT)
        capture("add-context")
    }

    @Test
    fun whereItRuns() {
        open(verify = EsddVerifySceneCase.CHAT_AND_COMPOSER)
        composeRule.onNodeWithTag("btn-chat-header-host-info").performClick()
        capture("chat-location")
    }

    @Test
    fun chatMenu() {
        open(verify = EsddVerifySceneCase.CHAT_AND_COMPOSER)
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        capture("menu-chat")
    }

    companion object {
        private const val DARK = "dark"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(arrayOf(DARK), arrayOf("light"))
    }
}
