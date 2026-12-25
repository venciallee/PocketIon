package dev.antigravity.shared.protocol

import kotlin.math.max
import kotlin.math.min

/**
 * What a read is for. Each lane keeps [guaranteedPlaces] that a slow network never takes away, so the
 * conversation list, the open chat and the status check cannot end up waiting behind one another.
 */
public enum class ReadLane(public val guaranteedPlaces: Int) {
    CONVERSATION_LIST(1),
    ACTIVE_CHAT(1),
    HOST_STATUS(1),
    SHARED(0),
}

internal val ScheduledTaskDescriptor.readLane: ReadLane
    get() = when {
        rpcMethod == "GetAllCascadeTrajectories" -> ReadLane.CONVERSATION_LIST
        intent == SchedulerTaskIntent.OPEN_CHAT_FIRST_SCREEN ||
            intent == SchedulerTaskIntent.USER_PAGE_HISTORY -> ReadLane.ACTIVE_CHAT
        rpcMethod == "GetWorkspaceInfos" -> ReadLane.HOST_STATUS
        else -> ReadLane.SHARED
    }

/** Opening a chat gets one more place, so it never waits behind an older page still loading. */
internal val ScheduledTaskDescriptor.guaranteedPlaces: Int
    get() = readLane.guaranteedPlaces + if (intent == SchedulerTaskIntent.OPEN_CHAT_FIRST_SCREEN) 1 else 0

/** How one read that reached the network ended. Time spent waiting in our own line is never included. */
public sealed interface ReadOutcome {
    public data class Answered(
        val method: String,
        val serviceMs: Long,
        /** Null when the size is unknown; the answer then only counts as a success. */
        val responseBytes: Long?,
    ) : ReadOutcome

    /** No answer in time, a broken connection, or a server that said it is overloaded. */
    public data object Failed : ReadOutcome
}

/**
 * How many reads one host may run beyond the guaranteed places of [ReadLane].
 *
 * The number follows what the network does, not fixed quality tiers:
 * - each answer at the usual pace adds a place, quickly up to the last level that worked, slowly beyond it;
 * - an answer far slower than usual while reads compete, or a failure, halves it, at most once per round trip.
 *
 * "Usual" is measured per method, so a network that is always slow is not mistaken for a jammed one.
 */
internal data class AdaptiveReadLimit(
    private val places: Double = INITIAL_PLACES,
    private val workingPlaces: Double = INITIAL_PLACES,
    private val usualMsByMethod: Map<String, Double> = emptyMap(),
    private val lastCutAtMs: Long? = null,
    /** Measured download speed, or null before the first large answer. */
    val bytesPerSecond: Double? = null,
) {
    /** Places for reads the app needs. Never zero: a read must always be able to go out. */
    val sharedPlaces: Int get() = max(1, places.toInt())

    /** Places background preloading may use. Can reach zero, because preloading gives way first. */
    val backgroundPlaces: Int get() = places.toInt()

    /** The quickest round trip this host usually manages, or null before the first small answer. */
    val usualRoundTripMs: Double? get() = usualMsByMethod.values.minOrNull()

    fun after(outcome: ReadOutcome, competingReads: Int, nowMs: Long): AdaptiveReadLimit = when (outcome) {
        ReadOutcome.Failed -> if (competingReads > 1) cut(nowMs) else this
        is ReadOutcome.Answered -> {
            val measured = measure(outcome)
            if (isJammed(outcome, competingReads)) measured.cut(nowMs) else measured.grow()
        }
    }

    private fun isJammed(answer: ReadOutcome.Answered, competingReads: Int): Boolean {
        // A long list is slow because it is long. It has its own place and says nothing about the rest.
        if (answer.method == LIST_METHOD) return false
        val bytes = answer.responseBytes ?: return false
        val serviceMs = answer.serviceMs.toDouble()
        if (bytes < LARGE_ANSWER_BYTES) {
            val usual = usualMsByMethod[answer.method] ?: return false
            return competingReads > 1 && serviceMs >= SLOW_ANSWER_MS && serviceMs > usual * SLOW_FACTOR
        }
        val roundTrip = usualRoundTripMs ?: return false
        return competingReads > 2 && serviceMs >= SLOW_LARGE_ANSWER_MS && serviceMs > roundTrip * SLOW_LARGE_FACTOR
    }

    private fun measure(answer: ReadOutcome.Answered): AdaptiveReadLimit {
        val bytes = answer.responseBytes ?: return this
        val serviceMs = answer.serviceMs.coerceAtLeast(1L).toDouble()
        if (bytes < LARGE_ANSWER_BYTES) {
            val usual = usualMsByMethod[answer.method]?.let { min(serviceMs, it * USUAL_DRIFT) } ?: serviceMs
            return copy(usualMsByMethod = usualMsByMethod + (answer.method to usual))
        }
        val transferMs = max(serviceMs - (usualRoundTripMs ?: 0.0), MIN_TRANSFER_MS)
        val sample = bytes * 1_000.0 / transferMs
        return copy(bytesPerSecond = bytesPerSecond?.let { it * (1 - SPEED_WEIGHT) + sample * SPEED_WEIGHT } ?: sample)
    }

    private fun grow(): AdaptiveReadLimit = copy(
        places = min(MAX_PLACES, places + if (places < workingPlaces) 1.0 else SLOW_GROWTH),
        workingPlaces = max(1.0, workingPlaces * WORKING_DECAY),
    )

    private fun cut(nowMs: Long): AdaptiveReadLimit {
        val settleMs = max(MIN_CUT_INTERVAL_MS, 2 * (usualRoundTripMs ?: 0.0))
        // Every read in one jam reports the same event; only the first report counts.
        if (lastCutAtMs != null && nowMs - lastCutAtMs < settleMs) return this
        return copy(
            places = if (places >= 1.0) places / 2 else 0.0,
            workingPlaces = max(workingPlaces, places),
            lastCutAtMs = nowMs,
        )
    }

    private companion object {
        const val LIST_METHOD = "GetAllCascadeTrajectories"
        const val INITIAL_PLACES = 2.0
        const val MAX_PLACES = 4.0
        const val SLOW_GROWTH = 0.34
        const val WORKING_DECAY = 0.98
        const val LARGE_ANSWER_BYTES = 32_768L
        const val SLOW_ANSWER_MS = 1_000.0
        const val SLOW_FACTOR = 2.5
        const val SLOW_LARGE_ANSWER_MS = 4_000.0
        const val SLOW_LARGE_FACTOR = 8.0
        const val USUAL_DRIFT = 1.05
        const val SPEED_WEIGHT = 0.4
        const val MIN_TRANSFER_MS = 100.0
        const val MIN_CUT_INTERVAL_MS = 2_000.0
    }
}
