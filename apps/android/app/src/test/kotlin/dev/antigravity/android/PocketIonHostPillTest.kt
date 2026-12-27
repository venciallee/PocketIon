package dev.antigravity.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.components.PocketIonHostMark
import dev.antigravity.android.core.ui.components.PocketIonHostPill
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.hostPillMark
import dev.antigravity.android.ui.hostPillWord
import dev.antigravity.android.ui.hostStatusSlot
import dev.antigravity.android.ui.steadyHostPillWords
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusReason
import dev.antigravity.shared.domain.HostStatusShown
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The capsule of a computer: what of it moves, for how long, and what never does. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class PocketIonHostPillTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var shown by mutableStateOf(HostStatusShown(HostShown.ONLINE))
    private var allowsHalo by mutableStateOf(true)
    private var textSize by mutableStateOf(1f)
    private lateinit var measurer: TextMeasurer

    @Composable
    private fun Pill(shown: HostStatusShown, name: String, lang: AppLanguage = AppLanguage.ENGLISH, modifier: Modifier = Modifier) {
        PocketIonHostPill(
            name = if (shown.reason == HostStatusReason.NO_NETWORK) UeWords.noNetwork(lang) else name,
            word = shown.hostPillWord(lang),
            mark = shown.hostPillMark,
            slot = shown.hostStatusSlot(),
            modifier = modifier,
            spokenName = name,
            steadyWords = steadyHostPillWords(lang),
            switchLabel = "Switch computer",
            allowsHalo = allowsHalo,
        )
    }

    private fun setPill(state: HostShown, name: String = "MacBook Pro", reducedMotion: Boolean = false) {
        shown = HostStatusShown(state)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AntigravityTheme(darkTheme = false, reducedMotionOverride = reducedMotion) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, textSize)) {
                    measurer = rememberTextMeasurer()
                    Box(Modifier.width(RoomBetweenTheButtons)) { Pill(shown, name, modifier = Modifier.testTag("pill")) }
                }
            }
        }
        advance(1_000)
    }

    private fun show(state: HostShown, reason: HostStatusReason = HostStatusReason.NONE) {
        shown = HostStatusShown(state, reason)
        // Compose hears of a value that a test writes only when it is idle, and the clock stands still for that.
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun advance(ms: Int) = composeRule.mainClock.advanceTimeBy(ms.toLong())
    private fun has(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
    private fun nameBounds(name: String = "MacBook Pro") = composeRule.onNodeWithText(name, useUnmergedTree = true).getUnclippedBoundsInRoot()
    private fun pillWidth() = bounds("pill").let { it.right - it.left }

    @Test
    fun theNameStaysWhereItIsAndSyncingToDelayedKeepsTheWidth() {
        setPill(HostShown.ONLINE)
        val quietWidth = pillWidth()
        assertEquals(UeSpec.Computer.HEIGHT.toFloat(), bounds("pill").let { it.bottom - it.top }.value, 0.5f)
        val inside = nameBounds().left - bounds("pill").left

        show(HostShown.SYNCING)
        advance(100)
        assertEquals("the name is one text and there all the time", 1, composeRule.onAllNodesWithText("MacBook Pro", useUnmergedTree = true).fetchSemanticsNodes().size)
        advance(1_000)
        assertTrue(has(Word) && pillWidth() > quietWidth)
        val syncingWidth = pillWidth()
        val name = nameBounds()

        show(HostShown.DELAYED)
        repeat(20) {
            assertEquals(syncingWidth.value, pillWidth().value, 0.5f)
            assertEquals(name.left.value, nameBounds().left.value, 0.5f)
            advance(20)
        }

        show(HostShown.ONLINE)
        advance(1_000)
        assertFalse(has(Word))
        assertEquals(quietWidth.value, pillWidth().value, 0.5f)
        assertEquals(inside.value, (nameBounds().left - bounds("pill").left).value, 0.5f)
    }

    @Test
    fun aRingClosesIntoTheDotAndIsGoneAfterThat() {
        setPill(HostShown.TRYING)
        assertTrue(has(Ring) && !has(Word))

        show(HostShown.CATCHING_UP)
        advance(UeSpec.Motion.Computer.RING_GROW - 60)
        assertTrue("the arc is still closing, and no light around it yet", has(Ring) && !has(Halo))
        advance(120)
        assertTrue("the halo comes with the dot, the word doesn't", has(Ring) && has(Halo) && !has(Word))
        advance(UeSpec.Motion.Computer.RING_SHRINK + 60)
        assertFalse(has(Ring))

        show(HostShown.TRYING)
        advance(UeSpec.Motion.Computer.DOT_TO_RING / 2)
        assertTrue("the ring comes while the dot goes", has(Ring))
    }

    @Test
    fun theHaloBreathesOnceAtLeastAndTenTimesAtMost() {
        val breath = UeSpec.Motion.Computer.HALO_IN + UeSpec.Motion.Computer.HALO_OUT
        setPill(HostShown.ONLINE)
        assertFalse(has(Halo))

        show(HostShown.CATCHING_UP)
        advance(200)
        show(HostShown.ONLINE)
        advance(breath - 400)
        assertTrue("one breath, even if everything is up to date by now", has(Halo))
        advance(400 + UeSpec.Motion.Computer.HALO_CLOSE + 100)
        assertFalse(has(Halo))

        show(HostShown.SYNCING)
        advance((UeSpec.Motion.Computer.HALO_MOST - 1) * breath)
        assertTrue(has(Halo))
        advance(breath + UeSpec.Motion.Computer.HALO_CLOSE + 200)
        assertFalse("after ten breaths only the word stays", has(Halo))
        assertTrue(has(Word))
    }

    @Test
    fun aLostComputerTakesTheHaloAwayAtOnce() {
        setPill(HostShown.SYNCING)
        show(HostShown.OFFLINE)
        advance(UeSpec.Motion.Computer.HALO_CLOSE + 60)
        assertFalse(has(Halo))
    }

    @Test
    fun aLastBreathEndsAtOnceWhenTheComputerIsLostOrTriedAgain() {
        for (state in listOf(HostShown.OFFLINE, HostShown.TRYING)) {
            if (state == HostShown.OFFLINE) setPill(HostShown.ONLINE) else show(HostShown.ONLINE)
            advance(1_000)
            show(HostShown.CATCHING_UP)
            advance(500)
            show(HostShown.ONLINE)
            advance(UeSpec.Motion.Computer.HALO_CLOSE + 100)
            assertTrue("the breath goes on while all is well", has(Halo))
            show(state)
            advance(UeSpec.Motion.Computer.HALO_CLOSE + 60)
            assertFalse("no light around a computer that is $state", has(Halo))
        }
    }

    @Test
    fun withoutNetworkTheNameOfTheComputerIsStillReadAloud() {
        setPill(HostShown.ONLINE)
        composeRule.onNodeWithText("MacBook Pro", useUnmergedTree = true).assert(hasContentDescription("MacBook Pro").not())
        show(HostShown.OFFLINE, HostStatusReason.NO_NETWORK)
        composeRule.onNodeWithText(UeWords.noNetwork(AppLanguage.ENGLISH), useUnmergedTree = true).assert(hasContentDescription("MacBook Pro"))
    }

    @Test
    fun savingPowerTakesOnlyTheHaloAndReducedMotionStillShowsTheRing() {
        allowsHalo = false
        setPill(HostShown.SYNCING)
        assertTrue(has(Word) && !has(Halo))
        show(HostShown.TRYING)
        advance(300)
        assertTrue(has(Ring))
    }

    @Test
    fun reducedMotionHasNoHaloAndFadesTheRing() {
        setPill(HostShown.SYNCING, reducedMotion = true)
        assertTrue(has(Word) && !has(Halo))
        show(HostShown.TRYING)
        advance(UeSpec.Motion.Base.FADE + 60)
        assertTrue(has(Ring) && !has(Word))
        show(HostShown.ONLINE)
        advance(UeSpec.Motion.Base.FADE + 60)
        assertFalse(has(Ring))
    }

    @Test
    fun reducedMotionKeepsTheWidthUntilTheOldWordIsGone() {
        setPill(HostShown.OFFLINE, reducedMotion = true)
        val width = pillWidth()
        show(HostShown.TRYING)
        advance(UeSpec.Motion.Base.FADE / 2)
        assertTrue("the word is still fading", has(Word))
        assertEquals(width.value, pillWidth().value, 0.5f)
        advance(UeSpec.Motion.Base.FADE)
        assertTrue(!has(Word) && pillWidth() < width)

        show(HostShown.OFFLINE)
        advance(UeSpec.Motion.Base.FADE / 2)
        assertEquals("a new word has its room at once", width.value, pillWidth().value, 0.5f)
    }

    @Test
    fun aLongNameGetsShorterAndTheWordNeverDoes() {
        setPill(HostShown.DELAYED, name = LongName)
        for ((state, reason) in listOf(HostShown.DELAYED to HostStatusReason.NONE, HostShown.OFFLINE to HostStatusReason.SIGN_IN)) {
            for (size in listOf(1f, 1.3f, 2f)) {
                textSize = size
                show(state, reason)
                advance(1_000)
                val at = "$state, text at $size"
                val pill = bounds("pill")
                assertTrue("$at: ${pillWidth()}", pillWidth() <= RoomBetweenTheButtons + 0.5.dp)
                val arrowAndInset = (UeSpec.Distance.INSET + UeSpec.Distance.INLINE + UeSpec.Computer.MARK).dp
                assertEquals("$at: the word ends where the arrow starts", (pill.right - arrowAndInset).value, bounds(Word).right.value, 1f)

                val name = drawnName()
                // The word has the style of the name, and says nothing about itself to TalkBack or to a test.
                val wholeWord = measurer.measure(" · ${shown.hostPillWord(AppLanguage.ENGLISH)}", name.layoutInput.style).size.width
                val wordWidth = with(composeRule.density) { bounds(Word).let { it.right - it.left }.toPx() }
                assertTrue("$at: the whole word fits, $wholeWord in $wordWidth", wordWidth >= wholeWord - 1f)

                // The word follows at once, so it starts where the room of the name ends.
                val nameWidth = with(composeRule.density) { (bounds(Word).left - nameBounds(LongName).left).toPx() }
                assertTrue("$at: the name is cut", name.isLineEllipsized(0))
                assertTrue("$at: something of the name is left", nameWidth >= with(composeRule.density) { 24.dp.toPx() })
                assertEquals("$at: no hole after a cut name", name.getLineRight(0), nameWidth, 1.5f)
            }
        }
    }

    private fun drawnName(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val node = composeRule.onNodeWithText(LongName, useUnmergedTree = true).fetchSemanticsNode()
        checkNotNull(node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action).invoke(results)
        return results.single()
    }

    private fun capture(fileName: String, dark: Boolean, textSize: Float = 1f, reducedMotion: Boolean = false) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AntigravityTheme(darkTheme = dark, reducedMotionOverride = reducedMotion) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, textSize)) {
                    Row(
                        Modifier.background(LocalPocketIonStyle.current.colors.canvasObsidian).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        for ((lang, name) in listOf(AppLanguage.ENGLISH to "MacBook Pro", AppLanguage.ZH_HANS to "MacBook Pro 工作室")) {
                            Column(Modifier.width(186.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (state in everyState) Pill(state, name, lang)
                            }
                        }
                    }
                }
            }
        }
        // In the middle of a breath.
        advance(UeSpec.Motion.Computer.HALO_IN)
        composeRule.onRoot().captureRoboImage("build/outputs/android_ue/$fileName.png")
    }

    @Test
    fun capture_HOST_PILL_LIGHT() = capture("HOST_PILL_LIGHT", dark = false)

    @Test
    fun capture_HOST_PILL_DARK() = capture("HOST_PILL_DARK", dark = true)

    @Test
    fun capture_HOST_PILL_LARGE_TEXT() = capture("HOST_PILL_LARGE_TEXT", dark = false, textSize = 2f)

    @Test
    fun capture_HOST_PILL_REDUCED_MOTION() = capture("HOST_PILL_REDUCED_MOTION", dark = true, reducedMotion = true)

    /** One word gives way to the next, the dot becomes a ring and comes back: a picture every 60 ms. */
    @Test
    fun capture_HOST_PILL_CHANGES() {
        setPill(HostShown.ONLINE)
        for ((name, state) in listOf("1_TO_SYNCING" to HostShown.SYNCING, "2_TO_DELAYED" to HostShown.DELAYED, "3_TO_RING" to HostShown.TRYING, "4_TO_ONLINE" to HostShown.ONLINE)) {
            show(state)
            for (step in 0 until 8) {
                composeRule.onRoot().captureRoboImage("build/outputs/android_ue/HOST_PILL_CHANGE_${name}_$step.png")
                advance(60)
            }
            advance(1_000)
        }
    }

    private companion object {
        const val Word = "host-switcher-word"
        const val Ring = "host-switcher-loading-indicator"
        const val Halo = "host-switcher-halo"
        const val LongName = "Studio MacBook Pro 16-inch"
        val RoomBetweenTheButtons = 254.dp
        val everyState = listOf(
            HostStatusShown(HostShown.ONLINE),
            HostStatusShown(HostShown.CATCHING_UP),
            HostStatusShown(HostShown.SYNCING),
            HostStatusShown(HostShown.DELAYED),
            HostStatusShown(HostShown.TRYING),
            HostStatusShown(HostShown.OFFLINE),
            HostStatusShown(HostShown.OFFLINE, HostStatusReason.NO_NETWORK),
            HostStatusShown(HostShown.OFFLINE, HostStatusReason.SIGN_IN),
        )
    }
}
