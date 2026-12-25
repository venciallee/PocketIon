package dev.antigravity.android

import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus

/** Made-up sidebar with many pinned conversations. The first five are what shows. */
internal object SidebarPinnedFixture {
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR

    /** Of the nine behind "9 more", one needs you and two are unread. */
    private val fourteen = listOf(
        pinned("token-bucket", "Token bucket for transfers", 60_000L, CortexStepStatus.IN_PROGRESS),
        pinned("ledger-export", "Ledger export as CSV", 120_000L, CortexStepStatus.WAITING),
        pinned("search-index", "Search index rebuild", 2 * HOUR),
        pinned("settings-page", "Move the settings to one page", DAY),
        pinned("release-notes", "Release notes for 2.4", 4 * DAY),
        pinned("invoice-rounding", "Invoice rounding for refunds", 4 * DAY + HOUR, CortexStepStatus.WAITING),
        pinned("webhook-retries", "Webhook retries with backoff", 5 * DAY, isUnread = true),
        pinned("audit-export", "Audit log export for admins", 6 * DAY, isUnread = true),
        pinned("pgx-pool", "Migrate the pool to pgx v5", 8 * DAY),
        pinned("dark-tables", "Dark colours for tables", 9 * DAY),
        pinned("load-test", "Load test for the settlement batch", 12 * DAY),
        pinned("feature-flags", "Feature flags in the console", 15 * DAY),
        pinned("cache-keys", "Shorter cache keys", 20 * DAY),
        pinned("onboarding-copy", "Onboarding copy, second round", 40 * DAY),
    )

    private val others = listOf(
        row("rate-limiter", "Rate limiter for transfers", 60_000L, CortexStepStatus.IN_PROGRESS),
        row("flaky-settlement", "Fix the flaky settlement test", 600_000L, isUnread = true),
        row("statement-import", "Import of bank statements", 1_800_000L, CortexStepStatus.ERROR, isUnread = true),
        row("upgrade-go", "Upgrade to Go 1.25", HOUR),
        row("webhook-docs", "Webhook signatures and docs", HOUR + 60_000L),
        row("shell-setup", "Shell setup on a new computer", 3 * HOUR, project = null),
        row("sql-question", "Which index does this query use", 3 * DAY, project = null),
    )

    fun pinnedIds(count: Int): List<String> = pinnedRows(count).map { it.cascadeId }

    private fun pinnedRows(count: Int): List<CascadeSummary> =
        fourteen.take(count) + (fourteen.size until count).map { pinned("more-$it", "Older conversation $it", (41L + it) * DAY) }

    fun coordinator(pinnedCount: Int, nowMs: Long = EsddVerificationFixtures.BASE_NOW_EPOCH_MS): AntigravityCoreCoordinator =
        AntigravityCoreCoordinator.createEsddVerificationCoordinator().also { seed(it, pinnedCount, nowMs) }

    fun seed(coordinator: AntigravityCoreCoordinator, pinnedCount: Int, nowMs: Long) {
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = EsddVerificationFixtures.workspaces,
            projects = EsddVerificationFixtures.projects,
            // The rows carry their age until here.
            summaries = (pinnedRows(pinnedCount) + others).map { it.copy(updatedAtEpochMs = nowMs - it.updatedAtEpochMs) },
        )
    }

    /** Another name on the made-up project, its conversations stay. */
    fun renameProject(coordinator: AntigravityCoreCoordinator, id: String, name: String) {
        val state = coordinator.workspaceStore.state.value
        coordinator.workspaceStore.seedFixture(
            projects = state.projects.map { if (it.id == id) it.copy(name = name) else it },
            automations = state.automations,
            availableRepos = state.availableRepos,
            contextCandidates = state.contextCandidates,
        )
    }

    private fun pinned(
        id: String,
        title: String,
        ageMs: Long,
        status: CortexStepStatus = CortexStepStatus.DONE,
        isUnread: Boolean = false,
    ) = row(id, title, ageMs, status, isUnread).copy(isPinned = true)

    private fun row(
        id: String,
        title: String,
        ageMs: Long,
        status: CortexStepStatus = CortexStepStatus.DONE,
        isUnread: Boolean = false,
        project: String? = "ledger-svc",
    ) = CascadeSummary(
        cascadeId = id,
        title = title,
        projectSlug = project ?: "Recents",
        workspaceUri = project?.let { "file:///Users/dev/code/$it" }.orEmpty(),
        status = status,
        stepCount = 4,
        updatedAtEpochMs = ageMs,
        isUnread = isUnread,
        originInstanceUuid = EsddVerificationFixtures.macHost.instanceId,
        originHostName = EsddVerificationFixtures.macHost.hostname,
    )
}
