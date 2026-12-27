package dev.antigravity.shared.model

/** Why a list didn't come. `null` in its place: it came, or the computer has no such list. */
public data class SheetListFailure(
    public val kind: Kind,
    /** What the computer said. For the log: nobody can do anything with "HTTP 500: internal". */
    public val detail: String = "",
    /** For [Kind.SIGN_IN]: the computer itself turned this phone down; otherwise the Google sign-in has expired. */
    public val isHostRefusal: Boolean = true,
) {
    public enum class Kind {
        /** Timed out, or the connection broke. */
        NO_ANSWER,

        /** HTTP 401/403. [isHostRefusal] says whose sign-in it is. */
        SIGN_IN,

        /** It answered with an error. */
        OTHER,
    }

    /** The computer itself turned this phone down. An expired Google sign-in is something else: [message] says so. */
    public val isRefusal: Boolean get() = kind == Kind.SIGN_IN && isHostRefusal

    /** This phone's own Google sign-in ran out, so the way back is here and not on the computer. */
    public val isGoogleSignIn: Boolean get() = kind == Kind.SIGN_IN && !isHostRefusal

    /** The sentence under the title. */
    public fun message(computer: String?, language: AppLanguage): String = when (kind) {
        Kind.SIGN_IN -> when {
            !isHostRefusal -> UeWords.googleSignInExpired(language)
            else -> ComputerWords.signInAgain(computer, language)
        }
        Kind.OTHER -> ComputerWords.answeredWithError(computer, language)
        Kind.NO_ANSWER -> ComputerWords.didntAnswer(computer, language)
    }

    /** The reason in a line that has said what went wrong. That the computer is offline says more than that it didn't answer. */
    public fun why(computer: String?, isOffline: Boolean, language: AppLanguage): String =
        if (isOffline && kind != Kind.SIGN_IN) {
            ComputerWords.isOffline(computer, language)
        } else {
            message(computer, language)
        }

    public companion object {
        /**
         * Where only the words of an error came through (`WorkspaceFileSearchResult.errorMessage`). `null`: none came.
         * What the computer said may name any file, so "HTTP 500: open /srv/app-403" is decided by its code, and a path in
         * a sentence of the app counts for nothing.
         */
        public fun from(message: String?, needsGoogleSignIn: Boolean = false): SheetListFailure? {
            val detail = message?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (needsGoogleSignIn) return SheetListFailure(Kind.SIGN_IN, detail, isHostRefusal = false)
            val code = httpCode.find(detail)?.groupValues?.get(1)?.toIntOrNull()
            val words = detail.split(' ').filterNot { '/' in it }.joinToString(" ").lowercase()
            val kind = when {
                code != null -> when (code) {
                    401, 403 -> Kind.SIGN_IN
                    in noAnswerCodes -> Kind.NO_ANSWER
                    else -> Kind.OTHER
                }
                words.startsWith("unauthorized") -> Kind.SIGN_IN
                noAnswerWords.any { it in words } -> Kind.NO_ANSWER
                else -> Kind.OTHER
            }
            return SheetListFailure(kind, detail)
        }

        /** -1: the connection broke. */
        public val noAnswerCodes: Set<Int> = setOf(-1, 408, 502, 503, 504)

        private val httpCode = Regex("^http (?:error )?(-?\\d+)\\b", RegexOption.IGNORE_CASE)
        private val noAnswerWords = listOf("timed out", "offline", "disconnected", "connection")
    }
}

/**
 * What a sheet with a list shows, the same for every list (`v2-ds-sheets`). Swift has the same rules in `SheetListState.swift`.
 * What is there stays: a list that can't refresh keeps its rows and says so in its last one.
 */
public data class SheetListState(
    public val body: Body,
    /** Under the rows. Only with [Body.Content]. */
    public val lastRow: LastRow? = null,
) {
    public sealed interface Body {
        /** Grey rows, at once. */
        public data object Loading : Body
        public data object Content : Body
        public data object Empty : Body

        /** With Retry. */
        public data class Failed(public val title: String, public val message: String) : Body
    }

    public sealed interface LastRow {
        /** The ring, after Retry in this row. */
        public data object Loading : LastRow

        /** Words only. */
        public data class Note(public val text: String) : LastRow

        /** Words, and Retry at the right. */
        public data class Failed(public val text: String) : LastRow
    }

    public companion object {
        /**
         * @param hasRows there is something to show, stored or new.
         * @param isLoading a load someone waits for: the first one while the computer is there, or the one after Retry.
         *   Opening the sheet while it is offline isn't one.
         * @param isOffline the computer can't be reached. A rejected sign-in makes it look like that too, and wins:
         *   signing in again is what helps.
         * @param failure how the last load ended. Keep it until the next one has ended.
         * @param what for "Couldn't …": "load artifacts", "加载产物".
         * @param computer its name; [UeWords.cloud] for a conversation in the cloud.
         * @param isPhoneOffline the phone itself has no network, so signing in wouldn't work either.
         */
        public fun of(
            hasRows: Boolean,
            isLoading: Boolean,
            isOffline: Boolean,
            failure: SheetListFailure?,
            what: String,
            computer: String,
            language: AppLanguage,
            isPhoneOffline: Boolean = false,
        ): SheetListState {
            val offlineNote = ComputerWords.isOffline(computer, language)
            val asksForSignIn = failure?.kind == SheetListFailure.Kind.SIGN_IN && !isPhoneOffline
            val saysOffline = (isOffline || isPhoneOffline) && !asksForSignIn
            if (!hasRows) {
                return SheetListState(
                    when {
                        isLoading -> Body.Loading
                        saysOffline -> Body.Failed(UeWords.couldnt(what, language), offlineNote)
                        failure != null -> Body.Failed(UeWords.couldnt(what, language), failure.message(computer, language))
                        else -> Body.Empty
                    },
                )
            }
            return SheetListState(
                Body.Content,
                when {
                    failure != null && isLoading -> LastRow.Loading
                    saysOffline -> LastRow.Note(offlineNote)
                    failure == null -> null
                    asksForSignIn -> LastRow.Failed(failure.message(computer, language))
                    else -> LastRow.Failed(UeWords.couldnt(what, language))
                },
            )
        }
    }
}
