package dev.antigravity.android.ui.projects

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonGroupCaption
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonOutlinedField
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStatusPill
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CoroutineScope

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
    /** Outlives the sheet, or what the computer is asked to create is given up when the sheet closes. */
    createScope: CoroutineScope = rememberCoroutineScope(),
) {
    val style = LocalPocketIonStyle.current
    val form = rememberNewProjectForm(coordinator)
    // The folder takes the place of the form in the same sheet.
    val folders = if (form.isPickingFolder) rememberFolderPicker(coordinator, form) else null

    Box(modifier = modifier.fillMaxSize()) {
        PocketIonModalSheet(
            title = if (folders != null) tr("Choose folder", "选择目录") else UeWords.newProject(LocalAppLanguage.current),
            onDismiss = onDismiss,
            isDirty = form.isDirty,
            showCloseButton = true,
            onClose = if (folders != null) form::leaveFolders else onDismiss,
            closeTestTag = if (folders != null) "btn-cancel-folder-picker" else "btn-cancel-create-project",
            modifier = Modifier
                .fillMaxSize()
                .background(style.colors.canvasObsidian),
            footer = {
                if (folders != null) {
                    UseFolderButton(folders)
                } else {
                    CreateProjectButton(
                        form = form,
                        onClick = {
                            form.create(createScope)
                            onCreated()
                        },
                        modifier = Modifier.padding(horizontal = style.spacing.s4),
                    )
                }
            },
        ) {
            if (folders != null) {
                BackHandler(onBack = form::leaveFolders)
                FolderPickerContent(folders, Modifier.weight(1f))
            } else {
                NewProjectFields(form, Modifier.weight(1f, fill = false))
            }
        }
    }
}

@Composable
internal fun CreateProjectButton(form: NewProjectForm, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PocketIonPrimaryButton(
        text = tr("Create Project", "创建项目"),
        onClick = onClick,
        size = PocketIonButtonSize.MEDIUM_56,
        enabled = form.canCreate,
        modifier = modifier.fillMaxWidth().testTag("btn-create-project-submit"),
    )
}

