package dev.antigravity.shared.domain

/**
 * Books which lists a refresh brought and which it did not. Refreshes overlap, so one that failed late
 * says nothing about a list that another one has brought since it started.
 */
internal fun ConversationSyncState.withListOutcome(
    arrived: Set<String>,
    missing: Set<String>,
    startedAtMs: Long,
    nowMs: Long,
): ConversationSyncState {
    val stillMissing = (missing - arrived)
        .filter { (confirmedSyncedAtByHostKey[it] ?: 0L) <= startedAtMs }
        .associateWith { maxOf(failedListStartedAtByHostKey[it] ?: 0L, startedAtMs) }
    return copy(
        confirmedSyncedAtByHostKey = confirmedSyncedAtByHostKey + arrived.associateWith { nowMs },
        failedListStartedAtByHostKey = failedListStartedAtByHostKey - arrived + stillMissing,
    )
}
