package dev.antigravity.android.ui.liveprogress

import android.content.Context
import android.content.SharedPreferences
import dev.antigravity.android.AppGraph
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.UeTime
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Since when each computer is offline, for the widget. Kept on disk: the widget is mostly drawn by a process that was just
 * started for it and saw nothing.
 */
internal object HostOfflineTimes {
    private const val PREFS_NAME = "antigravity_host_offline_times"

    /** Offline, but nobody saw since when. */
    private const val SINCE_UNKNOWN = 0L

    fun startObserving(context: Context, coordinator: AntigravityCoreCoordinator) {
        val prefs = prefs(context)
        AppGraph.appScope.launch {
            coordinator.connectionState.map { onlineByHost(it) }.distinctUntilChanged().collect { online ->
                if (online.isEmpty() || coordinator.isVerificationMode) return@collect
                val before = prefs.all.mapNotNull { (hostId, since) -> (since as? Long)?.let { hostId to it } }.toMap()
                val times = after(
                    before = before,
                    isOnlineByHost = online,
                    heardAtMs = { hostId -> coordinator.hostSyncHealthTracker.snapshot(hostId).lastHeardAt },
                    nowMs = System.currentTimeMillis(),
                )
                if (times == before) return@collect
                val edit = prefs.edit().clear()
                for ((hostId, since) in times) edit.putLong(hostId, since)
                edit.apply()
            }
        }
    }

    /** `null` when the computer is online or nobody knows since when it isn't. */
    fun sinceMs(context: Context, connection: ConnectionState, summary: CascadeSummary): Long? =
        connection.computerOf(summary)
            ?.let { hostId -> prefs(context).getLong(hostId, SINCE_UNKNOWN) }
            ?.takeIf { it != SINCE_UNKNOWN }

    /**
     * The app only knows when a computer went offline if it heard from it shortly before. That time then stays until the
     * computer is back.
     */
    internal fun after(
        before: Map<String, Long>,
        isOnlineByHost: Map<String, Boolean>,
        heardAtMs: (hostId: String) -> Long?,
        nowMs: Long,
    ): Map<String, Long> = isOnlineByHost.filterValues { isOnline -> !isOnline }.mapValues { (hostId, _) ->
        before[hostId] ?: heardAtMs(hostId)?.takeIf { nowMs - it <= 2 * UeTime.EVERY_MS } ?: SINCE_UNKNOWN
    }

    /** Empty while the app itself has closed its connections: that says nothing about the computers. */
    private fun onlineByHost(connection: ConnectionState): Map<String, Boolean> =
        if (!connection.hasPairedBackend || connection.isNetworkingSuspended) {
            emptyMap()
        } else {
            connection.knownHosts.associate { it.instanceId to connection.isLocalHostOnline(it.instanceId, it.hostname) }
        }

    private fun ConnectionState.computerOf(summary: CascadeSummary): String? {
        if (summary.isCloud) return null
        val id = summary.originInstanceUuid?.trim().orEmpty()
        val name = summary.originHostName?.trim().orEmpty()
        return when {
            id.isNotEmpty() && knownHosts.any { it.instanceId == id } -> id
            name.isNotEmpty() -> knownHosts.firstOrNull { it.hostname == name }?.instanceId
            id.isEmpty() -> activeHost?.instanceId
            else -> null
        }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
