package dev.antigravity.android.ui.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.links.rememberLinkOpener
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CoroutineScope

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
    /** Outlives the sheet, or what the computer is asked to create is given up when the sheet closes. */
    createScope: CoroutineScope = rememberCoroutineScope(),
) {
    val language = LocalAppLanguage.current
    val form = rememberNewProjectForm(coordinator)
    val repos = newProjectRepos(coordinator)
    val links = rememberLinkOpener()

    Box(modifier = modifier.fillMaxSize().background(LocalPocketIonStyle.current.colors.canvasObsidian)) {
        PocketIonModalSheet(
            kind = SheetKind.Form,
            header = SheetHeader.Title(UeWords.newProject(language)),
            onDismiss = onDismiss,
            modifier = Modifier.testTag("sheet-new-project"),
            isDirty = form.isDirty,
            lastRow = links.lastRow(language),
            page = if (form.isPickingFolder) ({ NewProjectFolderPage(coordinator, form) }) else null,
            pinned = {
                CreateProjectButton(form, onClick = { if (form.create(coordinator, createScope)) onCreated() })
            },
        ) {
            newProjectFields(form, repos, links, language)
        }
    }
}
