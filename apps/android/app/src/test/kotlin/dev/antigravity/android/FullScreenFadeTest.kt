package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The window with [tag] as it draws itself, without what is behind it. */
private fun drawing(rule: ComposeContentTestRule, tag: String): Bitmap {
    val view = (rule.onNodeWithTag(tag).fetchSemanticsNode().root as ViewRootForTest).view
    val screen = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    rule.runOnUiThread { view.draw(Canvas(screen)) }
    return screen
}

/** How opaque the middle of the window with [tag] is, from 0 to 255. */
internal fun middleAlpha(rule: ComposeContentTestRule, tag: String): Int =
    drawing(rule, tag).let { it.getPixel(it.width / 2, it.height * 3 / 4) ushr 24 }

/** "Remove animations" sets the animator scale of the phone to 0. The fade in place of the movement keeps its 200 ms. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class FullScreenFadeTest {

    @get:Rule
    val composeRule = createComposeRule(
        effectContext = object : MotionDurationScale {
            override val scaleFactor = 0f
        },
    )

    private fun exists(tag: String): Boolean =
        composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    /** Frame by frame first, because what a tap asks for starts there. These frames are part of [millis]. */
    private fun tapAndWait(tag: String, millis: Long) {
        composeRule.onNodeWithTag(tag).performClick()
        val tappedAt = composeRule.mainClock.currentTime
        repeat(3) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }
        val left = millis - (composeRule.mainClock.currentTime - tappedAt)
        if (left > 0) advance(left)
    }

    private fun advance(millis: Long) {
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    private fun show(reducedMotion: Boolean) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true, reducedMotionOverride = reducedMotion) {
                Box { PocketIonMarkdownContentView(markdown = WIDE) }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
    }

    @Test
    fun underReduceMotionTheWholeTableFadesInAndOut() {
        show(reducedMotion = true)
        tapAndWait("markdown-table-expand", millis = 100)
        val opening = middleAlpha(composeRule, FULL_SCREEN)
        assertTrue("half way in: $opening", opening in 20..235)
        advance(200)
        assertEquals(255, middleAlpha(composeRule, FULL_SCREEN))

        tapAndWait("markdown-table-close", millis = 100)
        assertTrue("still there after 100 ms", exists(FULL_SCREEN))
        val closing = middleAlpha(composeRule, FULL_SCREEN)
        assertTrue("half way out: $closing", closing in 20..235)
        advance(200)
        assertFalse("gone after 200 ms", exists(FULL_SCREEN))
    }

    /** That the scale of this test reaches the screen: what follows it is there and gone at once. */
    @Test
    fun aMovementFollowsTheAnimatorScale() {
        show(reducedMotion = false)
        tapAndWait("markdown-table-expand", millis = 0)
        assertEquals(255, middleAlpha(composeRule, FULL_SCREEN))
        tapAndWait("markdown-table-close", millis = 0)
        assertFalse(exists(FULL_SCREEN))
    }

    /** `v2-and-table-full`: rows end at the margin of the page, and they have faded out there instead of being cut off. */
    @Test
    fun theFadeEndsAtTheMarginOfThePage() {
        show(reducedMotion = false)
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("markdown-table-expand").performClick()
        composeRule.waitForIdle()
        val row = composeRule.onNodeWithTag("markdown-table-full-row-0").fetchSemanticsNode().boundsInRoot
        val page = drawing(composeRule, FULL_SCREEN)

        /** How much the line under the row differs from the page, that far from the right edge. */
        fun line(fromRight: Dp): Int = with(composeRule.density) {
            val x = page.width - fromRight.roundToPx()
            val greens = (row.bottom.toInt() - 4.dp.roundToPx() until row.bottom.toInt()).map { page.getPixel(x, it) shr 8 and 0xFF }
            greens.max() - greens.min()
        }
        assertTrue("there before the fade: ${line(60.dp)}", line(60.dp) > 4)
        assertTrue("gone at the margin: ${line(17.dp)} of ${line(60.dp)}", line(17.dp) * 4 <= line(60.dp))

        /** How much the line under the row differs from the page, that far from the left edge. */
        fun leftLine(fromLeft: Dp, bitmap: Bitmap): Int = with(composeRule.density) {
            val x = fromLeft.roundToPx()
            val greens = (row.bottom.toInt() - 4.dp.roundToPx() until row.bottom.toInt()).map { bitmap.getPixel(x, it) shr 8 and 0xFF }
            greens.max() - greens.min()
        }
        assertTrue("no left fade at start: ${leftLine(17.dp, page)}", leftLine(17.dp, page) > 4)

        composeRule.onNodeWithTag("markdown-table-full-row-0").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        val scrolled = drawing(composeRule, FULL_SCREEN)
        assertTrue("there past the left fade: ${leftLine(60.dp, scrolled)}", leftLine(60.dp, scrolled) > 4)
        assertTrue(
            "left fade gone at the margin: ${leftLine(17.dp, scrolled)} of ${leftLine(60.dp, scrolled)}",
            leftLine(17.dp, scrolled) * 4 <= leftLine(60.dp, scrolled),
        )
    }

    private companion object {
        const val FULL_SCREEN = "markdown-table-full-screen"

        val WIDE = """
            | Tenant | Rate | Burst | p50 | p95 | p99 | 429s | Errors |
            |---|---:|---:|---:|---:|---:|---:|---:|
            | acme | 2,000/s | 400 | 1.2 ms | 2.6 ms | 3.1 ms | 0.4% | 0 |
            | globex | 500/s | 100 | 1.0 ms | 1.9 ms | 2.4 ms | 0.1% | 0 |
        """.trimIndent()
    }
}
