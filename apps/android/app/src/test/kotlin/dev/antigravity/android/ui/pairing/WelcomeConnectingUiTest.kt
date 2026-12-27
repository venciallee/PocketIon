package dev.antigravity.android.ui.pairing

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.antigravity.android.core.ui.components.TurningBrandRing
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Welcome while it connects to a computer, and the ring that turns there and on the sign-in page. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class WelcomeConnectingUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var cancelled = 0

    private fun show(
        hostName: String? = "MacBook Pro",
        dark: Boolean = true,
        language: AppLanguage = AppLanguage.ENGLISH,
        fontScale: Float = 1f,
        reducedMotion: Boolean = false,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = dark, language = language, reducedMotionOverride = reducedMotion) {
                    WelcomeAndPairingScreen(
                        isConnecting = true,
                        hostName = hostName,
                        onCancelConnecting = { cancelled += 1 },
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun picture(name: String) = captureScreenRoboImage("build/outputs/android_ue/$name.png")

    @Test
    fun itSaysToWhichComputerAndCancelStops() {
        show()
        composeRule.onNodeWithTag("welcome-connecting-card").assertIsDisplayed()
        composeRule.onNodeWithText("Connecting to MacBook Pro").assertIsDisplayed()
        // The ring of the tile is the only one.
        composeRule.onNodeWithTag("ring-under-still-mark").assertDoesNotExist()
        val cancel = composeRule.onNodeWithTag("btn-welcome-cancel-connecting").assertIsDisplayed()
        val target = cancel.fetchSemanticsNode().touchBoundsInRoot
        assertTrue("$target", target.height >= 48f * 2)
        cancel.performClick()
        composeRule.runOnIdle { assertEquals(1, cancelled) }
        picture("12-welcome-dark")
    }

    @Test
    fun theMarkAndTheWordsStayWhereTheyAreWhenConnectingBegins() {
        var isConnecting by mutableStateOf(false)
        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = AppLanguage.ENGLISH) {
                WelcomeAndPairingScreen(isConnecting = isConnecting, hostName = "MacBook Pro")
            }
        }
        val words = listOf("PocketIon", UeWords.welcomeLine(AppLanguage.ENGLISH))
        fun places() = words.map { composeRule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        val before = places()
        composeRule.onNodeWithTag("btn-welcome-get-started").assertIsDisplayed()

        composeRule.runOnIdle { isConnecting = true }
        composeRule.onNodeWithTag("welcome-connecting-card").assertIsDisplayed()
        assertEquals(before, places())
    }

    @Test
    fun aComputerWithoutANameIsYours() {
        show(hostName = "0f0f0f0f-1a1a-2b2b-3c3c-4d4d4d4d4d4d", dark = false)
        composeRule.onNodeWithText("Connecting to your computer").assertIsDisplayed()
    }

    @Test
    fun light() {
        show(dark = false)
        picture("12-welcome-light")
    }

    @Test
    fun inChinese() {
        show(language = AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("正在连接 MacBook Pro").assertIsDisplayed()
        composeRule.onNodeWithText("取消").assertIsDisplayed()
    }

    @Test
    fun largeTextLeavesTheComputerAndCancelOnTheScreen() {
        show(hostName = "MacBook Pro in the study", fontScale = 2f)
        composeRule.onNodeWithText("Connecting to MacBook Pro in the study").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-cancel-connecting").assertIsDisplayed()
        picture("12-welcome-200")
    }

    @Test
    fun withReducedMotionTheTileStandsStillAndTheUsualRingShows() {
        show(reducedMotion = true)
        composeRule.onNodeWithTag("ring-under-still-mark", useUnmergedTree = true).assertExists()
        picture("12-welcome-reduced")
    }

    // The ring

    private var angle: () -> Float = { -1f }
    private var compositions = 0
    private var isTurning by mutableStateOf(true)

    private fun showRing(reducedMotion: Boolean) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AntigravityTheme(darkTheme = true, reducedMotionOverride = reducedMotion) {
                TurningBrandRing(turning = isTurning) {
                    angle = it
                    SideEffect { compositions += 1 }
                }
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
    }

    /** With the clock stopped nobody else says that the state has changed. */
    private fun turn(on: Boolean) = composeRule.runOnUiThread {
        isTurning = on
        Snapshot.sendApplyNotifications()
    }

    private fun angles(ms: Int): List<Float> = List(ms / 16) {
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.runOnUiThread { angle() }
    }

    @Test
    fun theRingTurnsRoundAfterRoundAndComposesNothing() {
        showRing(reducedMotion = false)
        val before = compositions
        val seen = angles(2 * UeSpec.Motion.SignIn.ROUND + 200)
        assertTrue("nearly all the way round: ${seen.max()}", seen.max() > 350f)
        val starts = seen.zipWithNext().count { (earlier, later) -> later < earlier }
        assertEquals("it starts again after each round", 2, starts)
        assertEquals("composed for the turning", before, compositions)
    }

    @Test
    fun theRingGoesOnToTheEndOfItsRound() {
        showRing(reducedMotion = false)
        val last = angles(UeSpec.Motion.SignIn.ROUND + 200).last()
        assertTrue("on its way: $last", last > 0f)
        turn(on = false)
        val rest = angles(UeSpec.Motion.SignIn.ROUND + 200)
        val way = rest.takeWhile { it > 0f }
        assertTrue("it never goes back: $way", way.isNotEmpty() && (listOf(last) + way).zipWithNext().all { (a, b) -> b > a })
        assertTrue("nearly all the way round: ${way.last()}", way.last() > 350f)
        assertEquals("then it rests", listOf(0f), rest.drop(way.size).distinct())

        turn(on = true)
        assertTrue("it turns again", angles(320).last() > 0f)
    }

    @Test
    fun withReducedMotionTheRingStandsStill() {
        showRing(reducedMotion = true)
        assertEquals(listOf(0f), angles(UeSpec.Motion.SignIn.ROUND).distinct())
    }
}
