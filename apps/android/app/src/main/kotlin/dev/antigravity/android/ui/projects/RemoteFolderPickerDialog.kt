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
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonLoadingContent
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStateCardPlace
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.LoadFailedCard
import dev.antigravity.android.ui.StateCardRoom
import dev.antigravity.android.ui.awaitedComputer
import dev.antigravity.android.ui.isFailure
import dev.antigravity.android.ui.isGoogleSignIn
import dev.antigravity.android.ui.pageContentOf
import dev.antigravity.android.ui.rememberPageRetry
import dev.antigravity.android.ui.review.reason
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.RemoteDirectoryEntry
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.UeWords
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
    val language = LocalAppLanguage.current

    var currentPath by remember { mutableStateOf("") }
    /** What the last folder held. null: it could not be read, so nobody can call it empty. */
    var entries by remember { mutableStateOf<List<RemoteDirectoryEntry>?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    /** Why the folder could not be read. It stays while the same folder is tried again. */
    var loadFailure by remember { mutableStateOf<DiffLoadFailure?>(null) }
    var hasReadAFolder by remember { mutableStateOf(false) }
    /** Counts the reads: only the last one may say what is in the folder. */
    var readNumber by remember { mutableIntStateOf(0) }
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

    val resolvedHostLabel = targetHostName.ifBlank { tr("Desktop", "桌面设备") }
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val computer = connection.awaitedComputer(
        name = resolvedHostLabel,
        isOnline = connection.isLocalHostOnline(targetHostId, targetHostName),
        isVerification = coordinator.isVerificationMode,
    )
    val retry = rememberPageRetry(coordinator, targetHostId)
    val unsupportedBrowseCopy = tr(
        "$resolvedHostLabel can’t list its folders. Type the path instead.",
        "$resolvedHostLabel 不支持浏览文件夹，请直接输入路径。",
    )
    val fileExistsPrefix = tr("A file already exists at ", "该路径已存在同名文件：")

    suspend fun loadDirectory(path: String) {
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if (normalized != currentPath) loadFailure = null
        currentPath = normalized
        manualPathInput = normalized
        isLoading = true
        inlineError = null
        readNumber += 1
        val read = readNumber
        val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
        // Nobody to ask yet: it is read as soon as there is.
        if (rpcClient == null && !coordinator.isVerificationMode) return
        try {
            val loaded = coordinator.workspaceStore.readRemoteDirectory(
                client = rpcClient,
                path = normalized,
                targetHostId = targetHostId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            // Another folder was opened, or this one was asked for again: that answer counts.
            if (read != readNumber) return
            entries = loaded
            loadFailure = null
            hasReadAFolder = true
            isReadDirUnsupported = false
            isLoading = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            coordinator.connectionStore.recordDiagnosticEvent("FolderPicker.readFailed", e.message.orEmpty())
            if (read != readNumber) return
            entries = null
            isLoading = false
            val failure = DiffLoadFailure.from(e, unsupportedMessage = unsupportedBrowseCopy, channel = rpcClient?.channel)
            isReadDirUnsupported = failure.kind == DiffLoadFailure.Kind.UNSUPPORTED
            loadFailure = failure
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

    LaunchedEffect(targetHostId, initialPath, computer.canAnswer) {
        // What was read stays when the computer comes back. What wasn't is read then, unless Retry does it already.
        if (!computer.canAnswer || !isLoading || retry.isRunning) return@LaunchedEffect
        val trimmedInitial = currentPath.ifEmpty { initialPath.trim() }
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
        entries.orEmpty().filter { showHiddenFolders || !it.isHidden }
    }
    val hiddenCount = remember(entries) { entries.orEmpty().count { it.isHidden } }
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


    val manualTrimmed = manualPathInput.trim()
    val canConfirmCurrent = currentPath.isNotEmpty() && !isLoading && loadFailure == null
    val canConfirmManual = isEditingPathManually && manualTrimmed.isNotEmpty() && !isResolvingManualPath
    val confirmEnabled = canConfirmCurrent || canConfirmManual
    val footerPathDisplay = if (isEditingPathManually && manualTrimmed.isNotEmpty()) {
        manualTrimmed
    } else {
        currentPath.ifEmpty { "/" }
    }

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
                icon = LineGlyphs.Edit,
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
            val readAgain: () -> Unit = { retry.run(computer) { loadDirectory(currentPath.ifEmpty { "/" }) } }
            val pageContent = retry.shown(
                now = pageContentOf(
                    // What the folder held stays until the next one is read.
                    hasContent = !isLoading && loadFailure == null,
                    answered = false,
                    failure = loadFailure?.reason
                        ?: connection.failureWithoutClient?.takeIf { it.isGoogleSignIn && isLoading },
                    offline = computer.isOffline,
                ),
                computer = computer,
            )
            PocketIonLoadingContent(
                isLoading = pageContent == PageContent.BARS,
                atOnce = !hasReadAFolder,
                says = UeWords.connectingTo(resolvedHostLabel, language),
                wayOut = PocketIonWayOut(UeWords.retry(language), readAgain),
                placeholder = {
                    PocketIonSkeletonListCard(label = tr("folders", "文件夹"), lines = 1, hasLead = true)
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                if (pageContent.isFailure) {
                    StateCardRoom {
                        FolderNotOpened(
                            content = pageContent,
                            failure = loadFailure,
                            computerName = resolvedHostLabel,
                            isTryingAgain = retry.isRunning,
                            onRetry = readAgain,
                            onTypePath = {
                                manualPathInput = currentPath
                                isEditingPathManually = true
                            }.takeUnless { isEditingPathManually },
                        )
                    }
                } else if (entries != null) {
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
                                // Nothing is visible, so with hidden folders here they are not shown.
                                val hasHidden = hiddenCount > 0
                                PocketIonStateCard(
                                    title = tr("No subfolders here", "这里没有子文件夹"),
                                    subtitle = if (hasHidden) {
                                        tr("$hiddenCount hidden in this folder", "当前文件夹中有 $hiddenCount 个隐藏项")
                                    } else {
                                        UeWords.folderItselfCanBeUsed(language)
                                    },
                                    place = PocketIonStateCardPlace.SHEET,
                                    actionText = tr("Show hidden folders", "显示隐藏文件夹").takeIf { hasHidden },
                                    actionTestTag = "btn-show-hidden-folders",
                                    onActionClick = { showHiddenFolders = true },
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
                PocketIonSwitch(
                    checked = showHiddenFolders,
                    onCheckedChange = { showHiddenFolders = it },
                    modifier = Modifier.testTag("btn-toggle-hidden-folders"),
                )
            },
        )

        // Over the sheet, so composed in it.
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

/** Why the folder could not be opened. One button: try again, or type the path where the computer can't list folders. */
@Composable
internal fun FolderNotOpened(
    content: PageContent,
    failure: DiffLoadFailure?,
    computerName: String,
    isTryingAgain: Boolean,
    onRetry: () -> Unit,
    onTypePath: (() -> Unit)?,
) {
    val what = tr("open this folder", "打开这个文件夹")
    if (content == PageContent.FAILED && failure?.kind == DiffLoadFailure.Kind.UNSUPPORTED) {
        PocketIonStateCard(
            title = UeWords.couldnt(what, LocalAppLanguage.current),
            subtitle = failure.detail,
            place = PocketIonStateCardPlace.SHEET,
            actionText = tr("Enter path manually", "手动输入路径"),
            actionTestTag = "btn-folder-picker-type-path",
            onActionClick = onTypePath,
            modifier = Modifier.testTag("folder-picker-error-state"),
        )
    } else {
        LoadFailedCard(
            content = content,
            computerName = computerName,
            what = what,
            onRetry = onRetry,
            place = PocketIonStateCardPlace.SHEET,
            failure = failure?.listFailure,
            isTryingAgain = isTryingAgain,
            retryTestTag = "btn-retry-folder-picker",
            modifier = Modifier.testTag("folder-picker-error-state"),
        )
    }
}
