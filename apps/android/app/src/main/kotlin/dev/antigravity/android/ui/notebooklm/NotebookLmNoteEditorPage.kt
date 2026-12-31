package dev.antigravity.android.ui.notebooklm

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonChoiceMenuItem
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.NotebookLmFormat
import dev.antigravity.shared.model.NotebookLmNoteBlock
import dev.antigravity.shared.model.NotebookLmNoteBlockKind
import dev.antigravity.shared.model.NotebookLmNoteEditorHistory
import dev.antigravity.shared.model.UeWords

internal enum class NotebookLmNoteViewMode {
    /** Before syncing (`Preview` / `Tap the text to edit` + `Goes with it` + `Preview every time`). */
    PREVIEW,

    /** Reading a saved synced note (`Study notes` / `Synced to ...` + `Share` + `Open in NotebookLM`). */
    READING,

    /** Edited after syncing (`Edited, not synced` + `cantReplace` explanation + `Sync as a new source`). */
    EDITED_AFTER_SYNC,
}

/**
 * Unified Notion-style Preview, Reading, and inline-editing sheet page (`v2-and-notebooklm-preview`,
 * `v2-ds-notebooklm`, `v2-ds-notebooklm-notes`):
 * - Tap any title, heading, paragraph, list item, checklist, code block, or figure caption to edit in place.
 * - While a block is focused, a docked 56dp Material formatting toolbar rises above the keyboard
 *   (`Turn into` menu, `B`, `Delete`, `Undo`, `Redo`, `Hide keyboard`).
 */
