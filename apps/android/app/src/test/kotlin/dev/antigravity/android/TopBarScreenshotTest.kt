package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every use of the one top bar, light and dark, with normal and with the largest text, which needs a longer picture. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class TopBarScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(fileName: String, darkTheme: Boolean, fontScale: Float, height: Dp = 915.dp) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(modifier = Modifier.size(width = 412.dp, height = height)) {
                    AntigravityAppRoot(
                        coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                        initialShowcaseScene = AndroidShowcaseScene.TOP_BAR,
                        darkThemeOverride = darkTheme,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val end = composeRule.onNodeWithTag("top-bar-sample-8").getUnclippedBoundsInRoot().bottom
        assertTrue("The last bar ends at $end, the picture at $height", end <= height)
        composeRule.onRoot().captureRoboImage("build/outputs/android_ue/$fileName.png")
    }

    @Test
    fun capture_UE18_TOP_BAR_LIGHT_100() = capture("UE18_TOP_BAR_LIGHT_100", darkTheme = false, fontScale = 1f)

    @Test
    fun capture_UE18_TOP_BAR_DARK_100() = capture("UE18_TOP_BAR_DARK_100", darkTheme = true, fontScale = 1f)

    @Test
    @Config(qualifiers = "w412dp-h1600dp-xxhdpi")
    fun capture_UE18_TOP_BAR_LIGHT_200() = capture("UE18_TOP_BAR_LIGHT_200", darkTheme = false, fontScale = 2f, height = 1600.dp)

    @Test
    @Config(qualifiers = "w412dp-h1600dp-xxhdpi")
    fun capture_UE18_TOP_BAR_DARK_200() = capture("UE18_TOP_BAR_DARK_200", darkTheme = true, fontScale = 2f, height = 1600.dp)
}
