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
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStateCardPlace
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.UeWords

/** For a row or a title. A sentence takes the name with [ComputerWords.fill]. */
internal fun NewProjectForm.hostLabel(language: AppLanguage): String = ComputerWords.label(host?.displayName, language)

// region Where it runs

internal fun SheetListScope.runsOn(form: NewProjectForm, language: AppLanguage) {
    val targets = form.targets
    if (!targets.hasAnyAvailableTarget || targets.onlineHosts.isNotEmpty()) {
        item(key = "runs-on") { if (targets.hasAnyAvailableTarget) PlaceSwitch(form, language) else NowhereToRun() }
        return
    }
    section(title = language.t("Runs on", "运行环境")) {
        item(key = "place") {
            PocketIonListRow(
                title = UeWords.cloud(language),
                subtitle = tr("Online · No computer online", "在线 · 没有在线的电脑"),
                subtitleDot = LocalPocketIonStyle.current.colors.slotEmerald,
                leadingContent = { PocketIonLeadingIconBox(SolidGlyphs.Cloud, PocketIonAccentSlot.ION_BLUE) },
                modifier = Modifier.testTag("runtime-cloud"),
            )
        }
    }
}

@Composable
private fun NowhereToRun() {
    Column(modifier = Modifier.fillMaxWidth()) {
        PocketIonPageSectionHeader(title = tr("Runs on", "运行环境"))
        PocketIonStateCard(
            title = tr("No computer is online", "没有在线的电脑"),
            subtitle = tr("Turn one on, or sign in to Cloud.", "请打开一台电脑，或登录云端。"),
            place = PocketIonStateCardPlace.SHEET,
            modifier = Modifier.testTag("banner-no-online-targets"),
        )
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
            labelFor = { if (it == ProjectRuntimeTarget.CLOUD) UeWords.cloud(language) else form.hostLabel(language) },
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
    val hostName = form.host?.displayName
    section(title = language.t("Source", "来源")) {
        if (form.targets.canSwitchLocalHosts) item(key = "computer") { ComputerRow(form, language) }
        item(key = "folder") {
            val folder = form.folder.trim()
            PocketIonListRow(
                title = if (folder.isEmpty()) {
                    ComputerWords.fill(tr("Folder on {name}", "{name} 上的文件夹"), hostName, language)
                } else {
                    RemoteFolderPathUtils.basename(folder)
                },
                subtitle = folder.ifEmpty { tr("Browse folders", "浏览文件夹") },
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
            placeholder = ComputerWords.fill(
                tr("/path/to/folder on {name}", "{name} 上的文件夹完整路径"),
                hostName,
                language,
            ),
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
            contentDescription = tr("Clear folder path", "清除文件夹路径"),
            tint = style.colors.inkSecondary,
            modifier = Modifier.size(style.iconSizes.row),
        )
    }
}

@Composable
private fun ComputerRow(form: NewProjectForm, language: AppLanguage) {
    val style = LocalPocketIonStyle.current
    val haptic = LocalHapticFeedback.current
    val hosts = form.targets.onlineHosts
    var isOpen by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        PocketIonListRow(
            title = form.hostLabel(language),
            subtitle = tr("${hosts.size} computers online", "${hosts.size} 台电脑在线"),
            onClick = { isOpen = true },
            leadingContent = { PocketIonLeadingIconBox(SolidGlyphs.Laptop, PocketIonAccentSlot.NEUTRAL) },
            trailingContent = {
                Icon(
                    imageVector = LineGlyphs.ChevronDown,
                    contentDescription = UeWords.pickAnotherComputer(language),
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
                        label = ComputerWords.label(computer.displayName, language),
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
        title = UeWords.sourceOptional(language),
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
                subtitle = form.driveLink.trim().ifEmpty { UeWords.mountDrive(language) },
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
                    title = UeWords.noRepositories(LocalAppLanguage.current),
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
