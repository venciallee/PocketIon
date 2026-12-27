package dev.antigravity.android.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonInkButton
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.android.ui.projects.NewProjectPages
import dev.antigravity.android.ui.projects.create
import dev.antigravity.android.ui.projects.rememberNewProjectForm
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ProjectSheet
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.UeWords

/** Where the Project sheet stands before something is tapped. */
internal sealed interface ProjectChoice {
    /** Not known yet: nothing has a check. */
    data object Unknown : ProjectChoice
    data object NoProject : ProjectChoice
    data class Project(val id: String) : ProjectChoice
}

/** Why there are no projects at all, and what can be done about it. */
internal data class NoRepositories(val computer: String, val isSyncing: Boolean, val onSync: () -> Unit)

/**
 * Picks the project for the next conversation (`v2-and-sheet-project`), or makes a new one without leaving the sheet. The list
 * is on the phone, so it is there at once and also without a computer.
 *
 * @param noRepositories null where an empty list needs no explanation.
 */
@Composable
internal fun HomeProjectPickerSheet(
    coordinator: AntigravityCoreCoordinator,
    projects: List<ProjectWorkspace>,
    choice: ProjectChoice,
    noRepositories: NoRepositories?,
    onSelectNoProject: () -> Unit,
    onSelectProject: (id: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lang = LocalAppLanguage.current
    // Rows are fixed while the sheet is open: a project that syncs in would move the row under a pressed finger, also at the
    // end of the list, because the sheet grows upwards. An empty sheet still fills in.
    val fixedProjects = remember(projects.isEmpty()) { projects }
    var query by rememberSaveable { mutableStateOf("") }
    val sheet = remember(fixedProjects, query) { ProjectSheet.of(fixedProjects, query) }
    val form = rememberNewProjectForm(coordinator)
    var isCreating by rememberSaveable { mutableStateOf(false) }

    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Search(
            query = query,
            onQueryChange = { query = it },
            placeholder = if (sheet.total == 0) UeWords.searchProjectNames(lang) else UeWords.searchProjects(sheet.total, lang),
        ),
        onDismiss = onDismiss,
        modifier = modifier.testTag("home-project-sheet"),
        state = if (sheet.hasMatches || sheet.showsNoProject) {
            SheetContentState.Content
        } else {
            SheetContentState.Empty(
                title = UeWords.noMatches(query.trim(), lang),
                action = SheetAction(UeWords.clearSearch(lang)) { query = "" },
            )
        },
        isDirty = isCreating && form.isDirty,
        tags = SheetTags(
            searchField = "project-search-input",
            searchClear = "project-search-clear",
            emptyAction = "btn-clear-search",
        ),
        page = if (isCreating) {
            {
                NewProjectPages(
                    coordinator = coordinator,
                    form = form,
                    onBack = { isCreating = false },
                    onCreate = { if (form.create(coordinator)) onDismiss() },
                )
            }
        } else {
            null
        },
        pinned = {
            PocketIonInkButton(
                text = UeWords.newProject(lang),
                onClick = { isCreating = true },
                size = PocketIonButtonSize.MEDIUM_56,
                leadingIcon = LineGlyphs.Plus,
                modifier = Modifier.fillMaxWidth().testTag("btn-new-project"),
            )
        },
    ) {
        if (sheet.showsNoProject) {
            section(key = "no-project") {
                item {
                    ProjectPickRow(
                        title = UeWords.noProject(lang),
                        isChosen = choice is ProjectChoice.NoProject,
                        onPick = onSelectNoProject,
                        modifier = Modifier.testTag("home-project-option-no-project"),
                    )
                }
            }
        }
        val chosenId = (choice as? ProjectChoice.Project)?.id
        projects(UeWords.local(lang), "local", sheet.local, chosenId, onSelectProject)
        projects(UeWords.cloud(lang), "cloud", sheet.cloud, chosenId, onSelectProject)
        if (sheet.total == 0 && noRepositories != null) {
            section(key = "no-repositories") { item { NoRepositoriesRow(noRepositories) } }
        }
    }
}

private fun SheetListScope.projects(
    title: String,
    key: String,
    rows: List<ProjectSheet.Row>,
    chosenId: String?,
    onSelect: (id: String) -> Unit,
) = section(title = title, key = key, tag = "home-project-section-$key") {
    items(rows, key = { it.project.id }) { row ->
        ProjectPickRow(
            title = row.project.name,
            subtitle = row.path,
            isChosen = row.project.id == chosenId,
            onPick = { onSelect(row.project.id) },
            modifier = Modifier.testTag("home-project-option-${row.project.id}"),
        )
    }
}

@Composable
private fun ProjectPickRow(
    title: String,
    isChosen: Boolean,
    onPick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val haptics = rememberAntigravityHaptics()
    PickRow(
        title = title,
        subtitle = subtitle,
        isChosen = isChosen,
        onClick = {
            if (!isChosen) haptics.changed()
            onPick()
        },
        modifier = modifier,
    )
}

/** One quiet row instead of an empty list. */
@Composable
private fun NoRepositoriesRow(noRepositories: NoRepositories) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = style.spacing.androidRowSingleLineHeight)
            .padding(horizontal = style.spacing.s16)
            .testTag("home-project-no-repositories"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s12),
    ) {
        Text(
            text = if (noRepositories.isSyncing) {
                tr("Syncing repositories…", "正在同步仓库…")
            } else {
                tr("No repositories on ${noRepositories.computer}", "${noRepositories.computer} 上暂无仓库")
            },
            style = style.typography.rowSubtitle.wholeLines(),
            color = style.colors.inkSecondary,
            modifier = Modifier.weight(1f).padding(vertical = style.spacing.s8),
        )
        if (!noRepositories.isSyncing) {
            PocketIonInkButton(
                text = tr("Sync repositories", "同步仓库"),
                onClick = noRepositories.onSync,
                size = PocketIonButtonSize.SMALL_40,
                modifier = Modifier.testTag("btn-sync-repositories"),
            )
        }
    }
}
