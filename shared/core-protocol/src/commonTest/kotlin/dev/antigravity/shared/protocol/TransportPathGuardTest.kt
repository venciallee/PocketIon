package dev.antigravity.shared.protocol

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TransportPathGuardTest {
    private class FakeConnection(val name: String) {
        var silent = false
        var refused = false
        var rttMs = 100L
        var pings = 0

        suspend fun roundTrip() {
            if (refused) error("connection refused")
            if (silent) awaitCancellation()
            delay(rttMs)
        }
    }

    private class Fixture(scope: TestScope, nextIsSilent: Boolean = false) {
        val first = FakeConnection("first")
        val opened = mutableListOf(first)
        val verdicts = mutableListOf<PathVerdict>()
        val guard: TransportPathGuard<FakeConnection>

        init {
            var created: TransportPathGuard<FakeConnection>? = null
            guard = TransportPathGuard(
                label = "test",
                initialClient = first,
                scope = scope.backgroundScope,
                // Offset keeps "never" (0) distinct from the virtual start time.
                clockMs = { 1_000_000L + scope.currentTime },
                ping = { it.pings += 1; it.roundTrip() },
                replace = {
                    val next = FakeConnection("next${opened.size}").apply { silent = nextIsSilent }
                    opened += next
                    checkNotNull(created).adopt(next)
                    true
                },
                onVerdict = { verdicts += it },
            )
            created = guard
        }

        suspend fun request(budgetMs: Long = 20_000L, isBulk: Boolean = false): String =
            guard.execute(budgetMs, isBulk) { generation, ticket ->
                generation.client.roundTrip()
                generation.recordAnswer(ticket)
                generation.client.name
            }
    }

    @Test
    fun `healthy requests send no extra traffic`() = runTest {
        val fixture = Fixture(this)
        repeat(5) { assertEquals("first", fixture.request()) }
        assertEquals(0, fixture.first.pings)
        assertEquals(1, fixture.opened.size)
    }

    @Test
    fun `slow Desktop does not replace an answering connection`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        val result = fixture.guard.execute(60_000L) { _, _ -> delay(30_000L); "slow" }
        assertEquals("slow", result)
        assertEquals(1, fixture.opened.size)
        assertTrue(fixture.first.pings in 1..4, "pings=${fixture.first.pings}")
        assertTrue(fixture.verdicts.all { it == PathVerdict.ANSWERING })
    }

    @Test
    fun `silent connection is replaced and its waiting request fails early`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        fixture.first.silent = true
        val startedAt = currentTime
        assertFailsWith<TransportConnectionDeadException> { fixture.request(budgetMs = 20_000L) }
        assertTrue(currentTime - startedAt <= 7_200L, "took ${currentTime - startedAt}ms")
        assertEquals("next1", fixture.request())
        assertEquals(listOf(PathVerdict.CONNECTION_DEAD), fixture.verdicts)
    }

    @Test
    fun `quiet connection is checked before a write`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        fixture.first.silent = true
        delay(30_000L)
        val startedAt = currentTime
        assertEquals(PathVerdict.CONNECTION_DEAD, fixture.guard.ensureAnswering())
        assertTrue(currentTime - startedAt <= 3_200L, "took ${currentTime - startedAt}ms")
        assertEquals("next1", fixture.request())
    }

    @Test
    fun `recently answering connection is not checked before a write`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        delay(5_000L)
        assertEquals(PathVerdict.ANSWERING, fixture.guard.ensureAnswering())
        assertEquals(0, fixture.first.pings)
    }

    @Test
    fun `write is checked sooner while another request is waiting`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        fixture.first.silent = true
        val waiting = async { runCatching { fixture.request() } }
        delay(2_500L)
        assertEquals(PathVerdict.CONNECTION_DEAD, fixture.guard.ensureAnswering())
        assertTrue(waiting.await().exceptionOrNull() is TransportConnectionDeadException)
    }

    @Test
    fun `phone without a network path keeps waiting requests and does not churn connections`() = runTest {
        val fixture = Fixture(this, nextIsSilent = true)
        fixture.request()
        fixture.first.silent = true
        delay(30_000L)
        repeat(4) {
            assertTrue(fixture.guard.verifyNow() in setOf(PathVerdict.PATH_DOWN, PathVerdict.UNKNOWN))
        }
        assertEquals(2, fixture.opened.size)
    }

    @Test
    fun `concurrent requests share one check`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        fixture.first.silent = true
        val waiting = List(8) { async { runCatching { fixture.request() }.exceptionOrNull() } }
        assertTrue(waiting.all { it.await() is TransportConnectionDeadException })
        assertEquals(1, fixture.first.pings)
        assertEquals(2, fixture.opened.size)
    }

    @Test
    fun `late answer on the old connection keeps its requests alive`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        // Slower than the longest ping wait, but still ahead of the new connection's answer.
        fixture.first.rttMs = fixture.guard.tuning.maxPingBudgetMs + 50L
        delay(20_000L)
        assertEquals(PathVerdict.ANSWERING, fixture.guard.ensureAnswering())
        assertFalse(fixture.verdicts.contains(PathVerdict.CONNECTION_DEAD))
    }

    @Test
    fun `request that already has headers may finish its body after retirement`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        val generation = fixture.guard.current
        val body = CompletableDeferred<String>()
        val download = async {
            fixture.guard.execute(60_000L) { _, ticket ->
                generation.recordAnswer(ticket)
                body.await()
            }
        }
        runCurrent()
        generation.retired.complete(Unit)
        advanceTimeBy(10L)
        body.complete("page")
        assertEquals("page", download.await())
    }

    @Test
    fun `large transfer gives the ping more time`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        fixture.first.rttMs = 6_000L
        assertEquals("first", fixture.request(budgetMs = 60_000L, isBulk = true))
        assertEquals(1, fixture.opened.size)
    }

    @Test
    fun `engine reported failure is retried on the same client`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        fixture.first.refused = true
        assertEquals(PathVerdict.PATH_DOWN, fixture.guard.verifyNow())
        assertSame(fixture.first, fixture.guard.current.client)
        fixture.first.refused = false
        assertEquals(PathVerdict.ANSWERING, fixture.guard.verifyNow())
    }

    @Test
    fun `open stream may emit and ends when its connection dies`() = runTest {
        val fixture = Fixture(this)
        val received = mutableListOf<String>()
        val stream = flow {
            fixture.guard.execute<Unit>(
                budgetMs = 60_000L,
                failAfterHeaders = true,
                checkSilenceMs = 30_000L,
            ) { generation, ticket ->
                generation.recordAnswer(ticket)
                emit("frame")
                awaitCancellation()
            }
        }
        val collecting = async { runCatching { stream.collect { received += it } }.exceptionOrNull() }
        runCurrent()
        fixture.first.silent = true
        val startedAt = currentTime
        assertTrue(collecting.await() is TransportConnectionDeadException)
        assertEquals(listOf("frame"), received)
        assertTrue(currentTime - startedAt <= 34_000L, "took ${currentTime - startedAt}ms")
    }

    private fun TestScope.openStream(fixture: Fixture) = async {
        runCatching {
            fixture.guard.execute<Unit>(60_000L, failAfterHeaders = true, checkSilenceMs = 30_000L) { generation, ticket ->
                generation.recordAnswer(ticket)
                awaitCancellation()
            }
        }.exceptionOrNull()
    }

    @Test
    fun `a stream that lost its connection during an outage ends once the network is back`() = runTest {
        val fixture = Fixture(this, nextIsSilent = true)
        val stream = openStream(fixture)
        runCurrent()
        fixture.first.silent = true
        delay(60_000L)
        assertEquals(PathVerdict.PATH_DOWN, fixture.verdicts.last())
        assertTrue(stream.isActive)

        val networkBackAt = currentTime
        fixture.opened.last().silent = false
        assertTrue(withTimeout(300_000L) { stream.await() } is TransportConnectionDeadException)
        assertTrue(currentTime - networkBackAt <= 34_000L, "took ${currentTime - networkBackAt}ms")
    }

    @Test
    fun `a stream on a replaced but healthy connection stays open`() = runTest {
        val fixture = Fixture(this)
        val stream = openStream(fixture)
        runCurrent()
        fixture.guard.adopt(FakeConnection("reset"))
        delay(300_000L)
        assertTrue(stream.isActive)
        stream.cancelAndJoin()
    }

    @Test
    fun `a connection that never answered is replaced after a while`() = runTest {
        val fixture = Fixture(this)
        fixture.first.silent = true
        val failure = runCatching { withTimeout(300_000L) { fixture.request(budgetMs = 90_000L) } }.exceptionOrNull()
        assertTrue(failure is TransportConnectionDeadException)
        assertTrue(currentTime in fixture.guard.tuning.replaceUnansweredAfterMs..30_000L, "took ${currentTime}ms")
        assertEquals(2, fixture.opened.size)
    }

    @Test
    fun `cancelling a request does not disturb the connection`() = runTest {
        val fixture = Fixture(this)
        fixture.request()
        fixture.first.silent = true
        val job = launch { fixture.request() }
        runCurrent()
        job.cancelAndJoin()
        assertEquals(1, fixture.opened.size)
        assertFalse(fixture.guard.current.isSuspect(TransportPathTuning()))
    }

    @Test
    fun `request failure reaches the caller unchanged`() = runTest {
        val fixture = Fixture(this)
        val error = assertFailsWith<IllegalStateException> {
            fixture.guard.execute<String>(1_000L) { _, _ -> error("boom") }
        }
        assertEquals("boom", error.message)
    }

    @Test
    fun `disabled guard is a pass through`() = runTest {
        val fixture = Fixture(this)
        fixture.guard.enabled = false
        fixture.request()
        delay(60_000L)
        assertEquals(PathVerdict.ANSWERING, fixture.guard.ensureAnswering())
        assertEquals(PathVerdict.UNKNOWN, fixture.guard.verifyNow())
        assertEquals(0, fixture.first.pings)
    }

    @Test
    fun aRepeatGetsTheRestOfTheLimitButAtLeastHalf() {
        assertEquals(6_000L, repeatTimeoutMs(limitMs = 8_000L, spentMs = 2_000L))
        assertEquals(4_000L, repeatTimeoutMs(limitMs = 8_000L, spentMs = 7_500L))
        assertEquals(8_000L, repeatTimeoutMs(limitMs = 8_000L, spentMs = -500L), "The clock moved back")
    }
}
