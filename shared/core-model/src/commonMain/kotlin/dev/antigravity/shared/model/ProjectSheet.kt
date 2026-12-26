package dev.antigravity.shared.model

/** What the Project sheet shows (`v2-ios-sheet-project`, `v2-and-sheet-project`). Swift has the same rules in `ProjectSheet.swift`. */
public data class ProjectSheet(
    /** "No project" in its own box. Not while something is typed. */
    public val showsNoProject: Boolean,
    public val local: List<Row>,
    public val cloud: List<Row>,
    /** For "Search 9 projects", without "No project". */
    public val total: Int,
) {
    /** @property path the second line, only where two projects have the same name. */
    public data class Row(public val project: ProjectWorkspace, public val path: String?)

    public val hasMatches: Boolean get() = local.isNotEmpty() || cloud.isNotEmpty()

    public companion object {
        /** Rows keep the order of [projects], also while a query narrows them. */
        public fun of(projects: List<ProjectWorkspace>, query: String): ProjectSheet {
            val all = projects.filterNot { it.isNoProject }
            val twice = all.groupBy(::nameKey).values.filter { it.size > 1 }
            val paths = twice.flatMap { same ->
                val shown = same.map(::path)
                same.mapIndexed { index, project ->
                    // The same folder on two computers: the path alone doesn't tell them apart.
                    val computer = DeviceGroupingHelper.cleanDeviceLabel(project.hostName, fallback = "")
                    val needsComputer = shown.count { it == shown[index] } > 1 && computer.isNotEmpty()
                    project.id to if (needsComputer) "$computer · ${shown[index]}" else shown[index]
                }
            }.toMap()
            val tokens = ConversationSearchMatcher.tokenize(query)
            val rows = all
                .filter { ConversationSearchMatcher.scoreProjectTokens(it.name, tokens.joinToString(" "), tokens) != null }
                .map { Row(it, paths[it.id]) }
            val (cloud, local) = rows.partition { it.project.runtime == ProjectRuntimeTarget.CLOUD }
            return ProjectSheet(showsNoProject = tokens.isEmpty(), local = local, cloud = cloud, total = all.size)
        }

        /**
         * The projects of a sheet that is open: a row never moves under a finger, so what syncs in goes to the end of its
         * section, and nothing leaves.
         */
        public fun adding(projects: List<ProjectWorkspace>, shown: List<ProjectWorkspace>): List<ProjectWorkspace> {
            val known = shown.mapTo(mutableSetOf()) { it.id }
            return shown + projects.filter { it.id !in known }
        }

        private fun nameKey(project: ProjectWorkspace): String = project.name.trim().lowercase()

        private fun path(project: ProjectWorkspace): String =
            project.pathDisplay.trim().ifEmpty { project.workspaceUri.trim() }.let(::homeRelativePath).trimEnd('/')
    }
}
