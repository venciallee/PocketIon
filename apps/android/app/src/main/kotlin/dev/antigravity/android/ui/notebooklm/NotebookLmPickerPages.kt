package dev.antigravity.android.ui.notebooklm

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonChoiceMenuItem
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonInkButton
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonOutlinedField
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetSkeleton
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.NotebookLmArtifactDisposition
import dev.antigravity.shared.model.NotebookLmArtifactItem
import dev.antigravity.shared.model.NotebookLmMarkdownImageMode
import dev.antigravity.shared.model.NotebookLmNotebook
import dev.antigravity.shared.model.UeWords

/**
 * Notebook Picker subpage (`v2-and-notebooklm-picker`, `v2-ds-notebooklm`):
 * Search field with Back arrow, 5-row skeleton loading, empty state, `Used here` + `All notebooks`,
 * and pinned `+ New notebook` tonal button.
 */
@Composable
internal fun NotebookLmNotebookPickerPage(
    language: AppLanguage,
    notebooks: List<NotebookLmNotebook>,
    selectedNotebookName: String?,
    isLoading: Boolean,
    errorMessage: String?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSelectNotebook: (NotebookLmNotebook) -> Unit,
    onOpenNewNotebook: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    relativeTimeFormatter: (Long) -> String,
    shortDateFormatter: (String) -> String,
) {
    val trimmed = searchQuery.trim()
    val filtered = remember(notebooks, trimmed) {
        if (trimmed.isEmpty()) {
            notebooks
        } else {
            notebooks.filter { it.displayName.contains(trimmed, ignoreCase = true) }
        }
    }
    val usedHere = remember(filtered) {
        filtered.filter { it.lastSyncedEpochMs != null }.sortedByDescending { it.lastSyncedEpochMs }
    }
    val allOther = remember(filtered) {
        filtered.filter { it.lastSyncedEpochMs == null }
    }

    val notebooksWord = if (language == AppLanguage.ZH_HANS) "笔记本" else "notebooks"
    val contentState: SheetContentState = when {
        isLoading && notebooks.isEmpty() -> SheetContentState.Loading
        errorMessage != null && notebooks.isEmpty() -> SheetContentState.Failed(
            title = UeWords.couldnt(notebooksWord, language),
            message = errorMessage,
            onRetry = onRetry,
        )
        notebooks.isEmpty() -> SheetContentState.Empty(
            title = UeWords.noneYet(notebooksWord, language),
            message = UeWords.firstNotebook(language),
        )
        filtered.isEmpty() -> SheetContentState.Empty(
            title = UeWords.noMatches(trimmed, language),
            message = null,
        )
        else -> SheetContentState.Content
    }

    PocketIonSheetPage(
        header = SheetHeader.Search(
            query = searchQuery,
            onQueryChange = onSearchQueryChange,
            placeholder = UeWords.searchNotebooks(language),
            onBack = onBack,
        ),
        state = contentState,
        skeleton = SheetSkeleton(
            showsIcon = false,
            showsSecondLine = true,
            what = notebooksWord,
        ),
        pinned = {
            PocketIonInkButton(
                text = UeWords.newNotebook(language),
                onClick = onOpenNewNotebook,
                leadingIcon = LineGlyphs.Plus,
                size = PocketIonButtonSize.MEDIUM_56,
                modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-new-notebook"),
            )
        },
        listKey = "notebook-picker",
        modifier = Modifier.testTag("page-notebooklm-picker"),
    ) {
        if (usedHere.isNotEmpty()) {
            section(title = UeWords.usedHere(language), key = "used-here") {
                items(usedHere, key = { it.name }) { nb ->
                    val countPart = nb.sourceCount?.let { UeWords.sources(it, language) }
                    val agoPart = nb.lastSyncedEpochMs?.let { UeWords.syncedAgo(relativeTimeFormatter(it), language) }
                    val sub = listOfNotNull(countPart, agoPart).joinToString(" · ").ifBlank { null }
                    val isSelected = nb.name == selectedNotebookName
                    PocketIonListRow(
                        title = nb.displayName,
                        subtitle = sub,
                        selected = isSelected,
                        showCheckmark = isSelected,
                        onClick = { onSelectNotebook(nb) },
                        modifier = Modifier.testTag("row-notebook-${nb.name}"),
                    )
                }
            }
        }
        if (allOther.isNotEmpty()) {
            section(title = UeWords.allNotebooks(language), key = "all-notebooks") {
                items(allOther, key = { it.name }) { nb ->
                    val created = nb.createTimeIso?.let { shortDateFormatter(it) }?.takeIf { it.isNotBlank() }
                    val sub = created?.let { UeWords.createdOn(it, language) }
                    val isSelected = nb.name == selectedNotebookName
                    PocketIonListRow(
                        title = nb.displayName,
                        subtitle = sub,
                        selected = isSelected,
                        showCheckmark = isSelected,
                        onClick = { onSelectNotebook(nb) },
                        modifier = Modifier.testTag("row-notebook-${nb.name}"),
                    )
                }
            }
        }
    }
}