@Composable
internal fun NotebookLmNoteEditorPage(
    language: AppLanguage,
    mode: NotebookLmNoteViewMode,
    format: NotebookLmFormat,
    notebookTitle: String,
    history: NotebookLmNoteEditorHistory,
    goesWithItSummary: String,
    previewEveryTime: Boolean,
    onTogglePreviewEveryTime: (Boolean) -> Unit,
    isSignedOutOnPreview: Boolean,
    imageBytesByPath: Map<String, ByteArray>,
    onHistoryChange: (NotebookLmNoteEditorHistory) -> Unit,
    onSyncPrimary: () -> Unit,
    onConnectAgain: () -> Unit,
    onOpenInNotebookLm: () -> Unit,
    onSharePdf: () -> Unit,
    onBack: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val focusManager = LocalFocusManager.current
    var isEditingFocused by remember { mutableStateOf(false) }

    val headerTitle = when (mode) {
        NotebookLmNoteViewMode.PREVIEW -> UeWords.preview(language)
        NotebookLmNoteViewMode.READING,
        NotebookLmNoteViewMode.EDITED_AFTER_SYNC,
        -> format.label(language)
    }
    val headerSub = when (mode) {
        NotebookLmNoteViewMode.PREVIEW -> UeWords.tapToEdit(language)
        NotebookLmNoteViewMode.READING -> UeWords.syncedTo(notebookTitle, language)
        NotebookLmNoteViewMode.EDITED_AFTER_SYNC -> UeWords.editedNotSynced(language)
    }
    val headerAction = if (mode != NotebookLmNoteViewMode.PREVIEW) {
        SheetAction(
            text = if (language == AppLanguage.ZH_HANS) "分享" else "Share",
            icon = ReplyGlyphs.Share,
            onClick = onSharePdf,
        )
    } else {
        null
    }

    val focusedBlock = remember(history.current, history.focusedBlockId) {
        history.current.blocks.firstOrNull { it.id == history.focusedBlockId }
    }

    Box(modifier = Modifier.fillMaxWidth().imePadding()) {
        PocketIonSheetPage(
            header = SheetHeader.Title(
                title = headerTitle,
                subtitle = headerSub,
                onBack = onBack,
            ),
            action = headerAction,
            pinned = {
                if (isEditingFocused) {
                    NotebookLmEditorToolbar(
                        language = language,
                        focusedKind = focusedBlock?.kind ?: NotebookLmNoteBlockKind.TEXT,
                        canTurnInto = focusedBlock != null && focusedBlock.kind != NotebookLmNoteBlockKind.FIGURE,
                        canBold = focusedBlock != null && focusedBlock.kind != NotebookLmNoteBlockKind.FIGURE &&
                            focusedBlock.kind != NotebookLmNoteBlockKind.CODE_BLOCK,
                        canDelete = focusedBlock != null && history.current.blocks.size > 1,
                        canUndo = history.canUndo,
                        canRedo = history.canRedo,
                        onTurnInto = { newKind ->
                            focusedBlock?.let { onHistoryChange(history.turnBlockInto(it.id, newKind)) }
                        },
                        onToggleBold = { onHistoryChange(history.toggleBoldOnFocusedBlock()) },
                        onDeleteBlock = {
                            focusedBlock?.let { onHistoryChange(history.deleteBlock(it.id)) }
                        },
                        onUndo = { onHistoryChange(history.undo()) },
                        onRedo = { onHistoryChange(history.redo()) },
                        onHideKeyboard = {
                            focusManager.clearFocus()
                            isEditingFocused = false
                        },
                    )
                } else {
                    NoteEditorFooter(
                        language = language,
                        mode = mode,
                        isSignedOutOnPreview = isSignedOutOnPreview,
                        onSyncPrimary = onSyncPrimary,
                        onConnectAgain = onConnectAgain,
                        onOpenInNotebookLm = onOpenInNotebookLm,
                    )
                }
            },
            listKey = "note-editor-$mode",
            modifier = Modifier.testTag("page-notebooklm-note-editor"),
        ) {
            item(key = "note-title") {
                EditableNoteTitleField(
                    title = history.current.title,
                    placeholder = UeWords.sourceTitle(language),
                    onTitleChange = { onHistoryChange(history.updateTitle(it)) },
                    onFocusChanged = { focused ->
                        if (focused) {
                            isEditingFocused = true
                            onHistoryChange(history.copy(focusedBlockId = null))
                        }
                    },
                )
            }

            if (mode == NotebookLmNoteViewMode.PREVIEW) {
                section(key = "preview-meta-group") {
                    if (goesWithItSummary.isNotBlank()) {
                        item(key = "row-goes-with-it") {
                            PocketIonListRow(
                                title = UeWords.goesWithIt(language),
                                subtitle = goesWithItSummary,
                                modifier = Modifier.testTag("row-notebooklm-goes-with-it"),
                            )
                        }
                    }
                    item(key = "row-preview-every-time") {
                        PocketIonListRow(
                            title = UeWords.previewEveryTime(language),
                            onClick = { onTogglePreviewEveryTime(!previewEveryTime) },
                            trailingContent = {
                                PocketIonSwitch(
                                    checked = previewEveryTime,
                                    onCheckedChange = onTogglePreviewEveryTime,
                                    modifier = Modifier.testTag("switch-notebooklm-preview-every-time"),
                                )
                            },
                            modifier = Modifier.testTag("row-notebooklm-preview-every-time"),
                        )
                    }
                }
            }

            val blocks = history.current.blocks
            blocks.forEachIndexed { idx, block ->
                val numberIndex = if (block.kind == NotebookLmNoteBlockKind.NUMBERED_LIST) {
                    computeNumberedListIndex(blocks, idx)
                } else {
                    1
                }
                item(key = "block-${block.id}", belongsAbove = idx > 0) {
                    EditableNoteBlockRow(
                        block = block,
                        numberedIndex = numberIndex,
                        imageBytes = block.imagePath?.let { imageBytesByPath[it] },
                        onTextChange = { updated ->
                            onHistoryChange(history.updateBlockText(block.id, updated))
                        },
                        onToggleChecked = {
                            onHistoryChange(history.toggleChecklist(block.id))
                        },
                        onFocus = {
                            isEditingFocused = true
                            onHistoryChange(history.copy(focusedBlockId = block.id))
                        },
                    )
                }
            }

            item(key = "note-bottom-spacer") {
                Spacer(modifier = Modifier.height(style.spacing.s16))
            }
        }
    }
}

private fun computeNumberedListIndex(blocks: List<NotebookLmNoteBlock>, index: Int): Int {
    var count = 1
    var cursor = index - 1
    while (cursor >= 0 && blocks[cursor].kind == NotebookLmNoteBlockKind.NUMBERED_LIST) {
        count++
        cursor--
    }
    return count
}

