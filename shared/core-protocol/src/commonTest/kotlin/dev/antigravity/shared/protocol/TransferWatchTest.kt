package dev.antigravity.shared.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A slow page must finish; a stuck one must still fail on time. */
@OptIn(ExperimentalCoroutinesApi::class)
class TransferWatchTest {
    private suspend fun receive(chunks: Int, everyMs: Long): String {
        val watch = checkNotNull(currentCoroutineContext()[TransferWatch])
        repeat(chunks) {
            delay(everyMs)
            watch.recordBytes(1_000)
        }
        return "page"
    }

    @Test
    fun `a page that keeps arriving may finish after its deadline`() = runTest {
        assertEquals("page", withTransferTimeoutOrNull(6_000L, 25_000L) { receive(chunks = 20, everyMs = 500L) })
        assertEquals(10_000L, currentTime)
    }

    @Test
    fun `a page that never starts fails at its deadline`() = runTest {
        assertNull(withTransferTimeoutOrNull(6_000L, 25_000L) { awaitCancellation() })
        assertEquals(6_000L, currentTime)
    }

    @Test
    fun `a page that stops arriving fails soon after`() = runTest {
        val page = withTransferTimeoutOrNull(6_000L, 25_000L) {
            receive(chunks = 14, everyMs = 500L)
            awaitCancellation()
        }
        assertNull(page)
        assertTrue(currentTime in 7_000L..10_000L, "failed after ${currentTime}ms")
    }

    @Test
    fun `an endless trickle ends at the hard limit`() = runTest {
        assertNull(withTransferTimeoutOrNull(6_000L, 25_000L) { receive(chunks = Int.MAX_VALUE, everyMs = 500L) })
        assertEquals(25_000L, currentTime)
    }

    @Test
    fun `without extra transfer time the deadline is exact`() = runTest {
        assertNull(withTransferTimeoutOrNull(6_000L, 0L) { delay(7_000L) })
        assertEquals(6_000L, currentTime)
    }

    @Test
    fun `failures and cancellation reach the caller`() = runTest {
        assertFailsWith<IllegalStateException> { withTransferTimeoutOrNull(6_000L, 25_000L) { error("server said no") } }
        val reading = async { withTransferTimeoutOrNull(6_000L, 25_000L) { awaitCancellation() } }
        delay(100L)
        reading.cancel()
        assertFailsWith<CancellationException> { reading.await() }
    }
}
