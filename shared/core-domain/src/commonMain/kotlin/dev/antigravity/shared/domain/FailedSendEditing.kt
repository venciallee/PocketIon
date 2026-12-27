package dev.antigravity.shared.domain

import dev.antigravity.shared.model.MissingSkill

/**
 * A message that wasn't sent and is back in the box. [text] is the whole draft now, with its commands.
 * [isConversationGone] is true when it was the only message of a new conversation: then it is in the box on Home.
 */
public data class EditedFailedSend(
    public val text: String,
    public val isConversationGone: Boolean,
)

/** What the list says about a conversation whose last message wasn't sent. */
internal fun failedSendSubtitle(error: String?): String =
    error?.takeIf { MissingSkill.nameIn(it) != null } ?: "Send failed · Tap to retry"