@Composable
private fun EditableNoteTitleField(
    title: String,
    placeholder: String,
    onTitleChange: (String) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    BasicTextField(
        value = title,
        onValueChange = onTitleChange,
        textStyle = style.typography.headlineSmall.copy(
            color = style.colors.inkReading,
            fontWeight = FontWeight.Medium,
        ),
        cursorBrush = SolidColor(style.colors.slotIonBlue),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .testTag("field-notebooklm-note-title"),
        decorationBox = { inner ->
            if (title.isEmpty()) {
                Text(
                    text = placeholder,
                    style = style.typography.headlineSmall,
                    color = style.colors.inkMuted,
                )
            }
            inner()
        },
    )
}

@Composable
private fun EditableNoteBlockRow(
    block: NotebookLmNoteBlock,
    numberedIndex: Int,
    imageBytes: ByteArray?,
    onTextChange: (String) -> Unit,
    onToggleChecked: () -> Unit,
    onFocus: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    var isFocused by remember { mutableStateOf(false) }
    val visualTransform = if (isFocused) VisualTransformation.None else InlineBoldVisualTransformation
    val focusMod = Modifier
        .fillMaxWidth()
        .onFocusChanged {
            isFocused = it.isFocused
            if (it.isFocused) onFocus()
        }
        .testTag("block-notebooklm-${block.id}")

    when (block.kind) {
        NotebookLmNoteBlockKind.HEADING -> {
            BasicTextField(
                value = block.text,
                onValueChange = onTextChange,
                textStyle = style.typography.titleMedium.copy(
                    color = style.colors.inkReading,
                    fontWeight = FontWeight.SemiBold,
                ),
                cursorBrush = SolidColor(style.colors.slotIonBlue),
                modifier = focusMod.padding(top = style.spacing.s8),
            )
        }

        NotebookLmNoteBlockKind.TEXT -> {
            BasicTextField(
                value = block.text,
                onValueChange = onTextChange,
                visualTransformation = visualTransform,
                textStyle = style.typography.bodyLarge.copy(color = style.colors.inkReading),
                cursorBrush = SolidColor(style.colors.slotIonBlue),
                modifier = focusMod,
            )
        }

        NotebookLmNoteBlockKind.BULLETED_LIST -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "•",
                    style = style.typography.bodyLarge,
                    color = style.colors.inkSecondary,
                )
                BasicTextField(
                    value = block.text,
                    onValueChange = onTextChange,
                    visualTransformation = visualTransform,
                    textStyle = style.typography.bodyLarge.copy(color = style.colors.inkReading),
                    cursorBrush = SolidColor(style.colors.slotIonBlue),
                    modifier = focusMod.weight(1f),
                )
            }
        }

        NotebookLmNoteBlockKind.NUMBERED_LIST -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "$numberedIndex.",
                    style = style.typography.bodyLarge,
                    color = style.colors.inkSecondary,
                )
                BasicTextField(
                    value = block.text,
                    onValueChange = onTextChange,
                    visualTransformation = visualTransform,
                    textStyle = style.typography.bodyLarge.copy(color = style.colors.inkReading),
                    cursorBrush = SolidColor(style.colors.slotIonBlue),
                    modifier = focusMod.weight(1f),
                )
            }
        }

        NotebookLmNoteBlockKind.CHECKLIST -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (block.checked) style.colors.inkReading else style.colors.surfaceWell)
                        .clickable(onClick = onToggleChecked),
                    contentAlignment = Alignment.Center,
                ) {
                    if (block.checked) {
                        Icon(
                            imageVector = LineGlyphs.Check,
                            contentDescription = null,
                            tint = style.colors.canvasObsidian,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                BasicTextField(
                    value = block.text,
                    onValueChange = onTextChange,
                    visualTransformation = visualTransform,
                    textStyle = style.typography.bodyLarge.copy(
                        color = if (block.checked) style.colors.inkSecondary else style.colors.inkReading,
                    ),
                    cursorBrush = SolidColor(style.colors.slotIonBlue),
                    modifier = focusMod.weight(1f),
                )
            }
        }

        NotebookLmNoteBlockKind.CODE_BLOCK -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(style.radii.md12))
                    .background(style.colors.surfaceWell)
                    .padding(style.spacing.s12),
            ) {
                BasicTextField(
                    value = block.text,
                    onValueChange = onTextChange,
                    textStyle = style.typography.bodyMedium.copy(
                        color = style.colors.inkReading,
                        fontFamily = FontFamily.Monospace,
                    ),
                    cursorBrush = SolidColor(style.colors.slotIonBlue),
                    modifier = focusMod,
                )
            }
        }

        NotebookLmNoteBlockKind.FIGURE -> {
            FigureEditableBlock(
                block = block,
                imageBytes = imageBytes,
                onCaptionChange = onTextChange,
                onFocus = onFocus,
            )
        }
    }
}

