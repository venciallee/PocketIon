package dev.antigravity.android.ui.projects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.UeWords

/**
 * The folders of one computer (`v2-and-folder-picker`): where you are, what is in it, and hidden ones on request. No counts
 * under a folder, because the computer doesn't tell them. Shown in the sheet that asked for a folder, never in a second one.
 */
@Composable
internal fun FolderPickerContent(picker: FolderPicker, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = modifier.fillMaxWidth().testTag("remote-folder-picker-dialog"),
        verticalArrangement = Arrangement.spacedBy(style.spacing.s14),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(style.spacing.s8)) {
            if (picker.isTypingPath) TypedPath(picker) else OpenPath(picker)
            picker.actionError?.let { error ->
                Text(
                    text = error,
                    style = style.typography.bodySmall,
                    color = style.colors.slotCoralText,
                    modifier = Modifier.padding(horizontal = style.spacing.s4).testTag("folder-picker-inline-error"),
                )
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val readError = picker.readError
            when {
                picker.isLoading -> FoldersLoading(Modifier.align(Alignment.Center))
                readError != null -> FoldersFailed(picker, readError, Modifier.align(Alignment.Center))
                else -> FolderList(picker)
            }
        }
        HiddenFoldersSwitch(picker)
    }
    if (picker.isNamingFolder) NewFolderDialog(picker)
    picker.missingPath?.let { MissingFolderDialog(picker, it) }
}

/** Which folder it is, over the button that takes it. */
@Composable
internal fun UseFolderButton(picker: FolderPicker, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(style.spacing.s10)) {
        Text(
            text = "${picker.computerName} · ${picker.shownPath}",
            style = style.typography.mono12,
            color = style.colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = style.spacing.s4),
        )
        PocketIonPrimaryButton(
            text = tr("Use this folder", "使用此文件夹"),
            onClick = picker::use,
            size = PocketIonButtonSize.MEDIUM_56,
            enabled = picker.canUse,
            modifier = Modifier.fillMaxWidth().testTag("btn-confirm-select-folder"),
        )
    }
}

/** The folders from the top down to the open one, and the two other ways to get somewhere. */
@Composable
private fun OpenPath(picker: FolderPicker) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Breadcrumbs(picker, Modifier.weight(1f))
        PocketIonTopBarIconButton(
            icon = LineGlyphs.Edit,
            contentDescription = tr("Enter path manually", "手动输入路径"),
            onClick = picker::typePath,
            tint = colors.inkSecondary,
            iconSize = style.iconSizes.toolbar,
            modifier = Modifier.testTag("btn-manual-path-toggle"),
        )
        PocketIonTopBarIconButton(
            icon = Icons.Rounded.CreateNewFolder,
            contentDescription = tr("New folder", "新建文件夹"),
            onClick = picker::nameFolder,
            enabled = picker.canCreateFolder,
            tint = if (picker.canCreateFolder) colors.inkReading else colors.inkMuted,
            iconSize = style.iconSizes.toolbar,
            modifier = Modifier.testTag("btn-new-folder"),
        )
    }
}

