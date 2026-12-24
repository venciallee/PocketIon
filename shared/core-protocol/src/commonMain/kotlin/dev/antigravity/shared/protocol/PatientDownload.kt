package dev.antigravity.shared.protocol

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import okio.Buffer

/**
 * When to give up on a large answer. Its size must not end it, only silence: a list that takes 40
 * seconds to arrive on a slow link is a success, and starting it over would make the link slower.
 */
internal data class DownloadPatience(
    /** By now the connection must have carried some answer, or it is taken for dead. */
    val firstSignMs: Long = 7_500L,
    /** The longest pause before the first byte, and between two pieces. */
    val silenceMs: Long = 20_000L,
    /** Everything together, a second attempt included. */
    val totalMs: Long = 60_000L,
) {
    init {
        require(firstSignMs in 1L..silenceMs) { "firstSignMs must be within the silence limit" }
        require(silenceMs <= totalMs) { "silenceMs must be within the total limit" }
    }

    /** The connection has been replaced once. If that did not help, the link is slow, not dead. */
    fun forRepeatedAttempt(): DownloadPatience = copy(firstSignMs = silenceMs)
}

/**
 * Runs [download] for as long as it reports arriving bytes. Returns null once it has gone silent.
 *
 * @param hasConnectionAnswered whether anything else was answered over the same connection meanwhile.
 * It tells a dead connection, worth replacing at once, from a host that is slow to prepare its answer.
 */
internal suspend fun <T : Any> downloadWhileArriving(
    patience: DownloadPatience,
    hasConnectionAnswered: () -> Boolean,
    download: suspend (onBytes: (totalBytes: Long) -> Unit) -> T,
): T? = coroutineScope {
    val received = MutableStateFlow(0L)
    val work = async { download { totalBytes -> received.value = totalBytes } }
    val silence = launch { awaitSilence(received, patience, hasConnectionAnswered) }
    try {
        select {
            work.onAwait { it }
            silence.onJoin { null }
        }
    } finally {
        work.cancel()
        silence.cancel()
    }
}

private suspend fun awaitSilence(
    received: StateFlow<Long>,
    patience: DownloadPatience,
    hasConnectionAnswered: () -> Boolean,
) {
    suspend fun nextBytes(after: Long, withinMs: Long): Long? =
        withTimeoutOrNull(withinMs) { received.first { it > after } }

    var seen = nextBytes(after = 0L, withinMs = patience.firstSignMs)
    if (seen == null && patience.firstSignMs < patience.silenceMs) {
        if (!hasConnectionAnswered()) return
        seen = nextBytes(after = 0L, withinMs = patience.silenceMs - patience.firstSignMs)
    }
    while (seen != null) {
        seen = nextBytes(after = seen, withinMs = patience.silenceMs)
    }
}

/** Reads the whole channel, reporting how many bytes are in after every piece. */
internal suspend fun ByteReadChannel.readAllBytes(onBytes: (totalBytes: Long) -> Unit): ByteArray {
    val collected = Buffer()
    val piece = ByteArray(READ_PIECE_BYTES)
    while (true) {
        val count = readAvailable(piece, 0, piece.size)
        if (count < 0) return collected.readByteArray()
        if (count > 0) {
            collected.write(piece, 0, count)
            onBytes(collected.size)
        }
    }
}

private const val READ_PIECE_BYTES = 16 * 1024
