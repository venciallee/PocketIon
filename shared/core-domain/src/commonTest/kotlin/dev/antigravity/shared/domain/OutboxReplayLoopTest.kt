package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OutboxReplayLoopTest {
    private fun message(id: String, dueInMs: Long = 0L, cascade: String = "demo-chat") = DurableOutboxEntry(
        id = id,
        cascadeId = cascade,
        kind = OutboxPayloadKind.USER_MESSAGE,
        messageText = id,
        clientMessageId = "msg-$id",
        nextRetryAtEpochMs = if (dueInMs > 0L) currentTimeMillis() + dueInMs else 0L,
    )

    private inner class Fixture(private val test: TestScope, vararg queued: DurableOutboxEntry) {
        var queue = queued.toList()
        val failedSends = MutableStateFlow<Map<String, FailedSendRequest>>(emptyMap())
        val replaysAtMs = mutableListOf<Long>()
        val failures = mutableListOf<Throwable>()
        var isPaused = false
        var onReplay: () -> Unit = {}
        var onLook: () -> Unit = {}

        val loop = OutboxReplayLoop(
            scope = test.backgroundScope,
            failedSends = failedSends,
            backoffDelaysMs = { OutboxRetryPolicy.BACKOFF_DELAYS_MS },
            isPaused = { isPaused },
            look = {
                onLook()
                OutboxLook.of(queue, failedSends.value)
            },
            replayDue = {
                replaysAtMs += test.currentTime
                onReplay()
            },
            onReplayFailed = { failures += it },
        )
    }

    @Test
    fun `it keeps looking for the whole time a message may wait`() = runTest {
        val fixture = Fixture(this, message("a"), message("b"))
        fixture.loop.request()

        advanceTimeBy(OutboxRetryPolicy.STALE_OUTBOX_TTL_MS)

        assertTrue(OutboxRetryPolicy.STALE_OUTBOX_TTL_MS - fixture.replaysAtMs.last() < 30_000L, "${fixture.replaysAtMs}")
    }

    @Test
    fun `it reports an unreadable queue and goes on`() = runTest {
        val fixture = Fixture(this, message("a"))
        var failuresLeft = 2
        fixture.onLook = { if (failuresLeft-- > 0) error("storage is busy") }
        fixture.loop.request()

        advanceTimeBy(60_000L)

        assertEquals(listOf<String?>("storage is busy", "storage is busy"), fixture.failures.map { it.message })
        assertTrue(fixture.replaysAtMs.isNotEmpty(), "the queue is still replayed without a new request")
    }

    @Test
    fun `it stops when the queue is empty and when nothing moves any more`() = runTest {
        val emptied = Fixture(this, message("a"))
        emptied.onReplay = { emptied.queue = emptyList() }
        val stuck = Fixture(this, message("a"))
        emptied.loop.request()
        stuck.loop.request()

        advanceTimeBy(3_600_000L)

        assertEquals(1, emptied.replaysAtMs.size)
        assertTrue(stuck.replaysAtMs.last() < 720_000L)
    }

    @Test
    fun `a new message does not wait for an older one that is due much later`() = runTest {
        val fixture = Fixture(this, message("later", dueInMs = 60_000L))
        fixture.loop.request()
        advanceTimeBy(1_000L)

        fixture.queue += message("now", cascade = "demo-other-chat")
        fixture.loop.request()
        advanceTimeBy(3_000L)

        assertEquals(1, fixture.replaysAtMs.size)
    }

    @Test
    fun `messages behind a failed one are looked at as soon as it is gone`() = runTest {
        val fixture = Fixture(this, message("b"))
        fixture.failedSends.value = mapOf(
            "demo-chat" to FailedSendRequest("demo-chat", 1, "a", clientMessageId = "msg-a"),
        )
        fixture.loop.request()
        advanceTimeBy(120_000L)
        assertEquals(emptyList(), fixture.replaysAtMs)

        fixture.failedSends.value = emptyMap()
        advanceTimeBy(3_000L)
        assertEquals(1, fixture.replaysAtMs.size)
    }

    @Test
    fun `a failing replay is reported and does not end the loop`() = runTest {
        val fixture = Fixture(this, message("a"))
        fixture.onReplay = { if (fixture.replaysAtMs.size == 1) error("disk full") else fixture.queue = emptyList() }
        fixture.loop.request()

        advanceTimeBy(60_000L)

        assertEquals(listOf("disk full"), fixture.failures.map { it.message })
        assertEquals(2, fixture.replaysAtMs.size)
    }

    @Test
    fun `it pauses with the app and starts again on request`() = runTest {
        val fixture = Fixture(this, message("a"))
        fixture.isPaused = true
        fixture.loop.request()
        advanceTimeBy(60_000L)
        assertEquals(emptyList(), fixture.replaysAtMs)

        fixture.isPaused = false
        fixture.loop.request()
        advanceTimeBy(3_000L)
        assertEquals(1, fixture.replaysAtMs.size)

        fixture.loop.cancel()
        advanceUntilIdle()
        fixture.loop.request()
        advanceTimeBy(3_000L)
        assertEquals(2, fixture.replaysAtMs.size)
    }
}
