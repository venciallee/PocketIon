package dev.antigravity.shared.protocol

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Counts the bytes that arrive for one logical read, so a slow transfer is not mistaken for a stuck one. */
public class TransferWatch internal constructor(
    /** How long the reader waits for a first answer, or null when the watch only counts. */
    internal val answerBudgetMs: Long? = null,
) : AbstractCoroutineContextElement(Key) {
    public companion object Key : CoroutineContext.Key<TransferWatch>

    private val received = MutableStateFlow(0L)
    private val followed = MutableStateFlow<Set<TransferWatch>>(emptySet())

    internal val receivedBytes: Long
        get() = received.value + followed.value.sumOf { it.receivedBytes }

    internal fun recordBytes(count: Int) = received.update { it + count }

    /** Also counts what arrives for [other], which does part of this read, perhaps in a task shared with other readers. */
    internal fun follow(other: TransferWatch) {
        if (other !== this) followed.update { it + other }
    }
}

private class TransferStalledException : Exception("No data arrived before the deadline")

/** A transfer past its deadline must deliver something within this time to continue. */
private const val TRANSFER_PROGRESS_WINDOW_MS = 1_500L

/**
 * Like [withTimeoutOrNull], but a transfer that is still delivering data at [timeoutMs] may go on, up to [maxMs].
 * Dropping a half-received page and asking for it again never finishes on a slow link.
 */
public suspend fun <T> withTransferTimeoutOrNull(
    timeoutMs: Long,
    maxMs: Long,
    block: suspend () -> T,
): T? {
    if (maxMs <= timeoutMs) return withTimeoutOrNull(timeoutMs) { block() }
    val watch = TransferWatch(timeoutMs)
    currentCoroutineContext()[TransferWatch]?.follow(watch)
    return try {
        withTimeoutOrNull(maxMs) {
            coroutineScope {
                val watchdog = launch {
                    delay(timeoutMs)
                    var seenBytes = 0L
                    while (watch.receivedBytes > seenBytes) {
                        seenBytes = watch.receivedBytes
                        delay(TRANSFER_PROGRESS_WINDOW_MS)
                    }
                    throw TransferStalledException()
                }
                try {
                    withContext(watch) { block() }
                } finally {
                    watchdog.cancel()
                }
            }
        }
    } catch (_: TransferStalledException) {
        null
    }
}