@Composable
private fun Breadcrumbs(picker: FolderPicker, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val scroll = rememberScrollState()
    val breadcrumbs = remember(picker.path) {
        if (picker.path.isEmpty()) emptyList() else RemoteFolderPathUtils.breadcrumbs(picker.path)
    }
    LaunchedEffect(picker.path) { scroll.animateScrollTo(scroll.maxValue) }
    Row(
        modifier = modifier.horizontalScroll(scroll),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s6),
    ) {
        breadcrumbs.forEachIndexed { idx, crumb ->
            if (idx > 0) {
                Icon(
                    imageVector = LineGlyphs.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(style.iconSizes.badge),
                )
            }
            val isLast = idx == breadcrumbs.lastIndex
            Surface(
                shape = RoundedCornerShape(radii.chip),
                color = if (isLast) colors.monochromeCtaBackground else colors.surfaceWell,
                modifier = Modifier
                    .defaultMinSize(minHeight = style.metrics.attachmentChipHeight)
                    .clip(RoundedCornerShape(radii.chip))
                    .clickable(enabled = !isLast) { picker.open(crumb.path) }
                    .testTag("breadcrumb-$idx"),
            ) {
                Box(
                    modifier = Modifier
                        .height(style.metrics.attachmentChipHeight)
                        .padding(horizontal = spacing.s10),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = crumb.label,
                        style = style.typography.mono12.copy(
                            fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (isLast) colors.monochromeCtaForeground else colors.inkReading,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun TypedPath(picker: FolderPicker) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
    ) {
        OutlinedTextField(
            value = picker.typedPath,
            onValueChange = { picker.typedPath = it },
            placeholder = {
                Text(
                    text = tr("/path/to/folder", "输入目录绝对路径"),
                    style = style.typography.mono14,
                    color = colors.inkMuted,
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(
                onGo = { picker.goToTyped() },
            ),
            shape = RoundedCornerShape(radii.md12),
            modifier = Modifier
                .weight(1f)
                .testTag("input-folder-picker-manual-path"),
            textStyle = style.typography.mono14.copy(color = colors.inkReading),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.slotIonBlue,
                unfocusedBorderColor = colors.cardBorder,
                focusedContainerColor = colors.surfaceSheetContainer,
                unfocusedContainerColor = colors.surfaceSheetContainer,
                cursorColor = colors.slotIonBlue,
            ),
        )
        PocketIonTextActionButton(
            text = tr("Go", "前往"),
            onClick = picker::goToTyped,
            enabled = picker.canGo,
            tint = colors.slotIonBlueText,
            modifier = Modifier.testTag("btn-folder-picker-go"),
        )
        if (!picker.cannotBrowse) {
            PocketIonTopBarIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = tr("Cancel manual path", "关闭手动输入"),
                onClick = picker::stopTypingPath,
                tint = colors.inkSecondary,
                iconSize = style.iconSizes.row,
            )
        }
    }
}

@Composable
private fun FoldersLoading(modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val loading = UeWords.loading(tr("folders", "文件夹"), LocalAppLanguage.current)
        PocketIonBrandRingSpinner(
            size = style.metrics.progressRingHeroSize,
            modifier = Modifier.semantics { contentDescription = loading },
        )
    }
}

@Composable
private fun FoldersFailed(picker: FolderPicker, message: String, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("folder-picker-error-state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.s12),
    ) {
        PocketIonStateCard(
            title = UeWords.couldnt(tr("load folder", "读取目录"), LocalAppLanguage.current),
            subtitle = message,
            icon = Icons.Rounded.ErrorOutline,
            iconSlot = if (picker.cannotBrowse) {
                PocketIonAccentSlot.NEUTRAL
            } else {
                PocketIonAccentSlot.CORAL
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.s10)) {
            if (!picker.cannotBrowse) {
                PocketIonPrimaryButton(
                    text = tr("Retry", "重试"),
                    onClick = picker::retry,
                    size = PocketIonButtonSize.SMALL_40,
                    modifier = Modifier.testTag("btn-retry-folder-picker"),
                )
            }
            if (!picker.isTypingPath) {
                PocketIonSecondaryButton(
                    text = tr("Enter path manually", "手动输入路径"),
                    onClick = picker::typePath,
                    size = PocketIonButtonSize.SMALL_40,
                )
            }
        }
    }
}

@Composable
private fun FolderList(picker: FolderPicker) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val folders = picker.folders
    val parentPath = remember(picker.path) {
        if (picker.path.isEmpty()) null else RemoteFolderPathUtils.parentPath(picker.path)
    }
    val totalRows = (if (parentPath != null) 1 else 0) + folders.size
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(spacing.androidSegmentedRowGap),
    ) {
        if (parentPath != null) {
            item(key = "parent-folder") {
                val position = PocketIonSegmentedPosition.forIndex(
                    index = 0,
                    count = totalRows.coerceAtLeast(1),
                )
                PocketIonListRow(
                    title = "..",
                    subtitle = tr("Parent folder", "上一级目录"),
                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                    segmentPosition = position,
                    containerColor = colors.surfacePopover,
                    onClick = { picker.open(parentPath) },
                    modifier = Modifier.testTag("row-parent-folder"),
                    leadingContent = {
                        PocketIonLeadingIconBox(
                            icon = Icons.Rounded.ArrowUpward,
                            slot = PocketIonAccentSlot.NEUTRAL,
                            iconTint = colors.inkSecondary,
                        )
                    },
                )
            }
        }

        if (folders.isEmpty()) {
            item(key = "empty-folder") {
                PocketIonStateCard(
                    title = tr("No subfolders in this directory", "此目录下没有子文件夹"),
                    subtitle = if (picker.hiddenCount > 0 && !picker.showsHidden) {
                        tr(
                            "${picker.hiddenCount} hidden folder(s) available.",
                            "包含 ${picker.hiddenCount} 个隐藏目录。",
                        )
                    } else {
                        null
                    },
                    icon = SolidGlyphs.Folder,
                    iconSlot = PocketIonAccentSlot.NEUTRAL,
                    actionText = if (picker.hiddenCount > 0 && !picker.showsHidden) {
                        tr("Show hidden folders", "显示隐藏目录")
                    } else {
                        null
                    },
                    onActionClick = if (picker.hiddenCount > 0 && !picker.showsHidden) {
                        { picker.showsHidden = true }
                    } else {
                        null
                    },
                    modifier = Modifier
                        .padding(top = spacing.s12)
                        .testTag("folder-picker-empty-state"),
                )
            }
        } else {
            val rowOffset = if (parentPath != null) 1 else 0
            itemsIndexed(
                items = folders,
                key = { _, item -> item.path },
            ) { index, entry ->
                val position = PocketIonSegmentedPosition.forIndex(
                    index = index + rowOffset,
                    count = totalRows,
                )
                PocketIonListRow(
                    title = entry.name,
                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                    segmentPosition = position,
                    containerColor = colors.surfacePopover,
                    showChevron = true,
                    onClick = { picker.open(entry.path) },
                    modifier = Modifier.testTag("folder-row-${entry.name}"),
                    leadingContent = {
                        PocketIonLeadingIconBox(
                            icon = SolidGlyphs.Folder,
                            slot = PocketIonAccentSlot.NEUTRAL,
                            iconTint = if (entry.isHidden) {
                                colors.inkMuted
                            } else {
                                colors.inkReading
                            },
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun HiddenFoldersSwitch(picker: FolderPicker) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    PocketIonListRow(
        title = tr("Show hidden folders", "显示隐藏文件夹"),
        rhythm = PocketIonRowRhythm.ANDROID_M3,
        segmentPosition = PocketIonSegmentedPosition.SINGLE,
        containerColor = colors.surfacePopover,
        onClick = { picker.showsHidden = !picker.showsHidden },
        trailingContent = {
            PocketIonSwitch(
                checked = picker.showsHidden,
                onCheckedChange = { picker.showsHidden = it },
                modifier = Modifier.testTag("btn-toggle-hidden-folders"),
            )
        },
    )
}

@Composable
private fun NewFolderDialog(picker: FolderPicker) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val radii = style.radii
    val parent = picker.path.ifEmpty { "/" }
    var name by remember { mutableStateOf("") }
    val create = { if (name.isNotBlank()) picker.createFolder(name.trim()) }
    PocketIonModalDialog(
        title = tr("New folder", "新建文件夹"),
        onDismiss = { picker.isNamingFolder = false },
        actions = {
            PocketIonTextActionButton(
                text = tr("Cancel", "取消"),
                onClick = { picker.isNamingFolder = false },
            )
            PocketIonPrimaryButton(
                text = tr("Create", "创建"),
                onClick = create,
                size = PocketIonButtonSize.SMALL_40,
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("btn-confirm-create-folder"),
            )
        },
        body = {
            Text(
                text = tr(
                    "Create a new folder inside $parent.",
                    "将在 $parent 下创建新文件夹。",
                ),
                style = style.typography.bodySmall,
                color = colors.inkSecondary,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(tr("Folder name", "文件夹名称")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { create() }),
                shape = RoundedCornerShape(radii.md12),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input-new-folder-name"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceSheetContainer,
                    unfocusedContainerColor = colors.surfaceSheetContainer,
                    focusedBorderColor = colors.slotIonBlue,
                    unfocusedBorderColor = colors.cardBorder,
                    focusedLabelColor = colors.slotIonBlue,
                    unfocusedLabelColor = colors.inkSecondary,
                    focusedTextColor = colors.inkReading,
                    unfocusedTextColor = colors.inkReading,
                    cursorColor = colors.slotIonBlue,
                ),
            )
        },
    )
}

@Composable
private fun MissingFolderDialog(picker: FolderPicker, path: String) {
    val folderName = RemoteFolderPathUtils.basename(path)
    PocketIonConfirmDialog(
        title = tr("Create folder?", "创建该目录？"),
        message = tr(
            "The folder \"$folderName\" does not exist at $path. Create it now?",
            "目录「$folderName」不存在（$path），是否立即创建？",
        ),
        confirmText = tr("Create & Select", "创建并选择"),
        onConfirm = picker::createMissing,
        onDismiss = { picker.missingPath = null },
    )
}
