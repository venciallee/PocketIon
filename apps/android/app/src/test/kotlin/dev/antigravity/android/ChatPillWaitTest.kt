package dev.antigravity.android

import dev.antigravity.android.ui.chat.ChatPillWait
import dev.antigravity.shared.model.LoadingPhase
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The pill over the chat, with a clock that the test turns. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatPillWaitTest {

    private fun TestScope.start(wait: ChatPillWait): Job = backgroundScope.launch { wait.run() }.also { runCurrent() }

    private fun TestScope.turnTheClock(byMs: Long) {
        advanceTimeBy(byMs)
        runCurrent()
    }

    @Test
    fun nothingThenARingThenWordsThenRetry() = runTest {
        val wait = ChatPillWait(backgroundScope)
        start(wait)
        assertEquals(LoadingPhase.NOTHING, wait.phase)
        turnTheClock(UeSpec.Wait.SHOW - 1)
        assertEquals(LoadingPhase.NOTHING, wait.phase)
        turnTheClock(1)
        assertEquals(LoadingPhase.SHOWS, wait.phase)
        turnTheClock(UeSpec.Wait.SAY - UeSpec.Wait.SHOW - 1)
        assertEquals(LoadingPhase.SHOWS, wait.phase)
        turnTheClock(1)
        assertEquals(LoadingPhase.SAYS, wait.phase)
        turnTheClock(UeSpec.Wait.WAY_OUT - UeSpec.Wait.SAY - 1)
        assertEquals(LoadingPhase.SAYS, wait.phase)
        turnTheClock(1)
        assertEquals(LoadingPhase.WAY_OUT, wait.phase)
    }

    @Test
    fun whatIsOverQuicklyShowsNothing() = runTest {
        val wait = ChatPillWait(backgroundScope)
        val running = start(wait)
        turnTheClock(UeSpec.Wait.SHOW - 1)
        running.cancel()
        backgroundScope.launch { wait.finish() }
        turnTheClock(UeSpec.Wait.HOLD)
        assertEquals(LoadingPhase.NOTHING, wait.phase)
    }

    @Test
    fun aRingThatShowsStaysForHalfASecond() = runTest {
        val wait = ChatPillWait(backgroundScope)
        val running = start(wait)
        turnTheClock(UeSpec.Wait.SHOW + 100)
        running.cancel()
        backgroundScope.launch { wait.finish() }
        turnTheClock(UeSpec.Wait.HOLD - 100 - 1)
        assertEquals(LoadingPhase.SHOWS, wait.phase)
        turnTheClock(1)
        assertEquals(LoadingPhase.NOTHING, wait.phase)
    }

    @Test
    fun theNextWaitGoesOnWhileThePillStillShows() = runTest {
        val wait = ChatPillWait(backgroundScope)
        val first = start(wait)
        turnTheClock(UeSpec.Wait.SHOW + 100)
        first.cancel()
        val finishing = backgroundScope.launch { wait.finish() }
        turnTheClock(100)
        finishing.cancel()
        start(wait)
        assertEquals(LoadingPhase.SHOWS, wait.phase)
        turnTheClock(UeSpec.Wait.SAY - UeSpec.Wait.SHOW)
        assertEquals(LoadingPhase.SAYS, wait.phase)
    }

    @Test
    fun retryCountsAgainAndKeepsTheRing() = runTest {
        val wait = ChatPillWait(backgroundScope)
        start(wait)
        turnTheClock(UeSpec.Wait.WAY_OUT)
        assertEquals(LoadingPhase.WAY_OUT, wait.phase)

        wait.startAgain()
        assertEquals(1, wait.attempt)
        assertEquals(LoadingPhase.SHOWS, wait.phase)
        start(wait)
        turnTheClock(UeSpec.Wait.WAY_OUT - UeSpec.Wait.SHOW)
        assertEquals(LoadingPhase.WAY_OUT, wait.phase)
    }
}
