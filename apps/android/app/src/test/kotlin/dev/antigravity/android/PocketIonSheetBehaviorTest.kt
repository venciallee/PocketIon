package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.PocketIonSkeletonRow
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetLastRow
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.AntigravityTheme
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

/** How the one sheet opens, closes and changes what it shows. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PocketIonSheetBehaviorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var isOpen by mutableStateOf(true)
    private var closed by mutableIntStateOf(0)
    private val close: () -> Unit = {
        closed += 1
        isOpen = false
    }

    private fun open(fontScale: Float = 1f, reducedMotion: Boolean? = null, sheet: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = true, reducedMotionOverride = reducedMotion) { if (isOpen) sheet() }
            }
        }
        composeRule.waitForIdle()
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true)

    private fun bounds(tag: String) = node(tag).getUnclippedBoundsInRoot()

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun assertDp(expected: Dp, actual: Dp, what: String) =
        assertEquals("$what should be $expected", expected.value, actual.value, 0.6f)

    /** Longer than the grey rows are held, and the fade after them. */
    private fun waitForContent() {
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

    /** An answer that is there sooner never meets them. */
    private fun waitForGreyRows() {
        composeRule.mainClock.advanceTimeBy(UeSpec.Wait.SHOW)
        composeRule.waitForIdle()
        assertEquals(1, count("sheet-skeleton"))
    }

    /** From its first frame on, frame by frame. */
    private fun openWithClockHeld(sheet: @Composable () -> Unit) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { AntigravityTheme(darkTheme = true) { sheet() } }
    }

    private fun swipeDownFrom(tag: String) {
        node(tag).performTouchInput { swipe(center, center + Offset(0f, 700.dp.toPx()), durationMillis = 200) }
        composeRule.waitForIdle()
    }

    /** On the scrim. It is a node of its own only while it closes something, so the window takes the tap. */
    private fun tapAbove() {
        composeRule.onNode(isRoot() and hasAnyDescendant(hasTestTag("sheet-title")), useUnmergedTree = true)
            .performTouchInput { click(Offset(width / 2f, 60f)) }
        composeRule.waitForIdle()
    }

    /** While the clock is held nobody else hands a change on to the composition. */
    private fun change(block: () -> Unit) = composeRule.runOnUiThread {
        block()
        Snapshot.sendApplyNotifications()
    }

    // region Closing

    @Test
    fun `a form with typed text closes only with Back`() {
        open { SampleFormSheet(onDismiss = close) }
        swipeDownFrom("sheet-title")
        assertEquals("a swipe closed it", 0, closed)
        node("sample-prompt").assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals("Back should close it without asking", 1, closed)
        assertEquals(0, count("sheet-title"))
    }

    @Test
    fun `an empty form closes with a swipe`() {
        open { SampleFormSheet(onDismiss = close, typed = "") }
        swipeDownFrom("sheet-title")
        assertEquals(1, closed)
    }

    @Test
    fun `a tap outside closes a sheet unless something was changed in it`() {
        var isDirty by mutableStateOf(true)
        open { SamplePermissionsSheet(onDismiss = close, isDirty = isDirty) }
        tapAbove()
        assertEquals("a tap outside closed it", 0, closed)

        isDirty = false
        composeRule.waitForIdle()
        tapAbove()
        assertEquals(1, closed)
    }

    // endregion

    // region Height

    @Test
    fun `the field makes the sheet full, and what is pinned stays in sight`() {
        open { SampleBranchesSheet(onDismiss = close) }
        assertDp(PocketIonSheetFrameTest.ScreenHeight, bounds("sheet-pinned").bottom, "end of what is pinned, at half")
        assertTrue(bounds("sheet-handle").top > 400.dp)

        node("sheet-search-field").performClick()
        composeRule.waitForIdle()
        assertTrue("it is at ${bounds("sheet-handle").top}", bounds("sheet-handle").top <= PocketIonSheetFrameTest.FullTop)
        assertDp(PocketIonSheetFrameTest.ScreenHeight, bounds("sheet-pinned").bottom, "end of what is pinned, full")

        node("sheet-search-field").performTextInput("rounding")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("fix/rounding-in-daily-settlement").assertIsDisplayed()
        assertTrue("one result shouldn't move the field", bounds("sheet-handle").top <= PocketIonSheetFrameTest.FullTop)
        node("btn-sheet-search-clear").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("main").assertIsDisplayed()
        assertEquals(0, count("btn-sheet-search-clear"))
    }

    @Test
    fun `the last row can be scrolled out from under what is pinned`() {
        open { SampleBranchesSheet(onDismiss = close) }
        composeRule.onNodeWithTag("sheet-list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasText("release/2026.20"))
        composeRule.waitForIdle()
        val last = composeRule.onNodeWithText("release/2026.20").getUnclippedBoundsInRoot()
        assertTrue("$last is under ${bounds("sheet-pinned")}", last.bottom <= bounds("sheet-pinned").top)
    }

    @Test
    fun `rows that scroll end where the first one began, not closer to the header`() {
        open { SampleBranchesSheet(onDismiss = close) }
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasText("release/2026.12"))
        composeRule.waitForIdle()
        // The sheet is in the window on top.
        val sheet = composeRule.runOnIdle { WindowInspector.getGlobalWindowViews().last() }
        val picture = Bitmap.createBitmap(sheet.width, sheet.height, Bitmap.Config.ARGB_8888)
        composeRule.runOnIdle { sheet.draw(Canvas(picture)) }
        val top = bounds("sheet-list").top
        val scale = picture.width / 412f
        fun differs(under: Int): Boolean {
            val y = ((top.value + under) * scale).toInt()
            // Beside the boxes is the sheet itself.
            return picture.getPixel((8 * scale).toInt(), y) != picture.getPixel(((UeSpec.Distance.EDGE + 40) * scale).toInt(), y)
        }
        val room = UeSpec.Sheet.UNDER_HEADER / 2
        assertEquals("rows are drawn above where they begin", emptyList<Int>(), (1 until room).filter(::differs))
        assertTrue("there are no rows under it", (room + 1..room + 24).any(::differs))
    }

    @Test
    fun `a short list still opens at half and keeps what is pinned in sight`() {
        open { SampleBranchesSheet(onDismiss = close, branches = sampleBranches.take(2)) }
        assertDp(PocketIonSheetFrameTest.ScreenHeight / 2, bounds("sheet-handle").top, "top of a short list sheet")
        assertDp(PocketIonSheetFrameTest.ScreenHeight, bounds("sheet-pinned").bottom, "end of what is pinned")
    }

    @Test
    fun `collapsing a section in a list sheet does not shrink it below half`() {
        var expanded by mutableStateOf(true)
        open {
            PocketIonModalSheet(
                kind = SheetKind.List,
                header = SheetHeader.Title("Background tasks"),
                onDismiss = close,
            ) {
                section(
                    title = "Finished · 37",
                    isOpen = expanded,
                    onToggle = { expanded = !expanded },
                    tag = "activity-section-finished",
                ) {
                    items((1..10).toList(), key = { "task-$it" }) { idx ->
                        PocketIonListRow(title = "Task $idx", onClick = {})
                    }
                }
            }
        }
        val opened = bounds("sheet-handle").top
        assertDp(PocketIonSheetFrameTest.ScreenHeight / 2, opened, "initial half height")

        node("activity-section-finished").performClick()
        composeRule.waitForIdle()
        assertDp(opened, bounds("sheet-handle").top, "height after collapsing section")
    }

    @Test
    fun `a short sheet stays in the host window and tracks dynamic height changes`() {
        var extraRows by mutableIntStateOf(0)
        open {
            PocketIonModalSheet(
                kind = SheetKind.Short,
                header = SheetHeader.Title("Options"),
                onDismiss = close,
                modifier = Modifier.testTag("dynamic-short-sheet"),
            ) {
                section {
                    item(key = "base") { PocketIonListRow(title = "Primary", onClick = {}) }
                    items((1..extraRows).toList(), key = { "extra-$it" }) { idx ->
                        PocketIonListRow(title = "Extra $idx", onClick = {})
                    }
                }
            }
        }
        assertEquals("in-window sheet should not spawn a Dialog window", 1, composeRule.windowCount())
        val initialTop = bounds("sheet-handle").top
        assertDp(PocketIonSheetFrameTest.ScreenHeight, bounds("dynamic-short-sheet").bottom, "initial sheet bottom")

        composeRule.runOnIdle { extraRows = 3 }
        composeRule.waitForIdle()
        assertTrue("sheet should grow upward when rows are added", bounds("sheet-handle").top < initialTop)
        assertDp(PocketIonSheetFrameTest.ScreenHeight, bounds("dynamic-short-sheet").bottom, "grown sheet bottom")
    }

    @Test
    fun `a message stands where the grey rows stood`() {
        var state by mutableStateOf<SheetContentState>(SheetContentState.Loading)
        open { SampleBranchesSheet(onDismiss = close, state = state) }
        waitForGreyRows()
        val loading = bounds("sheet-handle").top

        state = SheetContentState.Failed("Couldn’t load branches", "MacBook Pro didn’t answer.", onRetry = {})
        waitForContent()
        assertDp(loading, bounds("sheet-handle").top, "top of the sheet with a message")
        val message = bounds("sheet-failed")
        assertTrue("$message isn't in what is visible", message.top > loading && message.bottom < bounds("sheet-pinned").top)

        state = SheetContentState.Content
        waitForContent()
        assertDp(loading, bounds("sheet-handle").top, "top of the sheet with rows")
    }

    // endregion

    // region States

    @Test
    fun `a grey row is as high as the row that comes`() {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                Column {
                    PocketIonSkeletonRow(modifier = Modifier.testTag("grey-two-lines"))
                    PocketIonSkeletonRow(modifier = Modifier.testTag("grey-one-line"), showsSecondLine = false)
                }
                SampleBranchesSheet(onDismiss = close)
            }
        }
        composeRule.waitForIdle()
        assertDp(72.dp, bounds("grey-two-lines").height, "grey row with two lines")
        assertDp(56.dp, bounds("grey-one-line").height, "grey row with one line")
        val row = composeRule.onAllNodesWithTag("sheet-section-box", useUnmergedTree = true).onFirst().getUnclippedBoundsInRoot()
        assertDp(72.dp, row.height, "real row with two lines")
    }

    @Test
    fun `an answer after 50 ms is there at once, and no grey rows come`() {
        var state by mutableStateOf<SheetContentState>(SheetContentState.Loading)
        openWithClockHeld { SampleBranchesSheet(onDismiss = close, state = state) }
        composeRule.mainClock.advanceTimeBy(50)
        assertEquals(0, count("sheet-section-box"))

        change { state = SheetContentState.Content }
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        assertTrue("the rows aren't there yet", count("sheet-section-box") > 0)
        repeat(60) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("grey rows in frame $frame", 0, count("sheet-skeleton"))
        }
        val quick = bounds("sheet-handle").top

        change { state = SheetContentState.Loading }
        composeRule.mainClock.advanceTimeBy(1_000)
        assertEquals(1, count("sheet-skeleton"))
        assertDp(quick, bounds("sheet-handle").top, "top of the sheet with grey rows")
    }

    @Test
    fun `rows that are loaded again stay until it takes long`() {
        var state by mutableStateOf<SheetContentState>(SheetContentState.Content)
        open { SampleBranchesSheet(onDismiss = close, state = state) }
        composeRule.mainClock.autoAdvance = false
        change { state = SheetContentState.Loading }
        repeat(15) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("grey rows in frame $frame", 0, count("sheet-skeleton"))
            assertTrue("no rows in frame $frame", count("sheet-section-box") > 0)
        }
        change { state = SheetContentState.Content }
        repeat(60) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("grey rows after the answer, in frame $frame", 0, count("sheet-skeleton"))
        }
    }

    @Test
    fun `a sheet that is as high as its rows has the room for grey rows before they come`() {
        openWithClockHeld {
            PocketIonModalSheet(
                kind = SheetKind.Short,
                header = SheetHeader.Title("Branches"),
                onDismiss = close,
                modifier = Modifier.testTag("short"),
                state = SheetContentState.Loading,
            ) { section { item { PocketIonListRow(title = "main", onClick = {}) } } }
        }
        composeRule.mainClock.advanceTimeBy(100)
        assertEquals(0, count("sheet-skeleton"))
        val before = bounds("short").height

        composeRule.mainClock.advanceTimeBy(900)
        assertEquals(1, count("sheet-skeleton"))
        assertDp(before, bounds("short").height, "height with grey rows")
    }

    @Test
    fun `grey rows that were seen stay for half a second`() {
        var state by mutableStateOf<SheetContentState>(SheetContentState.Loading)
        open { SampleBranchesSheet(onDismiss = close, state = state) }
        waitForGreyRows()
        composeRule.mainClock.autoAdvance = false
        node("sheet-skeleton").assertContentDescriptionEquals("Loading branches")
        // `open` has used up some of it: start again.
        change { state = SheetContentState.Content }
        composeRule.mainClock.advanceTimeBy(1_500)
        assertEquals(0, count("sheet-skeleton"))

        change { state = SheetContentState.Loading }
        composeRule.mainClock.advanceTimeBy(400)
        assertEquals("not there after 300 ms", 1, count("sheet-skeleton"))
        change { state = SheetContentState.Content }
        composeRule.mainClock.advanceTimeBy(200)
        assertEquals("gone too early", 1, count("sheet-skeleton"))
        composeRule.mainClock.advanceTimeBy(800)
        assertEquals("still there", 0, count("sheet-skeleton"))
    }

    @Test
    fun `what failed stays while it is tried again, with a ring in its button`() {
        val failed = SheetContentState.Failed("Couldn’t load branches", "MacBook Pro didn’t answer.", onRetry = {})
        var state by mutableStateOf<SheetContentState>(failed)
        open { SampleBranchesSheet(onDismiss = close, state = state) }
        composeRule.mainClock.autoAdvance = false
        node("btn-sheet-retry").performClick()
        change { state = SheetContentState.Loading }
        repeat(60) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("grey rows in frame $frame", 0, count("sheet-skeleton"))
        }
        node("sheet-failed").assertIsDisplayed()
        node("btn-sheet-retry").assertIsNotEnabled()

        change { state = SheetContentState.Content }
        composeRule.mainClock.advanceTimeBy(1_500)
        assertEquals(0, count("sheet-failed"))
        composeRule.onNodeWithText("main").assertIsDisplayed()
    }

    @Test
    fun `where only a new Google sign-in helps, the button leads there and not to another try`() {
        var signIns = 0
        var retries = 0
        val failed = SheetContentState.Failed("Couldn’t load branches", "…", onRetry = { retries += 1 }, signIn = { signIns += 1 })
        open { SampleBranchesSheet(onDismiss = close, state = failed) }
        composeRule.onNodeWithText("Sign in to Google").assertIsDisplayed()
        node("btn-sheet-retry").performClick()
        assertEquals(1 to 0, signIns to retries)
    }

    @Test
    fun `an empty list says so and is read out`() {
        open { SampleBranchesSheet(onDismiss = close, state = SheetContentState.Empty("No branches yet", "They show up here.")) }
        node("sheet-empty").assertIsDisplayed()
        // Title and line are one element for TalkBack.
        composeRule.onNodeWithText("No branches yet")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        assertEquals("nothing to retry", 0, count("btn-sheet-retry"))
    }

    @Test
    fun `the last row shows a ring, words, or words with Retry`() {
        var retries = 0
        var row by mutableStateOf<SheetLastRow>(SheetLastRow.Failed("Couldn’t load branches", onRetry = { retries += 1 }))
        open { SampleBranchesSheet(onDismiss = close, lastRow = row, branches = sampleBranches.take(1)) }
        composeRule.onNodeWithText("Couldn’t load branches").assertIsDisplayed()
        node("btn-sheet-last-row-retry").performClick()
        assertEquals(1, retries)

        row = SheetLastRow.Loading
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Loading").assertIsDisplayed()
        val ring = bounds("sheet-last-row")
        assertTrue("$ring is lower than 52", ring.bottom - ring.top >= 52.dp)

        row = SheetLastRow.Note("MacBook Pro is offline")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
        assertEquals(0, count("btn-sheet-last-row-retry"))
    }

    @Test
    fun `an action with a glyph keeps its place and name while its ring turns`() {
        var taps = 0
        var isLoading by mutableStateOf(false)
        open {
            PocketIonModalSheet(
                kind = SheetKind.Short,
                header = SheetHeader.Title("Model"),
                action = SheetAction("Refresh models", icon = LineGlyphs.Refresh, isLoading = isLoading) { taps += 1 },
                onDismiss = close,
            ) {
                section { item { PocketIonListRow(title = "Quill 4 Pro", onClick = {}) } }
            }
        }
        val action = composeRule.onNodeWithTag("btn-sheet-action")
        action.assertContentDescriptionEquals("Refresh models").performClick()
        assertEquals(1, taps)
        val glyph = bounds("btn-sheet-action")

        isLoading = true
        composeRule.waitForIdle()
        action.assertContentDescriptionEquals("Refresh models").assertIsNotEnabled()
        val ring = bounds("btn-sheet-action")
        assertDp(glyph.left, ring.left, "start of the ring")
        assertDp(glyph.top, ring.top, "top of the ring")
        assertDp(48.dp, ring.bottom - ring.top, "height of the ring's button")
    }

    // endregion

    // region Rows

    @Test
    fun `text without an icon starts at 32, and a chosen row says so`() {
        open { SampleBranchesSheet(onDismiss = close) }
        val title = composeRule.onNodeWithText("feat/transfer-retries", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertDp(32.dp, title.left, "start of a row's text")
        composeRule.onNodeWithText("main").assertIsSelected()
    }

    @Test
    fun `a row that can't be chosen says so`() {
        open { SamplePermissionsSheet(onDismiss = close) }
        composeRule.onNodeWithText("Everything").assertIsNotEnabled()
    }

    @Test
    fun `a second line in pieces is one text, cut only at its end`() {
        open { SampleRunsSheet(onDismiss = close) }
        composeRule.onNodeWithText("exit 1 · make export", useUnmergedTree = true).assertExists()
        val long = layoutOf(SAMPLE_COMMAND)
        assertEquals(1, long.lineCount)
        assertTrue("the end of a long command is cut", long.isLineEllipsized(0))
        val style = long.layoutInput.text.spanStyles.single().item
        assertEquals("a command is 12", 12f, style.fontSize.value, 0f)
    }

    @Test
    fun `with large text a second line isn't cut`() {
        open(fontScale = 2f) { SampleRunsSheet(onDismiss = close) }
        assertFalse(isCut(SAMPLE_COMMAND))
        assertTrue(layoutOf(SAMPLE_COMMAND).lineCount > 1)
    }

    @Test
    fun `a section opens and closes with its whole title line`() {
        open { SampleRunsSheet(onDismiss = close) }
        val handle = bounds("sheet-handle").top
        val line = bounds("sample-toggle")
        assertDp(48.dp, line.bottom - line.top, "height of what can be touched")
        assertDp(PocketIonSheetFrameTest.ScreenWidth, line.right - line.left, "width of what can be touched")
        node("sample-toggle").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        node("sample-toggle").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        composeRule.onNodeWithText("Export the ledger").assertIsDisplayed()

        composeRule.onNodeWithTag("sample-toggle").performClick()
        composeRule.waitForIdle()
        node("sample-toggle").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        assertEquals(0, composeRule.onAllNodesWithText("Export the ledger").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Finished · 2").assertIsDisplayed()
        composeRule.onNodeWithText("Run ledger tests").assertIsDisplayed()
        assertDp(handle, bounds("sheet-handle").top, "top of the sheet with a closed section")

        composeRule.onNodeWithTag("sample-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Export the ledger").assertIsDisplayed()
    }

    @Test
    fun `a section opens and closes the same without animations`() {
        open(reducedMotion = true) { SampleRunsSheet(onDismiss = close) }
        composeRule.onNodeWithTag("sample-toggle").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("Export the ledger").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("sample-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Export the ledger").assertIsDisplayed()
    }

    // endregion

    // region Pages

    @Test
    fun `a page looks like the sheet and its Back returns to the list`() {
        var isPage by mutableStateOf(false)
        var pageState by mutableStateOf<SheetContentState>(SheetContentState.Loading)
        open {
            SampleBranchesSheet(
                onDismiss = close,
                onBranch = { isPage = true },
                page = if (!isPage) {
                    null
                } else {
                    {
                        PocketIonSheetPage(header = SheetHeader.Title("Commits", onBack = { isPage = false }), state = pageState) {
                            section { item { PocketIonListRow(title = "Round the last cent", onClick = {}) } }
                        }
                    }
                },
            )
        }
        composeRule.onNodeWithText("main").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Commits")).assertExists()
        waitForGreyRows()

        pageState = SheetContentState.Content
        waitForContent()
        assertDp(16.dp, bounds("sheet-section-box").left, "start of a page's box")
        composeRule.onNodeWithTag("btn-sheet-back").performClick()
        composeRule.waitForIdle()
        assertEquals("Back closed the sheet instead of the page", 0, closed)

        composeRule.onNodeWithText("main").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Round the last cent").assertIsDisplayed()
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals("Back closed the sheet instead of the page", 0, closed)
        composeRule.onNodeWithText("main").assertIsDisplayed()
    }

    @Test
    fun `what is opened inside takes the whole sheet and Back returns to the list`() {
        var opened by mutableStateOf<SampleBranch?>(null)
        open {
            SampleBranchesSheet(
                onDismiss = close,
                onBranch = { opened = it },
                page = opened?.let { branch ->
                    {
                        BackHandler { opened = null }
                        Text(branch.reason)
                    }
                },
            )
        }
        composeRule.onNodeWithText("feat/transfer-retries").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Your last branch").assertIsDisplayed()
        assertEquals(0, count("sheet-list"))
        assertTrue(bounds("sheet-handle").top <= PocketIonSheetFrameTest.FullTop)

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals("Back closed the sheet instead of the page", 0, closed)
        composeRule.onNodeWithText("feat/transfer-retries").assertIsDisplayed()
    }

    // endregion

    // region Text and TalkBack

    @Test
    fun `the sheet is named after its title`() {
        open { SamplePermissionsSheet(onDismiss = close) }
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "What it may do without asking")).assertExists()
        node("sheet-title").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun `nothing is cut at twice the text size`() {
        open(fontScale = 2f) { SamplePermissionsSheet(onDismiss = close, onBack = {}) }
        listOf("What it may do without asking", "Ask each time", "Files, commands and the web").forEach { text ->
            assertFalse("“$text” is cut", isCut(text))
        }
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasText("Everything"))
        composeRule.onNodeWithText("Everything").assertIsDisplayed()
        assertFalse(isCut("Off on this computer"))
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        val textNode = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        textNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    private fun isCut(text: String): Boolean {
        // Not hasVisualOverflow: it is measured against the row's width, so every short line would count as cut.
        val layout = layoutOf(text)
        return layout.didOverflowHeight || (0 until layout.lineCount).any(layout::isLineEllipsized)
    }

    @Test
    fun `it works the same without animations`() {
        var state by mutableStateOf<SheetContentState>(SheetContentState.Loading)
        open(reducedMotion = true) { SampleBranchesSheet(onDismiss = close, state = state) }
        waitForGreyRows()
        state = SheetContentState.Content
        waitForContent()
        composeRule.onNodeWithText("main").assertIsDisplayed()
        composeRule.onNode(hasTestTag("sheet-list")).assertIsDisplayed()
    }

    // endregion
}
