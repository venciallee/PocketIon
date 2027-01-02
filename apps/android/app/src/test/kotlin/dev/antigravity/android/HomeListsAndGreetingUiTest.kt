package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonPageSectionHeader
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.home.HomeApproveButton
import dev.antigravity.android.ui.home.HomeApproveState
import dev.antigravity.android.ui.home.HomeCanvas
import dev.antigravity.android.ui.home.HomeFoldingColumn
import dev.antigravity.android.ui.home.HomeGreetingText
import dev.antigravity.android.ui.home.HomeListHead
import dev.antigravity.android.ui.home.HomeListTiming
import dev.antigravity.android.ui.home.HomeMarkReadButton
import dev.antigravity.android.ui.home.HomeMotion
import dev.antigravity.shared.model.HomeApproveButtonState
import dev.antigravity.shared.model.HomeListActionLabel
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class HomeListsAndGreetingUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val greeting = HomeGreetingText(
        hello = "Welcome back, Alex",
        headline = "I’m PocketIon, your Personal Dev Agent.",
    )

    private fun top(tag: String): Dp = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot().top
    private fun left(tag: String): Dp = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot().left

    private fun assertNear(expected: Dp, actual: Dp, tolerance: Dp = 1.dp) =
        assertTrue("expected $expected, was $actual", (expected - actual).value.let { it in -tolerance.value..tolerance.value })

    /** The mark on its tile stands at the left edge, as large as [side]. */
    private fun assertTile(side: Dp) {
        // As drawn: the greeting scales the tile, which its measured size doesn't show.
        val bounds = composeRule.onNodeWithTag("brand-tile").fetchSemanticsNode().boundsInRoot
        with(composeRule.density) {
            assertNear(16.dp, bounds.left.toDp())
            assertNear(side, bounds.width.toDp())
            assertNear(side, bounds.height.toDp())
        }
    }

    /** With the clock stopped nothing tells the composition about a new state by itself. */
    private fun change(set: () -> Unit) {
        set()
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun theApproveButtonSaysWhatItDoes() {
        var state by mutableStateOf<HomeApproveState>(HomeApproveState.Idle)
        var taps = 0
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                HomeApproveButton(
                    state = { state },
                    buttonState = HomeListActionLabel.approveButton(now = 4, later = 0, other = 1),
                    motion = HomeMotion.NONE,
                    onClick = { taps += 1 },
                    modifier = Modifier.testTag("approve"),
                )
            }
        }
        val button = composeRule.onNodeWithTag("approve")
        button.assertTextEquals("Approve 4").assertIsEnabled().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, taps)

        state = HomeApproveState.Busy(done = 1, of = 4)
        composeRule.waitForIdle()
        button.assertTextEquals("1 of 4").assertIsNotEnabled()

        state = HomeApproveState.Through
        composeRule.waitForIdle()
        button.assertTextEquals("Approved").assertIsNotEnabled()
    }

    @Test
    fun offApproveButtonStaysTappableWithReasonAsStateAndWideSheetButtonIs56Dp() {
        var taps = 0
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                Column {
                    HomeApproveButton(
                        state = { HomeApproveState.Idle },
                        buttonState = HomeApproveButtonState.Off("Approve all"),
                        offReason = "MacBook Pro is offline",
                        motion = HomeMotion.NONE,
                        onClick = { taps += 1 },
                        modifier = Modifier.testTag("approve-off"),
                    )
                    HomeApproveButton(
                        state = { HomeApproveState.Idle },
                        buttonState = HomeApproveButtonState.Off("Approve 3"),
                        offReason = "MacBook Pro is offline",
                        isWide = true,
                        motion = HomeMotion.NONE,
                        onClick = { taps += 1 },
                        modifier = Modifier.testTag("approve-wide"),
                    )
                }
            }
        }
        val off = composeRule.onNodeWithTag("approve-off")
        off.assertTextEquals("Approve all")
            .assertIsEnabled()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "MacBook Pro is offline"))
            .performClick()
        assertEquals(1, taps)

        val wide = composeRule.onNodeWithTag("approve-wide")
        wide.assertTextEquals("Approve 3")
            .assertIsEnabled()
            .assertHeightIsAtLeast(UeSpec.Button.FULL.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "MacBook Pro is offline"))
            .performClick()
        assertEquals(2, taps)
    }

    @Test
    fun theHeadIsAHeadingWithItsCount() {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                HomeListHead(
                    title = "Unread",
                    count = 6,
                    countColor = Color.Green,
                    modifier = Modifier.testTag("head"),
                    titleModifier = Modifier.testTag("title"),
                    action = {
                        HomeMarkReadButton(isRead = false, motion = HomeMotion.NONE, onClick = {}, modifier = Modifier.testTag("read"))
                    },
                )
            }
        }
        composeRule.onNodeWithTag("title")
            .assertContentDescriptionEquals("Unread, 6")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithTag("read").assertTextEquals("Mark all read").assertHeightIsAtLeast(48.dp)
        val head = composeRule.onNodeWithTag("head").getUnclippedBoundsInRoot()
        assertNear(56.dp, head.bottom - head.top)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun largeTextWrapsATitleInsteadOfCuttingIt() {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                AntigravityTheme(darkTheme = true) {
                    Column(Modifier.width(230.dp)) {
                        HomeListHead(
                            title = "Needs you",
                            count = 3,
                            countColor = Color.Green,
                            titleModifier = Modifier.testTag("needs-title"),
                            action = { Box(Modifier.size(80.dp, 48.dp).testTag("needs-action")) },
                        )
                        PocketIonPageSectionHeader(title = "Notifications and sounds")
                    }
                }
            }
        }
        val titleBounds = composeRule.onNodeWithTag("needs-title").getUnclippedBoundsInRoot()
        val actionBounds = composeRule.onNodeWithTag("needs-action").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected action button stacked under title at 200% text (action.top=${actionBounds.top}, title.bottom=${titleBounds.bottom})",
            actionBounds.top >= titleBounds.bottom,
        )
        for (title in listOf("Needs you", "Notifications and sounds")) {
            val layouts = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(title, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse("$title is cut", layout.isLineEllipsized(layout.lineCount - 1))
            if (title == "Notifications and sounds") {
                assertTrue("$title has ${layout.lineCount} line", layout.lineCount > 1)
            }
        }
    }

    @Test
    fun rowsThatLeaveFoldAndTheOthersMoveUp() {
        composeRule.mainClock.autoAdvance = false
        var rows by mutableStateOf(listOf("a", "b", "c"))
        val composed = HashMap<String, Int>()
        composeRule.setContent {
            HomeFoldingColumn(items = rows, idOf = { it }, motion = HomeMotion.FULL, gap = 2.dp, modifier = Modifier.testTag("column")) { row, _, _ ->
                composed[row] = (composed[row] ?: 0) + 1
                Box(Modifier.fillMaxWidth().height(64.dp).testTag("row-$row"))
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        assertNear(132.dp, top("row-c"))
        val before = composed["c"]

        change { rows = listOf("a", "c") }
        composeRule.mainClock.advanceTimeByFrame()
        // It fades where it stands first.
        composeRule.mainClock.advanceTimeBy(100)
        assertNear(132.dp, top("row-c"))
        composeRule.onAllNodesWithTag("row-b").assertCountEquals(0) // not read out any more
        composeRule.mainClock.advanceTimeBy(130)
        val halfway = top("row-c")
        assertTrue("$halfway", halfway > 66.dp && halfway < 132.dp)
        composeRule.mainClock.advanceTimeBy(400)
        assertNear(66.dp, top("row-c"))
        // Position and count of "c" changed once; folding itself recomposed nothing.
        assertEquals((before ?: 0) + 1, composed["c"])
    }

    @Test
    fun rowsAreGoneAtOnceWithoutMotion() {
        var rows by mutableStateOf(listOf("a", "b"))
        composeRule.setContent {
            HomeFoldingColumn(items = rows, idOf = { it }, motion = HomeMotion.NONE, gap = 2.dp) { row, _, _ ->
                Box(Modifier.fillMaxWidth().height(64.dp).testTag("row-$row"))
            }
        }
        rows = listOf("b")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("row-a").assertDoesNotExist()
        assertNear(0.dp, top("row-b"))
    }

    @Test
    fun theGreetingTravelsAndTurnsAroundWithoutRecomposingTheLists() {
        composeRule.mainClock.autoAdvance = false
        var isSmall by mutableStateOf(true)
        var listCompositions = 0
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                HomeCanvas(
                    isSmall = isSmall,
                    greeting = greeting,
                    motion = HomeMotion.FULL,
                    settleKey = "mac",
                    modifier = Modifier.heightIn(min = 640.dp),
                    banners = {},
                    lists = {
                        listCompositions += 1
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(200.dp).testTag("lists"))
                    },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        // The first picture is already small: one line at 16 from edge, lists 10 under it, no counts subtitle.
        val underBar = TopBarPolicy.contentTop().dp
        assertNear(16.dp, left("home-greeting"))
        assertNear(underBar, top("home-greeting"))
        val helloBottom = composeRule.onNodeWithTag("home-greeting").getUnclippedBoundsInRoot().bottom
        val small = top("lists")
        assertNear(helloBottom + 10.dp, small)
        composeRule.onAllNodesWithTag("home-greeting-subtitle").assertCountEquals(0)

        change { isSmall = false }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        val composedAtStart = listCompositions
        composeRule.mainClock.advanceTimeBy(130)
        val onTheWay = top("lists")
        assertTrue("$onTheWay", onTheWay > small + 20.dp && onTheWay < 400.dp)

        // It changes its mind mid-flight: it turns around from where it is without waiting for moveAfter.
        change { isSmall = true }
        composeRule.mainClock.advanceTimeByFrame()
        assertNear(onTheWay, top("lists"), tolerance = 60.dp)
        composeRule.mainClock.advanceTimeBy(1_200)
        assertNear(small, top("lists"))

        change { isSmall = false }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(1_200)
        assertNear(16.dp, left("home-greeting"))
        assertNear((640 - 24 - 200).dp, top("lists"))
        composeRule.onNodeWithTag("home-greeting-subtitle").assertTextEquals(greeting.headline)
        assertTile(52.dp)

        // Getting small: at 60 ms the lists haven't started moving yet and stay clear of the headline;
        // at 100 ms and 160 ms the headline has faded out (alpha 0) while the lists travel up.
        val largeLists = top("lists")
        val headlineBottom = composeRule.onNodeWithTag("home-greeting-subtitle").getUnclippedBoundsInRoot().bottom
        change { isSmall = true }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(60)
        assertTrue("at 60 ms lists stay below headline", top("lists") >= headlineBottom)
        composeRule.mainClock.advanceTimeBy(40) // 100 ms
        assertTrue("at 100 ms lists are on the way up", top("lists") <= largeLists)
        composeRule.mainClock.advanceTimeBy(60) // 160 ms
        assertTrue("at 160 ms lists continue up", top("lists") < largeLists - 10.dp)
        composeRule.mainClock.advanceTimeBy(1_000)
        assertNear(small, top("lists"))
        assertTrue("one composition per change, none per frame", listCompositions <= composedAtStart + 4)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun smallGreetingWrapsWithLargeTextAndListsFollowItsHeight() {
        val longHello = HomeGreetingText(
            hello = "Welcome back, Alexander the Great Developer",
            headline = greeting.headline,
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                AntigravityTheme(darkTheme = true) {
                    HomeCanvas(
                        isSmall = true,
                        greeting = longHello,
                        motion = HomeMotion.NONE,
                        settleKey = "mac",
                        modifier = Modifier.width(320.dp),
                        banners = {},
                        lists = { Box(Modifier.fillMaxWidth().height(80.dp).testTag("lists")) },
                    )
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithTag("home-greeting")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue("hello should wrap at 2x font scale, got ${layout.lineCount}", layout.lineCount > 1)
        val helloBottom = composeRule.onNodeWithTag("home-greeting").getUnclippedBoundsInRoot().bottom
        assertNear(helloBottom + 10.dp, top("lists"))
    }

    @Test
    fun aBannerStartsWhereEveryPageDoesAndTheGreetingUnderIt() {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                HomeCanvas(
                    isSmall = true,
                    greeting = greeting,
                    motion = HomeMotion.NONE,
                    settleKey = "mac",
                    banners = { Box(Modifier.fillMaxWidth().height(48.dp).testTag("banner")) },
                    lists = {},
                )
            }
        }
        val underBar = TopBarPolicy.contentTop().dp
        assertNear(underBar, top("banner"))
        assertNear(underBar + 48.dp + underBar, top("home-greeting"))
    }

    @Test
    fun anotherComputerStartsWithTheRightSize() {
        composeRule.mainClock.autoAdvance = false
        var host by mutableIntStateOf(0)
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                HomeCanvas(
                    isSmall = host == 1,
                    greeting = greeting,
                    motion = HomeMotion.FULL,
                    settleKey = host,
                    modifier = Modifier.heightIn(min = 640.dp),
                    banners = {},
                    lists = { Box(Modifier.size(10.dp).testTag("lists")) },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        val largeHelloTop = top("home-greeting")
        assertNear(16.dp, left("home-greeting"))
        change { host = 1 }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        assertNear(16.dp, left("home-greeting"))
        assertNear(TopBarPolicy.contentTop().dp, top("home-greeting"))
        assertTrue("small greeting jumped to top without travelling", top("home-greeting") < largeHelloTop - 40.dp)
    }

    @Test
    fun foldingTakesAsLongAsTheBoardSays() {
        assertEquals(480, HomeListTiming.leaveMs(HomeMotion.FULL))
        assertEquals(UeSpec.Motion.Base.FADE, HomeListTiming.leaveMs(HomeMotion.FADE))
        assertEquals(0, HomeListTiming.leaveMs(HomeMotion.NONE))
    }

    @Test
    fun withoutAnimationsMarksAndWordsTakeTheOneFade() {
        assertEquals(160, HomeListTiming.changeInMs(HomeMotion.FULL))
        assertEquals(120, HomeListTiming.changeOutMs(HomeMotion.FULL))
        assertEquals(UeSpec.Motion.Base.FADE, HomeListTiming.changeInMs(HomeMotion.FADE))
        assertEquals(UeSpec.Motion.Base.FADE, HomeListTiming.changeOutMs(HomeMotion.FADE))
        assertEquals(0, HomeListTiming.changeInMs(HomeMotion.NONE))
        assertEquals(0, HomeListTiming.changeOutMs(HomeMotion.NONE))
    }
}
