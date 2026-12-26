package dev.antigravity.android.ui.projects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.NewProjectOnlineHost
import dev.antigravity.shared.model.NewProjectTargetResolution
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.RemoteFolderPathUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private const val NAME_OF_LAST_RESORT = "new-project"

/**
 * What is typed and picked in New project, and what follows from it. The folder list in its place and turning the phone
 * leave it as it is.
 */
@Stable
internal class NewProjectForm(private val isDemo: Boolean, startName: String, targets: NewProjectTargetResolution) {
    var targets by mutableStateOf(targets)
        private set
    private var wantedPlace by mutableStateOf(targets.defaultRuntime ?: ProjectRuntimeTarget.CLOUD)
    private var hostId by mutableStateOf(targets.defaultHost?.instanceId)

    var name by mutableStateOf(startName)
    private var filledInName by mutableStateOf(startName)
    var folder by mutableStateOf("")

    var source by mutableStateOf(ProjectSourceKind.NONE)
        private set
    var repoQuery by mutableStateOf("")
    var repo by mutableStateOf<GitHubRepoItem?>(null)
        private set
    var driveLink by mutableStateOf("")

    private var wantsFolders by mutableStateOf(false)

    /** The folders of the computer stand in the form's place. Not without a computer, which can go away meanwhile. */
    val isPickingFolder: Boolean get() = wantsFolders && place == ProjectRuntimeTarget.MAC_BOOK_PRO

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

    fun browseFolders() {
        wantsFolders = true
    }

    fun leaveFolders() {
        wantsFolders = false
    }

    fun take(folder: String) {
        wantsFolders = false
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

    private fun toSaved(): Map<String, Any?> = mapOf(
        "place" to wantedPlace.name,
        "host" to hostId,
        "name" to name,
        "filledInName" to filledInName,
        "folder" to folder,
        "source" to source.name,
        "repoQuery" to repoQuery,
        "repo" to repo?.let { Json.encodeToString(GitHubRepoItem.serializer(), it) },
        "driveLink" to driveLink,
        "wantsFolders" to wantsFolders,
    )

    private fun takeSaved(saved: Map<String, Any?>) {
        fun text(key: String) = saved[key] as? String ?: ""
        wantedPlace = ProjectRuntimeTarget.valueOf(text("place"))
        hostId = saved["host"] as? String
        name = text("name")
        filledInName = text("filledInName")
        folder = text("folder")
        source = ProjectSourceKind.valueOf(text("source"))
        repoQuery = text("repoQuery")
        repo = (saved["repo"] as? String)?.let { Json.decodeFromString(GitHubRepoItem.serializer(), it) }
        driveLink = text("driveLink")
        wantsFolders = saved["wantsFolders"] == true
    }

    companion object {
        /** [create] makes an untouched form; what was typed goes back into it. */
        fun saver(create: () -> NewProjectForm): Saver<NewProjectForm, Any> = mapSaver(
            save = { form -> form.toSaved() },
            restore = { saved -> create().also { it.takeSaved(saved) } },
        )
    }
}

/**
 * Shown at once; the computer hears of it in [scope], which has to outlive the sheet. What it refuses is taken back by the
 * store, which says why.
 *
 * @return false when there is nowhere to create it.
 */
internal fun NewProjectForm.create(coordinator: AntigravityCoreCoordinator, scope: CoroutineScope): Boolean {
    val draft = draft() ?: return false
    coordinator.workspaceStore.updateNewProjectDraft { draft }
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        val client = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
        coordinator.workspaceStore.createProject(client = client, draft = draft)
    }
    return true
}

@Composable
internal fun rememberNewProjectForm(coordinator: AntigravityCoreCoordinator): NewProjectForm {
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val isDemo = coordinator.isVerificationMode
    val targets = remember(connection, isDemo) { connection.resolveNewProjectTargets(isVerificationMode = isDemo) }
    val create = { NewProjectForm(isDemo, startName = if (isDemo) "ledger-svc" else "", targets = targets) }
    val form = rememberSaveable(coordinator, saver = NewProjectForm.saver(create), init = create)
    LaunchedEffect(form, targets) { form.update(targets) }
    return form
}

/** The repositories Cloud can start from. */
@Composable
internal fun newProjectRepos(coordinator: AntigravityCoreCoordinator): List<GitHubRepoItem> {
    val workspace by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    return if (coordinator.isVerificationMode) workspace.availableRepos.ifEmpty { defaultFallbackRepos } else workspace.availableRepos
}

private val defaultFallbackRepos = listOf(
    GitHubRepoItem(
        id = "repo-ledger-svc",
        fullName = "acme/ledger-svc",
        visibilityLabel = "Private · Go",
        defaultBranch = "main",
    ),
    GitHubRepoItem(
        id = "repo-web-console",
        fullName = "acme/web-console",
        visibilityLabel = "Private · TypeScript",
        defaultBranch = "main",
    ),
    GitHubRepoItem(
        id = "repo-design-tokens",
        fullName = "acme/design-tokens",
        visibilityLabel = "Public",
        defaultBranch = "main",
    ),
)
