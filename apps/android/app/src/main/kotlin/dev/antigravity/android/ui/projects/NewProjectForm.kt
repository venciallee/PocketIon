package dev.antigravity.android.ui.projects

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.NewProjectOnlineHost
import dev.antigravity.shared.model.NewProjectTargetResolution
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.RemoteFolderPathUtils

private const val DEMO_NAME = "ledger-svc"
private const val NAME_OF_LAST_RESORT = "new-project"

/** What is typed and picked in New project, and what follows from it. */
@Stable
internal class NewProjectForm(private val isDemo: Boolean, targets: NewProjectTargetResolution) {
    var targets by mutableStateOf(targets)
        private set
    private var wantedPlace by mutableStateOf(targets.defaultRuntime ?: ProjectRuntimeTarget.CLOUD)
    private var hostId by mutableStateOf(targets.defaultHost?.instanceId)

    var name by mutableStateOf(if (isDemo) DEMO_NAME else "")
    private var filledInName by mutableStateOf(name)
    var folder by mutableStateOf("")

    var source by mutableStateOf(ProjectSourceKind.NONE)
        private set
    var repoQuery by mutableStateOf("")
    var repo by mutableStateOf<GitHubRepoItem?>(null)
        private set
    var driveLink by mutableStateOf("")

    /** Where it will run, `null` when there is nowhere. A place that went offline gives way to the one that is there. */
    val place: ProjectRuntimeTarget?
        get() = when {
            !targets.hasAnyAvailableTarget -> null
            targets.onlineHosts.isEmpty() -> ProjectRuntimeTarget.CLOUD
            !targets.isCloudAvailable -> ProjectRuntimeTarget.MAC_BOOK_PRO
            else -> wantedPlace
        }

    val host: NewProjectOnlineHost?
        get() = targets.onlineHosts.firstOrNull { it.instanceId == hostId } ?: targets.defaultHost ?: targets.onlineHosts.firstOrNull()

    /** A name the form filled in by itself comes back with what it was taken from. */
    val isDirty: Boolean
        get() = (name.isNotBlank() && name != filledInName) || repoQuery.isNotBlank() || repo != null ||
            folder.isNotBlank() || driveLink.isNotBlank()

    val nameFromFolder: String
        get() = folder.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').trim()

    private val finalName: String
        get() = name.trim().ifEmpty { if (place == ProjectRuntimeTarget.MAC_BOOK_PRO) nameFromFolder else "" }

    val canSubmit: Boolean get() = targets.hasAnyAvailableTarget && (isDemo || finalName.isNotEmpty())

    fun update(targets: NewProjectTargetResolution) {
        this.targets = targets
        if (targets.onlineHosts.none { it.instanceId == hostId }) hostId = targets.defaultHost?.instanceId
        place?.let { wantedPlace = it }
    }

    fun runOn(target: ProjectRuntimeTarget) {
        wantedPlace = target
    }

    fun runOn(computer: NewProjectOnlineHost) {
        if (computer.instanceId != host?.instanceId) {
            // A folder of the other computer.
            folder = ""
            if (filledInName.isNotEmpty() && name.trim() == filledInName) fillIn("")
        }
        hostId = computer.instanceId
        wantedPlace = ProjectRuntimeTarget.MAC_BOOK_PRO
    }

    fun take(folder: String) {
        this.folder = folder
        val folderName = RemoteFolderPathUtils.basename(folder)
        if (folderName.isNotEmpty() && folderName != "/") offer(folderName)
    }

    fun toggle(kind: ProjectSourceKind) {
        source = if (source == kind) ProjectSourceKind.NONE else kind
    }

    fun toggle(picked: GitHubRepoItem) {
        if (repo?.id == picked.id) {
            repo = null
        } else {
            repo = picked
            offer(picked.fullName.substringAfter('/'))
        }
    }

    fun clearSource() {
        source = ProjectSourceKind.NONE
        repo = null
        driveLink = ""
    }

    /** Only while nobody has typed another name. */
    private fun offer(suggestion: String) {
        val typed = name.trim()
        if (typed.isEmpty() || typed == filledInName) fillIn(suggestion)
    }

    private fun fillIn(suggestion: String) {
        name = suggestion
        filledInName = suggestion
    }

    fun draft(): NewProjectDraft? {
        val target = place ?: return null
        val isCloud = target == ProjectRuntimeTarget.CLOUD
        val link = driveLink.trim()
        return NewProjectDraft(
            runsOn = target,
            source = if (isCloud) source else ProjectSourceKind.NONE,
            repoSearchQuery = repoQuery,
            selectedRepo = repo.takeIf { isCloud && source == ProjectSourceKind.GITHUB_REPO },
            branchWorktree = "",
            projectName = finalName.ifBlank { NAME_OF_LAST_RESORT },
            driveResourceLinks = if (isCloud && source == ProjectSourceKind.DRIVE_FOLDER && link.isNotEmpty()) listOf(link) else emptyList(),
            envSetupScript = "",
            targetHostId = if (isCloud) null else host?.instanceId,
            targetHostName = if (isCloud) "" else host?.displayName.orEmpty(),
            localFolderPath = if (isCloud) "" else folder.trim(),
        )
    }
}
