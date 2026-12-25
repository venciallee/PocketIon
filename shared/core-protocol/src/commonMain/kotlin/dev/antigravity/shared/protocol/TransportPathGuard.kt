package dev.antigravity.shared.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** What one check of the phone-to-relay path proved. */
internal enum class PathVerdict {
    /** The connection answered. A slow request is slow because of the Desktop host, not the phone's network. */
    ANSWERING,

    /** The old connection stayed silent while a new one answered. The old one has been retired. */
    CONNECTION_DEAD,

    /** Neither the old nor a new connection answered: the phone itself has no usable network path. */
    PATH_DOWN,

    /** The check could not decide, for example because the connection was replaced moments ago. */
    UNKNOWN,
}

/** The connection carrying this request died without an answer; the outcome of a write is unknown. */
public class TransportConnectionDeadException(label: String) :
    Exception("The $label connection stopped answering and was replaced")

/**
 * Time for the one repeat after a dead connection was replaced: what is left of the caller's limit, but at least
 * half of it, because the first request never arrived.
 */
internal fun repeatTimeoutMs(limitMs: Long, spentMs: Long): Long =
    (limitMs - spentMs).coerceIn(limitMs / 2L, limitMs)

internal data class TransportPathTuning(
    /** A request unanswered for this long triggers a check, unless other responses arrived meanwhile. */
    val stallAfterMs: Long = 2_000L,
    /** A connection quiet for this long is checked before a write and alongside a read. */
    val idleAfterMs: Long = 10_000L,
    /** The same, while another request is already waiting for an answer. */
    val idleWhileWaitingAfterMs: Long = 2_000L,
    val minPingBudgetMs: Long = 1_500L,
    val maxPingBudgetMs: Long = 2_000L,
    /** A large transfer can delay a small ping on the same link, so allow it longer. */
    val bulkPingBudgetMs: Long = 8_000L,
    val connectBudgetMs: Long = 5_000L,
    val minReplaceIntervalMs: Long = 5_000L,
    /** A connection that has been in use this long without any answer may be replaced too. */
    val replaceUnansweredAfterMs: Long = 10_000L,
    val maxStallBackoffMs: Long = 30_000L,
)

/** One request's view of the connection it was sent on. */
internal class TransportPathTicket(internal val isBulk: Boolean) {
    @kotlin.concurrent.Volatile
    internal var headersReceived: Boolean = false
}

/** One HTTP client instance (so one set of pooled connections) and the evidence seen on it. */
internal class TransportPathGeneration<C : Any>(
    val client: C,
    private val clockMs: () -> Long,
) {
    private data class Evidence(
        val answerSeq: Long = 0L,
        val lastAnswerAtMs: Long = 0L,
        val waiting: Int = 0,
        val bulk: Int = 0,
        val firstUsedAtMs: Long = 0L,
    )

    private val evidence = MutableStateFlow(Evidence())
    internal val retired = CompletableDeferred<Unit>()

    val answerSeq: Long get() = evidence.value.answerSeq
    val hasAnswered: Boolean get() = evidence.value.answerSeq > 0L
    val hasBulkTransfer: Boolean get() = evidence.value.bulk > 0

    fun recordAnswer(ticket: TransportPathTicket? = null) {
        ticket?.headersReceived = true
        val nowMs = clockMs()
        evidence.update { it.copy(answerSeq = it.answerSeq + 1L, lastAnswerAtMs = nowMs) }
    }

    fun isSuspect(tuning: TransportPathTuning): Boolean {
        val snapshot = evidence.value
        if (snapshot.answerSeq == 0L) return false
        val quietMs = clockMs() - snapshot.lastAnswerAtMs
        // A negative value means the wall clock moved back; the age is unknown, so check.
        if (quietMs < 0L) return true
        return quietMs >= if (snapshot.waiting > 0) tuning.idleWhileWaitingAfterMs else tuning.idleAfterMs
    }

    /** How long requests have been sent on this client without a single answer. */
    internal fun unansweredForMs(nowMs: Long): Long = evidence.value.let {
        if (it.answerSeq > 0L || it.firstUsedAtMs == 0L) 0L else (nowMs - it.firstUsedAtMs).coerceAtLeast(0L)
    }

    internal fun open(ticket: TransportPathTicket) {
        val nowMs = clockMs()
        evidence.update {
            it.copy(
                waiting = it.waiting + 1,
                bulk = it.bulk + if (ticket.isBulk) 1 else 0,
                firstUsedAtMs = if (it.firstUsedAtMs == 0L) nowMs else it.firstUsedAtMs,
            )
        }
    }

    internal fun close(ticket: TransportPathTicket) = evidence.update {
        it.copy(waiting = it.waiting - 1, bulk = it.bulk - if (ticket.isBulk) 1 else 0)
    }
}