@Composable
private fun FigureEditableBlock(
    block: NotebookLmNoteBlock,
    imageBytes: ByteArray?,
    onCaptionChange: (String) -> Unit,
    onFocus: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val bitmap = remember(imageBytes) {
        imageBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = style.spacing.s4),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = block.imageLabel ?: block.text,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .clip(RoundedCornerShape(style.radii.md12))
                    .clickable(onClick = onFocus),
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(style.radii.md12))
                    .background(style.colors.surfaceWell)
                    .clickable(onClick = onFocus)
                    .padding(style.spacing.s16),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = SolidGlyphs.Photo,
                    contentDescription = null,
                    tint = style.colors.inkSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = block.imageLabel ?: block.imagePath ?: "Figure",
                    style = style.typography.bodyMedium,
                    color = style.colors.inkSecondary,
                )
            }
        }
        BasicTextField(
            value = block.text,
            onValueChange = onCaptionChange,
            textStyle = style.typography.bodySmall.copy(color = style.colors.inkSecondary),
            cursorBrush = SolidColor(style.colors.slotIonBlue),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { if (it.isFocused) onFocus() }
                .testTag("caption-notebooklm-${block.id}"),
        )
    }
}

@Composable
private fun NoteEditorFooter(
    language: AppLanguage,
    mode: NotebookLmNoteViewMode,
    isSignedOutOnPreview: Boolean,
    onSyncPrimary: () -> Unit,
    onConnectAgain: () -> Unit,
    onOpenInNotebookLm: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            mode == NotebookLmNoteViewMode.PREVIEW && isSignedOutOnPreview -> {
                NotebookLmAlertCard(
                    icon = SolidGlyphs.Lock,
                    tint = style.colors.slotCoral,
                    title = UeWords.googleSignedOut(language),
                    message = UeWords.noteIsKept(language),
                )
                PocketIonPrimaryButton(
                    text = UeWords.connectAgain(language),
                    onClick = onConnectAgain,
                    size = PocketIonButtonSize.MEDIUM_56,
                    modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-connect-again"),
                )
            }

            mode == NotebookLmNoteViewMode.PREVIEW -> {
                PocketIonPrimaryButton(
                    text = UeWords.syncTo(UeWords.notebookApp(language), language),
                    onClick = onSyncPrimary,
                    size = PocketIonButtonSize.MEDIUM_56,
                    modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-preview-sync"),
                )
            }

            mode == NotebookLmNoteViewMode.READING -> {
                PocketIonPrimaryButton(
                    text = UeWords.openIn(UeWords.notebookApp(language), language),
                    onClick = onOpenInNotebookLm,
                    size = PocketIonButtonSize.MEDIUM_56,
                    modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-reading-open"),
                )
            }

            mode == NotebookLmNoteViewMode.EDITED_AFTER_SYNC -> {
                Text(
                    text = UeWords.cantReplace(language),
                    style = style.typography.bodySmall,
                    color = style.colors.inkSecondary,
                )
                PocketIonPrimaryButton(
                    text = UeWords.syncAsNew(language),
                    onClick = onSyncPrimary,
                    size = PocketIonButtonSize.MEDIUM_56,
                    modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-sync-as-new"),
                )
            }
        }
    }
}

/**
 * Material 56dp docked formatting toolbar above keyboard (`v2-ds-notebooklm`, `v2-and-notebooklm-preview`):
 * `[Turn into ⌄] [B] [Delete]   [Undo] [Redo] [Hide keyboard]`
 */
