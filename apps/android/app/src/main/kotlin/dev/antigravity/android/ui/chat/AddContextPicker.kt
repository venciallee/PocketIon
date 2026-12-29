package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetSkeleton
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.TimedLine
import dev.antigravity.android.core.ui.components.toContentState
import dev.antigravity.android.core.ui.components.toLastRow
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.googleSignInFor
import dev.antigravity.android.ui.projects.folderCrumbs
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.ComposerNameRef
import dev.antigravity.shared.model.SheetListState
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.WorkspaceFileSearchItem

private val PickMarkSize = 24.dp
private val PickMarkLine = 1.5.dp

/**
 * Files or folders of the project, a page of Add Context. Folders open here, too: Back goes to the folder above first, and
 * from the project's own folder to the sheet's first page. Typing searches the whole project.
 */
@Composable
internal fun AddContextPickerPage(
    coordinator: AntigravityCoreCoordinator,
    place: AddContextPlace,
    category: ContextCandidateCategory,
    onInsertInlineNames: ((List<ComposerNameRef>) -> Unit)? = null,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val browser = remember(coordinator, category, place.workspaceUri) { ContextBrowser(coordinator, category, language) }
    val sync by coordinator.syncState.collectAsStateWithLifecycle()
    val workspace by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val root = remember(browser, browser.pickedRoot, place, sync.workspaces, workspace.projects) { browser.rootOf(place) }
    LaunchedEffect(browser, root, browser.path, browser.query, place, browser.retries) { browser.load(place, root) }

    val listing = browser.listing(root, place)
    val failure = browser.failure(connection)
    val signIn = googleSignInFor(failure)
    val found = if (browser.isBrowsing) emptyList() else rememberCandidates(coordinator, browser, root.ifBlank { place.workspaceUri })
    val list = SheetListState.of(
        hasRows = found.isNotEmpty() || !listing.isEmpty,
        isLoading = browser.isLoading,
        isOffline = !place.isComputerOnline,
        failure = failure,
        what = if (category == ContextCandidateCategory.FOLDER) {
            tr("load folders", "加载文件夹")
        } else {
            tr("load files", "加载文件")
        },
        computer = place.computer,
        language = language,
        isPhoneOffline = !coordinator.isVerificationMode && !connection.isDeviceNetworkReachable,
    )
    val words = browser.emptyWords(place.computer, hasFoldersAbove = browser.crumbs(root, language).isNotEmpty(), language)
    // The folder itself can still be attached.
    val state = if (list.body == SheetListState.Body.Empty && listing.here != null) {
        SheetContentState.Content
    } else {
        list.toContentState(words.first, words.second, browser::retry, signIn = signIn)
    }
    PocketIonSheetPage(
        header = SheetHeader.Search(
            query = browser.query,
            onQueryChange = browser::search,
            placeholder = placeholder(category, language),
            onBack = { if (!browser.goUp(root)) onBack() },
        ),
        modifier = Modifier.testTag("add-context-picker-sheet"),
        state = state,
        skeleton = SheetSkeleton(
            showsSecondLine = false,
            what = if (category == ContextCandidateCategory.FOLDER) tr("folders", "文件夹") else tr("files", "文件"),
        ),
        lastRow = list.toLastRow(browser::retry, signIn),
        listKey = browser.path,
        tags = pickerTags(isUnsupported = browser.isUnsupported),
        pinned = {
            val count = browser.pickedCount(workspace.contextCandidates)
            PocketIonPrimaryButton(
                text = if (count == 0) {
                    tr("Add to message", "添加到消息")
                } else {
                    UeWords.addToMessage(count, LocalAppLanguage.current)
                },
                enabled = count > 0,
                onClick = {
                    browser.addPicked(
                        workspaceUri = root.ifBlank { place.workspaceUri },
                        isNewConversation = place.isNewConversation,
                        onInsertInlineNames = onInsertInlineNames,
                    )
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().testTag("btn-add-context-apply"),
            )
        },
    ) {
        crumbs(browser, root, language)
        currentFolder(browser, listing)
        if (browser.isBrowsing) folderRows(browser, listing, root) else foundRows(browser, found)
    }
}

private fun placeholder(category: ContextCandidateCategory, language: AppLanguage): String = when (category) {
    ContextCandidateCategory.FILES -> language.t("Search files", "搜索文件")
    ContextCandidateCategory.FOLDER -> language.t("Search folders", "搜索文件夹")
    ContextCandidateCategory.MENTIONS -> language.t("Search conversations and rules", "搜索对话和规则")
    else -> language.t("Search", "搜索")
}

private fun pickerTags(isUnsupported: Boolean) = SheetTags(
    back = "btn-add-context-back",
    searchField = "input-context-search",
    empty = if (isUnsupported) "ctx-workspace-unsupported-banner" else "ctx-workspace-empty-state",
    failed = "ctx-workspace-error-banner",
    retry = "btn-ctx-workspace-retry",
    lastRow = "ctx-workspace-error-banner",
    lastRowRetry = "btn-ctx-workspace-retry",
)

/** Everything that can be mentioned and matches what was typed, of this page's kind. */
@Composable
private fun rememberCandidates(
    coordinator: AntigravityCoreCoordinator,
    browser: ContextBrowser,
    workspaceUri: String,
): List<ContextCandidateItem> {
    val sync by coordinator.syncState.collectAsStateWithLifecycle()
    val settings by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val workspace by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    return remember(
        browser,
        browser.query,
        browser.found,
        workspace.contextCandidates,
        sync.summaries,
        sync.workspaces,
        settings.customizations,
        workspaceUri,
    ) { browser.candidates(workspaceUri, samples = workspace.contextCandidates) }
}

private fun SheetListScope.crumbs(browser: ContextBrowser, root: String, language: AppLanguage) {
    val crumbs = browser.crumbs(root, language)
    folderCrumbs(
        labels = crumbs.map { it.label },
        tag = "ctx-dir-breadcrumbs",
        itemTag = { "ctx-dir-breadcrumb-$it" },
        onOpen = { browser.goTo(crumbs[it]) },
    )
}

/** With folders the one that is open can be attached, too, whatever is in it. */
private fun SheetListScope.currentFolder(browser: ContextBrowser, listing: ContextListing) {
    val here = listing.here ?: return
    section(key = "here") {
        item(key = "folder") {
            PickRow(browser, here, title = tr("This folder", "当前文件夹"), tag = "btn-ctx-select-current-folder")
        }
    }
    if (listing.isEmpty && !browser.isLoading) {
        item(key = "no-folders", belongsAbove = true) {
            val style = LocalPocketIonStyle.current
            Text(
                text = tr("No folders in it", "其中没有文件夹"),
                style = style.typography.bodyMedium,
                color = style.colors.inkSecondary,
                modifier = Modifier.padding(horizontal = style.spacing.s16).testTag("ctx-workspace-empty-state"),
            )
        }
    }
}

private fun SheetListScope.folderRows(browser: ContextBrowser, listing: ContextListing, root: String) {
    section(key = "listing") {
        items(listing.folders, key = { "dir:${it.path}" }) { folder ->
            if (browser.category == ContextCandidateCategory.FILES) {
                OpenFolderRow(folder) { browser.open(folder, root) }
            } else {
                val item = browser.candidateOf(folder, root)
                val name = folder.folderName
                PickRow(browser, item, title = name) {
                    PocketIonTopBarIconButton(
                        icon = LineGlyphs.ChevronRight,
                        contentDescription = tr("Open $name", "打开 $name"),
                        onClick = { browser.open(folder, root) },
                        tint = LocalPocketIonStyle.current.colors.inkMuted,
                        iconSize = LocalPocketIonStyle.current.iconSizes.row,
                        modifier = Modifier.testTag("btn-ctx-open-dir-${item.id}"),
                    )
                }
            }
        }
        items(listing.files, key = { "file:${it.path}" }) { file -> PickRow(browser, browser.candidateOf(file, root)) }
    }
}

private fun SheetListScope.foundRows(browser: ContextBrowser, found: List<ContextCandidateItem>) {
    section(key = "found") {
        items(found, key = { it.id }) { item ->
            PickRow(browser, item, iconPath = item.subtitle.ifBlank { item.title }, showsSubtitle = true)
        }
    }
}

internal val WorkspaceFileSearchItem.folderName: String
    get() = displayName.trimEnd('/').ifBlank { displayName }

@Composable
private fun OpenFolderRow(folder: WorkspaceFileSearchItem, onOpen: () -> Unit) {
    PocketIonListRow(
        title = folder.folderName,
        showChevron = true,
        onClick = onOpen,
        leadingContent = { ContextFileIcon(folder.folderName, isFolder = true) },
        modifier = Modifier.testTag("ctx-dir-${folder.path}"),
    )
}

/** A tap picks it or takes it back. [trailing] is one more thing that can be done with it. */
@Composable
private fun PickRow(
    browser: ContextBrowser,
    item: ContextCandidateItem,
    title: String = item.title,
    tag: String = "context-candidate-${item.id}",
    iconPath: String = item.title,
    showsSubtitle: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberAntigravityHaptics()
    val isPicked = browser.isPicked(item)
    val isFolder = item.category == ContextCandidateCategory.FOLDER
    PocketIonListRow(
        title = title,
        subtitleContent = if (showsSubtitle && (item.subtitle.isNotBlank() || item.updatedAtEpochMs > 0L)) {
            { ContextCandidateSubtitle(item) }
        } else {
            null
        },
        selected = isPicked,
        showCheckmark = false,
        onClick = {
            haptics.changed(!isPicked)
            browser.toggle(item)
        },
        leadingContent = if (isFolder || item.category == ContextCandidateCategory.FILES) {
            { ContextFileIcon(iconPath, isFolder) }
        } else {
            null
        },
        trailingContent = {
            PickMark(isPicked)
            trailing?.invoke()
        },
        modifier = Modifier
            .testTag(tag)
            .semantics {
                role = Role.Checkbox
                toggleableState = if (isPicked) ToggleableState.On else ToggleableState.Off
            },
    )
}

@Composable
private fun ContextFileIcon(path: String, isFolder: Boolean) {
    AntigravityFileIcon(path = path, isDirectory = isFolder, container = AntigravityFileIconContainer.ANDROID_ROW_BOX)
}

/** Round, because more than one can be picked. */
@Composable
private fun PickMark(isPicked: Boolean) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Surface(
        shape = CircleShape,
        color = if (isPicked) colors.monochromeCtaBackground else Color.Transparent,
        border = if (isPicked) null else BorderStroke(PickMarkLine, colors.inkMuted),
        modifier = Modifier.size(PickMarkSize),
    ) {
        if (isPicked) {
            Box(contentAlignment = Alignment.Center) {
                Icon(LineGlyphs.Tick, null, Modifier.size(style.iconSizes.badge), colors.monochromeCtaForeground)
            }
        }
    }
}