/**
 * Tells a dead connection apart from a slow Desktop host, and replaces only the dead connection.
 *
 * After a NAT expiry or a radio handoff a pooled HTTP/2 connection can look open while nothing sent on
 * it ever arrives. Every new request then joins that connection and times out until the engine's own
 * ping gives up (30-60 s on OkHttp; NSURLSession has no such ping). A timeout alone cannot prove this,
 * because a busy Desktop host looks the same. So the guard sends one tiny request to the relay itself:
 *
 * - an answer on the same connection means the path is fine and nothing is touched;
 * - silence on the old connection plus an answer on a new one proves the old one is dead.
 *
 * The guard never replays a request. Callers decide what is safe to send again.
 */
internal class TransportPathGuard<C : Any>(
    private val label: String,
    initialClient: C,
    private val scope: CoroutineScope,
    private val clockMs: () -> Long,
    /** Returns once any HTTP response arrives on [C]; throws when the connection fails. */
    private val ping: suspend (C) -> Unit,
    /** Swaps in a new client for the given one and calls [adopt], or returns false if it is no longer current. */
    private val replace: suspend (C) -> Boolean,
    private val onVerdict: suspend (PathVerdict) -> Unit = {},
    var tuning: TransportPathTuning = TransportPathTuning(),
) {
    @kotlin.concurrent.Volatile
    var enabled: Boolean = true

    @kotlin.concurrent.Volatile
    var current: TransportPathGeneration<C> = TransportPathGeneration(initialClient, clockMs)
        private set

    private class Check<C : Any>(val generation: TransportPathGeneration<C>, val verdict: Deferred<PathVerdict>)

    private val checkMutex = Mutex()
    private var activeCheck: Check<C>? = null
    private var lastReplacedAtMs: Long = 0L
    private val smoothedPingMs = MutableStateFlow<Long?>(null)

    fun adopt(client: C): TransportPathGeneration<C> =
        TransportPathGeneration(client, clockMs).also { current = it }

    /**
     * Call before a write. A quiet connection is checked first, so a message or approval is not sent into
     * a dead connection where its delivery would be unknown. Costs one round trip, only after a quiet period.
     */
    suspend fun ensureAnswering(): PathVerdict {
        val generation = current
        if (!enabled || !generation.isSuspect(tuning)) return PathVerdict.ANSWERING
        return verify(generation)
    }

    /** Opens the connection ahead of the first request, or checks it after a quiet period. */
    suspend fun warm(): PathVerdict {
        val generation = current
        if (!enabled || (generation.hasAnswered && !generation.isSuspect(tuning))) return PathVerdict.ANSWERING
        return verify(generation)
    }

    /** Checks the connection now, whatever its recent history. */
    suspend fun verifyNow(): PathVerdict = if (enabled) verify(current) else PathVerdict.UNKNOWN

    /**
     * Runs [block] on the current client. While it waits for response headers the connection is watched, and
     * [TransportConnectionDeadException] is thrown as soon as the connection is proven dead.
     *
     * [block] runs in the caller's coroutine, so it may emit into a flow. Set [failAfterHeaders] for a
     * long-lived stream, which must also end when its connection dies after opening, and [checkSilenceMs] when
     * the engine cannot notice a silent connection by itself.
     */
    suspend fun <T> execute(
        budgetMs: Long,
        isBulk: Boolean = false,
        failAfterHeaders: Boolean = false,
        checkSilenceMs: Long? = null,
        block: suspend (TransportPathGeneration<C>, TransportPathTicket) -> T,
    ): T {
        val generation = current
        val ticket = TransportPathTicket(isBulk)
        if (!enabled) return block(generation, ticket)
        val wasSuspect = generation.isSuspect(tuning)
        generation.open(ticket)
        try {
            return coroutineScope {
                val watchers = launch {
                    launch { watchHeaders(generation, ticket, budgetMs, wasSuspect) }
                    if (checkSilenceMs != null) launch { watchSilence(generation, checkSilenceMs) }
                    generation.retired.await()
                    // Headers prove this request still gets data, so let its body finish.
                    if (failAfterHeaders || !ticket.headersReceived) throw TransportConnectionDeadException(label)
                }
                try {
                    block(generation, ticket)
                } finally {
                    watchers.cancel()
                }
            }
        } finally {
            generation.close(ticket)
        }
    }

    /** Keeps watching after the client was replaced: a stream left on the old connection may still be stuck there. */
    private suspend fun watchSilence(generation: TransportPathGeneration<C>, checkSilenceMs: Long) {
        while (true) {
            val seenSeq = generation.answerSeq
            delay(checkSilenceMs)
            if (generation.answerSeq == seenSeq) verify(generation)
        }
    }

    private suspend fun watchHeaders(
        generation: TransportPathGeneration<C>,
        ticket: TransportPathTicket,
        budgetMs: Long,
        wasSuspect: Boolean,
    ) {
        var waitMs = minOf(tuning.stallAfterMs, budgetMs * 2L / 5L).coerceAtLeast(1L)
        var seenSeq = generation.answerSeq
        // After a quiet period the check runs next to the request, so a healthy path costs no latency.
        if (!wasSuspect) delay(waitMs)
        while (!ticket.headersReceived) {
            if (generation.answerSeq == seenSeq) verify(generation)
            seenSeq = generation.answerSeq
            delay(waitMs)
            waitMs = (waitMs * 2L).coerceAtMost(tuning.maxStallBackoffMs)
        }
    }

    private suspend fun verify(generation: TransportPathGeneration<C>): PathVerdict {
        if (generation.retired.isCompleted) return PathVerdict.CONNECTION_DEAD
        val check = checkMutex.withLock {
            activeCheck?.takeIf { it.generation === generation && it.verdict.isActive }
                ?: Check(generation, scope.async { runCheck(generation) }).also { activeCheck = it }
        }
        return check.verdict.await()
    }

    private suspend fun runCheck(generation: TransportPathGeneration<C>): PathVerdict {
        val verdict = decide(generation)
        try {
            onVerdict(verdict)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logProtocolDiagnostic("Transport path $label verdict listener failed: ${e.message ?: e::class.simpleName}")
        }
        return verdict
    }

    private suspend fun decide(generation: TransportPathGeneration<C>): PathVerdict = coroutineScope {
        val seqBefore = generation.answerSeq
        val oldPing = async { pingAnswers(generation) }
        try {
            val budgetMs = if (generation.hasAnswered) pingBudgetMs(generation) else tuning.connectBudgetMs
            when (withTimeoutOrNull(budgetMs) { oldPing.await() }) {
                true -> PathVerdict.ANSWERING
                // The engine reported the failure itself, so it has already dropped that connection.
                false -> if (answersWithin(generation, tuning.connectBudgetMs)) PathVerdict.ANSWERING else PathVerdict.PATH_DOWN
                null -> resolveSilence(generation, seqBefore)
            }
        } finally {
            oldPing.cancel()
        }
    }

    private suspend fun resolveSilence(generation: TransportPathGeneration<C>, seqBefore: Long): PathVerdict {
        if (generation.answerSeq != seqBefore) return PathVerdict.ANSWERING
        if (generation === current) {
            val nowMs = clockMs()
            // A client that has only just opened its first connection may simply need more time.
            if (!generation.hasAnswered && generation.unansweredForMs(nowMs) < tuning.replaceUnansweredAfterMs) {
                return PathVerdict.PATH_DOWN
            }
            if (lastReplacedAtMs > 0L && nowMs - lastReplacedAtMs in 0L until tuning.minReplaceIntervalMs) {
                return PathVerdict.UNKNOWN
            }
            if (!replace(generation.client)) return PathVerdict.UNKNOWN
            lastReplacedAtMs = nowMs
        }
        val freshAnswered = answersWithin(current, tuning.connectBudgetMs)
        return when {
            generation.answerSeq != seqBefore -> PathVerdict.ANSWERING
            freshAnswered -> {
                generation.retired.complete(Unit)
                PathVerdict.CONNECTION_DEAD
            }
            else -> PathVerdict.PATH_DOWN
        }
    }

    private suspend fun answersWithin(generation: TransportPathGeneration<C>, budgetMs: Long): Boolean =
        withTimeoutOrNull(budgetMs) { pingAnswers(generation) } == true

    private suspend fun pingAnswers(generation: TransportPathGeneration<C>): Boolean {
        val isWarm = generation.hasAnswered
        val startedAtMs = clockMs()
        return try {
            ping(generation.client)
            generation.recordAnswer()
            if (isWarm) recordPingTime((clockMs() - startedAtMs).coerceAtLeast(0L))
            true
        } catch (e: CancellationException) {
            // The engine may cancel a call by itself; only our own cancellation must propagate.
            currentCoroutineContext().ensureActive()
            false
        } catch (e: Exception) {
            logProtocolDiagnostic("Transport path $label ping failed: ${e::class.simpleName}")
            false
        }
    }

    private fun recordPingTime(elapsedMs: Long) = smoothedPingMs.update { previous ->
        if (previous == null) elapsedMs else (previous * 3L + elapsedMs) / 4L
    }

    private fun pingBudgetMs(generation: TransportPathGeneration<C>): Long {
        if (generation.hasBulkTransfer) return tuning.bulkPingBudgetMs
        val typicalMs = smoothedPingMs.value ?: return tuning.maxPingBudgetMs
        return (typicalMs * 4L + PING_MARGIN_MS).coerceIn(tuning.minPingBudgetMs, tuning.maxPingBudgetMs)
    }

    private companion object {
        /** Covers waking an idle cellular radio, which a recent ping time does not include. */
        const val PING_MARGIN_MS = 600L
    }
}
