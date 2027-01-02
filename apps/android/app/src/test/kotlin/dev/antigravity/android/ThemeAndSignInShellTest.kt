package dev.antigravity.android

import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies day/night `Theme.Antigravity` attributes and `MainActivity` native window background
 * parity so Light mode never falls back to a dark Material theme or dark system bar defaults.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ThemeAndSignInShellTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun resolveBooleanAttr(context: Context, attrId: Int): Boolean {
        val value = TypedValue()
        assertTrue("Expected attribute $attrId to resolve", context.theme.resolveAttribute(attrId, value, true))
        return value.data != 0
    }

    @Test
    fun lightModeThemeResolvesLightMaterialAndLightSystemBars() {
        val themed = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.Theme_Antigravity)
        assertTrue("Light mode Theme.Antigravity should set isLightTheme=true", resolveBooleanAttr(themed, android.R.attr.isLightTheme))
        assertTrue(
            "Light mode Theme.Antigravity should set windowLightStatusBar=true",
            resolveBooleanAttr(themed, android.R.attr.windowLightStatusBar),
        )
        assertTrue(
            "Light mode Theme.Antigravity should set windowLightNavigationBar=true",
            resolveBooleanAttr(themed, android.R.attr.windowLightNavigationBar),
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-night-xhdpi")
    fun darkModeThemeResolvesDarkMaterialAndDarkSystemBars() {
        val themed = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.Theme_Antigravity)
        assertFalse("Night mode Theme.Antigravity should set isLightTheme=false", resolveBooleanAttr(themed, android.R.attr.isLightTheme))
        assertFalse(
            "Night mode Theme.Antigravity should set windowLightStatusBar=false",
            resolveBooleanAttr(themed, android.R.attr.windowLightStatusBar),
        )
        assertFalse(
            "Night mode Theme.Antigravity should set windowLightNavigationBar=false",
            resolveBooleanAttr(themed, android.R.attr.windowLightNavigationBar),
        )
    }

    @Test
    fun mainActivityLightModeWindowBackgroundMatchesLightCanvas() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppGraph.launchGate.processStarted(isForPage = false)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("pocketion://showcase/welcome?appearance=light"))
            .setClass(context, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            composeRule.waitForIdle()
            scenario.onActivity { activity ->
                val expected = AntigravityDesignTokens.extendedColors(darkTheme = false).canvasObsidian.toArgb()
                val bg = activity.window.decorView.background as? ColorDrawable
                assertNotNull("Expected ColorDrawable window background", bg)
                assertEquals("Window background should match light canvas", expected, bg!!.color)
            }
        }
    }
}
