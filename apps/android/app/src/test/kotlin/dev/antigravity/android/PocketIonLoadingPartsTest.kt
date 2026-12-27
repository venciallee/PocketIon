package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonLoadingContent
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonWaitingRoom
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.components.rememberPocketIonLoadingState
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** How a wait goes on, with a clock the test sets: nothing, bars, what is going on, a way out. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class PocketIonLoadingPartsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var isWaiting by mutableStateOf(true)
    private var tries = 0
    private var startedAtMs = 0L
    private lateinit var page: View

    private fun show(reducedMotion: Boolean = false, content: @Composable () -> Unit) {
        composeRule.mainClock.autoAdvance = false
        startedAtMs = composeRule.mainClock.currentTime
        composeRule.setContent {
            page = LocalView.current
            AntigravityTheme(darkTheme = true, reducedMotionOverride = reducedMotion) {
                Column(Modifier.width(412.dp).background(LocalPocketIonStyle.current.colors.canvasObsidian)) { content() }
            }
        }
    }

    private fun showList(atOnce: Boolean = false) = show {
        PocketIonLoadingContent(
            isLoading = isWaiting,
            atOnce = atOnce,
            says = SAYS,
            wayOut = PocketIonWayOut("Retry") { tries += 1 },
            placeholder = { PocketIonSkeletonListCard(label = "branches", lines = 1, hasLead = false) },
        ) { Text("main", Modifier.testTag(CONTENT)) }
    }

    /** One frame. The clock stands still, so nothing else tells the page that a state has changed. */
    private fun frame() {
        composeRule.runOnUiThread { Snapshot.sendApplyNotifications() }
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun forward(ms: Long) {
        composeRule.mainClock.advanceTimeBy(ms - FRAME_MS)
        frame()
    }

    /** Goes to [ms] after the page came. */
    private fun at(ms: Long) = forward(startedAtMs + ms - composeRule.mainClock.currentTime)

    private fun answers() {
        composeRule.runOnUiThread { isWaiting = false }
        frame()
    }

    private fun exists(tag: String) =
        composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun assertShows(vararg tags: String) =
        assertEquals("after ${composeRule.mainClock.currentTime - startedAtMs} ms", tags.toList(), ALL.filter(::exists))

    @Test
    fun `nothing for 300 ms, then bars, then what is going on, then a way out`() {
        showList()
        at(ms = 280)
        assertShows()
        at(ms = 350)
        assertShows(BARS)
        at(ms = 1_980)
        assertShows(BARS)
        at(ms = 2_050)
        assertShows(BARS, LINE)
        composeRule.onNode(hasText(SAYS)).assertExists()
        at(ms = 9_980)
        assertShows(BARS, LINE)
        at(ms = 10_050)
        assertShows(BARS, LINE, WAY_OUT)
    }

    @Test
    fun `what comes within 300 ms never showed bars`() {
        showList()
        at(ms = 200)
        answers()
        repeat(60) {
            assertShows(CONTENT)
            frame()
        }
    }

    @Test
    fun `bars that have come stay for half a second`() {
        showList()
        at(ms = 420)
        assertShows(BARS)
        answers()
        at(ms = 780)
        assertShows(BARS)
        at(ms = 860)
        assertShows(CONTENT)
    }

    @Test
    fun `what comes after they stood for long enough is there at once`() {
        showList()
        at(ms = 1_500)
        answers()
        frame()
        assertShows(CONTENT)
    }

    @Test
    fun `what is there stays until the bars come`() {
        isWaiting = false
        showList()
        frame()
        assertShows(CONTENT)
        composeRule.runOnUiThread { isWaiting = true }
        repeat(12) {
            frame()
            assertShows(CONTENT)
        }
        answers()
        repeat(40) {
            assertShows(CONTENT)
            frame()
        }

        composeRule.runOnUiThread { isWaiting = true }
        frame()
        forward(400)
        assertShows(BARS)
    }

    @Test
    fun `in a sheet they are there at once`() {
        showList(atOnce = true)
        assertShows(BARS)
        at(ms = 100)
        answers()
        at(ms = 470)
        assertShows(BARS)
        at(ms = 560)
        assertShows(CONTENT)
    }

    /** A conversation, and then another one on the same page. */
    @Test
    fun `something else to wait for has a wait of its own`() {
        var awaited by mutableStateOf("one conversation")
        show {
            val loading = rememberPocketIonLoadingState(isLoading = isWaiting, of = awaited)
            if (loading.isWaiting) {
                PocketIonWaitingRoom(loading = loading, says = SAYS) {
                    PocketIonSkeletonListCard(label = "branches", lines = 1, hasLead = false)
                }
            } else {
                Text("main", Modifier.testTag(CONTENT))
            }
        }
        at(ms = 2_050)
        assertShows(BARS, LINE)

        composeRule.runOnUiThread { awaited = "another conversation" }
        frame()
        assertShows()
        forward(250)
        assertShows()
        forward(100)
        assertShows(BARS)
    }

    @Test
    fun `the way out is taken once, and then the wait begins again`() {
        showList()
        at(ms = 10_050)
        composeRule.onNodeWithTag(WAY_OUT).performClick()
        repeat(3) { frame() }
        assertEquals(1, tries)
        assertShows(BARS)
        forward(1_800)
        assertShows(BARS, LINE)
        forward(8_000)
        assertShows(BARS, LINE, WAY_OUT)
    }

    @Test
    fun `a button that works keeps its size and takes no second tap`() {
        var isWorking by mutableStateOf(false)
        show {
            PocketIonSecondaryButton(
                text = "Retry",
                onClick = {
                    tries += 1
                    isWorking = true
                },
                isLoading = isWorking,
                modifier = Modifier.testTag(BUTTON),
            )
        }
        val before = composeRule.onNodeWithTag(BUTTON).getUnclippedBoundsInRoot()
        composeRule.onNodeWithTag(BUTTON).performClick()
        frame()
        forward(1_000)

        composeRule.onNodeWithTag(BUTTON).assertIsNotEnabled().assert(hasText("Retry")).assert(hasStateDescription("Retrying"))
        assertEquals("size", before, composeRule.onNodeWithTag(BUTTON).getUnclippedBoundsInRoot())
        composeRule.onNodeWithTag(BUTTON).performClick()
        frame()
        assertEquals(1, tries)
    }

    private fun pixels(): IntArray = composeRule.runOnIdle {
        val picture = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        page.draw(Canvas(picture))
        IntArray(page.width * page.height).also { picture.getPixels(it, 0, page.width, 0, 0, page.width, page.height) }
    }

    /** Whether a second look, a third of a turn later, sees the same picture. */
    private fun standsStill(): Boolean {
        at(ms = 600)
        val before = pixels()
        forward(350)
        return before.contentEquals(pixels())
    }

    @Test
    fun `under Reduce Motion a ring goes on turning`() {
        show(reducedMotion = true) { PocketIonBrandRingSpinner() }
        assertFalse("the ring stands still", standsStill())
    }

    @Test
    fun `under Reduce Motion bars don't shimmer`() {
        show(reducedMotion = true) { PocketIonSkeletonListCard(label = "branches", lines = 2, hasLead = true) }
        assertTrue("the bars shimmer", standsStill())
    }

    @Test
    fun `otherwise bars shimmer`() {
        show { PocketIonSkeletonListCard(label = "branches", lines = 2, hasLead = true) }
        assertFalse("the bars stand still", standsStill())
    }

    private companion object {
        const val FRAME_MS = 16L
        const val SAYS = "Connecting to MacBook Pro"
        const val CONTENT = "content"
        const val BUTTON = "button"
        const val BARS = "loading-bars"
        const val LINE = "loading-says"
        const val WAY_OUT = "btn-loading-way-out"
        val ALL = listOf(CONTENT, BARS, LINE, WAY_OUT)
    }
}
