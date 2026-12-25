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

public fun CascadeSummary.conversationState(isConnected: Boolean = true): UeConversationState = UeConversationState.of(
    needsYou = status == CortexStepStatus.WAITING || status == CortexStepStatus.BLOCKED,
    running = isEffectivelyRunning,
    // Opening it or marking it as read puts the dot out, as in the lists (`SidebarTaskStatusHelper`).
    failed = status == CortexStepStatus.ERROR && isUnread,
    unread = isUnread,
    connected = isConnected,
)

/** Grey says that it can't be trusted to be up to date. A failure and a new reply can't get old, so they keep the mark's colours. */
public fun UeConversationState.hasGreyMark(isConnected: Boolean): Boolean = !isConnected && accent == null
