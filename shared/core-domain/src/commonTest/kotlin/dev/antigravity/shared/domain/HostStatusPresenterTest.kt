package dev.antigravity.shared.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HostStatusPresenterTest {
    private val inputs = MutableStateFlow<Map<String, HostStatusInput>?>(facts(HostFact.ONLINE))
    private var clockReads = 0
    private val stops = mutableListOf<Throwable>()

    private fun facts(fact: HostFact) = mapOf("all" to HostStatusInput(fact))

    private fun TestScope.present(inputs: Flow<Map<String, HostStatusInput>?> = this@HostStatusPresenterTest.inputs): HostStatusPresenter {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val presenter = HostStatusPresenter(scope, inputs, clockMs = { clockReads++; currentTime }, onStopped = { stops += it })
        presenter.start().invokeOnCompletion { scope.cancel() }
        runCurrent()
        return presenter
    }

    private fun HostStatusPresenter.state() = shown.value["all"]?.state

    @Test
    fun theWordComesWithoutANewFact() = runTest {
        val presenter = present()
        inputs.value = facts(HostFact.BEHIND)
        advanceTimeBy(1_999)
        assertEquals(HostShown.ONLINE, presenter.state())
        advanceTimeBy(2)
        assertEquals(HostShown.SYNCING, presenter.state())
    }

    @Test
    fun nothingIsAskedWhileAllIsWell() = runTest {
        present()
        val before = clockReads
        advanceTimeBy(600_000)
        assertEquals(before, clockReads)
    }

    @Test
    fun aWaitEndsWithOneWakeUp() = runTest {
        present()
        val before = clockReads
        inputs.value = facts(HostFact.BEHIND)
        advanceUntilIdle()
        assertEquals(before + 2, clockReads)
    }

    @Test
    fun theBackgroundAsksNothingAndTheWayBackAsksOnce() = runTest {
        val presenter = present()
        inputs.value = facts(HostFact.LATE)
        advanceTimeBy(100)
        inputs.value = null
        runCurrent()
        val before = clockReads
        advanceTimeBy(60_000)
        assertEquals(before, clockReads)
        assertEquals(HostShown.ONLINE, presenter.state())
        inputs.value = facts(HostFact.ONLINE)
        runCurrent()
        assertEquals(before + 1, clockReads)
        assertEquals(HostShown.ONLINE, presenter.state())
    }

    /** Nobody looked meanwhile, so a wait that ran when the app went away starts anew. */
    @Test
    fun aWaitDoesNotGoOnInTheBackground() = runTest {
        for (fact in listOf(HostFact.BEHIND, HostFact.LATE)) {
            inputs.value = facts(HostFact.ONLINE)
            val presenter = present()
            inputs.value = facts(fact)
            advanceTimeBy(1_500)
            inputs.value = null
            advanceTimeBy(60_000)
            inputs.value = facts(fact)
            advanceTimeBy(1_999)
            assertEquals(HostShown.ONLINE, presenter.state(), "$fact")
            advanceTimeBy(2)
            assertEquals(HostShown.SYNCING, presenter.state(), "$fact")
        }
    }

    @Test
    fun whatIsShownStaysOnTheWayBack() = runTest {
        inputs.value = facts(HostFact.LATE)
        val presenter = present()
        advanceTimeBy(5_000)
        assertEquals(HostShown.SYNCING, presenter.state())
        inputs.value = null
        advanceTimeBy(60_000)
        assertEquals(HostShown.SYNCING, presenter.state())
        inputs.value = facts(HostFact.LATE)
        advanceTimeBy(9_999)
        assertEquals(HostShown.SYNCING, presenter.state())
        advanceTimeBy(2)
        assertEquals(HostShown.DELAYED, presenter.state())
    }

    @Test
    fun afterAFailureTheScreensGoBackToWhatIsKnown() = runTest {
        val presenter = present(flow { emit(facts(HostFact.ONLINE)); error("broken") })
        assertTrue(presenter.shown.value.isEmpty())
        assertEquals("broken", stops.single().message)
    }
}