@Composable
private fun NotebookLmEditorToolbar(
    language: AppLanguage,
    focusedKind: NotebookLmNoteBlockKind,
    canTurnInto: Boolean,
    canBold: Boolean,
    canDelete: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onTurnInto: (NotebookLmNoteBlockKind) -> Unit,
    onToggleBold: () -> Unit,
    onDeleteBlock: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onHideKeyboard: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    var turnIntoExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(style.radii.lg16))
            .background(style.colors.surfaceWell)
            .padding(horizontal = 4.dp)
            .testTag("toolbar-notebooklm-editor"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Row(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(style.radii.md12))
                    .alpha(if (canTurnInto) 1f else 0.38f)
                    .clickable(enabled = canTurnInto) { turnIntoExpanded = true }
                    .semantics {
                        role = Role.Button
                        contentDescription = UeWords.turnInto(language)
                    }
                    .padding(horizontal = 12.dp)
                    .testTag("btn-editor-turn-into"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = focusedKind.label(language),
                    style = style.typography.labelLarge,
                    color = style.colors.inkReading,
                )
                Icon(
                    imageVector = LineGlyphs.ChevronUpDown,
                    contentDescription = null,
                    tint = style.colors.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
            PocketIonDropdownMenu(
                expanded = turnIntoExpanded,
                onDismissRequest = { turnIntoExpanded = false },
                width = 232.dp,
            ) {
                NotebookLmNoteBlockKind.editableTextKinds.forEach { kind ->
                    PocketIonChoiceMenuItem(
                        label = kind.label(language),
                        selected = kind == focusedKind,
                        onClick = {
                            onTurnInto(kind)
                            turnIntoExpanded = false
                        },
                    )
                }
            }
        }

        ToolbarActionBox(
            label = UeWords.bold(language),
            enabled = canBold,
            onClick = onToggleBold,
            tag = "btn-editor-bold",
        ) {
            Text(
                text = "B",
                style = style.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = style.colors.inkReading,
            )
        }

        ToolbarIconButton(
            icon = LineGlyphs.Trash,
            label = UeWords.delete(language),
            enabled = canDelete,
            onClick = onDeleteBlock,
            tag = "btn-editor-delete",
        )

        Spacer(modifier = Modifier.weight(1f))

        ToolbarIconButton(
            icon = LineGlyphs.Undo,
            label = UeWords.undo(language),
            enabled = canUndo,
            onClick = onUndo,
            tag = "btn-editor-undo",
        )
        ToolbarIconButton(
            icon = LineGlyphs.Redo,
            label = UeWords.redo(language),
            enabled = canRedo,
            onClick = onRedo,
            tag = "btn-editor-redo",
        )
        ToolbarIconButton(
            icon = LineGlyphs.KeyboardHide,
            label = UeWords.hideKeyboard(language),
            enabled = true,
            onClick = onHideKeyboard,
            tag = "btn-editor-hide-keyboard",
        )
    }
}

@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    val style = LocalPocketIonStyle.current
    ToolbarActionBox(label = label, enabled = enabled, onClick = onClick, tag = tag) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = style.colors.inkReading,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun ToolbarActionBox(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String,
    content: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(style.radii.md12))
            .alpha(if (enabled) 1f else 0.38f)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

private object InlineBoldVisualTransformation : VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): TransformedText {
        val raw = text.text
        if (!raw.contains("**")) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val origToTrans = IntArray(raw.length + 1)
        val transToOrigList = ArrayList<Int>(raw.length + 1)
        val annotated = buildAnnotatedString {
            var i = 0
            while (i < raw.length) {
                if (i + 1 < raw.length && raw[i] == '*' && raw[i + 1] == '*') {
                    val close = raw.indexOf("**", startIndex = i + 2)
                    if (close > i + 2) {
                        origToTrans[i] = length
                        origToTrans[i + 1] = length
                        val startSpan = length
                        for (j in (i + 2) until close) {
                            origToTrans[j] = length
                            transToOrigList.add(j)
                            append(raw[j])
                        }
                        addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), startSpan, length)
                        origToTrans[close] = length
                        origToTrans[close + 1] = length
                        i = close + 2
                        continue
                    }
                }
                origToTrans[i] = length
                transToOrigList.add(i)
                append(raw[i])
                i++
            }
            origToTrans[raw.length] = length
            transToOrigList.add(raw.length)
        }
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                origToTrans[offset.coerceIn(0, raw.length)]

            override fun transformedToOriginal(offset: Int): Int =
                transToOrigList[offset.coerceIn(0, transToOrigList.lastIndex)]
        }
        return TransformedText(annotated, mapping)
    }
}
