package dev.antigravity.shared.model

/** Why a list didn't come. `null` in its place: it came, or the computer has no such list. */
public data class SheetListFailure(
    public val kind: Kind,
    /** What the computer said. Only [Kind.OTHER] shows it. */
    public val detail: String = "",
) {
    public enum class Kind {
        /** Timed out, or the connection broke. */
        NO_ANSWER,

        /** HTTP 401/403: the computer rejected this session. */
        SIGN_IN,
        OTHER,
    }

    /** The sentence under the title. */
    public fun message(computer: String, language: AppLanguage): String {
        val name = computer.trim().ifEmpty { language.t("The computer", "电脑") }
        return when (kind) {
            Kind.SIGN_IN -> language.t("Sign in again on $name, then retry.", "请在 $name 上重新登录，然后重试。")
            Kind.OTHER -> detail.trim().ifEmpty { UeWords.didntAnswer(name, language) }
            Kind.NO_ANSWER -> UeWords.didntAnswer(name, language)
        }
    }

    public companion object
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
         * @param failure how the last load ended. Keep it until the next one has ended.
         * @param what for "Couldn't …": "load artifacts", "加载产物".
         */
        public fun of(
            hasRows: Boolean,
            isLoading: Boolean,
            isOffline: Boolean,
            failure: SheetListFailure?,
            what: String,
            computer: String,
            language: AppLanguage,
        ): SheetListState {
            val name = computer.trim().ifEmpty { language.t("The computer", "电脑") }
            if (!hasRows) {
                return SheetListState(
                    when {
                        isLoading -> Body.Loading
                        isOffline -> Body.Failed(UeWords.couldnt(what, language), UeWords.isOffline(name, language))
                        failure != null -> Body.Failed(UeWords.couldnt(what, language), failure.message(name, language))
                        else -> Body.Empty
                    },
                )
            }
            return SheetListState(
                Body.Content,
                when {
                    failure != null && isLoading -> LastRow.Loading
                    isOffline -> LastRow.Note(UeWords.isOffline(name, language))
                    failure == null -> null
                    failure.kind == SheetListFailure.Kind.SIGN_IN -> LastRow.Failed(failure.message(name, language))
                    else -> LastRow.Failed(UeWords.couldnt(what, language))
                },
            )
        }
    }
}