/**
 * New Notebook naming step (`v2-ds-notebooklm`):
 * Text field pre-filled with the conversation title, Back arrow, Done monochrome CTA.
 */
@Composable
internal fun NotebookLmNewNotebookPage(
    language: AppLanguage,
    titleInput: String,
    isCreating: Boolean,
    errorText: String?,
    onTitleChange: (String) -> Unit,
    onCreate: () -> Unit,
    onBack: () -> Unit,
) {
    val canCreate = titleInput.trim().isNotEmpty() && !isCreating
    PocketIonSheetPage(
        header = SheetHeader.Title(
            title = UeWords.newNotebook(language),
            onBack = onBack,
        ),
        pinned = {
            PocketIonPrimaryButton(
                text = UeWords.done(language),
                onClick = onCreate,
                enabled = canCreate,
                isLoading = isCreating,
                size = PocketIonButtonSize.MEDIUM_56,
                modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-create-notebook"),
            )
        },
        listKey = "new-notebook",
        modifier = Modifier.testTag("page-notebooklm-new-notebook"),
    ) {
        item(key = "new-notebook-field") {
            PocketIonOutlinedField(
                value = titleInput,
                onValueChange = onTitleChange,
                label = UeWords.notebook(language),
                placeholder = UeWords.newNotebook(language),
                singleLine = true,
                onDone = { if (canCreate) onCreate() },
                modifier = Modifier.testTag("field-notebooklm-new-name"),
            )
        }
        if (!errorText.isNullOrBlank()) {
            item(key = "new-notebook-error", belongsAbove = true) {
                val style = LocalPocketIonStyle.current
                Text(
                    text = errorText,
                    style = style.typography.bodySmall,
                    color = style.colors.slotCoral,
                )
            }
        }
    }
}

/**
 * Artifacts Picker subpage (`v2-ds-notebooklm`):
 * Top dropdown for `Markdown, images` (`Merged into note` / `Separate source`),
 * selectable rows (selected first), then disabled `Can't sync yet` group with explicit API reasons.
 */
