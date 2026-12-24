package dev.antigravity.android.ui

import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.protocol.HostBusinessSyncState

internal fun HostBusinessSyncState.hostStatusText(lang: AppLanguage): String = when (this) {
    HostBusinessSyncState.UNAVAILABLE -> lang.t("Offline", "离线")
    HostBusinessSyncState.RECONNECTING -> lang.t("Reconnecting", "正在重连")
    HostBusinessSyncState.STALE, HostBusinessSyncState.DEGRADED -> lang.t("Sync delayed", "同步延迟")
    HostBusinessSyncState.SYNCING, HostBusinessSyncState.UNKNOWN -> lang.t("Syncing", "正在同步")
    HostBusinessSyncState.FRESH -> lang.t("Online", "在线")
}

internal fun HostBusinessSyncState.hostStatusSlot(cloud: Boolean = false): PocketIonAccentSlot = when (this) {
    HostBusinessSyncState.UNAVAILABLE -> PocketIonAccentSlot.CORAL
    HostBusinessSyncState.STALE, HostBusinessSyncState.DEGRADED, HostBusinessSyncState.RECONNECTING -> PocketIonAccentSlot.AMBER
    HostBusinessSyncState.FRESH, HostBusinessSyncState.SYNCING, HostBusinessSyncState.UNKNOWN ->
        if (cloud) PocketIonAccentSlot.ION_BLUE else PocketIonAccentSlot.EMERALD
}
