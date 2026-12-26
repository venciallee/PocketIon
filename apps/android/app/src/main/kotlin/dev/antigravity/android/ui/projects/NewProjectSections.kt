package dev.antigravity.android.ui.projects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import dev.antigravity.android.core.ui.components.PocketIonChoiceMenuItem
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonOutlinedField
import dev.antigravity.android.core.ui.components.PocketIonPageSectionHeader
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.UeWords

internal fun NewProjectForm.hostName(language: AppLanguage): String = host?.displayName ?: UeWords.theComputer(language)

// region Where it runs

internal fun SheetListScope.runsOn(form: NewProjectForm, language: AppLanguage) {
    val targets = form.targets
    if (targets.hasAnyAvailableTarget && targets.onlineHosts.isNotEmpty()) {
        item(key = "runs-on") { PlaceSwitch(form, language) }
        return
    }
    section(title = language.t("Runs on", "运行环境")) {
        item(key = "place") {
            if (targets.hasAnyAvailableTarget) {
                PocketIonListRow(
                    title = UeWords.cloud(language),
                    subtitle = tr("Online · No computer online", "在线 · 没有在线的电脑"),
                    subtitleDot = LocalPocketIonStyle.current.colors.slotEmerald,
                    leadingContent = { PocketIonLeadingIconBox(SolidGlyphs.Cloud, PocketIonAccentSlot.ION_BLUE) },
                    modifier = Modifier.testTag("runtime-cloud"),
                )
            } else {
                PocketIonListRow(
                    title = tr("No computer or Cloud online", "没有在线的电脑或云端"),
                    subtitle = tr("Connect a computer or sign in to Cloud first.", "请先连接电脑或登录云端。"),
                    leadingContent = { PocketIonLeadingIconBox(Icons.Rounded.WifiOff, PocketIonAccentSlot.CORAL) },
                    modifier = Modifier.testTag("banner-no-online-targets"),
                )
            }
        }
    }
}

@Composable
private fun PlaceSwitch(form: NewProjectForm, language: AppLanguage) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s8),
    ) {
        PocketIonPageSectionHeader(title = tr("Runs on", "运行环境"))
        PocketIonSegmentedControl(
            options = listOfNotNull(
                ProjectRuntimeTarget.MAC_BOOK_PRO,
                ProjectRuntimeTarget.CLOUD.takeIf { form.targets.isCloudAvailable },
            ),
            selectedOption = form.place,
            labelFor = { if (it == ProjectRuntimeTarget.CLOUD) UeWords.cloud(language) else form.hostName(language) },
            onSelect = { target ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                form.runOn(target)
            },
            optionTestTag = { if (it == ProjectRuntimeTarget.CLOUD) "runtime-cloud" else "runtime-local" },
            modifier = Modifier.testTag("runtime-segmented-row"),
            stacksLargeText = true,
        )
    }
}

// endregion

internal fun SheetListScope.projectName(form: NewProjectForm, placeholder: String?) {
    item(key = "name") {
        PocketIonOutlinedField(
            value = form.name,
            onValueChange = { form.name = it },
            label = tr("Name", "项目名称"),
            placeholder = placeholder,
            modifier = Modifier.testTag("input-project-name"),
        )
    }
}

// region A folder on the computer

internal fun SheetListScope.folderOnComputer(form: NewProjectForm, language: AppLanguage, onBrowse: () -> Unit) {
    val hostName = form.hostName(language)
    section(title = language.t("Source", "项目来源")) {
        if (form.targets.canSwitchLocalHosts) item(key = "computer") { ComputerRow(form, hostName) }
        item(key = "folder") {
            val folder = form.folder.trim()
            PocketIonListRow(
                title = if (folder.isEmpty()) {
                    tr("Folder on $hostName", "$hostName 上的文件夹")
                } else {
                    RemoteFolderPathUtils.basename(folder)
                },
                subtitle = folder.ifEmpty { tr("Browse directories", "浏览远程目录") },
                showChevron = true,
                onClick = onBrowse,
                leadingContent = { PocketIonLeadingIconBox(SolidGlyphs.Folder, PocketIonAccentSlot.NEUTRAL) },
                modifier = Modifier.testTag("btn-browse-folder"),
            )
        }
    }
    item(key = "folder-path") {
        PocketIonOutlinedField(
            value = form.folder,
            onValueChange = { form.folder = it },
            label = tr("Folder path (optional)", "文件夹路径（可选）"),
            placeholder = tr("/path/to/folder on $hostName", "$hostName 上的目录绝对路径"),
            trailingContent = if (form.folder.isBlank()) null else ({ ClearFolderButton { form.folder = "" } }),
            modifier = Modifier.testTag("input-local-folder-path"),
        )
    }
}

@Composable
private fun ClearFolderButton(onClear: () -> Unit) {
    val style = LocalPocketIonStyle.current
    IconButton(onClick = onClear, modifier = Modifier.testTag("btn-clear-local-folder-path")) {
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = tr("Clear folder path", "清除目录路径"),
            tint = style.colors.inkSecondary,
            modifier = Modifier.size(style.iconSizes.row),
        )
    }
}

