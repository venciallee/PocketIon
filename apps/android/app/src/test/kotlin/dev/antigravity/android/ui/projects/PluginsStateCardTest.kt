package dev.antigravity.android.ui.projects

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.SheetListFailure
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Why no plugins are listed, with advice that helps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PluginsStateCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var retries = 0
    private var signIns = 0

    private fun show(phase: CustomizationsLoadPhase, failure: SheetListFailure? = null, language: AppLanguage = AppLanguage.ENGLISH) =
        composeRule.setContent {
            AntigravityTheme(language = language) {
                CompositionLocalProvider(LocalGoogleSignIn provides { signIns += 1 }) {
                    CustomizationsStateCard(phase, "MacBook Pro", failure, isCloudProject = false, isRetrying = false, onRetry = { retries += 1 })
                }
            }
        }

    @Test
    fun `an expired Google sign-in leads to the sign-in, also when the computer looks offline`() {
        show(CustomizationsLoadPhase.DISCONNECTED, REFUSED.copy(isHostRefusal = false))
        composeRule.onNodeWithText("Couldn’t load plugins").assertIsDisplayed()
        composeRule.onNodeWithText("Your Google sign-in has expired. Sign in again, then retry.").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Google").performClick()
        assertEquals(1, signIns)
        assertEquals(0, retries)
    }

    @Test
    fun `a computer that refused is where to sign in`() {
        show(CustomizationsLoadPhase.ERROR, REFUSED)
        composeRule.onNodeWithText("MacBook Pro refused access").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in again on MacBook Pro, then retry.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-retry-customizations").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `an error is said in words`() {
        show(CustomizationsLoadPhase.ERROR, SheetListFailure(SheetListFailure.Kind.OTHER, "HTTP 500"))
        composeRule.onNodeWithText("MacBook Pro answered with an error.").assertIsDisplayed()
    }

    @Test
    fun `without plugins it says where they are added`() {
        show(CustomizationsLoadPhase.LOADED, language = AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("还没有插件").assertIsDisplayed()
        composeRule.onNodeWithText("请在 MacBook Pro 的 Antigravity 中添加。").assertIsDisplayed()
    }

    private companion object {
        val REFUSED = SheetListFailure(SheetListFailure.Kind.SIGN_IN)
    }
}
