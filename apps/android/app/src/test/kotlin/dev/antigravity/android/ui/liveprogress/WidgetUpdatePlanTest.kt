package dev.antigravity.android.ui.liveprogress

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeConversationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as `WidgetReloadPlanTests.swift`. */
class WidgetUpdatePlanTest {

    private val interval = WidgetUpdatePlan.PROGRESS_INTERVAL_MS
    private val drawnAt = 50_000L
    private val soon = drawnAt + 200

    private fun row(id: String, state: UeConversationState, step: Int = 2, isGrey: Boolean = false) = GlanceWidgetRowModel(
        cascadeId = id,
        title = "Fix flaky test",
        compactSubtitle = "$step/5",
        trailingLabel = "$step/5",
        state = state,
        isGrey = isGrey,
    )

    private fun widget(vararg rows: GlanceWidgetRowModel, isOffline: Boolean = false) = GlanceWidgetPresentation(
        rows = rows.toList(),
        isOffline = isOffline,
        offlineHostLabel = null,
        language = AppLanguage.ENGLISH,
    )

    private fun waitMs(next: GlanceWidgetPresentation, after: GlanceWidgetPresentation, nowMs: Long = soon): Long =
        WidgetUpdatePlan().showing(after, drawnAt).waitMs(next, nowMs)

    @Test
    fun theDotGoesOutAtOnceWhenTheConversationIsRead() {
        val shown = widget(row("a", UeConversationState.UNREAD))
        assertEquals(0L, waitMs(widget(row("a", UeConversationState.READ)), after = shown))
    }

    @Test
    fun aNewReplyAFailureAndAQuestionShowAtOnce() {
        val running = widget(row("a", UeConversationState.RUNNING))
        for (state in listOf(UeConversationState.UNREAD, UeConversationState.FAILED, UeConversationState.NEEDS_YOU)) {
            assertEquals("$state", 0L, waitMs(widget(row("a", state)), after = running))
        }
    }

    @Test
    fun anotherConversationShowsAtOnce() {
        val shown = widget(row("a", UeConversationState.READ))
        assertEquals(0L, waitMs(widget(row("b", UeConversationState.READ)), after = shown))
        assertEquals(0L, waitMs(widget(row("b", UeConversationState.RUNNING), row("a", UeConversationState.READ)), after = shown))
        assertEquals(0L, waitMs(widget(), after = shown))
    }

    @Test
    fun aComputerThatIsLostOrBackShowsAtOnce() {
        val online = widget(row("a", UeConversationState.READ))
        val offline = widget(row("a", UeConversationState.READ, isGrey = true), isOffline = true)
        assertEquals(0L, waitMs(offline, after = online))
        assertEquals(0L, waitMs(online, after = offline))
    }

    @Test
    fun aStepWaitsForTheRestOfItsTurn() {
        val shown = widget(row("a", UeConversationState.RUNNING, step = 2))
        val next = widget(row("a", UeConversationState.RUNNING, step = 3))
        assertEquals(interval - 200, waitMs(next, after = shown))
        assertEquals(0L, waitMs(next, after = shown, nowMs = drawnAt + interval))
    }

    @Test
    fun whichRunningConversationComesFirstIsProgressToo() {
        fun twoAndAReply(first: String, second: String) = widget(
            row(first, UeConversationState.RUNNING),
            row(second, UeConversationState.RUNNING),
            row("c", UeConversationState.UNREAD),
        )
        assertTrue(waitMs(twoAndAReply("b", "a"), after = twoAndAReply("a", "b")) > 0L)
        assertTrue(waitMs(twoAndAReply("d", "a"), after = twoAndAReply("a", "b")) > 0L)
    }

    @Test
    fun theFirstOneIsDrawnAtOnceAndAClockThatStartedAgainDoesNotStopTheNext() {
        val shown = widget(row("a", UeConversationState.UNREAD))
        assertEquals(0L, WidgetUpdatePlan().waitMs(shown, nowMs = 10L))
        assertEquals(interval, waitMs(shown, after = shown, nowMs = 10L))
    }
}
