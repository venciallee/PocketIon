package dev.antigravity.shared.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Loads an older page with the same two-stage budget the app uses: 6 s, then half the page in what is left of 9 s. */
internal object HistoryPageProbe {
    private const val CASCADE_ID = "demo-chat"
    private const val TOTAL_STEPS = 400
    private const val PAGE_STEPS = 40

    suspend fun scrollUp(client: AntigravityKmpRpcClient, before: Int, maxTransferMs: Long = 0L): Int {
        val startedAt = currentTimeMillis()
        return try {
            fetch(client, before - PAGE_STEPS, before, 6_000L, maxTransferMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val leftMs = 9_000L - (currentTimeMillis() - startedAt)
            if (leftMs < 1_500L) throw e
            fetch(client, before - PAGE_STEPS / 2, before, leftMs, maxTransferMs)
        }
    }

    private suspend fun fetch(client: AntigravityKmpRpcClient, start: Int, end: Int, timeoutMs: Long, maxTransferMs: Long): Int =
        client.fetchBoundedHistoryPage(
            CASCADE_ID, start, end, TOTAL_STEPS, perCallTimeoutMs = timeoutMs, maxTransferMs = maxTransferMs,
        ).size

    /** Keeps scrolling like an impatient user and reports each attempt. */
    suspend fun untilLoaded(client: AntigravityKmpRpcClient, before: Int, maxMs: Long, maxTransferMs: Long = 0L): String {
        val startedAt = currentTimeMillis()
        val trail = mutableListOf<String>()
        while (currentTimeMillis() - startedAt < maxMs) {
            val attemptAt = currentTimeMillis()
            val result = runCatching { scrollUp(client, before, maxTransferMs) }
            val tookMs = currentTimeMillis() - attemptAt
            if (result.isSuccess) {
                return "failures=${trail.size} loadedMs=${currentTimeMillis() - startedAt} rows=${result.getOrNull()} trail=${trail + "ok:${tookMs}ms"}"
            }
            trail += "fail:${tookMs}ms"
            delay(500L)
        }
        return "failures=${trail.size} loadedMs=never(>${maxMs}ms) trail=$trail"
    }
}
