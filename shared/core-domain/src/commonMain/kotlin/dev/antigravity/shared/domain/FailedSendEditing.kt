package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ComposerAttachmentChip

/**
 * A message that wasn't sent and is back in the box. [text] is the whole draft now, with its commands.
 * [isConversationGone] is true when it was the only message of a new conversation: then it is in the box on Home.
 */
public data class EditedFailedSend(
    public val text: String,
    public val isConversationGone: Boolean,
)

/** What goes out when only chips are in the box. */
internal fun attachmentsOnlyPrompt(attachments: List<ComposerAttachmentChip>): String =
    "Inspect attached context: ${attachments.joinToString(", ") { it.label }}"

/** What the user typed, without the words the app adds to a message of chips only. */
internal val FailedSendRequest.typedText: String
    get() = if (message == attachmentsOnlyPrompt(attachments)) "" else message