/** The project and, for a conversation, how long ago it changed. */
@Composable
internal fun ContextCandidateSubtitle(item: ContextCandidateItem) {
    val style = LocalPocketIonStyle.current
    val now = LocalPageNow.current
    val lang = LocalAppLanguage.current
    val shown = now.after(item.subtitle, item.updatedAtEpochMs, lang)
    if (shown.isBlank()) return
    val spoken = now.spokenAfter(item.subtitle, item.updatedAtEpochMs, lang)
    if (spoken == null) {
        Text(
            text = shown,
            style = style.typography.bodyMedium,
            color = style.colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    } else {
        TimedLine(
            text = shown,
            spoken = spoken,
            style = style.typography.bodyMedium,
            color = style.colors.inkSecondary,
        )
    }
}

private fun ContextBrowser.emptyWords(computer: String, hasFoldersAbove: Boolean, language: AppLanguage): Pair<String, String?> {
    val typed = query.trim()
    return when {
        isUnsupported -> Pair(
            language.t("This computer can’t search files yet", "这台电脑还不能搜索文件"),
            ComputerWords.fill(
                language.t("Update Antigravity on {name}, then try again.", "请更新 {name} 上的 Antigravity 后再试。"),
                computer,
                language,
            ),
        )
        typed.isNotEmpty() -> UeWords.noMatches(typed, language) to language.t("Try another word.", "换个词试试。")
        category == ContextCandidateCategory.FOLDER -> Pair(
            language.t("No folders here", "这里没有文件夹"),
            language.t("Folders of the project show up here.", "项目中的文件夹会出现在这里。"),
        )
        category == ContextCandidateCategory.FILES -> Pair(
            language.t("This folder is empty", "此文件夹为空"),
            if (hasFoldersAbove) {
                UeWords.pickAnotherFolderAbove(language)
            } else {
                language.t("Files in it show up here.", "其中的文件会出现在这里。")
            },
        )
        else -> language.t("Nothing to add here", "这里没有可添加的内容") to null
    }
}
