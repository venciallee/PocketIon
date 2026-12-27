package dev.antigravity.shared.model

/**
 * How the Automations page words its rows and when it offers filters.
 *
 * Mirrored by `AutomationListPresentation.swift`.
 */
public object AutomationListPresentation {
    private const val SEPARATOR = " · "

    /** Filters repeat the section titles, so they only show up once there are two kinds to tell apart. */
    public fun showsFilters(scheduledCount: Int, alwaysOnCount: Int, pausedCount: Int): Boolean =
        listOf(scheduledCount, alwaysOnCount, pausedCount).count { it > 0 } >= 2

    /**
     * `Daily at 02:00 · ledger-svc · Flash`: the time comes first, and a run without a project doesn't name the
     * computer, which the section title already says. Hosts send `project · time · model`; a summary that doesn't
     * start with the project (a plain description) is returned as it came.
     *
     * [schedule] takes the place of the time in it, when the app knows the time itself.
     */
    public fun rowSubtitle(scheduleSummary: String, projectSlug: String, schedule: String? = null): String {
        val summary = scheduleSummary.trim()
        val parts = summary.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return schedule ?: summary
        val lead = parts.first()
        val time = schedule ?: parts[1]
        val rest = parts.drop(2)
        return when {
            namesNoProject(lead) -> (listOf(time) + rest).joinToString(SEPARATOR)
            namesProject(lead, projectSlug) ->
                (listOf(time, AntigravityCloudDetector.stripProjectScopePrefix(lead)) + rest).joinToString(SEPARATOR)
            else -> summary
        }
    }

    /** True for the labels that stand for "no project": the computer itself, or a conversation outside of projects. */
    public fun namesNoProject(label: String): Boolean {
        val lower = label.trim().lowercase()
        return lower == "this computer" || AntigravityCloudDetector.isNoProjectSlug(label)
    }

    private fun namesProject(label: String, projectSlug: String): Boolean {
        val bare = AntigravityCloudDetector.stripProjectScopePrefix(label)
        return bare.equals(AntigravityCloudDetector.stripProjectScopePrefix(projectSlug), ignoreCase = true)
    }
}
