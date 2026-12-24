package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every use of the one top bar, light and dark, with normal and with the largest text. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class TopBarScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(fileName: String, darkTheme: Boolean, fontScale: Float) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(modifier = Modifier.size(width = 412.dp, height = 915.dp)) {
                    AntigravityAppRoot(
                        coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                        initialShowcaseScene = AndroidShowcaseScene.TOP_BAR,
                        darkThemeOverride = darkTheme,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/android_ue/$fileName.png")
    }

    @Test
    fun capture_UE18_TOP_BAR_LIGHT_100() = capture("UE18_TOP_BAR_LIGHT_100", darkTheme = false, fontScale = 1f)

    @Test
    fun capture_UE18_TOP_BAR_DARK_100() = capture("UE18_TOP_BAR_DARK_100", darkTheme = true, fontScale = 1f)

    @Test
    fun capture_UE18_TOP_BAR_LIGHT_200() = capture("UE18_TOP_BAR_LIGHT_200", darkTheme = false, fontScale = 2f)

    @Test
    fun capture_UE18_TOP_BAR_DARK_200() = capture("UE18_TOP_BAR_DARK_200", darkTheme = true, fontScale = 2f)
}
