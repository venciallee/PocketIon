package dev.antigravity.android.ui.projects

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStatusPill
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.RemoteFolderPathUtils
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Board 031 (`v2-and-create-project.png`): Android 16 Material 3 Expressive New Project modal
 * bottom sheet.
 *
 * Device targeting rules (powered by shared KMP `ConnectionState.resolveNewProjectTargets`):
 * - 0 online desktop hosts -> never shows a fake desktop name; selects Cloud if available,
 *   otherwise displays an explicit offline state and disables submission.
 * - 1 online desktop host  -> shows the actual device hostname and selects it by default
 *   (unless opened while scoped to Cloud).
 * - N online desktop hosts -> defaults to one online host (honoring active scope) and provides
 *   a switcher menu among online desktop hosts and Cloud.
 *
 * RPC Safety: Desktop mode exposes folder browsing/path only (does not fabricate unsupported
 * local GitHub clone or local worktree RPCs); Cloud mode exposes GitHub & Google Drive resources.
 */
@Composable
fun CreateProjectScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onCreated: () -> Unit = onDismiss,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val targetResolution = remember(connectionState, coordinator.isVerificationMode) {
        connectionState.resolveNewProjectTargets(isVerificationMode = coordinator.isVerificationMode)
    }

    val repos = remember(workspaceState.availableRepos, coordinator.isVerificationMode) {
        if (coordinator.isVerificationMode) {
            workspaceState.availableRepos.ifEmpty { defaultFallbackRepos }
        } else {
            workspaceState.availableRepos
        }
    }

    var runsOn by remember {
        mutableStateOf(targetResolution.defaultRuntime ?: ProjectRuntimeTarget.CLOUD)
    }
    var selectedHostId by remember {
        mutableStateOf(targetResolution.defaultHost?.instanceId)
    }
    var deviceRowMenuExpanded by remember { mutableStateOf(false) }

    var sourceKind by remember { mutableStateOf(ProjectSourceKind.NONE) }
    var repoSearchQuery by remember { mutableStateOf("") }
    var selectedRepo by remember { mutableStateOf<GitHubRepoItem?>(null) }
    var projectName by remember {
        mutableStateOf(if (coordinator.isVerificationMode) "ledger-svc" else "")
    }
    var lastAutoFilledName by remember {
        mutableStateOf(if (coordinator.isVerificationMode) "ledger-svc" else "")
    }
    var localFolderPath by remember { mutableStateOf("") }
    var showFolderPicker by remember { mutableStateOf(false) }
    var driveFolderUrl by remember { mutableStateOf("") }

    LaunchedEffect(targetResolution) {
        val currentValidHost = selectedHostId?.let { id ->
            targetResolution.onlineHosts.firstOrNull { it.instanceId == id }
        }
        if (currentValidHost == null) {
            selectedHostId = targetResolution.defaultHost?.instanceId
        }
        if (runsOn == ProjectRuntimeTarget.MAC_BOOK_PRO &&
            targetResolution.onlineHosts.isEmpty() &&
            targetResolution.isCloudAvailable
        ) {
            runsOn = ProjectRuntimeTarget.CLOUD
        } else if (runsOn == ProjectRuntimeTarget.CLOUD &&
            !targetResolution.isCloudAvailable &&
            targetResolution.onlineHosts.isNotEmpty()
        ) {
            runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO
        }
    }

    val selectedOnlineHost = remember(selectedHostId, targetResolution) {
        targetResolution.onlineHosts.firstOrNull { it.instanceId == selectedHostId }
            ?: targetResolution.defaultHost
            ?: targetResolution.onlineHosts.firstOrNull()
    }

    val effectiveRunsOn: ProjectRuntimeTarget? = remember(runsOn, targetResolution) {
        if (!targetResolution.hasAnyAvailableTarget) {
            null
        } else if (runsOn == ProjectRuntimeTarget.CLOUD) {
            if (targetResolution.isCloudAvailable) ProjectRuntimeTarget.CLOUD else ProjectRuntimeTarget.MAC_BOOK_PRO
        } else if (targetResolution.onlineHosts.isNotEmpty()) {
            ProjectRuntimeTarget.MAC_BOOK_PRO
        } else if (targetResolution.isCloudAvailable) {
            ProjectRuntimeTarget.CLOUD
        } else {
            null
        }
    }

    val derivedNameFromFolderPath = remember(localFolderPath) {
        localFolderPath.trim()
            .trimEnd('/', '\\')
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
    }

    val effectiveSubmittedName = remember(projectName, effectiveRunsOn, derivedNameFromFolderPath) {
        val trimmed = projectName.trim()
        when {
            trimmed.isNotEmpty() -> trimmed
            effectiveRunsOn == ProjectRuntimeTarget.MAC_BOOK_PRO -> derivedNameFromFolderPath
            else -> ""
        }
    }

    val canSubmit = targetResolution.hasAnyAvailableTarget &&
        (coordinator.isVerificationMode || effectiveSubmittedName.isNotEmpty())

    val filteredRepos = remember(repos, repoSearchQuery) {
        val q = repoSearchQuery.trim().lowercase()
        if (q.isEmpty()) repos else repos.filter { it.fullName.lowercase().contains(q) }
    }

    val outlinedFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.slotIonBlue,
        unfocusedBorderColor = colors.cardBorder,
        focusedLabelColor = colors.slotIonBlue,
        unfocusedLabelColor = colors.inkSecondary,
        focusedContainerColor = colors.surfaceSheetContainer,
        unfocusedContainerColor = colors.surfaceSheetContainer,
        focusedTextColor = colors.inkReading,
        unfocusedTextColor = colors.inkReading,
        cursorColor = colors.slotIonBlue,
    )

    val submitProject = {
        val activeTarget = effectiveRunsOn
        if (activeTarget != null) {
            val isCloud = activeTarget == ProjectRuntimeTarget.CLOUD
            val trimmedName = effectiveSubmittedName.ifBlank { "new-project" }
            val trimmedDrive = driveFolderUrl.trim()
            val draft = NewProjectDraft(
                runsOn = activeTarget,
                source = if (isCloud) sourceKind else ProjectSourceKind.NONE,
                repoSearchQuery = repoSearchQuery,
                selectedRepo = if (isCloud && sourceKind == ProjectSourceKind.GITHUB_REPO) selectedRepo else null,
                branchWorktree = "",
                projectName = trimmedName,
                driveResourceLinks = if (isCloud && sourceKind == ProjectSourceKind.DRIVE_FOLDER && trimmedDrive.isNotEmpty()) {
                    listOf(trimmedDrive)
                } else {
                    emptyList()
                },
                envSetupScript = "",
                targetHostId = if (isCloud) null else selectedOnlineHost?.instanceId,
                targetHostName = if (isCloud) "" else selectedOnlineHost?.displayName.orEmpty(),
                localFolderPath = if (isCloud) "" else localFolderPath.trim(),
            )
            coordinator.workspaceStore.updateNewProjectDraft { draft }
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                coordinator.workspaceStore.createProject(client = rpcClient, draft = draft)
            }
            onCreated()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        PocketIonModalSheet(
            title = tr("New project", "新建项目"),
            onDismiss = onDismiss,
            showCloseButton = true,
            closeTestTag = "btn-cancel-create-project",
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvasObsidian),
            contentPadding = PaddingValues(
                start = spacing.s16,
                end = spacing.s16,
                bottom = spacing.s20,
            ),
            footer = {
                PocketIonPrimaryButton(
                    text = tr("Create Project", "创建项目"),
                    onClick = submitProject,
                    size = PocketIonButtonSize.MEDIUM_56,
                    enabled = canSubmit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn-create-project-submit"),
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.s16),
            ) {
                // 1. Runs on (Board 031 M3 2-segment pill or explicit 0-host / offline states)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    Text(
                        text = tr("Runs on", "运行环境"),
                        style = style.typography.titleSmall,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(horizontal = spacing.s4),
                    )

                    if (!targetResolution.hasAnyAvailableTarget) {
                        PocketIonStateCard(
                            title = tr("No online devices or Cloud connection", "暂无在线设备或云端连接"),
                            subtitle = tr(
                                "Connect a desktop device or sign in to Antigravity Cloud before creating a project.",
                                "请先连接一台在线桌面设备，或登录 Antigravity 云端后再创建项目。",
                            ),
                            icon = Icons.Rounded.WifiOff,
                            iconSlot = PocketIonAccentSlot.CORAL,
                            modifier = Modifier.testTag("banner-no-online-targets"),
                        )
                    } else if (targetResolution.onlineHosts.isEmpty()) {
                        PocketIonListRow(
                            title = tr("Cloud", "云端"),
                            subtitle = tr(
                                "No desktop devices are online. This project will run in Antigravity Cloud.",
                                "当前没有在线的桌面设备，该项目将在云端运行。",
                            ),
                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                            segmentPosition = PocketIonSegmentedPosition.SINGLE,
                            leadingContent = {
                                PocketIonLeadingIconBox(
                                    icon = Icons.Rounded.Cloud,
                                    slot = PocketIonAccentSlot.ION_BLUE,
                                )
                            },
                            trailingContent = {
                                PocketIonStatusPill(
                                    text = tr("Online", "在线"),
                                    slot = PocketIonAccentSlot.EMERALD,
                                    showLeadingDot = true,
                                )
                            },
                            modifier = Modifier.testTag("runtime-cloud"),
                        )
                    } else {
                        val activeDesktopLabel = selectedOnlineHost?.displayName ?: tr("Desktop", "桌面设备")
                        RuntimeSegmentedSelector(
                            desktopLabel = activeDesktopLabel,
                            showCloudOption = targetResolution.isCloudAvailable,
                            isDesktopSelected = effectiveRunsOn == ProjectRuntimeTarget.MAC_BOOK_PRO,
                            onSelectDesktop = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO
                                if (selectedHostId == null) {
                                    selectedHostId = targetResolution.defaultHost?.instanceId
                                }
                            },
                            onSelectCloud = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                deviceRowMenuExpanded = false
                                runsOn = ProjectRuntimeTarget.CLOUD
                            },
                            modifier = Modifier.testTag("runtime-segmented-row"),
                        )
                    }
                }

                // 2. Target-Specific Form Fields
                AnimatedContent(
                    targetState = effectiveRunsOn,
                    transitionSpec = { AntigravityMotion.routeTransition(style.profile, style.reducedMotion) },
                    label = "createProjectRuntimeForm",
                ) { activeTarget ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(spacing.s16),
                    ) {
                        when (activeTarget) {
                            ProjectRuntimeTarget.MAC_BOOK_PRO -> {
                                val hostName = selectedOnlineHost?.displayName ?: tr("Desktop", "桌面设备")
                                val trimmedFolder = localFolderPath.trim()

                                if (targetResolution.canSwitchLocalHosts) {
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        PocketIonListRow(
                                            title = hostName,
                                            subtitle = tr(
                                                "${targetResolution.onlineHosts.size} online devices",
                                                "${targetResolution.onlineHosts.size} 台在线设备",
                                            ),
                                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                                            segmentPosition = PocketIonSegmentedPosition.SINGLE,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                deviceRowMenuExpanded = true
                                            },
                                            modifier = Modifier.testTag("btn-switch-desktop-host"),
                                            leadingContent = {
                                                PocketIonLeadingIconBox(
                                                    icon = Icons.Rounded.Computer,
                                                    slot = PocketIonAccentSlot.EMERALD,
                                                )
                                            },
                                            trailingContent = {
                                                Icon(
                                                    imageVector = Icons.Rounded.ArrowDropDown,
                                                    contentDescription = tr("Switch online device", "切换在线设备"),
                                                    tint = colors.inkSecondary,
                                                    modifier = Modifier.size(style.iconSizes.toolbar),
                                                )
                                            },
                                        )

                                        DropdownMenu(
                                            expanded = deviceRowMenuExpanded,
                                            onDismissRequest = { deviceRowMenuExpanded = false },
                                            containerColor = colors.surfacePopover,
                                        ) {
                                            targetResolution.onlineHosts.forEach { host ->
                                                val isChosen = host.instanceId == selectedOnlineHost?.instanceId
                                                DropdownMenuItem(
                                                    modifier = Modifier.testTag("host-option-${host.instanceId}"),
                                                    leadingIcon = {
                                                        StatusDot(
                                                            color = colors.slotEmerald,
                                                            size = style.metrics.statusDotSize,
                                                        )
                                                    },
                                                    text = {
                                                        Text(
                                                            text = host.displayName,
                                                            style = style.typography.bodyLarge,
                                                            color = colors.inkReading,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    },
                                                    trailingIcon = if (isChosen) {
                                                        {
                                                            Icon(
                                                                imageVector = Icons.Rounded.Check,
                                                                contentDescription = null,
                                                                tint = colors.slotIonBlue,
                                                                modifier = Modifier.size(style.iconSizes.row),
                                                            )
                                                        }
                                                    } else {
                                                        null
                                                    },
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        if (selectedHostId != host.instanceId) {
                                                            localFolderPath = ""
                                                            val curName = projectName.trim()
                                                            if (lastAutoFilledName.isNotEmpty() && curName == lastAutoFilledName) {
                                                                projectName = ""
                                                                lastAutoFilledName = ""
                                                            }
                                                        }
                                                        selectedHostId = host.instanceId
                                                        runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO
                                                        deviceRowMenuExpanded = false
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }

                                // Source section (Board 031: Desktop folder picker row only — no fake local clone/worktree)
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(spacing.s8),
                                ) {
                                    Text(
                                        text = tr("Source", "项目来源"),
                                        style = style.typography.titleSmall,
                                        color = colors.inkSecondary,
                                        modifier = Modifier.padding(horizontal = spacing.s4),
                                    )

                                    PocketIonSegmentedGroup {
                                        PocketIonListRow(
                                            title = if (trimmedFolder.isEmpty()) {
                                                tr("Folder on $hostName", "$hostName 上的文件夹")
                                            } else {
                                                RemoteFolderPathUtils.basename(trimmedFolder)
                                            },
                                            subtitle = if (trimmedFolder.isEmpty()) {
                                                tr("Browse directories", "浏览远程目录")
                                            } else {
                                                trimmedFolder
                                            },
                                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                                            segmentPosition = PocketIonSegmentedPosition.SINGLE,
                                            selected = true,
                                            showChevron = true,
                                            onClick = { showFolderPicker = true },
                                            modifier = Modifier.testTag("btn-browse-folder"),
                                            leadingContent = {
                                                PocketIonLeadingIconBox(
                                                    icon = Icons.Rounded.FolderOpen,
                                                    slot = PocketIonAccentSlot.NEUTRAL,
                                                    iconTint = colors.inkReading,
                                                )
                                            },
                                        )
                                    }

                                    OutlinedTextField(
                                        value = localFolderPath,
                                        onValueChange = { localFolderPath = it },
                                        label = { Text(tr("Folder path (optional)", "文件夹路径（可选）")) },
                                        placeholder = {
                                            Text(
                                                text = tr("/path/to/folder on $hostName", "$hostName 上的目录绝对路径"),
                                                style = style.typography.mono14,
                                                color = colors.inkMuted,
                                            )
                                        },
                                        trailingIcon = if (trimmedFolder.isNotEmpty()) {
                                            {
                                                IconButton(
                                                    onClick = { localFolderPath = "" },
                                                    modifier = Modifier.testTag("btn-clear-local-folder-path"),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = tr("Clear folder path", "清除目录路径"),
                                                        tint = colors.inkSecondary,
                                                        modifier = Modifier.size(style.iconSizes.row),
                                                    )
                                                }
                                            }
                                        } else {
                                            null
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(radii.chip),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("input-local-folder-path"),
                                        textStyle = style.typography.mono14.copy(color = colors.inkReading),
                                        colors = outlinedFieldColors,
                                    )
                                }

                                OutlinedTextField(
                                    value = projectName,
                                    onValueChange = { projectName = it },
                                    label = { Text(tr("Name", "项目名称")) },
                                    placeholder = if (derivedNameFromFolderPath.isNotEmpty()) {
                                        {
                                            Text(
                                                text = derivedNameFromFolderPath,
                                                style = style.typography.bodyLarge,
                                                color = colors.inkMuted,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(radii.chip),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("input-project-name"),
                                    textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                                    colors = outlinedFieldColors,
                                )
                            }

                            ProjectRuntimeTarget.CLOUD -> {
                                OutlinedTextField(
                                    value = projectName,
                                    onValueChange = { projectName = it },
                                    label = { Text(tr("Name", "项目名称")) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(radii.chip),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("input-project-name"),
                                    textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                                    colors = outlinedFieldColors,
                                )

                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(spacing.s8),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.s4),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = tr("Source · Optional", "资源 · 可选"),
                                            style = style.typography.titleSmall,
                                            color = colors.inkSecondary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (sourceKind != ProjectSourceKind.NONE) {
                                            PocketIonTextActionButton(
                                                text = tr("Clear", "清除"),
                                                onClick = {
                                                    sourceKind = ProjectSourceKind.NONE
                                                    selectedRepo = null
                                                    driveFolderUrl = ""
                                                },
                                                tint = colors.inkSecondary,
                                                modifier = Modifier.testTag("btn-clear-resource"),
                                            )
                                        }
                                    }

                                    val isGithub = sourceKind == ProjectSourceKind.GITHUB_REPO
                                    val isDrive = sourceKind == ProjectSourceKind.DRIVE_FOLDER
                                    PocketIonSegmentedGroup {
                                        PocketIonListRow(
                                            title = tr("GitHub repository", "GitHub 仓库"),
                                            subtitle = selectedRepo?.fullName
                                                ?: tr("Clone from GitHub", "从 GitHub 关联仓库"),
                                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                                            segmentPosition = PocketIonSegmentedPosition.TOP,
                                            selected = isGithub,
                                            showCheckmark = isGithub,
                                            onClick = {
                                                sourceKind = if (isGithub) {
                                                    ProjectSourceKind.NONE
                                                } else {
                                                    ProjectSourceKind.GITHUB_REPO
                                                }
                                            },
                                            modifier = Modifier.testTag("source-github"),
                                            leadingContent = {
                                                PocketIonLeadingIconBox(
                                                    icon = Icons.Rounded.Code,
                                                    slot = if (isGithub) PocketIonAccentSlot.ION_BLUE else PocketIonAccentSlot.NEUTRAL,
                                                    iconTint = if (isGithub) null else colors.inkReading,
                                                )
                                            },
                                        )
                                        PocketIonListRow(
                                            title = tr("Google Drive folder", "Google Drive 文件夹"),
                                            subtitle = driveFolderUrl.trim().ifEmpty {
                                                tr("Mount a Drive folder in Cloud", "挂载云端目录")
                                            },
                                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                                            segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                            selected = isDrive,
                                            showCheckmark = isDrive,
                                            onClick = {
                                                sourceKind = if (isDrive) {
                                                    ProjectSourceKind.NONE
                                                } else {
                                                    ProjectSourceKind.DRIVE_FOLDER
                                                }
                                            },
                                            modifier = Modifier.testTag("source-drive"),
                                            leadingContent = {
                                                PocketIonLeadingIconBox(
                                                    icon = Icons.Rounded.Cloud,
                                                    slot = if (isDrive) PocketIonAccentSlot.ION_BLUE else PocketIonAccentSlot.NEUTRAL,
                                                    iconTint = if (isDrive) null else colors.inkReading,
                                                )
                                            },
                                        )
                                    }
                                }

                                if (sourceKind == ProjectSourceKind.GITHUB_REPO) {
                                    if (repos.isEmpty()) {
                                        PocketIonListRow(
                                            title = tr("No GitHub repositories connected", "暂未连接 GitHub 仓库"),
                                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                                            segmentPosition = PocketIonSegmentedPosition.SINGLE,
                                            trailingContent = {
                                                PocketIonTextActionButton(
                                                    text = tr("Configure", "去配置"),
                                                    onClick = {
                                                        runCatching {
                                                            context.startActivity(
                                                                Intent(
                                                                    Intent.ACTION_VIEW,
                                                                    Uri.parse("https://github.com/settings/installations"),
                                                                ),
                                                            )
                                                        }
                                                    },
                                                    tint = colors.slotIonBlueText,
                                                )
                                            },
                                        )
                                    } else {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(radii.capsule),
                                            color = colors.surfacePopover,
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = spacing.s16, vertical = spacing.s12),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Search,
                                                    contentDescription = null,
                                                    tint = colors.inkSecondary,
                                                    modifier = Modifier.size(style.iconSizes.toolbar),
                                                )
                                                val searchReposHint = tr("Search repositories", "搜索仓库")
                                                BasicTextField(
                                                    value = repoSearchQuery,
                                                    onValueChange = { repoSearchQuery = it },
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("input-repo-search"),
                                                    singleLine = true,
                                                    textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                                                    cursorBrush = SolidColor(colors.slotIonBlue),
                                                    decorationBox = { inner ->
                                                        if (repoSearchQuery.isEmpty()) {
                                                            Text(
                                                                text = searchReposHint,
                                                                style = style.typography.bodyLarge,
                                                                color = colors.inkMuted,
                                                            )
                                                        }
                                                        inner()
                                                    },
                                                )
                                            }
                                        }

                                        PocketIonSegmentedGroup {
                                            filteredRepos.forEachIndexed { idx, repo ->
                                                val isSelected = selectedRepo?.id == repo.id
                                                PocketIonListRow(
                                                    title = repo.fullName,
                                                    subtitle = repo.visibilityLabel,
                                                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                                                    segmentPosition = PocketIonSegmentedPosition.forIndex(idx, filteredRepos.size),
                                                    selected = isSelected,
                                                    showCheckmark = isSelected,
                                                    onClick = {
                                                        if (isSelected) {
                                                            selectedRepo = null
                                                        } else {
                                                            selectedRepo = repo
                                                            val slug = repo.fullName.substringAfter("/")
                                                            val cur = projectName.trim()
                                                            if (cur.isEmpty() || cur == lastAutoFilledName) {
                                                                projectName = slug
                                                                lastAutoFilledName = slug
                                                            }
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("repo-row-${repo.id}"),
                                                )
                                            }
                                        }

                                        PocketIonTextActionButton(
                                            text = tr("Missing a repo? Configure on GitHub", "找不到仓库？前往 GitHub 配置"),
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(
                                                            Intent.ACTION_VIEW,
                                                            Uri.parse("https://github.com/settings/installations"),
                                                        ),
                                                    )
                                                }
                                            },
                                            tint = colors.slotIonBlueText,
                                        )
                                    }
                                } else if (sourceKind == ProjectSourceKind.DRIVE_FOLDER) {
                                    OutlinedTextField(
                                        value = driveFolderUrl,
                                        onValueChange = { driveFolderUrl = it },
                                        label = { Text(tr("Google Drive folder link", "Google Drive 文件夹链接")) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(radii.chip),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("input-drive-url"),
                                        textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                                        colors = outlinedFieldColors,
                                    )
                                }

                                Text(
                                    text = tr(
                                        "Connected resources are mounted in your cloud environment. You can skip this and add resources later.",
                                        "关联的资源将挂载到云端环境中，也可以直接留空跳过。",
                                    ),
                                    style = style.typography.bodySmall,
                                    color = colors.inkMuted,
                                    modifier = Modifier.padding(horizontal = spacing.s4),
                                )
                            }

                            null -> {
                                Spacer(modifier = Modifier.height(spacing.s4))
                            }
                        }
                    }
                }
            }
        }

        if (showFolderPicker && effectiveRunsOn == ProjectRuntimeTarget.MAC_BOOK_PRO) {
            RemoteFolderPickerDialog(
                coordinator = coordinator,
                targetHostId = selectedOnlineHost?.instanceId,
                targetHostName = selectedOnlineHost?.displayName ?: tr("Desktop", "桌面设备"),
                initialPath = localFolderPath,
                onSelectFolder = { pickedPath ->
                    localFolderPath = pickedPath
                    val derived = RemoteFolderPathUtils.basename(pickedPath)
                    val currentTrimmed = projectName.trim()
                    if (derived.isNotEmpty() && derived != "/" && (currentTrimmed.isEmpty() || currentTrimmed == lastAutoFilledName)) {
                        projectName = derived
                        lastAutoFilledName = derived
                    }
                    showFolderPicker = false
                },
                onDismiss = { showFolderPicker = false },
            )
        }
    }
}

