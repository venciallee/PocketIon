package dev.antigravity.android.ui.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.links.rememberLinkOpener
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.ProjectRuntimeTarget
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

private const val GITHUB_INSTALLATIONS_URL = "https://github.com/settings/installations"

/**
 * New project (`v2-and-create-project`).
 *
 * Only what is there can be picked: the computers that are online by their names, and Cloud when it answers. A computer
 * offers a folder, Cloud a repository or a Drive folder; neither shows what its calls can't do.
 */
@Composable
fun CreateProjectScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onCreated: () -> Unit = onDismiss,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val workspace by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val isDemo = coordinator.isVerificationMode
    val targets = remember(connection, isDemo) { connection.resolveNewProjectTargets(isVerificationMode = isDemo) }
    val form = remember(coordinator) {
        NewProjectForm(isDemo, startName = if (coordinator.isVerificationMode) "ledger-svc" else "", targets = targets)
    }
    LaunchedEffect(targets) { form.update(targets) }
    val repos = if (isDemo) workspace.availableRepos.ifEmpty { defaultFallbackRepos } else workspace.availableRepos
    val links = rememberLinkOpener()
    var picksFolder by remember { mutableStateOf(false) }

    fun submit() {
        val draft = form.draft() ?: return
        coordinator.workspaceStore.updateNewProjectDraft { draft }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val client = if (isDemo) null else coordinator.connectionStore.activeClient()
            coordinator.workspaceStore.createProject(client = client, draft = draft)
        }
        onCreated()
    }

    Box(modifier = modifier.fillMaxSize().background(LocalPocketIonStyle.current.colors.canvasObsidian)) {
        PocketIonModalSheet(
            kind = SheetKind.Form,
            header = SheetHeader.Title(language.t("New project", "新建项目")),
            onDismiss = onDismiss,
            modifier = Modifier.testTag("sheet-new-project"),
            isDirty = form.isDirty,
            lastRow = links.lastRow(language),
            page = if (picksFolder && form.place == ProjectRuntimeTarget.MAC_BOOK_PRO) {
                {
                    RemoteFolderPickerPage(
                        coordinator = coordinator,
                        hostId = form.host?.instanceId,
                        hostName = form.hostName(language),
                        initialPath = form.folder,
                        onSelectFolder = { folder ->
                            form.take(folder)
                            picksFolder = false
                        },
                        onBack = { picksFolder = false },
                    )
                }
            } else {
                null
            },
            pinned = {
                PocketIonPrimaryButton(
                    text = tr("Create Project", "创建项目"),
                    onClick = ::submit,
                    enabled = form.canSubmit,
                    modifier = Modifier.fillMaxWidth().testTag("btn-create-project-submit"),
                )
            },
        ) {
            runsOn(form, language)
            when (form.place) {
                ProjectRuntimeTarget.MAC_BOOK_PRO -> {
                    folderOnComputer(form, language, onBrowse = { picksFolder = true })
                    projectName(form, placeholder = form.nameFromFolder.takeIf { it.isNotEmpty() })
                }
                ProjectRuntimeTarget.CLOUD -> {
                    projectName(form, placeholder = null)
                    cloudSource(form, repos, language) { links.open(GITHUB_INSTALLATIONS_URL, name = "GitHub") }
                }
                null -> Unit
            }
        }
    }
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
