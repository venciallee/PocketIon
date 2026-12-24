package dev.antigravity.shared.model

/**
 * What a page, a sheet or a box shows when its list comes from a computer. One of these, never two.
 *
 * Mirrored by `PageContent.swift`.
 */
public enum class PageContent {
    /** What is there, also when it is old. What is offline or failed gets one line beside it, it never takes its place. */
    CONTENT,

    /** Something is there, but nothing fits what was typed: `UeWords.noMatches`, and the way back to everything. */
    NO_MATCHES,

    /** The computer answered with 401 or 403: `UeWords.refusedAccess`. Never an empty page. */
    REFUSED,

    /** The computer can't be reached and nothing of it is stored: `UeWords.isOffline`. */
    OFFLINE,

    /** It was asked and that failed: `UeWords.couldnt`, why, and Retry. */
    FAILED,

    /** Nobody knows yet. Grey bars, as [LoadingPhase] says. */
    BARS,

    /** It answered, and there is nothing: what will be here, and how it gets here. */
    EMPTY,
    ;

    public companion object {
        /**
         * The first that is true.
         *
         * @param hasContent there is something to show, stored or new
         * @param answered every computer this list comes from has answered
         * @param isSearching something was typed, and without it there would be something to show
         * @param refused the last answer of a computer was 401 or 403
         * @param offline a computer whose part is missing can't be reached
         * @param failed the last try failed. It stays true while it is tried again: the card stays, its button works
         */
        public fun of(
            hasContent: Boolean,
            answered: Boolean,
            isSearching: Boolean = false,
            refused: Boolean = false,
            offline: Boolean = false,
            failed: Boolean = false,
        ): PageContent = when {
            hasContent -> CONTENT
            isSearching -> NO_MATCHES
            refused -> REFUSED
            offline -> OFFLINE
            failed -> FAILED
            answered -> EMPTY
            else -> BARS
        }
    }
}
