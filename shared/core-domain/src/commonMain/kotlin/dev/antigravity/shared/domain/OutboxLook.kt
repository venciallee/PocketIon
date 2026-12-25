package dev.antigravity.shared.domain

/** What the send queue can do next without the user. */
internal data class OutboxLook(
    /** The first message of every conversation that is free to go. Later ones wait for it. */
    val movable: List<DurableOutboxEntry>,
    /** Conversations that wait until the user retries or deletes a failed message. */
    val heldCount: Int,
    /** The failed messages this look was based on. */
    val failedSends: Map<String, FailedSendRequest>,
) {
    companion object {
        fun of(
            queue: List<DurableOutboxEntry>,
            failedSends: Map<String, FailedSendRequest>,
            migratedDraftIds: Map<String, String> = emptyMap(),
        ): OutboxLook {
            fun conversationOf(entry: DurableOutboxEntry) = migratedDraftIds[entry.cascadeId] ?: entry.cascadeId
            val (held, movable) = queue
                .filter { it.kind == OutboxPayloadKind.USER_MESSAGE }
                .distinctBy(::conversationOf)
                .partition { it.isHeldBy(failedSends[conversationOf(it)]) }
            return OutboxLook(movable = movable, heldCount = held.size, failedSends = failedSends)
        }
    }
}

/**
 * Messages that were already queued when another one failed wait until the user retries or deletes that one, so
 * the order stays as written. A message written after the failure goes out normally: the user saw the failure.
 */
internal fun DurableOutboxEntry.isHeldBy(failed: FailedSendRequest?): Boolean =
    failed != null && !isSameMessageAs(failed) && createdAtEpochMs <= failed.failedAtEpochMs

/** The failed message of the same conversation, unless it is this very message. */
internal fun DurableOutboxEntry.otherFailureIn(
    failedSends: Map<String, FailedSendRequest>,
    vararg conversationIds: String,
): FailedSendRequest? = conversationIds.firstNotNullOfOrNull { id -> failedSends[id]?.takeUnless(::isSameMessageAs) }

/** Drops the failed record of this message only. The record of another message stays until the user decides. */
internal fun Map<String, FailedSendRequest>.withoutFailureOf(
    entry: DurableOutboxEntry,
    vararg conversationIds: String,
): Map<String, FailedSendRequest> = filterNot { (id, failed) -> id in conversationIds && entry.isSameMessageAs(failed) }

internal fun DurableOutboxEntry.isSameMessageAs(failed: FailedSendRequest): Boolean {
    val id = clientMessageId?.trim().orEmpty()
    val failedId = failed.clientMessageId?.trim().orEmpty()
    return if (id.isNotEmpty() && failedId.isNotEmpty()) {
        id == failedId
    } else {
        (stepIndex ?: 0) == failed.stepIndex && messageText.orEmpty() == failed.message
    }
}

/** A message may consist of attachments only. */
internal val DurableOutboxEntry.hasContentToSend: Boolean
    get() = kind == OutboxPayloadKind.USER_MESSAGE && (!messageText.isNullOrBlank() || attachments.isNotEmpty())
