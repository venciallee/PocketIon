package dev.antigravity.shared.model

/**
 * What a conversation row says about itself in Search. Only what is going on gets a word: an idle
 * conversation, a finished one that was read, or a step count helps nobody find it, so those say nothing.
 *
 * Mirrored by `ConversationRowActivity.swift`.
 */
public enum class ConversationRowActivity {
    SEND_FAILED,
    RETRYING_SEND,
    NEEDS_APPROVAL,
    FAILED,
    BACKGROUND_TASK,
    RUNNING,
    NEW_REPLY,
    ;

    public fun label(language: AppLanguage): String = when (this) {
        SEND_FAILED -> UeWords.couldntSend(language)
        RETRYING_SEND -> UeWords.sendingAgain(language)
        NEEDS_APPROVAL -> UeConversationState.NEEDS_YOU.word(language).orEmpty()
        FAILED -> UeConversationState.FAILED.word(language).orEmpty()
        BACKGROUND_TASK -> language.t("Background task running", "后台任务运行中")
        RUNNING -> UeConversationState.RUNNING.voice(language).orEmpty()
        NEW_REPLY -> UeConversationState.UNREAD.word(language).orEmpty()
    }

    public companion object {
        /** The one thing worth saying, or `null` when nothing is going on. Trouble first, then work, then news. */
        public fun of(
            summary: CascadeSummary,
            hasFailedSend: Boolean = false,
            isRetryingSend: Boolean = false,
        ): ConversationRowActivity? = when {
            hasFailedSend -> SEND_FAILED
            isRetryingSend -> RETRYING_SEND
            summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED -> NEEDS_APPROVAL
            summary.status == CortexStepStatus.ERROR -> FAILED
            summary.isBackgroundWorking -> BACKGROUND_TASK
            summary.isActivelyWorking -> RUNNING
            summary.isUnread -> NEW_REPLY
            else -> null
        }
    }
}
