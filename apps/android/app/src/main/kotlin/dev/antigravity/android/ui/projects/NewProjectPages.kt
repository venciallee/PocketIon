package dev.antigravity.android.ui.projects

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.PocketIonSheetSteps
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.links.LinkOpener
import dev.antigravity.android.ui.links.rememberLinkOpener
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.UeWords

private const val GITHUB_INSTALLATIONS_URL = "https://github.com/settings/installations"

/** New project inside a sheet that is already open: the form, and one page further the folders of the computer. */
@Composable
internal fun NewProjectPages(
    coordinator: AntigravityCoreCoordinator,
    form: NewProjectForm,
    onBack: () -> Unit,
    onCreate: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val repos = newProjectRepos(coordinator)
    val links = rememberLinkOpener()
    PocketIonSheetSteps(step = if (form.isPickingFolder) 1 else 0) { step ->
        if (step == 1) {
            NewProjectFolderPage(coordinator, form)
        } else {
            PocketIonSheetPage(
                header = SheetHeader.Title(UeWords.newProject(language), onBack = onBack),
                lastRow = links.lastRow(language),
                pinned = { CreateProjectButton(form, onCreate) },
            ) {
                newProjectFields(form, repos, links, language)
            }
        }
    }
}

/** The folders of the computer that was picked in the form. */
@Composable
internal fun NewProjectFolderPage(coordinator: AntigravityCoreCoordinator, form: NewProjectForm) {
    RemoteFolderPickerPage(
        coordinator = coordinator,
        hostId = form.folderHost?.instanceId,
        hostName = form.folderHost?.displayName.orEmpty(),
        initialPath = form.folder,
        onSelectFolder = form::take,
        onBack = form::leaveFolders,
    )
}

@Composable
internal fun CreateProjectButton(form: NewProjectForm, onClick: () -> Unit) {
    PocketIonPrimaryButton(
        text = tr("Create project", "创建项目"),
        onClick = onClick,
        enabled = form.canSubmit,
        size = PocketIonButtonSize.MEDIUM_56,
        modifier = Modifier.fillMaxWidth().testTag("btn-create-project-submit"),
    )
}

/** What a new project needs, the same in a sheet of its own and in the Project sheet. */
internal fun SheetListScope.newProjectFields(
    form: NewProjectForm,
    repos: List<GitHubRepoItem>,
    links: LinkOpener,
    language: AppLanguage,
) {
    runsOn(form, language)
    when (form.place) {
        ProjectRuntimeTarget.MAC_BOOK_PRO -> {
            folderOnComputer(form, language, onBrowse = form::browseFolders)
            projectName(form, placeholder = form.nameFromFolder.takeIf { it.isNotEmpty() })
        }
        ProjectRuntimeTarget.CLOUD -> {
            projectName(form, placeholder = null)
            cloudSource(form, repos, language) { links.open(GITHUB_INSTALLATIONS_URL, name = "GitHub") }
        }
        null -> Unit
    }
}
