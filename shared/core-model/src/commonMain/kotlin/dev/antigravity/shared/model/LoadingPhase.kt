package dev.antigravity.shared.model

/**
 * How far a wait is. The times are `UeSpec.Wait`, counted from the tap or from the moment the page opened.
 *
 * Mirrored by `LoadingPhase.swift`.
 */
public enum class LoadingPhase {
    /** It may be over in a moment: nothing shows, what was there stays. */
    NOTHING,

    /** Grey bars for a list, a ring for one thing. */
    SHOWS,

    /** The same, and what is going on: `UeWords.connectingTo`. */
    SAYS,

    /** The same, and a way out: Cancel or Retry. */
    WAY_OUT,
    ;

    /** When the next phase starts, counted from the start of the wait. null: this one stays. */
    public val endsAtMs: Long?
        get() = when (this) {
            NOTHING -> UeSpec.Wait.SHOW
            SHOWS -> UeSpec.Wait.SAY
            SAYS -> UeSpec.Wait.WAY_OUT
            WAY_OUT -> null
        }

    public companion object {
        /** [atOnce]: in a sheet. Its own way up takes the time in which nothing shows. */
        public fun at(waitedMs: Long, atOnce: Boolean = false): LoadingPhase = when {
            waitedMs >= UeSpec.Wait.WAY_OUT -> WAY_OUT
            waitedMs >= UeSpec.Wait.SAY -> SAYS
            waitedMs >= UeSpec.Wait.SHOW || atOnce -> SHOWS
            else -> NOTHING
        }

        /**
         * How long what came has to wait, so that bars or a ring never flicker.
         *
         * @param shownMs how long they have been on the screen. null: they never were
         */
        public fun holdMs(shownMs: Long?): Long =
            if (shownMs == null) 0L else (UeSpec.Wait.HOLD - shownMs).coerceIn(0L, UeSpec.Wait.HOLD)
    }
}
