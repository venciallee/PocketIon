package dev.antigravity.android

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Tables in a reply, and opened full screen, as `v2-and-table-groups`, `v2-and-rich-table` and `v2-and-table-full` draw them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ReplyTableUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class Copied : ClipboardManager {
        var text: String? = null
        override fun getText(): AnnotatedString? = text?.let(::AnnotatedString)
        override fun setText(annotatedString: AnnotatedString) {
            text = annotatedString.text
        }
    }

    private val copied = Copied()
    private var markdown by mutableStateOf("")
    private var textScale by mutableFloatStateOf(1f)

    private fun show(
        source: String,
        language: AppLanguage = AppLanguage.ENGLISH,
        phone: Dp = 412.dp,
        isDark: Boolean = true,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        markdown = source
        composeRule.setContent {
            AntigravityTheme(darkTheme = isDark, reducedMotionOverride = false) {
                CompositionLocalProvider(
                    LocalAppLanguage provides language,
                    LocalClipboardManager provides copied,
                    LocalDensity provides Density(LocalDensity.current.density, textScale),
                    LocalLayoutDirection provides direction,
                ) {
                    Box(
                        modifier = Modifier
                            .testTag("reply")
                            .width(phone)
                            .background(LocalPocketIonStyle.current.colors.canvasObsidian)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        PocketIonMarkdownContentView(markdown = markdown)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag)

    private fun bounds(tag: String) = node(tag).getUnclippedBoundsInRoot()

    private fun exists(tag: String): Boolean =
        composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun swipeToTheEnd(tag: String = "markdown-table-track") {
        repeat(5) { node(tag).performTouchInput { swipeLeft() } }
        composeRule.waitForIdle()
    }

    private fun layouts(tag: String): List<TextLayoutResult> {
        val found = ArrayList<TextLayoutResult>()
        fun look(node: SemanticsNode) {
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(found)
            node.children.forEach(::look)
        }
        look(composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
        return found
    }

    /** Every text of the table that is cut: by its height, its width or an ellipsis. */
    private fun cutTexts(): List<String> = layouts("markdown-table-card").filter { text ->
        text.didOverflowHeight || (0 until text.lineCount).any { line ->
            text.isLineEllipsized(line) || text.getLineRight(line) > text.size.width + 1
        }
    }.map { it.layoutInput.text.text }

    private fun picture(name: String) {
        node("reply").captureRoboImage("build/outputs/android_ue/$name.png")
    }

    @Test
    fun aNameGoesAboveItsRowsAndTheNumbersAreInView() {
        show(AREAS, phone = 390.dp)
        assertFalse("nothing to swipe", exists("markdown-table-range"))
        composeRule.onNodeWithText("Area").assertDoesNotExist()
        node("markdown-table-header-cell-0").assertTextEquals("Check")
        for (row in 0..5) node("markdown-table-cell-$row-3").assertIsDisplayed()
        val card = bounds("markdown-table-card")
        assertEquals(358f, card.width.value, 0.5f)
        assertTrue("the last column ends at the margin", bounds("markdown-table-cell-5-3").right <= card.right + 0.5.dp)

        // A name on each area's first row, 14 above it and 2 below, over the row it belongs to.
        assertEquals(listOf(0, 2, 4), (0..5).filter { exists("markdown-table-name-$it") })
        node("markdown-table-name-2").assertTextEquals("Load")
        val name = bounds("markdown-table-name-2")
        assertEquals(36f, name.height.value, 0.5f)
        assertEquals(bounds("markdown-table-row-1").bottom.value, name.top.value, 0.5f)
        assertEquals(name.bottom.value, bounds("markdown-table-row-2").top.value, 0.5f)
        // 12 above and below a cell of one line.
        assertEquals(44f, bounds("markdown-table-row-2").height.value, 0.5f)
    }

    @Test
    fun aNameIsAHeadingReadWithTheHeadOfItsColumn() {
        show(AREAS)
        node("markdown-table-name-0")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertContentDescriptionEquals("Area: Build")
    }

    @Test
    fun aNameIsReadInChineseToo() {
        show(AREAS_ZH, language = AppLanguage.ZH_HANS)
        node("markdown-table-name-0")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertContentDescriptionEquals("区域：构建")
    }

    @Test
    fun copyGivesTheTableAsItWasWritten() {
        show("| Area | Check | Now |\n|---|---|---|\n| Build | Size | 286 MB |\n| | Start | 0.9 s |")
        assertTrue(exists("markdown-table-name-0"))
        node("markdown-table-card").performTouchInput { longClick() }
        composeRule.waitForIdle()
        node("markdown-table-copy").performClick()
        composeRule.waitForIdle()
        assertEquals("Area\tCheck\tNow\nBuild\tSize\t286 MB\n\tStart\t0.9 s", copied.text)
    }

    @Test
    fun theFirstColumnWrapsInHalfOfTheWidthAndIsNeverCut() {
        show(LONG_NAMES)
        node("markdown-table-range").assertTextEquals("1–3 of 6 columns")
        val first = bounds("markdown-table-cell-1-0")
        assertTrue("${first.width} of 380", first.width <= 190.5.dp)
        assertTrue("wraps", first.height > 30.dp)
        assertEquals(emptyList<String>(), cutTexts())
    }

    @Test
    fun ifOnlyTheFirstColumnIsTooWideItWrapsAndNothingMoves() {
        show(
            """
            | What was changed in this step | Before | After | Change |
            |---|---|---|---|
            | The retry waits for the lock before it reads the clock | 48 ms | 31 ms | −35% |
            | Requests without a tenant get the default limit | 212 | 18 | −92% |
            """.trimIndent(),
        )
        assertFalse(exists("markdown-table-range"))
        assertTrue("wraps", bounds("markdown-table-cell-0-0").height > 30.dp)
        node("markdown-table-cell-0-3").assertIsDisplayed()
        assertEquals("the numbers stay on one line", 20f, bounds("markdown-table-cell-0-3").height.value, 0.5f)
        assertEquals(emptyList<String>(), cutTexts())
    }

    @Test
    fun aNameHoldsStillWhileItsTableMoves() {
        show(GROUPED_AND_WIDE)
        node("markdown-table-range").assertTextEquals("1–3 of 7 columns")
        val before = bounds("markdown-table-name-0")
        swipeToTheEnd()
        node("markdown-table-cell-1-0").assertIsNotDisplayed()
        node("markdown-table-cell-1-6").assertIsDisplayed()
        node("markdown-table-name-0").assertIsDisplayed()
        assertEquals(before.left.value, bounds("markdown-table-name-0").left.value, 0.5f)
        assertEquals(16f, before.left.value, 0.5f)
    }

    @Test
    fun aNameHoldsStillFromRightToLeftToo() {
        show(GROUPED_AND_WIDE, direction = LayoutDirection.Rtl)
        val before = bounds("markdown-table-name-0")
        assertEquals("at the right margin", 412f - 16f, before.right.value, 0.5f)
        repeat(5) { node("markdown-table-track").performTouchInput { swipeRight() } }
        composeRule.waitForIdle()
        node("markdown-table-cell-1-0").assertIsNotDisplayed()
        node("markdown-table-cell-1-6").assertIsDisplayed()
        node("markdown-table-name-0").assertIsDisplayed()
        assertEquals(before.right.value, bounds("markdown-table-name-0").right.value, 0.5f)
    }

    @Test
    fun aNumberInTheFirstColumnLeavesNoEmptySpaceAtTheLeft() {
        show(
            """
            | # | Task | Before | Now | Goal | Change |
            |---|---|---|---|---|---|
            | 1 | Answer the first request after a cold start | 1.9 s | 0.9 s | 1.0 s | −53% |
            | 2 | Refuse what is over the limit of a tenant | 4.8 ms | 3.1 ms | 3.0 ms | −35% |
            """.trimIndent(),
        )
        assertTrue("it moves", exists("markdown-table-range"))
        val number = bounds("markdown-table-cell-0-0")
        assertTrue("${number.width} for one digit", number.width < 20.dp)
    }

    /** A line can break beside a word of code, but in it only if the word is wider than its column. */
    @Test
    fun codeInTheFirstColumnIsNotCutIfItFits() {
        val words = listOf("verify_tenant_limits", "retry_lock", "swift-format", "docs/ue")
        show(
            """
            | Command that was run | v0.3 | v0.4 | v0.5 | v0.6 | Goal |
            |---|---|---|---|---|---|
            | Runs `verify_tenant_limits` once | 412 ms | 388 ms | 301 ms | 244 ms | 250 ms |
            | Waits for the `retry_lock` | 1.9 s | 1.7 s | 1.2 s | 0.9 s | 1.0 s |
            | Runs `swift-format` over `docs/ue` | 1.9 s | 1.7 s | 1.2 s | 0.9 s | 1.0 s |
            """.trimIndent(),
        )
        assertTrue("it moves", exists("markdown-table-range"))
        for ((scale, whole) in listOf(1f to words, 2f to words - "verify_tenant_limits")) {
            textScale = scale
            composeRule.waitForIdle()
            val cells = (0..2).map { layouts("markdown-table-cell-$it-0").single() }
            for (word in whole) {
                val cell = cells.first { word in it.layoutInput.text.text }
                val start = cell.layoutInput.text.text.indexOf(word)
                assertEquals("$word at $scale", cell.getLineForOffset(start), cell.getLineForOffset(start + word.length - 1))
            }
            assertEquals(emptyList<String>(), cutTexts())
        }
    }

    @Test
    fun theLineOfARowIsAsWideAsTheTable() {
        show(GROUPED_AND_WIDE)
        val header = bounds("markdown-table-header")
        assertTrue("${header.width} is wider than the reply", header.width > 380.dp)
        for (row in 0..3) assertEquals(header.width.value, bounds("markdown-table-row-$row").width.value, 0.5f)
    }

    @Test
    fun expandedNamesGoAboveTheirRowsToo() {
        show(GROUPED_AND_WIDE)
        node("markdown-table-expand").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("7 columns, 4 rows").assertIsDisplayed()
        val name = node("markdown-table-full-name-2")
        name.assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertContentDescriptionEquals("Tenant: globex")
        val left = name.getUnclippedBoundsInRoot().left
        swipeToTheEnd("markdown-table-full-row-1")
        assertEquals(left.value, name.getUnclippedBoundsInRoot().left.value, 0.5f)
        composeRule.onNode(isDialog()).captureRoboImage("build/outputs/android_ue/TABLE_GROUPS_FULL_DARK.png")

        node("markdown-table-share").performClick()
        composeRule.waitForIdle()
        val chooser = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        val shared = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)?.getStringExtra(Intent.EXTRA_TEXT)
        assertTrue("the table as it was written: $shared", shared.orEmpty().startsWith("Tenant\tDay\tRate"))
        assertTrue(shared.orEmpty().contains("\n\tTuesday\t"))
    }

    @Test
    fun expandedTableScrollsAllColumnsTogetherWhileNamesHoldStill() {
        show(
            """
            | Area | Check | Target | Status | Baseline | Current | Evidence |
            |---|---|---|---|---:|---:|---|
            | iOS | `sheet_context` (4 rounds) | Performance | PASS | 180 ms | 142 ms | Median main-thread work well under frame budget |
            | | `sheet_model` (4 rounds) | Performance | PASS | 210 ms | 164 ms | Longest frame drops stay below 191.6 ms |
            | Android | `sheet` (5 rounds, emulator) | Performance | PASS | 46 ms | 25 ms | p95 improved from 30 to 25 ms across five passes |
            | | `memory` (5 rounds, emulator) | Stability | PASS | 81 MB | 74 MB | meminfo confirms zero leaked views |
            """.trimIndent(),
        )
        node("markdown-table-expand").performClick()
        composeRule.waitForIdle()

        val nameBefore = bounds("markdown-table-full-name-2").left
        val head0Before = bounds("markdown-table-full-header-cell-0").left
        val head1Before = bounds("markdown-table-full-header-cell-1").left
        val cell0Before = bounds("markdown-table-full-cell-0-0").left
        val cell1Before = bounds("markdown-table-full-cell-0-1").left

        swipeToTheEnd("markdown-table-full-row-1")

        val head0Delta = head0Before - bounds("markdown-table-full-header-cell-0").left
        val head1Delta = head1Before - bounds("markdown-table-full-header-cell-1").left
        val cell0Delta = cell0Before - bounds("markdown-table-full-cell-0-0").left
        val cell1Delta = cell1Before - bounds("markdown-table-full-cell-0-1").left

        assertTrue("the first column scrolls left: $head0Delta", head0Delta > 100.dp)
        assertEquals("header columns scroll together", head0Delta.value, head1Delta.value, 1f)
        assertEquals("body column 0 scrolls with header", head0Delta.value, cell0Delta.value, 1f)
        assertEquals("body columns scroll together", cell0Delta.value, cell1Delta.value, 1f)
        assertEquals("group name holds still", nameBefore.value, bounds("markdown-table-full-name-2").left.value, 0.5f)
    }

    @Test
    fun aNameOnARowOfItsOwnLeavesNoEmptyRow() {
        show(
            """
            | Area | Check | Now |
            |---|---|---|
            | **Build** | | |
            | | Size | 286 MB |
            | | Start | |
            """.trimIndent(),
        )
        node("markdown-table-name-0").assertTextEquals("Build")
        assertFalse(exists("markdown-table-row-0"))
        assertEquals(bounds("markdown-table-name-0").bottom.value, bounds("markdown-table-row-1").top.value, 0.5f)
        node("markdown-table-cell-2-1").assertTextEquals("")
    }

    @Test
    fun anEmptyFirstCellIsNotAGroup() {
        show("| Area | Check | Now |\n|---|---|---|\n| | Size | 286 MB |\n| | Start | 0.9 s |")
        assertFalse(exists("markdown-table-name-0"))
        node("markdown-table-header-cell-0").assertTextEquals("Area")
    }

    @Test
    fun aTableWithoutRowsShowsItsHead() {
        show("| Area | Check | Now |\n|---|---|---|")
        node("markdown-table-header-cell-0").assertTextEquals("Area").assertIsDisplayed()
        node("markdown-table-header-cell-2").assertTextEquals("Now").assertIsDisplayed()
    }

    @Test
    fun aTableThatIsBeingWrittenChangesItsShapeOnceAtMost() {
        // The head of the wide table fits by itself, so it changes once more: nobody can know its first row.
        for ((table, firstLines) in listOf(AREAS to 2, WIDEST_ROW_FIRST to 2, GROUPED_AND_WIDE to 3)) {
            val lines = table.lines()
            val shapes = ArrayList<Pair<Boolean, Boolean>>()
            for (count in firstLines..lines.size) {
                val written = lines.take(count).joinToString("\n")
                if (markdown.isEmpty()) show(written, phone = 390.dp) else markdown = written
                composeRule.waitForIdle()
                val shape = exists("markdown-table-name-0") to exists("markdown-table-range")
                if (shapes.lastOrNull() != shape) shapes += shape
                assertEquals("$count lines", emptyList<String>(), cutTexts())
            }
            assertTrue(shapes.toString(), shapes.size <= 2)
            assertTrue("one name for several rows", shapes.last().first)
        }
    }

    @Test
    fun largeTextWrapsAndIsNeverCut() {
        textScale = 2f
        show(AREAS)
        // Twice as large, the same table no longer fits: it moves, and its names stay.
        assertTrue(exists("markdown-table-range"))
        node("markdown-table-name-0").assertIsDisplayed()
        picture("TABLE_GROUPS_LARGE_TEXT")
        assertEquals(emptyList<String>(), cutTexts())
    }

    @Test
    fun largeTextWrapsAndIsNeverCutOnASmallPhone() {
        textScale = 2f
        show(AREAS, phone = 360.dp)
        assertEquals(emptyList<String>(), cutTexts())
        markdown = LONG_NAMES
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), cutTexts())
        assertTrue("the count wraps", layouts("markdown-table-range").single().lineCount > 1)
        val height = bounds("markdown-table-card").height
        picture("TABLE_LARGE_TEXT_SMALL_PHONE")
        swipeToTheEnd()
        assertEquals("nothing moves when the count changes", height.value, bounds("markdown-table-card").height.value, 0.5f)
        assertEquals(emptyList<String>(), cutTexts())
    }

    @Test
    fun theChipBehindCodeGrowsNoMoreThanItsText() {
        show("| Name | Lines |\n|---|---|\n| `code_lines` | 48,210 |")
        fun chip() = layouts("markdown-table-cell-0-0").single().placeholderRects.sumOf { it?.width?.toDouble() ?: 0.0 }
        val normal = chip()
        textScale = 2f
        composeRule.waitForIdle()
        assertTrue("${chip()} at 200 %, $normal at 100 %", chip() <= normal * 2.05)
    }

    /** Rows that come while it is open don't open it again, and a name that moves above its rows takes its column with it. */
    @Test
    fun theWholeTableStaysOpenWhileItIsWritten() {
        val lines = GROUPED_AND_WIDE.lines()
        show(lines.take(3).joinToString("\n"))
        node("markdown-table-expand").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        markdown = lines.take(4).joinToString("\n")
        repeat(3) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }
        assertEquals("still open", 255, middleAlpha(composeRule, "markdown-table-full-screen"))
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("7 columns, 2 rows").assertIsDisplayed()
        node("markdown-table-full-name-0").assertIsDisplayed()
    }

    // Pictures, to look at beside the boards.

    @Test
    fun pictureOfGroupsDark() {
        show("Smaller or faster in every check:\n\n$AREAS\n\nShall I write it up for the PR?")
        picture("TABLE_GROUPS_DARK")
    }

    @Test
    fun pictureOfGroupsLight() {
        show("Smaller or faster in every check:\n\n$AREAS\n\nShall I write it up for the PR?", isDark = false)
        picture("TABLE_GROUPS_LIGHT")
    }

    @Test
    fun pictureOfGroupsInChinese() {
        show(AREAS_ZH, language = AppLanguage.ZH_HANS)
        picture("TABLE_GROUPS_ZH")
    }

    @Test
    fun pictureOfAWideTable() {
        show("$SIX\n\n$LONG_NAMES")
        picture("TABLE_WIDE_DARK")
        val track = composeRule.onAllNodes(hasTestTag("markdown-table-track"))[0]
        repeat(5) { track.performTouchInput { swipeLeft() } }
        composeRule.waitForIdle()
        picture("TABLE_WIDE_END_DARK")
    }

    @Test
    fun pictureOfAMovedTableWithNames() {
        show(GROUPED_AND_WIDE, isDark = false)
        node("markdown-table-track").performTouchInput { swipeLeft(startX = right * 0.8f, endX = right * 0.35f, durationMillis = 1_500) }
        composeRule.waitForIdle()
        picture("TABLE_GROUPS_MOVED_LIGHT")
    }

    @Test
    fun pictureOfTheWholeTable() {
        show(SIX)
        node("markdown-table-expand").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(isDialog()).captureRoboImage("build/outputs/android_ue/TABLE_FULL_DARK.png")
    }

    private companion object {
        val AREAS = """
            | Area | Check | Before | Now | Change |
            |---|---|---:|---:|---:|
            | Build | Image size | 412 MB | 286 MB | −31% |
            | | Cold start, first request | 1.9 s | 0.9 s | −53% |
            | Load | p99 at `2000/s` | 4.8 ms | 3.1 ms | −35% |
            | | Refused (`429`) | 212 | 18 | −92% |
            | Code | Lines (`code_lines`) | 48,210 | 41,960 | −13% |
            | | Never called (`deadcode`) | 37 | 4 | −89% |
        """.trimIndent()

        val AREAS_ZH = """
            | 区域 | 检查项 | 之前 | 现在 | 变化 |
            |---|---|---:|---:|---:|
            | 构建 | 镜像大小 | 412 MB | 286 MB | −31% |
            | | 冷启动，第一个请求 | 1.9 s | 0.9 s | −53% |
            | 负载 | `2000/s` 时的 p99 | 4.8 ms | 3.1 ms | −35% |
            | | 被拒绝（`429`） | 212 | 18 | −92% |
        """.trimIndent()

        /** Its first row alone is too wide with the names beside it. */
        val WIDEST_ROW_FIRST = """
            | Area | Check | Before | Now | Change |
            |---|---|---|---|---|
            | Build | Cold start, first request | 1.9 s | 0.9 s | −53% |
            | | Image size | 412 MB | 286 MB | −31% |
        """.trimIndent()

        val SIX = """
            | Tenant | Rate | Burst | p50 | p95 | p99 | 429s | Errors |
            |---|---:|---:|---:|---:|---:|---:|---:|
            | acme | 2,000/s | 400 | 1.2 ms | 2.6 ms | 3.1 ms | 0.4% | 0 |
            | globex | 500/s | 100 | 1.0 ms | 1.9 ms | 2.4 ms | 0.1% | 0 |
            | initech | 200/s | 50 | 0.9 ms | 1.7 ms | 2.2 ms | 0% | 2 |
        """.trimIndent()

        val LONG_NAMES = """
            | Case | v0.3 | v0.4 | v0.5 | v0.6 | Goal |
            |---|---|---|---|---|---|
            | Cold start, one request | 412 ms | 388 ms | 301 ms | 244 ms | 250 ms |
            | Cold start, after an update of the app | 1.9 s | 1.7 s | 1.2 s | 0.9 s | 1.0 s |
        """.trimIndent()

        val GROUPED_AND_WIDE = """
            | Tenant | Day | Rate | Burst | p50 | p95 | p99 | Errors |
            |---|---|---:|---:|---:|---:|---:|---:|
            | acme | Monday | 2,000/s | 400 | 1.2 ms | 2.6 ms | 3.1 ms | 0 |
            | | Tuesday | 1,800/s | 400 | 1.1 ms | 2.4 ms | 2.9 ms | 0 |
            | globex | Monday | 500/s | 100 | 1.0 ms | 1.9 ms | 2.4 ms | 0 |
            | | Tuesday | 450/s | 100 | 0.9 ms | 1.8 ms | 2.2 ms | 2 |
        """.trimIndent()
    }
}