@Composable
internal fun NotebookLmArtifactsPickerPage(
    language: AppLanguage,
    artifacts: List<NotebookLmArtifactItem>,
    selectedPaths: Set<String>,
    markdownImageMode: NotebookLmMarkdownImageMode,
    onSelectMarkdownImageMode: (NotebookLmMarkdownImageMode) -> Unit,
    onToggleArtifact: (String) -> Unit,
    onBack: () -> Unit,
) {
    val selectable = remember(artifacts, selectedPaths) {
        val supported = artifacts.filter { it.isSelectable }
        supported.filter { it.artifactPath in selectedPaths } +
            supported.filter { it.artifactPath !in selectedPaths }
    }
    val unsupported = remember(artifacts) { artifacts.filterNot { it.isSelectable } }
    val selectedCount = selectable.count { it.artifactPath in selectedPaths }
    val hasMarkdownOrImages = remember(selectable) {
        selectable.any { it.disposition.followsMarkdownImageMode }
    }

    PocketIonSheetPage(
        header = SheetHeader.Title(
            title = if (language == AppLanguage.ZH_HANS) "产物" else "Artifacts",
            subtitle = UeWords.selected(selectedCount, language),
            onBack = onBack,
        ),
        listKey = "artifacts-picker",
        modifier = Modifier.testTag("page-notebooklm-artifacts"),
    ) {
        if (hasMarkdownOrImages) {
            section(key = "markdown-image-mode") {
                item(key = "row-md-image-mode") {
                    MarkdownImageModeRow(
                        language = language,
                        mode = markdownImageMode,
                        onSelectMode = onSelectMarkdownImageMode,
                    )
                }
            }
        }
        if (selectable.isNotEmpty()) {
            section(key = "artifacts-selectable") {
                items(selectable, key = { it.artifactPath }) { art ->
                    val checked = art.artifactPath in selectedPaths
                    ArtifactPickRow(
                        item = art,
                        subtitle = art.subtitle(language, markdownImageMode),
                        checked = checked,
                        onClick = { onToggleArtifact(art.artifactPath) },
                    )
                }
            }
        }
        if (unsupported.isNotEmpty()) {
            section(title = UeWords.cantSyncYet(language), key = "artifacts-unsupported") {
                items(unsupported, key = { it.artifactPath }) { art ->
                    ArtifactPickRow(
                        item = art,
                        subtitle = art.subtitle(language, markdownImageMode),
                        checked = null,
                        onClick = null,
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownImageModeRow(
    language: AppLanguage,
    mode: NotebookLmMarkdownImageMode,
    onSelectMode: (NotebookLmMarkdownImageMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val style = LocalPocketIonStyle.current
    Box(modifier = Modifier.fillMaxWidth()) {
        PocketIonListRow(
            title = UeWords.markdownAndImages(language),
            onClick = { expanded = true },
            trailingContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = mode.label(language),
                        style = style.typography.bodyMedium,
                        color = style.colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = LineGlyphs.ChevronUpDown,
                        contentDescription = null,
                        tint = style.colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
            modifier = Modifier.testTag("row-notebooklm-md-image-mode"),
        )
        PocketIonDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            width = 220.dp,
        ) {
            PocketIonChoiceMenuItem(
                label = NotebookLmMarkdownImageMode.MERGED_INTO_NOTE.label(language),
                selected = mode == NotebookLmMarkdownImageMode.MERGED_INTO_NOTE,
                onClick = {
                    onSelectMode(NotebookLmMarkdownImageMode.MERGED_INTO_NOTE)
                    expanded = false
                },
            )
            PocketIonChoiceMenuItem(
                label = NotebookLmMarkdownImageMode.SEPARATE_SOURCE.label(language),
                selected = mode == NotebookLmMarkdownImageMode.SEPARATE_SOURCE,
                onClick = {
                    onSelectMode(NotebookLmMarkdownImageMode.SEPARATE_SOURCE)
                    expanded = false
                },
            )
        }
    }
}

@Composable
private fun ArtifactPickRow(
    item: NotebookLmArtifactItem,
    subtitle: String,
    checked: Boolean?,
    onClick: (() -> Unit)?,
) {
    val style = LocalPocketIonStyle.current
    val enabled = checked != null
    PocketIonListRow(
        title = item.displayName,
        subtitle = subtitle,
        enabled = enabled,
        onClick = onClick,
        leadingContent = {
            ArtifactLeadingGlyph(
                item = item,
                modifier = if (enabled) Modifier else Modifier.alpha(0.4f),
            )
        },
        trailingContent = if (checked != null) {
            {
                ArtifactCheckboxMark(checked = checked)
            }
        } else {
            null
        },
        modifier = Modifier
            .testTag("row-notebooklm-artifact-${item.displayName}")
            .then(
                if (checked != null) {
                    Modifier.semantics {
                        role = Role.Checkbox
                        toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                    }
                } else {
                    Modifier
                },
            ),
    )
}

@Composable
private fun ArtifactLeadingGlyph(
    item: NotebookLmArtifactItem,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    when (item.disposition) {
        NotebookLmArtifactDisposition.IMAGE -> Icon(
            imageVector = SolidGlyphs.Photo,
            contentDescription = null,
            tint = style.colors.inkSecondary,
            modifier = modifier.size(style.iconSizes.row),
        )
        NotebookLmArtifactDisposition.AUDIO -> Icon(
            imageVector = SolidGlyphs.Wave,
            contentDescription = null,
            tint = style.colors.inkSecondary,
            modifier = modifier.size(style.iconSizes.row),
        )
        NotebookLmArtifactDisposition.WEB_LINK,
        NotebookLmArtifactDisposition.UNSUPPORTED_LINK,
        -> Icon(
            imageVector = SolidGlyphs.Globe,
            contentDescription = null,
            tint = style.colors.inkSecondary,
            modifier = modifier.size(style.iconSizes.row),
        )
        NotebookLmArtifactDisposition.UNSUPPORTED_VIDEO -> Icon(
            imageVector = ReplyGlyphs.Play,
            contentDescription = null,
            tint = style.colors.inkSecondary,
            modifier = modifier.size(style.iconSizes.row),
        )
        NotebookLmArtifactDisposition.UNSUPPORTED_FORMAT,
        NotebookLmArtifactDisposition.UNSUPPORTED_OVER_LIMIT,
        NotebookLmArtifactDisposition.UNSUPPORTED_KIND,
        -> Icon(
            imageVector = SolidGlyphs.File,
            contentDescription = null,
            tint = style.colors.inkSecondary,
            modifier = modifier.size(style.iconSizes.row),
        )
        else -> AntigravityFileIcon(
            path = item.displayName,
            modifier = modifier.size(22.dp),
        )
    }
}

@Composable
private fun ArtifactCheckboxMark(checked: Boolean) {
    val style = LocalPocketIonStyle.current
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(shape)
            .then(
                if (checked) {
                    Modifier.background(style.colors.inkReading)
                } else {
                    Modifier.border(2.dp, style.colors.inkMuted, shape)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                imageVector = LineGlyphs.Check,
                contentDescription = null,
                tint = style.colors.canvasObsidian,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
