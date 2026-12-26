package dev.antigravity.android

import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Someone who switched animations off in Android's settings: Compose then gets a duration scale of 0, and so does Material. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PocketIonSheetWithoutAnimationsTest {
    @get:Rule
    val composeRule = createComposeRule(NoAnimations)

    @Test
    fun `the sheet is in its place at once`() {
        val (soon, atRest) = composeRule.sheetTopSoonAndAtRest()
        assertEquals("the sheet still moved", atRest, soon!!, 0.6f)
    }

    private object NoAnimations : MotionDurationScale {
        override val scaleFactor = 0f
    }
}

/** The same with animations, so that the test above can't pass without measuring anything. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PocketIonSheetWithAnimationsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `the sheet is on its way up`() {
        val (soon, atRest) = composeRule.sheetTopSoonAndAtRest()
        assertTrue("$soon is already at $atRest", soon == null || soon > atRest + 1f)
    }
}

private const val FEW_FRAMES = 6

/** Where the sheet's handle is a few frames after it was opened (null: not there yet), and where it stays. */
private fun ComposeContentTestRule.sheetTopSoonAndAtRest(): Pair<Float?, Float> {
    mainClock.autoAdvance = false
    setContent { AntigravityTheme(darkTheme = true) { SampleBranchesSheet(onDismiss = {}) } }
    repeat(FEW_FRAMES) { mainClock.advanceTimeByFrame() }
    val isThere = onAllNodesWithTag("sheet-handle", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    val soon = if (isThere) handleTop() else null
    mainClock.autoAdvance = true
    mainClock.advanceTimeBy(1_000)
    waitForIdle()
    return soon to handleTop()
}

private fun ComposeContentTestRule.handleTop(): Float =
    onNodeWithTag("sheet-handle", useUnmergedTree = true).getUnclippedBoundsInRoot().top.value