@Composable
private fun RuntimeSegmentedSelector(
    desktopLabel: String,
    showCloudOption: Boolean,
    isDesktopSelected: Boolean,
    onSelectDesktop: () -> Unit,
    onSelectCloud: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val metrics = style.metrics
    val reducedMotion = style.reducedMotion
    val shape = RoundedCornerShape(style.radii.buttonSmall)

    val desktopBg by animateColorAsState(
        targetValue = if (isDesktopSelected) {
            colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
        } else {
            Color.Transparent
        },
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = reducedMotion),
        label = "runtimeDesktopBg",
    )
    val cloudBg by animateColorAsState(
        targetValue = if (!isDesktopSelected) {
            colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
        } else {
            Color.Transparent
        },
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = reducedMotion),
        label = "runtimeCloudBg",
    )
    val selectedFg = if (colors.isDark) colors.inkReading else colors.slotIonBlueText

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(metrics.buttonSmallHeight)
            .clip(shape)
            .border(metrics.dividerThickness, colors.cardBorder, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(metrics.buttonSmallHeight)
                .background(desktopBg)
                .clickable(role = Role.RadioButton, onClick = onSelectDesktop)
                .semantics { selected = isDesktopSelected }
                .padding(horizontal = style.spacing.s8)
                .testTag("runtime-local"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s6, Alignment.CenterHorizontally),
        ) {
            if (isDesktopSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = selectedFg,
                    modifier = Modifier.size(style.iconSizes.badge),
                )
            }
            Text(
                text = desktopLabel,
                style = style.typography.labelLarge.copy(
                    fontWeight = if (isDesktopSelected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (isDesktopSelected) selectedFg else colors.inkBody,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (showCloudOption) {
            Box(
                modifier = Modifier
                    .width(metrics.dividerThickness)
                    .height(metrics.buttonSmallHeight)
                    .background(colors.cardBorder),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(metrics.buttonSmallHeight)
                    .background(cloudBg)
                    .clickable(role = Role.RadioButton, onClick = onSelectCloud)
                    .semantics { selected = !isDesktopSelected }
                    .padding(horizontal = style.spacing.s8)
                    .testTag("runtime-cloud"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s6, Alignment.CenterHorizontally),
            ) {
                if (!isDesktopSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = selectedFg,
                        modifier = Modifier.size(style.iconSizes.badge),
                    )
                }
                Text(
                    text = tr("Cloud", "云端"),
                    style = style.typography.labelLarge.copy(
                        fontWeight = if (!isDesktopSelected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (!isDesktopSelected) selectedFg else colors.inkBody,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val defaultFallbackRepos = listOf(
    GitHubRepoItem(
        id = "repo-ledger-svc",
        fullName = "acme/ledger-svc",
        visibilityLabel = "Private · Go · updated 2h ago",
        defaultBranch = "main",
    ),
    GitHubRepoItem(
        id = "repo-web-console",
        fullName = "acme/web-console",
        visibilityLabel = "Private · TypeScript · updated 1d ago",
        defaultBranch = "main",
    ),
    GitHubRepoItem(
        id = "repo-design-tokens",
        fullName = "acme/design-tokens",
        visibilityLabel = "Public · updated 5d ago",
        defaultBranch = "main",
    ),
)
