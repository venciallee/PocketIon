package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

/** What stands on top of the oldest message (`v2-ds-top-of-list`). Swift twin: `EarlierMessagesStatus.swift`. */
public enum class EarlierMessagesStatus {
    /** Nothing to say, or it has only just begun. */
    NOTHING,

    /** It works: a ring, no word. */
    RING,

    /** For more than 2 s: the ring and what it does. */
    GETTING,

    /** For more than 10 s: the ring and why it takes long. */
    SLOW,

    /** There is more, and a tap gets it. */
    MORE,

    /** A tap tries again. */
    FAILED,

    /** What the phone has stays. Nothing to tap. */
    OFFLINE,

    BEGINNING,
    ;

    public val isWorking: Boolean get() = this == RING || this == GETTING || this == SLOW

    /** What it says next to its glyph. null: no word. [computer] is the one the conversation is on. */
    public fun words(computer: String, language: AppLanguage): String? = when (this) {
        NOTHING, RING -> null
        GETTING -> language.t("Getting earlier messages", "正在获取更早消息")
        SLOW -> language.t("Slow connection", "网络较慢")
        MORE -> language.t("Earlier messages", "更早消息")
        FAILED -> UeWords.couldnt(language.t("load earlier messages", "加载更早消息"), language)
        OFFLINE -> computer.trim().let { if (it.isEmpty()) UeWords.offline(language) else UeWords.isOffline(it, language) }
        BEGINNING -> language.t("Beginning", "最早的消息")
    }

    /** What is read aloud. The ring alone says what it does. */
    public fun voice(computer: String, language: AppLanguage): String? = when (this) {
        RING -> GETTING.words(computer, language)
        FAILED -> words(computer, language) + language.t(", ", "，") + UeWords.retry(language)
        else -> words(computer, language)
    }
}

/**
 * When a load of earlier messages says something: quick work says nothing, then a ring, then words. The two loading phases
 * share one clock. All times are monotonic milliseconds.
 */
public data class EarlierMessagesClock(
    public val startedAtMs: Long? = null,
    public val endedAtMs: Long? = null,
) {
    /** The clock after a look at [phase]. [startedAtMs] is when the load began, if that was before anybody looked. */
    public fun follow(phase: HistoryPaginationPhase, nowMs: Long, startedAtMs: Long? = null): EarlierMessagesClock {
        val since = this.startedAtMs
        if (phase.isLoading) {
            return when {
                since != null && endedAtMs == null -> this
                // The ring of the load before is still there: this one takes it over.
                isRingHeld(nowMs) -> EarlierMessagesClock(startedAtMs = nowMs - UeSpec.Wait.SHOW)
                else -> EarlierMessagesClock(startedAtMs = minOf(nowMs, startedAtMs ?: nowMs))
            }
        }
        return when {
            since == null || !isRingHeld(nowMs) -> EarlierMessagesClock()
            else -> copy(endedAtMs = endedAtMs ?: nowMs)
        }
    }

    /** What to show now. [offersMore]: while nothing loads, a tap can get more. */
    public fun status(phase: HistoryPaginationPhase, offersMore: Boolean, nowMs: Long): EarlierMessagesStatus = when {
        phase.isLoading -> when (waitedMs(nowMs)) {
            in Long.MIN_VALUE until UeSpec.Wait.SHOW -> EarlierMessagesStatus.NOTHING
            in UeSpec.Wait.SHOW until UeSpec.Wait.SAY -> EarlierMessagesStatus.RING
            in UeSpec.Wait.SAY until UeSpec.Wait.WAY_OUT -> EarlierMessagesStatus.GETTING
            else -> EarlierMessagesStatus.SLOW
        }
        isRingHeld(nowMs) -> EarlierMessagesStatus.RING
        else -> when (phase) {
            HistoryPaginationPhase.RETRYABLE_ERROR -> EarlierMessagesStatus.FAILED
            HistoryPaginationPhase.OFFLINE_CACHED_ONLY -> EarlierMessagesStatus.OFFLINE
            HistoryPaginationPhase.EXHAUSTED_EARLIEST -> EarlierMessagesStatus.BEGINNING
            else -> if (offersMore) EarlierMessagesStatus.MORE else EarlierMessagesStatus.NOTHING
        }
    }

    /** How long until [status] changes by itself. null: it stays until the phase changes. */
    public fun nextChangeInMs(nowMs: Long): Long? {
        val since = startedAtMs ?: return null
        val waited = nowMs - since
        val next = if (endedAtMs != null) {
            RING_HELD_UNTIL.takeIf { waited < it }
        } else {
            CHANGES.firstOrNull { waited < it }
        }
        return next?.minus(waited)
    }

    private fun waitedMs(nowMs: Long): Long = startedAtMs?.let { nowMs - it } ?: 0L

    /** A ring that was shown stays for a moment, so that it never flickers. */
    private fun isRingHeld(nowMs: Long): Boolean {
        val since = startedAtMs ?: return false
        return (endedAtMs ?: nowMs) - since >= UeSpec.Wait.SHOW && nowMs - since < RING_HELD_UNTIL
    }

    private companion object {
        const val RING_HELD_UNTIL: Long = UeSpec.Wait.SHOW + UeSpec.Wait.HOLD
        val CHANGES: List<Long> = listOf(UeSpec.Wait.SHOW, UeSpec.Wait.SAY, UeSpec.Wait.WAY_OUT)
        val HistoryPaginationPhase.isLoading: Boolean
            get() = this == HistoryPaginationPhase.LOADING_LOCAL_DELAYED || this == HistoryPaginationPhase.LOADING_REMOTE
    }
}
