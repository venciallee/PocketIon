package dev.antigravity.android.ui.pairing

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CloudRelaySignInPage.Stage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The sign-in page as pictures, to lay beside the boards. Google's page is a drawing that nobody can take for it. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class SignInPagePicturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun take(
        name: String,
        stage: Stage,
        dark: Boolean = true,
        language: AppLanguage = AppLanguage.ENGLISH,
        fontScale: Float = 1f,
        reducedMotion: Boolean = false,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = dark, language = language, reducedMotionOverride = reducedMotion) {
                    SignInPageFrame(
                        stage = stage,
                        address = if (stage == Stage.PAGE) "accounts.google.com" else "antigravity.google.com",
                        progress = 0.35f,
                        isLoading = stage != Stage.PAGE,
                        computer = "MacBook Pro",
                        failureCode = "-2",
                        actions = SignInPageActions(),
                    ) { DrawnPage() }
                }
            }
        }
        composeRule.waitForIdle()
        captureScreenRoboImage("build/outputs/android_ue/12-$name.png")
    }

    @Test fun openingDark() = take("opening-dark", Stage.OPENING)
    @Test fun openingLight() = take("opening-light", Stage.OPENING, dark = false)
    @Test fun stillOpeningDark() = take("still-opening-dark", Stage.STILL_OPENING)
    @Test fun stillOpeningLight() = take("still-opening-light", Stage.STILL_OPENING, dark = false)
    @Test fun pageDark() = take("page-dark", Stage.PAGE)
    @Test fun pageLight() = take("page-light", Stage.PAGE, dark = false)
    @Test fun returningDark() = take("returning-dark", Stage.RETURNING)
    @Test fun returningLight() = take("returning-light", Stage.RETURNING, dark = false)
    @Test fun signedInDark() = take("signed-in-dark", Stage.SIGNED_IN)
    @Test fun signedInLight() = take("signed-in-light", Stage.SIGNED_IN, dark = false)
    @Test fun continueDark() = take("continue-dark", Stage.SIGNED_IN_CONTINUE)
    @Test fun continueLight() = take("continue-light", Stage.SIGNED_IN_CONTINUE, dark = false)
    @Test fun unreachableDark() = take("unreachable-dark", Stage.UNREACHABLE)
    @Test fun unreachableLight() = take("unreachable-light", Stage.UNREACHABLE, dark = false)
    @Test fun openingChinese() = take("opening-zh", Stage.OPENING, language = AppLanguage.ZH_HANS)
    @Test fun unreachableLarge() = take("unreachable-200", Stage.UNREACHABLE, dark = false, fontScale = 2f)
    @Test fun openingLarge() = take("opening-200", Stage.OPENING, fontScale = 2f)
    @Test fun openingReducedMotion() = take("opening-reduced", Stage.OPENING, reducedMotion = true)

    @Composable
    private fun DrawnPage() {
        Column(
            modifier = Modifier.fillMaxSize().background(Color.White).padding(horizontal = 24.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text("A page from the web", color = Color.Black, fontSize = 24.sp)
            Box(Modifier.fillMaxWidth().height(56.dp).border(1.dp, Color.Gray))
        }
    }
}
