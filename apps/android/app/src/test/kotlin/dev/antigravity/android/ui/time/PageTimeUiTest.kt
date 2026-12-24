package dev.antigravity.android.ui.time

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.TimedLine
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.home.AgentsSidebarDrawerContent
import dev.antigravity.android.ui.home.SearchConversationRow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import java.time.Instant
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The times of a page count on by themselves, on one timer, and only while somebody looks. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class PageTimeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var startMs = at("2026-10-15T12:00:00Z")
    private var zone = TimeZone.getTimeZone("UTC")
    private var reads = 0

    /** The phone's clock goes with the clock of the test. */
    private val phoneClock: () -> Long = {
        reads += 1
        startMs + composeRule.mainClock.currentTime
    }

    private fun at(iso: String): Long = Instant.parse(iso).toEpochMilli()

    private fun show(
        language: AppLanguage = AppLanguage.ENGLISH,
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ) = composeRule.setContent {
        AntigravityTheme(darkTheme = true, language = language) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                ProvidePageNow(clock = phoneClock, timeZone = { zone }, content = content)
            }
        }
    }

    private fun time(id: String = "cas-1"): SemanticsNodeInteraction =
        composeRule.onNodeWithTag(rowTimeTag(id), useUnmergedTree = true)

    private fun home(vararg summaries: CascadeSummary): AntigravityCoreCoordinator =
        AntigravityCoreCoordinator.createEsddVerificationCoordinator().also {
            it.conversationSyncStore.seedFixtureData(emptyList(), emptyList(), summaries.toList())
        }

    private fun summary(updatedAtMs: Long, status: CortexStepStatus = CortexStepStatus.DONE, isUnread: Boolean = true) = CascadeSummary(
        cascadeId = "cas-1",
        title = "Add a rate limiter to the gateway and test it with the staging traffic of last week",
        projectSlug = "ledger-svc",
        workspaceUri = "file:///Users/dev/code/ledger-svc",
        status = status,
        stepCount = 1,
        isUnread = isUnread,
        updatedAtEpochMs = updatedAtMs,
    )

    private fun layoutOf(node: SemanticsNodeInteraction): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.runOnIdle { node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) }
        return layouts.single()
    }

    /** Compose's own `hasVisualOverflow` is no help: it compares with the width of the row, so it is true for every short text. */
    private fun isWhole(node: SemanticsNodeInteraction): Boolean {
        val layout = layoutOf(node)
        return layout.lineCount == 1 && !layout.didOverflowHeight &&
            layout.getLineEnd(0) == layout.layoutInput.text.length && layout.getLineRight(0) <= layout.size.width
    }

    private fun assertOnOneLineAndWhole(node: SemanticsNodeInteraction) {
        node.assertIsDisplayed()
        assertTrue("cut off", isWhole(node))
        val bounds = node.getUnclippedBoundsInRoot()
        assertTrue("$bounds", bounds.right.value <= 412f)
    }

    @Test
    fun aRowOnHomeCountsOnWithoutASync() {
        val coordinator = home(summary(startMs))
        show { AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {}) }
        time().assertTextEquals("now").assertContentDescriptionEquals("just now")

        composeRule.mainClock.advanceTimeBy(60_000)
        time().assertTextEquals("1m").assertContentDescriptionEquals("1 minute ago")

        composeRule.mainClock.advanceTimeBy(4 * 60_000)
        time().assertTextEquals("5m").assertContentDescriptionEquals("5 minutes ago")
    }

    @Test
    fun aRowThatWaitsSaysHowLongAndSpeaksItInFull() {
        val coordinator = home(summary(startMs - 5 * 60_000, CortexStepStatus.WAITING))
        show { AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {}) }
        composeRule.onNodeWithText(" · 5m ago", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasContentDescription(" · 5 minutes ago", substring = true))
    }

    @Test
    fun aRowThatWaitsWithoutATimeSaysOnlyWhatItWaitsFor() {
        val coordinator = home(summary(0L, CortexStepStatus.WAITING))
        show { AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {}) }
        composeRule.onNodeWithText("Review request", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aNewClockOrTimeZoneIsRightAtTheNextMinute() {
        startMs = at("2026-10-15T14:00:00Z")
        show { RowTime("cas-1", at("2026-10-14T23:00:00Z")) }
        time().assertTextEquals("Yesterday")

        zone = TimeZone.getTimeZone("GMT+02:00")
        composeRule.mainClock.advanceTimeBy(60_000)
        time().assertTextEquals("15h")

        startMs += 3 * 86_400_000L
        composeRule.mainClock.advanceTimeBy(60_000)
        time().assertTextEquals("3d")
    }

    @Test
    fun nothingCountsInTheBackgroundAndTheReturnIsRightAtOnce() {
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        owner.registry.currentState = Lifecycle.State.STARTED
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    ProvidePageNow(clock = phoneClock, timeZone = { zone }) { RowTime("cas-1", startMs) }
                }
            }
        }
        time().assertTextEquals("now")

        composeRule.runOnIdle { owner.registry.currentState = Lifecycle.State.CREATED }
        composeRule.waitForIdle()
        val readsBefore = reads
        composeRule.mainClock.advanceTimeBy(5 * 60_000)
        assertEquals(readsBefore, reads)
        time().assertTextEquals("now")

        composeRule.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        composeRule.mainClock.advanceTimeByFrame()
        time().assertTextEquals("5m")
    }

    @Test
    fun withoutATimeThereIsNoTextAndNoSpaceForIt() {
        val times = listOf(null, 0L, -1L, startMs + 5 * 60_000)
        var thenMs by mutableStateOf<Long?>(startMs)
        show {
            Row(Modifier.fillMaxWidth()) {
                Text("Title", Modifier.weight(1f).testTag("title"))
                RowTime("cas-1", thenMs)
            }
        }
        assertTrue(composeRule.onNodeWithTag("title").getUnclippedBoundsInRoot().right.value < 411f)
        for (time in times) {
            thenMs = time
            composeRule.waitForIdle()
            time().assertDoesNotExist()
            assertEquals("$time", 412f, composeRule.onNodeWithTag("title").getUnclippedBoundsInRoot().right.value, 0.5f)
        }
    }

    @Test
    fun aRowOnHomeWithoutATimeHasNone() {
        val coordinator = home(summary(0L))
        show { AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {}) }
        composeRule.onNodeWithTag("home-unread-item-cas-1").assertIsDisplayed()
        time().assertDoesNotExist()
    }

    @Test
    fun largeTextKeepsTheTimeOnOneLineAndTheTitleGivesWay() {
        val coordinator = home(summary(at("2026-08-19T08:00:00Z")))
        show(AppLanguage.ZH_HANS, fontScale = 2f) {
            AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {})
        }
        time().assertTextEquals("8月19日")
        assertOnOneLineAndWhole(time())
    }

    @Test
    fun largeTextGivesATimeBetweenWordsASecondLineInsteadOfCuttingIt() {
        val coordinator = home(summary(startMs - 8 * 60_000, CortexStepStatus.WAITING))
        show(fontScale = 2f) { AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {}) }
        val layout = layoutOf(composeRule.onNodeWithText("Review request · 8m ago", useUnmergedTree = true).assertIsDisplayed())
        assertFalse(layout.didOverflowHeight)
        val lines = (0 until layout.lineCount).map { layout.layoutInput.text.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
        assertEquals(2, lines.size)
        assertTrue("$lines", lines.last().endsWith("8m ago"))
    }

    @Test
    fun atTheUsualSizeATimeBetweenWordsStaysOnOneLine() {
        val words = "Review a request with a very long name that never fits beside anything"
        show { TimedLine("$words · 8m ago", spoken = "$words · 8 minutes ago", style = TextStyle(), color = Color.White, modifier = Modifier.testTag("line")) }
        assertEquals(1, layoutOf(composeRule.onNodeWithTag("line")).lineCount)
    }

    @Test
    fun theCheckForAWholeTimeSeesOneThatIsCut() {
        show(AppLanguage.ZH_HANS, fontScale = 2f) {
            Column {
                Row(Modifier.width(60.dp)) { RowTime("narrow", at("2025-12-19T08:00:00Z")) }
                Row(Modifier.fillMaxWidth()) { RowTime("wide", at("2025-12-19T08:00:00Z")) }
            }
        }
        assertFalse(isWhole(time("narrow")))
        assertTrue(isWhole(time("wide")))
    }

    @Test
    fun largeTextInTheDrawerAndTheSearchToo() {
        val coordinator = home(summary(at("2026-08-19T08:00:00Z"), isUnread = false))
        var isSearch by mutableStateOf(false)
        show(AppLanguage.ZH_HANS, fontScale = 2f) {
            if (isSearch) {
                SearchConversationRow(
                    cascadeId = "cas-1", title = "Add a rate limiter to the gateway", project = "ledger-svc",
                    updatedAtMs = at("2025-12-19T08:00:00Z"), activity = null, animated = false,
                    segmentPosition = PocketIonSegmentedPosition.SINGLE, onClick = {},
                )
            } else {
                AgentsSidebarDrawerContent(
                    coordinator = coordinator, onNewConversation = {}, onOpenAutomations = {}, onOpenCustomizations = {},
                    onOpenDisplayOptions = {}, onOpenNewProject = {}, onOpenConversation = {}, onLongPressConversation = {},
                    onOpenSettings = {}, activeHighlightCascadeId = "",
                )
            }
        }
        time().assertTextEquals("8月19日")
        assertOnOneLineAndWhole(time())

        isSearch = true
        composeRule.waitForIdle()
        time().assertTextEquals("2025年12月19日")
        assertOnOneLineAndWhole(time())
    }

    @Test
    fun lateLastNightIsMinutesAgoAndTheDayBeforeIsYesterday() {
        startMs = at("2026-10-15T00:10:00Z")
        show {
            Column {
                RowTime("late", at("2026-10-14T23:50:00Z"))
                RowTime("before", at("2026-10-14T09:00:00Z"))
            }
        }
        time("late").assertTextEquals("20m")
        time("before").assertTextEquals("Yesterday")
    }

    @Test
    fun yesterdayIsChineseInChinese() {
        show(AppLanguage.ZH_HANS) { RowTime("cas-1", at("2026-10-14T09:00:00Z")) }
        time().assertTextEquals("昨天")
    }

    @Test
    fun aRunCountsEachSecondOnOneTimerAndOnlyWhileItIsShown() {
        var clocks by mutableIntStateOf(2)
        lateinit var seconds: PageSeconds
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CompositionLocalProvider(LocalPageClock provides phoneClock) {
                    seconds = rememberPageSeconds()
                    Column {
                        repeat(clocks) { RunningClock(startMs - 3_849_000, seconds, Modifier.testTag("clock-$it")) }
                        RunningClock(null, seconds, Modifier.testTag("no-start"))
                        RunningClock(startMs + 3_600_000, seconds, Modifier.testTag("future"))
                    }
                }
            }
        }
        composeRule.onNodeWithTag("no-start").assertDoesNotExist()
        composeRule.onNodeWithTag("future").assertDoesNotExist()
        composeRule.onNodeWithTag("clock-0").assertTextEquals("1:04:09").assertContentDescriptionEquals("1h 4m")

        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag("clock-0").assertTextEquals("1:04:10")
        composeRule.onNodeWithTag("clock-1").assertTextEquals("1:04:10")

        val readsBefore = reads
        composeRule.mainClock.advanceTimeBy(10_000)
        assertEquals("two clocks, one timer", 10, reads - readsBefore)

        clocks = 0
        composeRule.waitForIdle()
        assertTrue("one with a start in the future still waits", seconds.isCounting)
    }

    @Test
    fun withoutARunNothingCounts() {
        lateinit var seconds: PageSeconds
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CompositionLocalProvider(LocalPageClock provides phoneClock) {
                    seconds = rememberPageSeconds()
                    RunningClock(null, seconds)
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(10_000)
        assertEquals(0, reads)
        assertFalse(seconds.isCounting)
    }
}
