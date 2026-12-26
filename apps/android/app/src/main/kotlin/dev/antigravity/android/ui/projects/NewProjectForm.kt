package dev.antigravity.android.ui.projects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.WorkspaceAndAutomationState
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

/** What was typed and chosen for a new project. The folder list in its place and turning the phone leave it as it is. */
@Stable
internal class NewProjectForm(
    private val coordinator: AntigravityCoreCoordinator,
    connection: State<ConnectionState>,
    workspace: State<WorkspaceAndAutomationState>,
) {
    val targets: NewProjectTargetResolution by derivedStateOf {
        connection.value.resolveNewProjectTargets(isVerificationMode = coordinator.isVerificationMode)
    }
    private var wantedTarget by mutableStateOf(targets.defaultRuntime ?: ProjectRuntimeTarget.CLOUD)
    private var wantedComputerId by mutableStateOf(targets.defaultHost?.instanceId)

    /** Where it will run, or null when nothing can run it. */
    val runsOn: ProjectRuntimeTarget? by derivedStateOf {
        when {
            wantedTarget == ProjectRuntimeTarget.CLOUD && targets.isCloudAvailable -> ProjectRuntimeTarget.CLOUD
            targets.onlineHosts.isNotEmpty() -> ProjectRuntimeTarget.MAC_BOOK_PRO
            targets.isCloudAvailable -> ProjectRuntimeTarget.CLOUD
            else -> null
        }
    }
    val computer: NewProjectOnlineHost? by derivedStateOf {
        targets.onlineHosts.firstOrNull { it.instanceId == wantedComputerId }
            ?: targets.defaultHost
            ?: targets.onlineHosts.firstOrNull()
    }

    var sourceKind by mutableStateOf(ProjectSourceKind.NONE)
    var repoSearchQuery by mutableStateOf("")
    var selectedRepo by mutableStateOf<GitHubRepoItem?>(null)
    var driveFolderUrl by mutableStateOf("")
    var localFolderPath by mutableStateOf("")
    var projectName by mutableStateOf(if (coordinator.isVerificationMode) "ledger-svc" else "")

    /** The name that came from a folder or a repository. The next one may replace it, but nothing that was typed. */
    private var filledInName by mutableStateOf(projectName)

    var isPickingFolder by mutableStateOf(false)
        private set

    val repos: List<GitHubRepoItem> by derivedStateOf {
        val known = workspace.value.availableRepos
        if (coordinator.isVerificationMode) known.ifEmpty { defaultFallbackRepos } else known
    }
    val shownRepos: List<GitHubRepoItem> by derivedStateOf {
        val query = repoSearchQuery.trim()
        if (query.isEmpty()) repos else repos.filter { it.fullName.contains(query, ignoreCase = true) }
    }

    val nameFromFolder: String by derivedStateOf {
        localFolderPath.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').trim()
    }
    private val finalName: String
        get() = projectName.trim().ifEmpty { if (runsOn == ProjectRuntimeTarget.MAC_BOOK_PRO) nameFromFolder else "" }

    val canCreate: Boolean
        get() = targets.hasAnyAvailableTarget && (coordinator.isVerificationMode || finalName.isNotEmpty())

    /** Something would be lost if the sheet closed. */
    val isDirty: Boolean
        get() = projectName.trim() != filledInName ||
            listOf(localFolderPath, repoSearchQuery, driveFolderUrl).any { it.isNotBlank() } ||
            selectedRepo != null

    fun runOn(target: ProjectRuntimeTarget) {
        wantedTarget = target
        if (target != ProjectRuntimeTarget.CLOUD && wantedComputerId == null) wantedComputerId = targets.defaultHost?.instanceId
    }

    /** Another computer has other folders. */
    fun chooseComputer(instanceId: String) {
        if (wantedComputerId != instanceId) {
            localFolderPath = ""
            if (filledInName.isNotEmpty() && projectName.trim() == filledInName) {
                projectName = ""
                filledInName = ""
            }
        }
        wantedComputerId = instanceId
        wantedTarget = ProjectRuntimeTarget.MAC_BOOK_PRO
    }

    /** A computer that went away is no longer the one that was meant. */
    fun followTargets() {
        if (targets.onlineHosts.none { it.instanceId == wantedComputerId }) wantedComputerId = targets.defaultHost?.instanceId
        runsOn?.let { wantedTarget = it }
    }

    fun chooseRepo(repo: GitHubRepoItem) {
        selectedRepo = repo
        fillInName(repo.fullName.substringAfter('/'))
    }

    fun browseFolders() {
        isPickingFolder = true
    }

    fun leaveFolders() {
        isPickingFolder = false
    }

    fun chooseFolder(path: String) {
        localFolderPath = path
        val name = RemoteFolderPathUtils.basename(path)
        if (name.isNotEmpty() && name != "/") fillInName(name)
        isPickingFolder = false
    }

    private fun fillInName(name: String) {
        val typed = projectName.trim()
        if (typed.isNotEmpty() && typed != filledInName) return
        projectName = name
        filledInName = name
    }

    /** Shown at once; the computer hears of it in [scope]. What it refuses is taken back by the store, which says why. */
    fun create(scope: CoroutineScope) {
        val draft = draftFor(runsOn ?: return)
        coordinator.workspaceStore.updateNewProjectDraft { draft }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val client = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            coordinator.workspaceStore.createProject(client = client, draft = draft)
        }
    }

    private fun draftFor(target: ProjectRuntimeTarget): NewProjectDraft {
        val isCloud = target == ProjectRuntimeTarget.CLOUD
        val driveLink = driveFolderUrl.trim()
        return NewProjectDraft(
            runsOn = target,
            source = if (isCloud) sourceKind else ProjectSourceKind.NONE,
            repoSearchQuery = repoSearchQuery,
            selectedRepo = selectedRepo.takeIf { isCloud && sourceKind == ProjectSourceKind.GITHUB_REPO },
            branchWorktree = "",
            projectName = finalName.ifBlank { "new-project" },
            driveResourceLinks = listOf(driveLink)
                .filter { isCloud && sourceKind == ProjectSourceKind.DRIVE_FOLDER && it.isNotEmpty() },
            envSetupScript = "",
            targetHostId = if (isCloud) null else computer?.instanceId,
            targetHostName = if (isCloud) "" else computer?.displayName.orEmpty(),
            localFolderPath = if (isCloud) "" else localFolderPath.trim(),
        )
    }

    private fun toSaved(): Map<String, Any?> = mapOf(
        "target" to wantedTarget.name,
        "computer" to wantedComputerId,
        "source" to sourceKind.name,
        "repoQuery" to repoSearchQuery,
        "repo" to selectedRepo?.let { Json.encodeToString(GitHubRepoItem.serializer(), it) },
        "drive" to driveFolderUrl,
        "folder" to localFolderPath,
        "name" to projectName,
        "filledInName" to filledInName,
        "isPickingFolder" to isPickingFolder,
    )

    private fun fillIn(saved: Map<String, Any?>) {
        fun text(key: String) = saved[key] as? String ?: ""
        wantedTarget = ProjectRuntimeTarget.valueOf(text("target"))
        wantedComputerId = saved["computer"] as? String
        sourceKind = ProjectSourceKind.valueOf(text("source"))
        repoSearchQuery = text("repoQuery")
        selectedRepo = (saved["repo"] as? String)?.let { Json.decodeFromString(GitHubRepoItem.serializer(), it) }
        driveFolderUrl = text("drive")
        localFolderPath = text("folder")
        projectName = text("name")
        filledInName = text("filledInName")
        isPickingFolder = saved["isPickingFolder"] == true
    }

    companion object {
        /** [create] makes an untouched form; what was typed goes back into it. */
        fun saver(create: () -> NewProjectForm): Saver<NewProjectForm, Any> = mapSaver(
            save = { form -> form.toSaved() },
            restore = { saved -> create().also { it.fillIn(saved) } },
        )
    }
}

@Composable
internal fun rememberNewProjectForm(coordinator: AntigravityCoreCoordinator): NewProjectForm {
    val connection = coordinator.connectionState.collectAsStateWithLifecycle()
    val workspace = coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val create = { NewProjectForm(coordinator, connection, workspace) }
    val form = rememberSaveable(coordinator, saver = NewProjectForm.saver(create), init = create)
    LaunchedEffect(form, form.targets) { form.followTargets() }
    return form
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