/** What a new project needs. It scrolls by itself, in the sheet from the sidebar and in the Project sheet. */
@Composable
internal fun NewProjectFields(form: NewProjectForm, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var deviceRowMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.s14),
    ) {
        // 1. Runs on (Board 031 M3 2-segment pill or explicit 0-host / offline states)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.s14),
        ) {
            PocketIonGroupCaption(tr("Runs on", "运行环境"))

            if (!form.targets.hasAnyAvailableTarget) {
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
            } else if (form.targets.onlineHosts.isEmpty()) {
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
                            icon = SolidGlyphs.Cloud,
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
                val activeDesktopLabel = form.computer?.displayName ?: tr("Desktop", "桌面设备")
                val cloudLabel = tr("Cloud", "云端")
                PocketIonSegmentedControl(
                    options = listOfNotNull(
                        ProjectRuntimeTarget.MAC_BOOK_PRO,
                        ProjectRuntimeTarget.CLOUD.takeIf { form.targets.isCloudAvailable },
                    ),
                    selectedOption = form.runsOn,
                    labelFor = { target ->
                        if (target == ProjectRuntimeTarget.CLOUD) cloudLabel else activeDesktopLabel
                    },
                    onSelect = { target ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        form.runOn(target)
                        if (target == ProjectRuntimeTarget.CLOUD) deviceRowMenuExpanded = false
                    },
                    optionTestTag = { target ->
                        if (target == ProjectRuntimeTarget.CLOUD) "runtime-cloud" else "runtime-local"
                    },
                    modifier = Modifier.testTag("runtime-segmented-row"),
                    stacksLargeText = true,
                )
            }
        }

        // 2. Target-Specific Form Fields
        AnimatedContent(
            targetState = form.runsOn,
            transitionSpec = { AntigravityMotion.routeTransition(style.profile, style.reducedMotion) },
            label = "createProjectRuntimeForm",
        ) { activeTarget ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.s14),
            ) {
                when (activeTarget) {
                    ProjectRuntimeTarget.MAC_BOOK_PRO -> {
                        val hostName = form.computer?.displayName ?: tr("Desktop", "桌面设备")
                        val trimmedFolder = form.localFolderPath.trim()

                        if (form.targets.canSwitchLocalHosts) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                PocketIonListRow(
                                    title = hostName,
                                    subtitle = tr(
                                        "${form.targets.onlineHosts.size} online devices",
                                        "${form.targets.onlineHosts.size} 台在线设备",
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
                                            icon = SolidGlyphs.Laptop,
                                            slot = PocketIonAccentSlot.EMERALD,
                                        )
                                    },
                                    trailingContent = {
                                        Icon(
                                            imageVector = LineGlyphs.ChevronDown,
                                            contentDescription = tr("Switch online device", "切换在线设备"),
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(style.iconSizes.toolbar),
                                        )
                                    },
                                )

                                DropdownMenu(
                                    expanded = deviceRowMenuExpanded,
                                    onDismissRequest = { deviceRowMenuExpanded = false },
                                    containerColor = colors.surfaceMenu,
                                ) {
                                    form.targets.onlineHosts.forEach { host ->
                                        val isChosen = host.instanceId == form.computer?.instanceId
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
                                                form.chooseComputer(host.instanceId)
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
                            verticalArrangement = Arrangement.spacedBy(spacing.s14),
                        ) {
                            PocketIonGroupCaption(tr("Source", "项目来源"))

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
                                    showChevron = true,
                                    onClick = form::browseFolders,
                                    modifier = Modifier.testTag("btn-browse-folder"),
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = SolidGlyphs.Folder,
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                )
                            }

                            PocketIonOutlinedField(
                                value = form.localFolderPath,
                                onValueChange = { form.localFolderPath = it },
                                label = tr("Folder path (optional)", "文件夹路径（可选）"),
                                placeholder = tr("/path/to/folder on $hostName", "$hostName 上的目录绝对路径"),
                                trailingContent = if (trimmedFolder.isNotEmpty()) {
                                    {
                                        IconButton(
                                            onClick = { form.localFolderPath = "" },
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
                                modifier = Modifier
                                    .padding(top = spacing.s6)
                                    .testTag("input-local-folder-path"),
                            )
                        }

                        PocketIonOutlinedField(
                            value = form.projectName,
                            onValueChange = { form.projectName = it },
                            label = tr("Name", "项目名称"),
                            placeholder = form.nameFromFolder.takeIf { it.isNotEmpty() },
                            modifier = Modifier
                                .padding(top = spacing.s6)
                                .testTag("input-project-name"),
                        )
                    }

                    ProjectRuntimeTarget.CLOUD -> {
                        PocketIonOutlinedField(
                            value = form.projectName,
                            onValueChange = { form.projectName = it },
                            label = tr("Name", "项目名称"),
                            modifier = Modifier
                                .padding(top = spacing.s6)
                                .testTag("input-project-name"),
                        )

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(spacing.s14),
                        ) {
                            PocketIonGroupCaption(
                                text = tr("Source · Optional", "资源 · 可选"),
                                trailingContent = {
                                    if (form.sourceKind != ProjectSourceKind.NONE) {
                                        PocketIonTextActionButton(
                                            text = tr("Clear", "清除"),
                                            onClick = {
                                                form.sourceKind = ProjectSourceKind.NONE
                                                form.selectedRepo = null
                                                form.driveFolderUrl = ""
                                            },
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.testTag("btn-clear-resource"),
                                        )
                                    }
                                },
                            )

                            val isGithub = form.sourceKind == ProjectSourceKind.GITHUB_REPO
                            val isDrive = form.sourceKind == ProjectSourceKind.DRIVE_FOLDER
                            PocketIonSegmentedGroup {
                                PocketIonListRow(
                                    title = tr("GitHub repository", "GitHub 仓库"),
                                    subtitle = form.selectedRepo?.fullName
                                        ?: tr("Clone from GitHub", "从 GitHub 关联仓库"),
                                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                                    segmentPosition = PocketIonSegmentedPosition.TOP,
                                    selected = isGithub,
                                    showCheckmark = isGithub,
                                    onClick = {
                                        form.sourceKind = if (isGithub) {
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
                                    subtitle = form.driveFolderUrl.trim().ifEmpty {
                                        tr("Mount a Drive folder in Cloud", "挂载云端目录")
                                    },
                                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                                    segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                    selected = isDrive,
                                    showCheckmark = isDrive,
                                    onClick = {
                                        form.sourceKind = if (isDrive) {
                                            ProjectSourceKind.NONE
                                        } else {
                                            ProjectSourceKind.DRIVE_FOLDER
                                        }
                                    },
                                    modifier = Modifier.testTag("source-drive"),
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = SolidGlyphs.Cloud,
                                            slot = if (isDrive) PocketIonAccentSlot.ION_BLUE else PocketIonAccentSlot.NEUTRAL,
                                            iconTint = if (isDrive) null else colors.inkReading,
                                        )
                                    },
                                )
                            }
                        }

                        if (form.sourceKind == ProjectSourceKind.GITHUB_REPO) {
                            if (form.repos.isEmpty()) {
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
                                            imageVector = LineGlyphs.Search,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(style.iconSizes.toolbar),
                                        )
                                        val searchReposHint = tr("Search repositories", "搜索仓库")
                                        BasicTextField(
                                            value = form.repoSearchQuery,
                                            onValueChange = { form.repoSearchQuery = it },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("input-repo-search"),
                                            singleLine = true,
                                            textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                                            cursorBrush = SolidColor(colors.slotIonBlue),
                                            decorationBox = { inner ->
                                                if (form.repoSearchQuery.isEmpty()) {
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
                                    form.shownRepos.forEachIndexed { idx, repo ->
                                        val isSelected = form.selectedRepo?.id == repo.id
                                        PocketIonListRow(
                                            title = repo.fullName,
                                            subtitle = repo.visibilityLabel,
                                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                                            segmentPosition = PocketIonSegmentedPosition.forIndex(idx, form.shownRepos.size),
                                            selected = isSelected,
                                            showCheckmark = isSelected,
                                            onClick = {
                                                if (isSelected) form.selectedRepo = null else form.chooseRepo(repo)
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
                        } else if (form.sourceKind == ProjectSourceKind.DRIVE_FOLDER) {
                            PocketIonOutlinedField(
                                value = form.driveFolderUrl,
                                onValueChange = { form.driveFolderUrl = it },
                                label = tr("Google Drive folder link", "Google Drive 文件夹链接"),
                                modifier = Modifier
                                    .padding(top = spacing.s6)
                                    .testTag("input-drive-url"),
                            )
                        }

                        Text(
                            text = tr(
                                "Connected resources are mounted in your cloud environment. You can skip this and add resources later.",
                                "关联的资源将挂载到云端环境中，也可以直接留空跳过。",
                            ),
                            style = style.typography.bodyMedium,
                            color = colors.inkSecondary,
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
