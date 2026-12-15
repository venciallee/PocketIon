package dev.antigravity.android.ui.projects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.RemoteDirectoryEntry
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Board 032 (`v2-and-folder-picker.png`): Android 16 Material 3 Expressive Remote Folder Picker
 * modal bottom sheet (`GetLocalUserInfo` -> `ReadDir` -> `StatUri` -> `CreateDirectory`), with
 * mono breadcrumb chips, segmented `56dp` folder rows (never fabricating unavailable child counts),
 * `"Show hidden folders"` emerald switch card, and monochrome `"Use this folder"` CTA.
 */
@Composable
fun RemoteFolderPickerDialog(
    coordinator: AntigravityCoreCoordinator,
    targetHostId: String?,
    targetHostName: String,
    initialPath: String = "",
    onSelectFolder: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val scope = rememberCoroutineScope()

    var currentPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<RemoteDirectoryEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isReadDirUnsupported by remember { mutableStateOf(false) }
    var showHiddenFolders by remember { mutableStateOf(false) }

    var isEditingPathManually by remember { mutableStateOf(false) }
    var manualPathInput by remember { mutableStateOf("") }
    var isResolvingManualPath by remember { mutableStateOf(false) }

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderNameInput by remember { mutableStateOf("") }
    var inlineError by remember { mutableStateOf<String?>(null) }
    var isCreatingFolder by remember { mutableStateOf(false) }
    var pendingMissingPathToCreate by remember { mutableStateOf<String?>(null) }

    val unsupportedBrowseCopy = tr(
        "Folder browsing is not supported on this host version. Enter a folder path manually above.",
        "当前桌面主机版本暂不支持目录浏览，请在上方手动输入目录路径。",
    )
    val fileExistsPrefix = tr("A file already exists at ", "该路径已存在同名文件：")

    suspend fun loadDirectory(path: String) {
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        currentPath = normalized
        manualPathInput = normalized
        isLoading = true
        errorMessage = null
        inlineError = null
        try {
            val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            val loaded = coordinator.workspaceStore.readRemoteDirectory(
                client = rpcClient,
                path = normalized,
                targetHostId = targetHostId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            entries = loaded
            isReadDirUnsupported = false
            isLoading = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            entries = emptyList()
            isLoading = false
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                isReadDirUnsupported = true
                isEditingPathManually = true
                errorMessage = unsupportedBrowseCopy
            } else {
                errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            }
        }
    }

    suspend fun navigateOrValidateManualPath(selectOnValid: Boolean) {
        val trimmed = manualPathInput.trim()
        if (trimmed.isEmpty()) return
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(trimmed)
        if (isReadDirUnsupported) {
            onSelectFolder(normalized)
            return
        }
        isResolvingManualPath = true
        inlineError = null
        try {
            val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            val stat = coordinator.workspaceStore.resolveRemotePathStat(
                client = rpcClient,
                path = normalized,
                targetHostId = targetHostId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            if (stat.exists) {
                if (stat.isDirectory) {
                    if (selectOnValid) {
                        onSelectFolder(stat.path)
                    } else {
                        isEditingPathManually = false
                        loadDirectory(stat.path)
                    }
                } else {
                    inlineError = "$fileExistsPrefix${stat.path}"
                }
            } else {
                pendingMissingPathToCreate = normalized
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (selectOnValid) {
                inlineError = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            } else {
                isEditingPathManually = false
                loadDirectory(normalized)
            }
        } finally {
            isResolvingManualPath = false
        }
    }

    suspend fun createSubfolder(rawName: String) {
        val validationError = RemoteFolderPathUtils.validateFolderName(rawName)
        if (validationError != null) {
            inlineError = validationError
            return
        }
        val targetPath = RemoteFolderPathUtils.joinChildPath(
            parentRawPath = currentPath.ifEmpty { "/" },
            childName = rawName,
        )
        isCreatingFolder = true
        inlineError = null
        try {
            val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            val created = coordinator.workspaceStore.createRemoteDirectory(
                client = rpcClient,
                path = targetPath,
                targetHostId = targetHostId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            loadDirectory(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            inlineError = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
        } finally {
            isCreatingFolder = false
        }
    }

    suspend fun createAndSelectPath(targetPath: String) {
        isCreatingFolder = true
        inlineError = null
        try {
            val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            val created = coordinator.workspaceStore.createRemoteDirectory(
                client = rpcClient,
                path = targetPath,
                targetHostId = targetHostId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            onSelectFolder(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            inlineError = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
        } finally {
            isCreatingFolder = false
        }
    }

    LaunchedEffect(targetHostId, initialPath) {
        val trimmedInitial = initialPath.trim()
        val startPath = if (trimmedInitial.isNotEmpty()) {
            RemoteFolderPathUtils.normalizeDisplayPath(trimmedInitial)
        } else {
            try {
                val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                coordinator.workspaceStore.fetchRemoteHomeDirectory(
                    client = rpcClient,
                    targetHostId = targetHostId,
                    isVerificationMode = coordinator.isVerificationMode,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                "/"
            }
        }
        loadDirectory(startPath)
    }

    val visibleEntries = remember(entries, showHiddenFolders) {
        if (showHiddenFolders) entries else entries.filterNot { it.isHidden }
    }
    val hiddenCount = remember(entries) { entries.count { it.isHidden } }
    val parentPath = remember(currentPath) {
        if (currentPath.isEmpty()) null else RemoteFolderPathUtils.parentPath(currentPath)
    }
    val breadcrumbs = remember(currentPath) {
        if (currentPath.isEmpty()) emptyList() else RemoteFolderPathUtils.breadcrumbs(currentPath)
    }
    val breadcrumbScrollState = rememberScrollState()

    LaunchedEffect(currentPath) {
        breadcrumbScrollState.animateScrollTo(breadcrumbScrollState.maxValue)
    }

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = colors.monochromeCtaForeground,
        checkedTrackColor = colors.switchActiveTrack,
        checkedBorderColor = colors.switchActiveTrack,
        uncheckedThumbColor = colors.inkSecondary,
        uncheckedTrackColor = colors.surfaceWell,
        uncheckedBorderColor = colors.cardBorder,
    )

    val resolvedHostLabel = targetHostName.ifBlank { tr("Desktop", "桌面设备") }
    val manualTrimmed = manualPathInput.trim()
    val canConfirmCurrent = currentPath.isNotEmpty() && !isLoading && errorMessage == null
    val canConfirmManual = isEditingPathManually && manualTrimmed.isNotEmpty() && !isResolvingManualPath
    val confirmEnabled = canConfirmCurrent || canConfirmManual
    val footerPathDisplay = if (isEditingPathManually && manualTrimmed.isNotEmpty()) {
        manualTrimmed
    } else {
        currentPath.ifEmpty { "/" }
    }

    Dialog(
        onDismissRequest = {
            when {
                pendingMissingPathToCreate != null -> pendingMissingPathToCreate = null
                showCreateFolderDialog -> showCreateFolderDialog = false
                else -> onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            PocketIonModalSheet(
                title = tr("Choose folder", "选择目录"),
                onDismiss = onDismiss,
                showCloseButton = true,
                closeTestTag = "btn-cancel-folder-picker",
                sheetModifier = Modifier
                    .fillMaxHeight(0.88f)
                    .testTag("remote-folder-picker-dialog"),
                contentPadding = PaddingValues(
                    start = spacing.s16,
                    end = spacing.s16,
                    bottom = spacing.s20,
                ),
                headerTrailingContent = {
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Edit,
                        contentDescription = tr("Enter path manually", "手动输入路径"),
                        onClick = {
                            if (!isEditingPathManually) {
                                manualPathInput = currentPath
                                isEditingPathManually = true
                            } else if (!isReadDirUnsupported) {
                                isEditingPathManually = false
                            }
                        },
                        tint = if (isEditingPathManually) colors.slotIonBlue else colors.inkSecondary,
                        iconSize = style.iconSizes.toolbar,
                        modifier = Modifier.testTag("btn-manual-path-toggle"),
                    )
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.CreateNewFolder,
                        contentDescription = tr("New folder", "新建文件夹"),
                        onClick = {
                            newFolderNameInput = ""
                            inlineError = null
                            showCreateFolderDialog = true
                        },
                        enabled = currentPath.isNotEmpty() && !isReadDirUnsupported && !isCreatingFolder,
                        tint = if (currentPath.isNotEmpty() && !isReadDirUnsupported && !isCreatingFolder) {
                            colors.inkReading
                        } else {
                            colors.inkMuted
                        },
                        iconSize = style.iconSizes.toolbar,
                        modifier = Modifier.testTag("btn-new-folder"),
                    )
                },
                footer = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(spacing.s10),
                    ) {
                        Text(
                            text = "$resolvedHostLabel · $footerPathDisplay",
                            style = style.typography.mono12,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = spacing.s4),
                        )
                        PocketIonPrimaryButton(
                            text = tr("Use this folder", "使用此文件夹"),
                            onClick = {
                                if (isEditingPathManually && manualTrimmed.isNotEmpty() && manualTrimmed != currentPath) {
                                    scope.launch { navigateOrValidateManualPath(selectOnValid = true) }
                                } else if (currentPath.isNotEmpty()) {
                                    onSelectFolder(currentPath)
                                }
                            },
                            size = PocketIonButtonSize.MEDIUM_56,
                            enabled = confirmEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-confirm-select-folder"),
                        )
                    }
                },
            ) {
                // 1. Breadcrumb chip bar or Manual path input
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    if (isEditingPathManually) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            OutlinedTextField(
                                value = manualPathInput,
                                onValueChange = { manualPathInput = it },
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
                                    onGo = { scope.launch { navigateOrValidateManualPath(selectOnValid = false) } },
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
                                onClick = { scope.launch { navigateOrValidateManualPath(selectOnValid = false) } },
                                enabled = manualPathInput.trim().isNotEmpty() && !isResolvingManualPath,
                                tint = colors.slotIonBlueText,
                                modifier = Modifier.testTag("btn-folder-picker-go"),
                            )
                            if (!isReadDirUnsupported) {
                                PocketIonTopBarIconButton(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = tr("Cancel manual path", "关闭手动输入"),
                                    onClick = { isEditingPathManually = false },
                                    tint = colors.inkSecondary,
                                    iconSize = style.iconSizes.row,
                                )
                            }
                        }
                    } else if (breadcrumbs.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(breadcrumbScrollState),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                        ) {
                            breadcrumbs.forEachIndexed { idx, crumb ->
                                if (idx > 0) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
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
                                        .clickable(enabled = !isLast) {
                                            scope.launch { loadDirectory(crumb.path) }
                                        }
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

                    inlineError?.let { err ->
                        Text(
                            text = err,
                            style = style.typography.bodySmall,
                            color = colors.slotCoralText,
                            modifier = Modifier
                                .padding(horizontal = spacing.s4)
                                .testTag("folder-picker-inline-error"),
                        )
                    }
                }

                // 2. Directory listing (M3 segmented cards, 56dp 1-line rows, zero fabricated counts)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    when {
                        isLoading -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(spacing.s12),
                            ) {
                                PocketIonBrandRingSpinner(
                                    size = style.metrics.progressRingHeroSize,
                                )
                                Text(
                                    text = tr("Loading folders…", "正在读取目录…"),
                                    style = style.typography.bodyMedium,
                                    color = colors.inkSecondary,
                                )
                            }
                        }

                        errorMessage != null -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .fillMaxWidth()
                                    .testTag("folder-picker-error-state"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(spacing.s12),
                            ) {
                                PocketIonStateCard(
                                    title = tr("Couldn't read directory", "无法读取目录"),
                                    subtitle = errorMessage.orEmpty(),
                                    icon = Icons.Rounded.ErrorOutline,
                                    iconSlot = if (isReadDirUnsupported) {
                                        PocketIonAccentSlot.NEUTRAL
                                    } else {
                                        PocketIonAccentSlot.CORAL
                                    },
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(spacing.s10)) {
                                    if (!isReadDirUnsupported) {
                                        PocketIonPrimaryButton(
                                            text = tr("Retry", "重试"),
                                            onClick = { scope.launch { loadDirectory(currentPath.ifEmpty { "/" }) } },
                                            size = PocketIonButtonSize.SMALL_40,
                                            modifier = Modifier.testTag("btn-retry-folder-picker"),
                                        )
                                    }
                                    if (!isEditingPathManually) {
                                        PocketIonSecondaryButton(
                                            text = tr("Enter path manually", "手动输入路径"),
                                            onClick = {
                                                manualPathInput = currentPath
                                                isEditingPathManually = true
                                            },
                                            size = PocketIonButtonSize.SMALL_40,
                                        )
                                    }
                                }
                            }
                        }

                        else -> {
                            val totalRows = (if (parentPath != null) 1 else 0) + visibleEntries.size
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
                                            onClick = { scope.launch { loadDirectory(parentPath) } },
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

                                if (visibleEntries.isEmpty()) {
                                    item(key = "empty-folder") {
                                        PocketIonStateCard(
                                            title = tr("No subfolders in this directory", "此目录下没有子文件夹"),
                                            subtitle = if (hiddenCount > 0 && !showHiddenFolders) {
                                                tr(
                                                    "$hiddenCount hidden folder(s) available.",
                                                    "包含 $hiddenCount 个隐藏目录。",
                                                )
                                            } else {
                                                null
                                            },
                                            icon = Icons.Rounded.Folder,
                                            iconSlot = PocketIonAccentSlot.NEUTRAL,
                                            actionText = if (hiddenCount > 0 && !showHiddenFolders) {
                                                tr("Show hidden folders", "显示隐藏目录")
                                            } else {
                                                null
                                            },
                                            onActionClick = if (hiddenCount > 0 && !showHiddenFolders) {
                                                { showHiddenFolders = true }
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
                                        items = visibleEntries,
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
                                            onClick = { scope.launch { loadDirectory(entry.path) } },
                                            modifier = Modifier.testTag("folder-row-${entry.name}"),
                                            leadingContent = {
                                                PocketIonLeadingIconBox(
                                                    icon = Icons.Rounded.Folder,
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
                    }
                }

                // 3. Standalone `"Show hidden folders"` switch card (Board 032)
                PocketIonListRow(
                    title = tr("Show hidden folders", "显示隐藏文件夹"),
                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                    segmentPosition = PocketIonSegmentedPosition.SINGLE,
                    containerColor = colors.surfacePopover,
                    onClick = { showHiddenFolders = !showHiddenFolders },
                    trailingContent = {
                        Switch(
                            checked = showHiddenFolders,
                            onCheckedChange = { showHiddenFolders = it },
                            modifier = Modifier.testTag("btn-toggle-hidden-folders"),
                            colors = switchColors,
                        )
                    },
                )
            }

            if (showCreateFolderDialog) {
                val submitNewFolder = {
                    val name = newFolderNameInput.trim()
                    if (name.isNotEmpty()) {
                        showCreateFolderDialog = false
                        scope.launch { createSubfolder(name) }
                    }
                }
                PocketIonModalDialog(
                    title = tr("New folder", "新建文件夹"),
                    onDismiss = { showCreateFolderDialog = false },
                    actions = {
                        PocketIonTextActionButton(
                            text = tr("Cancel", "取消"),
                            onClick = { showCreateFolderDialog = false },
                        )
                        PocketIonPrimaryButton(
                            text = tr("Create", "创建"),
                            onClick = submitNewFolder,
                            size = PocketIonButtonSize.SMALL_40,
                            enabled = newFolderNameInput.trim().isNotEmpty(),
                            modifier = Modifier.testTag("btn-confirm-create-folder"),
                        )
                    },
                    body = {
                        Text(
                            text = tr(
                                "Create a new folder inside ${currentPath.ifEmpty { "/" }}.",
                                "将在 ${currentPath.ifEmpty { "/" }} 下创建新文件夹。",
                            ),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                        OutlinedTextField(
                            value = newFolderNameInput,
                            onValueChange = { newFolderNameInput = it },
                            label = { Text(tr("Folder name", "文件夹名称")) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submitNewFolder() }),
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

            pendingMissingPathToCreate?.let { missingPath ->
                val folderName = RemoteFolderPathUtils.basename(missingPath)
                PocketIonConfirmDialog(
                    title = tr("Create folder?", "创建该目录？"),
                    message = tr(
                        "The folder \"$folderName\" does not exist at $missingPath. Create it now?",
                        "目录「$folderName」不存在（$missingPath），是否立即创建？",
                    ),
                    confirmText = tr("Create & Select", "创建并选择"),
                    onConfirm = {
                        pendingMissingPathToCreate = null
                        scope.launch { createAndSelectPath(missingPath) }
                    },
                    onDismiss = { pendingMissingPathToCreate = null },
                )
            }
        }
    }
}
