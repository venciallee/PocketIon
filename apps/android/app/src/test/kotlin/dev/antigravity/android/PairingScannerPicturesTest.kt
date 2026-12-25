package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.pairing.PairingScannerActions
import dev.antigravity.android.ui.pairing.PairingScannerPage
import dev.antigravity.android.ui.pairing.PairingScannerState
import dev.antigravity.android.ui.pairing.WelcomeAndPairingScreen
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.PairingScan
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of the scanner in every state, at the size of the boards (`docs/ue/android/v2-and-qr-scan*.png`): both
 * themes, English and Chinese, and text at 200 %. They are written to `build/outputs/android_pairing/`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PairingScannerPicturesTest(private val look: Look) {

    /** One way to look at the page. */
    enum class Look(val isDark: Boolean, val language: AppLanguage, val textScale: Float) {
        DARK(isDark = true, language = AppLanguage.ENGLISH, textScale = 1f),
        LIGHT(isDark = false, language = AppLanguage.ENGLISH, textScale = 1f),
        DARK_CHINESE(isDark = true, language = AppLanguage.ZH_HANS, textScale = 1f),
        LIGHT_LARGE(isDark = false, language = AppLanguage.ENGLISH, textScale = 2f),
        LIGHT_CHINESE_LARGE(isDark = false, language = AppLanguage.ZH_HANS, textScale = 2f),
    }

    @get:Rule
    val composeRule = createComposeRule()

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String, content: @Composable () -> Unit) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = look.isDark, language = look.language, reducedMotionOverride = true) {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, look.textScale),
                    content = content,
                )
            }
        }
        composeRule.waitForIdle()
        captureScreenRoboImage("build/outputs/android_pairing/$name-${look.name.lowercase()}.png")
    }

    private fun capturePage(name: String, state: PairingScannerState) = capture(name) {
        PairingScannerPage(state = state, actions = PairingScannerActions())
    }

    @Test
    fun scanning() = capturePage("scan", PairingScannerState(hasTorch = true))

    @Test
    fun foreignCode() = capturePage(
        "foreign",
        PairingScannerState(hasTorch = true, scan = PairingScan(notice = PairingScan.Notice.FOREIGN_CODE)),
    )

    @Test
    fun noNetwork() = capturePage(
        "offline",
        PairingScannerState(
            hasTorch = true,
            scan = PairingScan(code = "pocketion://pair", notice = PairingScan.Notice.NO_NETWORK),
        ),
    )

    @Test
    fun noCamera() = capturePage("no-camera", PairingScannerState(hasCamera = false, isLinkExpanded = true))

    @Test
    fun noCameraAndNoNetwork() = capturePage(
        "no-camera-offline",
        PairingScannerState(
            hasCamera = false,
            isLinkExpanded = true,
            link = "https://antigravity.google.com/r/11111111",
            scan = PairingScan(
                code = "pocketion://pair",
                notice = PairingScan.Notice.NO_NETWORK,
                source = PairingScan.Source.LINK,
            ),
        ),
    )

    @Test
    fun noCameraAndThePictureHasNoCode() = capturePage(
        "no-camera-picture",
        PairingScannerState(
            hasCamera = false,
            scan = PairingScan(
                notice = PairingScan.Notice.PICTURE_WITHOUT_CODE,
                source = PairingScan.Source.PICTURE,
            ),
        ),
    )

    @Test
    fun welcome() = capture("welcome-connect") { WelcomeAndPairingScreen(initialShowConnectSheet = true) }

    @Test
    fun welcomeWithAnExpiredLink() = capture("welcome-expired") {
        WelcomeAndPairingScreen(initialShowConnectSheet = true, isSessionExpired = true)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks(): List<Array<Any>> = Look.entries.map { arrayOf(it) }
    }
}
