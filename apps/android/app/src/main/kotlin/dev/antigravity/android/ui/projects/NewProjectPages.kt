package dev.antigravity.android.ui.projects

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.PocketIonSheetSteps
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.UeWords

/** New project inside a sheet that is already open: the form, and one page further the folders of the computer. */
@Composable
internal fun NewProjectPages(
    coordinator: AntigravityCoreCoordinator,
    form: NewProjectForm,
    onBack: () -> Unit,
    onCreate: () -> Unit,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    PocketIonSheetSteps(step = if (form.isPickingFolder) 1 else 0) { step ->
        if (step == 1) {
            val folders = rememberFolderPicker(coordinator, form)
            PocketIonSheetPage(
                title = tr("Choose folder", "选择目录"),
                onBack = form::leaveFolders,
                pinned = { UseFolderButton(folders) },
            ) {
                FolderPickerContent(folders, Modifier.weight(1f).padding(horizontal = spacing.s16))
            }
        } else {
            PocketIonSheetPage(
                title = UeWords.newProject(LocalAppLanguage.current),
                onBack = onBack,
                pinned = { CreateProjectButton(form, onCreate) },
            ) {
                NewProjectFields(form, Modifier.weight(1f).padding(horizontal = spacing.s16))
            }
        }
    }
}
