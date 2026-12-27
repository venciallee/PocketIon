package dev.antigravity.android

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.DesktopCompatBanner
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The banner about the version of Antigravity on the computer: one button for each case. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class DesktopCompatBannerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var guides = 0
    private var retries = 0
    private var dismissals = 0

    private fun show(action: DesktopCompatibilityAction, language: AppLanguage = AppLanguage.ENGLISH) {
        composeRule.setContent {
            AntigravityTheme(language = language) {
                DesktopCompatBanner(
                    assessment = DesktopCompatibilityAssessment(action = action, serverVersion = "2.30.1"),
                    hostName = "MacBook Pro",
                    lang = language,
                    onOpenGuide = { guides += 1 },
                    onRetry = { retries += 1 },
                    onDismiss = { dismissals += 1 },
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertOneButton(label: String) {
        composeRule.onNodeWithTag("banner-desktop-version-compat").assertIsDisplayed()
        composeRule.onNodeWithText(label).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-compat-banner-action").performClick()
    }

    private val olderDesktop = DesktopCompatibilityAction.RecommendDesktopUpgrade(
        serverVersion = "2.30.1",
        missingCapabilities = emptyList(),
    )

    @Test
    fun `an older computer offers the steps, and the banner can be closed`() {
        show(olderDesktop)
        assertOneButton("How to update")
        assertEquals(1, guides)
        // The button leads there already.
        composeRule.onNodeWithTag(WORDS).assert(hasClickAction().not())
        composeRule.onNode(hasTestTag("btn-compat-banner-dismiss") and hasContentDescription("Close")).performClick()
        assertEquals(1, dismissals)
    }

    @Test
    fun `a newer computer offers the update of PocketIon`() {
        show(DesktopCompatibilityAction.RecommendMobileUpgrade("9.0.0", latestAppVersion = "0.2.0", triggerError = "501"))
        assertOneButton("Update PocketIon")
        assertEquals(1, guides)
    }

    @Test
    fun `an unknown version offers Retry, and its words lead to the versions, in Chinese too`() {
        show(DesktopCompatibilityAction.VerifyBothSides(serverVersion = null, errorSummary = "404"), AppLanguage.ZH_HANS)
        assertOneButton("重试")
        assertEquals(1, retries)
        assertEquals(0, guides)
        composeRule.onNodeWithTag(WORDS)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        assertEquals(1, guides)
        assertEquals(1, retries)
    }

    private companion object {
        const val WORDS = "banner-desktop-version-compat-open"
    }
}
