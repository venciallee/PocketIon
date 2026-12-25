package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.SidebarQuickStatusFilter
import dev.antigravity.shared.model.SidebarTaskStatusHelper
import dev.antigravity.shared.protocol.HostSyncHealth

/**
 * Conversations that ran or needed you when their computer was lost. They may have moved on, so a list
 * shows no mark for them. Kept in step with the Swift copy (`NotLiveConversations.swift`).
 */
public fun ConnectionState.notLiveConversationIds(
    summaries: List<CascadeSummary>,
    health: Map<String, HostSyncHealth>,
    verification: Boolean = false,
): Set<String> {
    // Many rows belong to one computer: ask for each computer once.
    val lostByOwner = mutableMapOf<Triple<Boolean, String?, String?>, Boolean>()
    return summaries.filter { summary ->
        val mark = SidebarTaskStatusHelper.classifyConversation(
            status = summary.status,
            pendingInteractionTitle = summary.pendingInteractionTitle,
            isBackgroundWorking = summary.isBackgroundWorking,
            hasRunningSubagents = summary.hasRunningSubagents,
        )
        (mark == SidebarQuickStatusFilter.WAITING || mark == SidebarQuickStatusFilter.RUNNING) &&
            lostByOwner.getOrPut(Triple(summary.isCloud, summary.originInstanceUuid, summary.originHostName)) {
                displaySyncState(summary, health, verification).isConnectionLost
            }
    }.mapTo(mutableSetOf()) { it.cascadeId }
}
