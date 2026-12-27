package dev.antigravity.shared.model

/**
 * The state of a conversation, from what the app knows about it. The mark, the widgets and the notifications
 * take their dot, colour and word from the state, so one conversation says the same everywhere.
 *
 * Mirrored by `ConversationState.swift`.
 */
public fun LiveProgressPhase.conversationState(isConnected: Boolean = true): UeConversationState = UeConversationState.of(
    needsYou = this == LiveProgressPhase.WAITING_APPROVAL,
    running = this == LiveProgressPhase.RUNNING,
    failed = this == LiveProgressPhase.FAILED,
    unread = this == LiveProgressPhase.UNREAD,
    connected = isConnected,
)

public fun CascadeSummary.conversationState(isConnected: Boolean = true): UeConversationState = conversationStateOf(
    status = status,
    pendingInteractionTitle = pendingInteractionTitle,
    isUnread = isUnread,
    isBackgroundWorking = isBackgroundWorking,
    hasRunningSubagents = hasRunningSubagents,
    isConnected = isConnected,
)

/** The one rule for the lists (`SidebarTaskStatusHelper`), the mark and the widgets. */
internal fun conversationStateOf(
    status: CortexStepStatus,
    pendingInteractionTitle: String?,
    isUnread: Boolean,
    isBackgroundWorking: Boolean,
    hasRunningSubagents: Boolean,
    isConnected: Boolean,
): UeConversationState = UeConversationState.of(
    // An agent that ended can still have a helper that asks or works.
    needsYou = !pendingInteractionTitle.isNullOrBlank() ||
        status == CortexStepStatus.WAITING ||
        status == CortexStepStatus.BLOCKED,
    running = status == CortexStepStatus.IN_PROGRESS ||
        status == CortexStepStatus.PENDING ||
        isBackgroundWorking ||
        hasRunningSubagents,
    // Opening it or marking it as read puts the dot out, as it does for every other end.
    failed = status == CortexStepStatus.ERROR && isUnread,
    unread = isUnread,
    connected = isConnected,
)

/** Grey says that it can't be trusted to be up to date. A failure and a new reply can't get old, so they keep the mark's colours. */
public fun UeConversationState.hasGreyMark(isConnected: Boolean): Boolean = !isConnected && accent == null

/**
 * What the computer's line adds to the state and the number of steps, or null. `Done · New reply · 18 steps` is English and
 * names only what a page says itself, in its own language.
 *
 * Mirrored by `CascadeSummary.notes(in:)` in `ConversationState.swift`.
 */
public fun statusNotesOf(statusSubtitle: String): String? =
    statusSubtitle.split(STATUS_SEPARATOR)
        .map { it.trim() }
        .filter { it.isNotEmpty() && !saysOnlyTheState(it.lowercase()) }
        .joinToString(STATUS_SEPARATOR)
        .ifEmpty { null }

/**
 * What a conversation says beside its state, in the app's language: that it waits, that you ended it, else what the
 * computer adds. The computer's line and the lines the app writes itself are English, so no page shows them as they are.
 *
 * Mirrored by `ConversationNote.swift`.
 */
public fun statusNoteOf(line: String, language: AppLanguage): String? = when (firstWordsOf(line)) {
    "queued" -> UeWords.queued(language)
    "stopped" -> UeWords.stopped(language)
    "denied" -> UeWords.denied(language)
    else -> statusNotesOf(line)
}

/** What a running conversation does now. [line] is the agent's own sentence or the computer's line. */
public fun workOf(line: String, language: AppLanguage): String {
    // Its helpers can go on after your Stop or Deny.
    val wasEnded = firstWordsOf(line) in setOf("stopped", "denied")
    return (if (wasEnded) null else statusNoteOf(line, language)) ?: UeWords.nowWorking(language)
}

private fun firstWordsOf(line: String): String = line.substringBefore(STATUS_SEPARATOR).trim().lowercase()

private const val STATUS_SEPARATOR = " · "
private val stateWords = setOf(
    "done", "idle", "new reply", "error", "failed", "stopped",
    "running", "running...", "running…", "running in cloud", "运行中",
    "queued", "waiting to start", "needs review", "waiting on you",
)
private val countOfWork = Regex("""\d+ steps?|\d+ tasks? running""")

private fun saysOnlyTheState(part: String): Boolean =
    part in stateWords || part.startsWith("step ") || countOfWork.matches(part)
