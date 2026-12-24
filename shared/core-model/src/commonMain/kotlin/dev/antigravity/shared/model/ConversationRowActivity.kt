package dev.antigravity.shared.model

/**
 * What a conversation row says about itself in Search. Only what is going on gets a word: an idle
 * conversation, a finished one that was read, or a step count helps nobody find it, so those say nothing.
 *
 * Mirrored by `ConversationRowActivity.swift`.
 */
public enum class ConversationRowActivity(
    public val labelEn: String,
    public val labelZh: String,
) {
    SEND_FAILED("Send failed", "发送失败"),
    RETRYING_SEND("Sending again", "正在重新发送"),
    NEEDS_APPROVAL("Needs approval", "需要确认"),
    FAILED("Failed", "失败"),
    BACKGROUND_TASK("Background task running", "后台任务运行中"),
    RUNNING("Running", "运行中"),
    NEW_REPLY("New reply", "新回复"),
    ;

    public fun localizedLabel(isChinese: Boolean): String = if (isChinese) labelZh else labelEn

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
