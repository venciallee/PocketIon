package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.protocol.HostBusinessSyncState

/**
 * What a Running row on Home may claim, given the state of the computer that runs the conversation.
 *
 * The row stays when the computer cannot be reached. A ring never stands still: while the computer
 * is reconnecting the ring keeps turning, and once offline a muted dot takes its place while the
 * elapsed time stops and the line below the title says what is known. Kept in step with the Swift
 * copy.
 */
public enum class HomeRunningRowState(
    /** Whether the row shows a turning ring instead of the muted offline dot. */
    public val showsRing: Boolean,
    /** The ring turns. Always `true` whenever [showsRing] is `true` — no ring stands still. */
    public val isAnimated: Boolean,
    /** How long the turn has been running. */
    public val showsElapsedTime: Boolean,
) {
    LIVE(showsRing = true, isAnimated = true, showsElapsedTime = true),

    /** The computer answers, but its latest status is late. */
    SYNCING(showsRing = true, isAnimated = true, showsElapsedTime = false),
    RECONNECTING(showsRing = true, isAnimated = true, showsElapsedTime = false),
    OFFLINE(showsRing = false, isAnimated = false, showsElapsedTime = false),
    ;

    /** The line below the title. Null when the row shows what the run is doing. */
    public fun subtitle(relativeTime: String, language: AppLanguage = AppLanguage.ENGLISH): String? = when {
        this == LIVE -> null
        this == OFFLINE -> language.t(
            ConversationSyncStore.STALE_SYNC_RUNNING_COPY_EN,
            ConversationSyncStore.STALE_SYNC_RUNNING_COPY_ZH,
        )
        relativeTime.isBlank() -> language.t("Syncing latest status", "正在恢复同步")
        else -> language.t("Updated $relativeTime · Syncing", "上次更新 $relativeTime · 正在恢复同步")
    }
}

public fun HostBusinessSyncState.homeRunningRowState(): HomeRunningRowState = when (this) {
    HostBusinessSyncState.UNKNOWN, HostBusinessSyncState.SYNCING, HostBusinessSyncState.FRESH -> HomeRunningRowState.LIVE
    HostBusinessSyncState.STALE, HostBusinessSyncState.DEGRADED -> HomeRunningRowState.SYNCING
    HostBusinessSyncState.RECONNECTING -> HomeRunningRowState.RECONNECTING
    HostBusinessSyncState.UNAVAILABLE -> HomeRunningRowState.OFFLINE
}
