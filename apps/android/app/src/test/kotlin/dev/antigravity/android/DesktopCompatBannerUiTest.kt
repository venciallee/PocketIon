package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.DesktopCompatBanner
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The banner about the version of Antigravity on the computer: one button for each case, the rest behind a long press. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class DesktopCompatBannerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var guides = 0
    private var retries = 0
    private var dismissals = 0

    private fun show(action: DesktopCompatibilityAction, language: AppLanguage = AppLanguage.ENGLISH) {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityTheme(language = language) { AppToastTestHost(coordinator) { Banner(action, language) } }
        }
        composeRule.waitForIdle()
    }

    @Composable
    private fun Banner(action: DesktopCompatibilityAction, language: AppLanguage) {
        val toast = LocalPocketIonToast.current
        DesktopCompatBanner(
            assessment = DesktopCompatibilityAssessment(action = action, serverVersion = "2.30.1"),
            hostName = "MacBook Pro",
            lang = language,
            onOpenGuide = { guides += 1 },
            onRetry = { retries += 1 },
            onCopyDiagnostics = toast::showCopied,
            onDismiss = { dismissals += 1 },
        )
    }

    private fun assertOneButton(label: String) {
        composeRule.onNodeWithTag("banner-desktop-version-compat").assertIsDisplayed()
        composeRule.onNodeWithText(label).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-compat-banner-action").performClick()
        composeRule.onNodeWithText("Copy diagnostics").assertDoesNotExist()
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
        composeRule.onNodeWithTag("btn-compat-banner-dismiss").performClick()
        assertEquals(1, dismissals)
    }

    @Test
    fun `a newer computer offers the update of PocketIon`() {
        show(DesktopCompatibilityAction.RecommendMobileUpgrade("9.0.0", maxVerifiedVersion = "2.40.0", triggerError = null))
        assertOneButton("Update PocketIon")
        assertEquals(1, guides)
    }

    @Test
    fun `an unknown version offers Retry, in Chinese too`() {
        show(DesktopCompatibilityAction.VerifyBothSides(serverVersion = null, errorSummary = "404"), AppLanguage.ZH_HANS)
        assertOneButton("重试")
        assertEquals(1, retries)
        assertEquals(0, guides)
    }

    @Test
    fun `the diagnostics are copied from a long press or by TalkBack, and the toast says so`() {
        show(olderDesktop)
        val text = composeRule.onNode(hasText("MacBook Pro has Antigravity 2.30.1"))
        val spoken = text.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Copy diagnostics"), spoken.map { it.label })

        text.performTouchInput { longClick() }
        composeRule.onNodeWithText("Copy diagnostics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed()
        composeRule.onNodeWithText("Copied").assertIsDisplayed()
    }
}
