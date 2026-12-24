package dev.antigravity.shared.model

/**
 * The computer in "Where it runs" (`v2-ios-chat-location`, `v2-and-chat-location`): whether it can be reached, in words.
 * Swift twin: `ConversationPlace.swift`.
 */
public data class ConversationPlace(
    public val state: State,
    public val isCloud: Boolean,
    /** When it could last be reached. `null`: nobody knows. */
    public val lastSeenAtEpochMs: Long? = null,
) {
    public enum class State { ONLINE, RECONNECTING, OFFLINE }

    public val showsReconnect: Boolean
        get() = state != State.ONLINE

    /** "Online · This computer", "Offline · Last seen 2h ago". Made when it is shown, so the time never gets old. */
    public fun statusText(
        nowMs: Long,
        utcOffsetSeconds: Int,
        language: AppLanguage,
        style: UeTime.Style = UeTime.Style.LINE,
    ): String = when (state) {
        State.ONLINE -> listOfNotNull(
            UeWords.online(language),
            language.t("This computer", "这台电脑").takeIf { !isCloud },
        )
        State.RECONNECTING -> listOf(UeWords.reconnecting(language))
        State.OFFLINE -> listOfNotNull(
            UeWords.offline(language),
            lastSeen(nowMs, lastSeenAtEpochMs)
                ?.let { UeWords.lastSeen(UeTime.ago(it, nowMs, utcOffsetSeconds, language, style), language) },
        )
    }.joinToString(SheetRowLine.SEPARATOR)

    public companion object {
        /**
         * The newest of what we know: when the relay last heard from the computer, and when it last answered this phone.
         * A time that is missing or in the future counts as not known.
         */
        public fun lastSeen(nowMs: Long, vararg candidates: Long?): Long? =
            candidates.filterNotNull().filter { it > 0L && it <= nowMs + 60_000L }.maxOrNull()

        /**
         * A path or a branch that may break after "/", "\" and "-", so that all of it can be shown. Only for the text on the
         * screen: what is copied and what is read aloud is the raw value.
         */
        public fun breakable(raw: String): String = buildString(raw.length + 16) {
            raw.forEachIndexed { index, char ->
                append(char)
                val next = raw.getOrNull(index + 1)
                if (char in BREAKS_AFTER && next != null && next !in BREAKS_AFTER && !next.isWhitespace() && next != ZERO_WIDTH_SPACE) {
                    append(ZERO_WIDTH_SPACE)
                }
            }
        }

        private const val BREAKS_AFTER = "/\\-"
        private const val ZERO_WIDTH_SPACE = '\u200B'
    }
}
