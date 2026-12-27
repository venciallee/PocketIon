package dev.antigravity.shared.model

/** The sections of Background tasks, in their order (`v2-ios-activity`, `v2-and-activity`). Swift twin: `ActivityTaskRow.swift`. */
public enum class ActivityTaskSection {
    WAITING,
    RUNNING,
    FINISHED;

    /** "Finished · 5" */
    public fun title(count: Int, language: AppLanguage): String {
        val name = when (this) {
            WAITING -> UeWords.needsYou(language)
            RUNNING -> UeConversationState.RUNNING.voice(language).orEmpty()
            FINISHED -> language.t("Finished", "已完成")
        }
        return "$name · $count"
    }
}

/** What the badge of a task shows. While it is there it has the glyph of its kind, so the kind needs no word. */
public enum class ActivityTaskMark {
    /** Glyph of the kind on amber. */
    NEEDS_YOU,

    /** Glyph of the kind on blue. */
    RUNNING,

    /** Glyph of the kind on grey: the computer can't be reached, nobody knows whether it still runs. */
    NOT_LIVE,

    /** A cross on coral. */
    FAILED,

    /** A grey check on grey. Green is for what you haven't read. */
    DONE,
}

/** The command finishes either way: what tells is its exit code. */
public val ConversationActivityTask.hasFailed: Boolean
    get() = isFinished && status != CortexStepStatus.CANCELLED &&
        (status == CortexStepStatus.ERROR || (exitCode != null && exitCode != 0))

public fun ConversationActivityTask.mark(isOffline: Boolean): ActivityTaskMark = when {
    !isFinished && isOffline -> ActivityTaskMark.NOT_LIVE
    isWaiting -> ActivityTaskMark.NEEDS_YOU
    isRunning -> ActivityTaskMark.RUNNING
    hasFailed -> ActivityTaskMark.FAILED
    else -> ActivityTaskMark.DONE
}

/** Under the title: how it stands if that needs a word, else what it runs. `null`: the title already says all there is. */
public fun ConversationActivityTask.rowLine(isOffline: Boolean, language: AppLanguage): SheetRowLine? = when (mark(isOffline)) {
    ActivityTaskMark.NOT_LIVE -> UeConversationState.NOT_CONNECTED.word(language)?.let { SheetRowLine(it) }
    ActivityTaskMark.NEEDS_YOU -> SheetRowLine(
        listOfNotNull(
            UeConversationState.NEEDS_YOU.word(language)?.let { SheetRowLine.Part(it, SheetRowLine.Tone.NEEDS_YOU) },
            waitingApprovalTitle.firstLine()?.takeIf { it != title }?.let { SheetRowLine.Part(it) },
        ),
    )
    ActivityTaskMark.FAILED -> {
        val failed = UeConversationState.FAILED.word(language).orEmpty()
        val exit = exitCode?.takeIf { it != 0 }?.let { SheetRowLine.SEPARATOR + language.t("exit $it", "退出码 $it") }
        SheetRowLine(failed + exit.orEmpty(), SheetRowLine.Tone.FAILED)
    }
    ActivityTaskMark.RUNNING -> whatItRuns(language)
    ActivityTaskMark.DONE ->
        if (status == CortexStepStatus.CANCELLED) SheetRowLine(language.t("Stopped", "已停止")) else whatItRuns(language)
}

private fun ConversationActivityTask.whatItRuns(language: AppLanguage): SheetRowLine? = when (kind) {
    ActivityTaskKind.SHELL, ActivityTaskKind.BACKGROUND -> {
        val command = commandText.orEmpty()
        val line = command.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
        // Without a summary the title is the command.
        line?.takeIf { it != title && ConversationActivitySnapshot.formatCommandTitle(null, command) != title }
            ?.let { SheetRowLine(it, SheetRowLine.Tone.COMMAND) }
    }
    // Its `commandText` is a call that only the detail page explains.
    ActivityTaskKind.SUBAGENT -> (outputText.firstLine() ?: modelLabel.firstLine())?.let { SheetRowLine(it) }
    // How many of its agents are through: 4/7
    ActivityTaskKind.WORKFLOW -> durationLabel.firstLine()?.let { SheetRowLine(language.t("$it agents", "$it 个 Agent")) }
}

/**
 * The time at the right of the row. It is made when it is shown: a running task counts up every second, a finished one
 * says how long ago it ended. `null`, and no room for it, when it waits for you, when the computer can't be reached,
 * and when nobody told us the time.
 */
public fun ConversationActivityTask.timeText(
    isOffline: Boolean,
    nowMs: Long,
    utcOffsetSeconds: Int,
    language: AppLanguage,
    style: UeTime.Style = UeTime.Style.ROW,
): String? = when (mark(isOffline)) {
    ActivityTaskMark.NEEDS_YOU, ActivityTaskMark.NOT_LIVE -> null
    ActivityTaskMark.RUNNING ->
        if (UeTime.isKnown(startedAtEpochMs, nowMs)) {
            val seconds = (nowMs - startedAtEpochMs) / 1_000L
            if (style == UeTime.Style.VOICE) UeTime.took(seconds, language, style) else UeTime.clock(seconds)
        } else {
            computersOwnTime
        }
    ActivityTaskMark.FAILED, ActivityTaskMark.DONE ->
        UeTime.agoOrNull(finishedAtEpochMs, nowMs, utcOffsetSeconds, language, style)
}

/** The list of the computer's own tasks has no start, only a text such as `2m 41s`, or `running` when it doesn't know. */
private val ConversationActivityTask.computersOwnTime: String?
    get() = durationLabel.firstLine()
        ?.takeIf { kind != ActivityTaskKind.WORKFLOW && !it.equals("running", ignoreCase = true) }

/** The title and what the row shows only in its badge: its kind, and that it runs or is over. */
public fun ConversationActivityTask.titleVoice(isOffline: Boolean, language: AppLanguage): String {
    val state = when (mark(isOffline)) {
        ActivityTaskMark.RUNNING -> UeConversationState.RUNNING.voice(language)
        ActivityTaskMark.DONE -> language.t("Finished", "已完成").takeIf { status != CortexStepStatus.CANCELLED }
        else -> null
    }
    val kindName = when (kind) {
        ActivityTaskKind.SHELL -> "Shell"
        ActivityTaskKind.SUBAGENT -> language.t("Subagent", "子 Agent")
        ActivityTaskKind.WORKFLOW -> language.t("Workflow", "工作流")
        ActivityTaskKind.BACKGROUND -> language.t("Background task", "后台任务")
    }
    return listOfNotNull(title, kindName, state).joinToString(language.t(", ", "，"))
}

/** What it is, how it stands, since when. */
public fun ConversationActivityTask.rowVoice(
    isOffline: Boolean,
    nowMs: Long,
    utcOffsetSeconds: Int,
    language: AppLanguage,
): String = listOfNotNull(
    titleVoice(isOffline, language),
    rowLine(isOffline, language)?.text,
    timeText(isOffline, nowMs, utcOffsetSeconds, language, UeTime.Style.VOICE),
).joinToString(language.t(", ", "，"))

private fun String?.firstLine(): String? = this?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