@Composable
private fun ComputerRow(form: NewProjectForm, hostName: String) {
    val style = LocalPocketIonStyle.current
    val haptic = LocalHapticFeedback.current
    val hosts = form.targets.onlineHosts
    var isOpen by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        PocketIonListRow(
            title = hostName,
            subtitle = tr("${hosts.size} online devices", "${hosts.size} 台在线设备"),
            onClick = { isOpen = true },
            leadingContent = { PocketIonLeadingIconBox(SolidGlyphs.Laptop, PocketIonAccentSlot.NEUTRAL) },
            trailingContent = {
                Icon(
                    imageVector = LineGlyphs.ChevronDown,
                    contentDescription = tr("Switch online device", "切换在线设备"),
                    tint = style.colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.toolbar),
                )
            },
            modifier = Modifier.testTag("btn-switch-desktop-host"),
        )
        Box(modifier = Modifier.align(Alignment.BottomEnd)) {
            PocketIonDropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
                hosts.forEach { computer ->
                    PocketIonChoiceMenuItem(
                        label = computer.displayName,
                        selected = computer.instanceId == form.host?.instanceId,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            form.runOn(computer)
                            isOpen = false
                        },
                        modifier = Modifier.testTag("host-option-${computer.instanceId}"),
                    )
                }
            }
        }
    }
}

// endregion

// region What Cloud starts from

internal fun SheetListScope.cloudSource(
    form: NewProjectForm,
    repos: List<GitHubRepoItem>,
    language: AppLanguage,
    onConfigure: () -> Unit,
) {
    section(
        title = language.t("Source · Optional", "资源 · 可选"),
        trailing = if (form.source == ProjectSourceKind.NONE) null else ({ ClearSourceButton(form::clearSource) }),
    ) {
        item(key = "github") {
            SourceRow(
                form = form,
                kind = ProjectSourceKind.GITHUB_REPO,
                title = tr("GitHub repository", "GitHub 仓库"),
                subtitle = form.repo?.fullName ?: tr("Clone from GitHub", "从 GitHub 关联仓库"),
                tag = "source-github",
            )
        }
        item(key = "drive") {
            SourceRow(
                form = form,
                kind = ProjectSourceKind.DRIVE_FOLDER,
                title = tr("Google Drive folder", "Google Drive 文件夹"),
                subtitle = form.driveLink.trim().ifEmpty { tr("Mount a Drive folder in Cloud", "挂载云端目录") },
                tag = "source-drive",
            )
        }
    }
    when (form.source) {
        ProjectSourceKind.GITHUB_REPO -> repositories(form, repos, onConfigure)
        ProjectSourceKind.DRIVE_FOLDER -> item(key = "drive-link") {
            PocketIonOutlinedField(
                value = form.driveLink,
                onValueChange = { form.driveLink = it },
                label = tr("Google Drive folder link", "Google Drive 文件夹链接"),
                modifier = Modifier.testTag("input-drive-url"),
            )
        }
        else -> Unit
    }
    item(key = "cloud-note", belongsAbove = true) {
        val style = LocalPocketIonStyle.current
        Text(
            text = tr(
                "Connected resources are mounted in your cloud environment. You can skip this and add resources later.",
                "关联的资源将挂载到云端环境中，也可以直接留空跳过。",
            ),
            style = style.typography.bodyMedium,
            color = style.colors.inkSecondary,
            modifier = Modifier.padding(horizontal = style.spacing.s16),
        )
    }
}

@Composable
private fun ClearSourceButton(onClear: () -> Unit) {
    // Only as high as its word, so that the title doesn't grow when it comes. A touch still has 48.
    Text(
        text = tr("Clear", "清除"),
        style = LocalPocketIonStyle.current.typography.labelLarge,
        color = LocalPocketIonStyle.current.colors.inkReading,
        modifier = Modifier.testTag("btn-clear-resource").clickable(role = Role.Button, onClick = onClear),
    )
}

@Composable
private fun SourceRow(form: NewProjectForm, kind: ProjectSourceKind, title: String, subtitle: String, tag: String) {
    PocketIonListRow(
        title = title,
        subtitle = subtitle,
        selected = form.source == kind,
        onClick = { form.toggle(kind) },
        leadingContent = {
            PocketIonLeadingIconBox(
                icon = if (kind == ProjectSourceKind.GITHUB_REPO) Icons.Rounded.Code else SolidGlyphs.Drive,
                slot = PocketIonAccentSlot.NEUTRAL,
            )
        },
        modifier = Modifier.testTag(tag),
    )
}

private fun SheetListScope.repositories(form: NewProjectForm, repos: List<GitHubRepoItem>, onConfigure: () -> Unit) {
    if (repos.isEmpty()) {
        section(key = "repositories") {
            item(key = "none") {
                PocketIonListRow(
                    title = tr("No GitHub repositories connected", "暂未连接 GitHub 仓库"),
                    subtitle = tr("Configure on GitHub", "前往 GitHub 配置"),
                    showChevron = true,
                    onClick = onConfigure,
                )
            }
        }
        return
    }
    item(key = "repository-search") {
        PocketIonOutlinedField(
            value = form.repoQuery,
            onValueChange = { form.repoQuery = it },
            label = tr("Search repositories", "搜索仓库"),
            modifier = Modifier.testTag("input-repo-search"),
        )
    }
    val typed = form.repoQuery.trim()
    section(key = "repositories") {
        items(repos.filter { it.fullName.contains(typed, ignoreCase = true) }, key = { it.id }) { repo ->
            PocketIonListRow(
                title = repo.fullName,
                subtitle = repo.visibilityLabel,
                selected = form.repo?.id == repo.id,
                onClick = { form.toggle(repo) },
                modifier = Modifier.testTag("repo-row-${repo.id}"),
            )
        }
    }
    item(key = "repository-missing", belongsAbove = true) {
        PocketIonTextActionButton(
            text = tr("Missing a repo? Configure on GitHub", "找不到仓库？前往 GitHub 配置"),
            onClick = onConfigure,
        )
    }
}

// endregion
