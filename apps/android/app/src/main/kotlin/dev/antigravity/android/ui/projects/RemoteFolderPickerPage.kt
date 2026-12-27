package dev.antigravity.android.ui.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmActions
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonDialogText
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetLastRow
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetSkeleton
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.toContentState
import dev.antigravity.android.core.ui.components.toLastRow
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.googleSignInFor
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.SheetListState
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.launch

/** A folder on the computer (`v2-and-folder-picker`), a page of New project. */
@Composable
internal fun RemoteFolderPickerPage(
    coordinator: AntigravityCoreCoordinator,
    hostId: String?,
    hostName: String,
    initialPath: String,
    onSelectFolder: (String) -> Unit,
    onBack: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val haptics = rememberAntigravityHaptics()
    val browser = remember(coordinator, hostId) { RemoteFolderBrowser(coordinator, hostId, hostName, language, haptics) }
    LaunchedEffect(browser) { browser.start(initialPath) }

    val list = SheetListState.of(
        hasRows = browser.hasRead && !browser.isLoading &&
            (browser.parentPath != null || browser.folders.isNotEmpty() || browser.hiddenCount > 0),
        isLoading = browser.isLoading,
        isOffline = false,
        failure = browser.failure,
        what = language.t("load folders", "加载文件夹"),
        computer = hostName,
        language = language,
        isPhoneOffline = !coordinator.isVerificationMode && !connection.isDeviceNetworkReachable,
    )
    val retry: () -> Unit = { scope.launch { browser.retry() } }
    val signIn = googleSignInFor(browser.failure)
    PocketIonSheetPage(
        header = SheetHeader.Title(title = language.t("Choose folder", "选择文件夹"), onBack = onBack),
        modifier = Modifier.testTag("remote-folder-picker-dialog"),
        action = browser.typingAction(language),
        // Without a list the path can still be typed.
        state = if (browser.isTyping) {
            SheetContentState.Content
        } else {
            list.toContentState(
                emptyTitle = language.t("No folders here", "这里没有文件夹"),
                emptyMessage = language.t("You can still use this folder.", "你仍可以使用此文件夹。"),
                onRetry = retry,
                signIn = signIn,
            )
        },
        skeleton = SheetSkeleton(showsSecondLine = false, what = language.t("folders", "文件夹")),
        lastRow = browser.note(language) ?: list.toLastRow(retry, signIn),
        listKey = browser.path,
        tags = SheetTags(
            action = "btn-manual-path-toggle",
            empty = "folder-picker-empty-state",
            failed = "folder-picker-error-state",
            retry = "btn-retry-folder-picker",
        ),
        pinned = {
            ChooseFolderBar(
                place = "${ComputerWords.label(hostName, language)} · ${browser.chosenPath}",
                problem = browser.problem,
                enabled = browser.canChoose,
                isWorking = browser.pathCheck == PathCheck.USE_THIS_FOLDER,
                onChoose = { scope.launch { browser.choose()?.let(onSelectFolder) } },
            )
            browser.missingPath?.let { missing ->
                MissingFolderDialog(
                    path = missing,
                    onCreate = { scope.launch { browser.makeMissing()?.let(onSelectFolder) } },
                    onDismiss = browser::forgetMissing,
                )
            }
        },
    ) {
        if (browser.isTyping) {
            item(key = "path") { TypedPathRow(browser, onGo = { scope.launch { browser.openTyped()?.let(onSelectFolder) } }) }
        } else {
            folderCrumbs(
                labels = browser.crumbs.map { it.label },
                tag = "folder-picker-breadcrumbs",
                itemTag = { "breadcrumb-$it" },
                onOpen = { index -> scope.launch { browser.load(browser.crumbs[index].path) } },
            )
        }
        if (browser.hasRead && !browser.isUnsupported) {
            section(key = "new") {
                item(key = "new") { NewFolderRow(browser) { name -> scope.launch { browser.makeFolder(name) } } }
            }
            folders(browser) { scope.launch { browser.load(it) } }
        }
    }
}

/** The one button beside the title: a path can be typed, or no longer. */
private fun RemoteFolderBrowser.typingAction(language: AppLanguage): SheetAction? = when {
    isUnsupported -> null
    isTyping -> SheetAction(
        text = language.t("Cancel manual path", "关闭手动输入"),
        icon = LineGlyphs.Close,
        onClick = this::stopTyping,
    )
    else -> SheetAction(
        text = language.t("Enter path manually", "手动输入路径"),
        icon = LineGlyphs.Edit,
        onClick = this::startTyping,
    )
}

private fun RemoteFolderBrowser.note(language: AppLanguage): SheetLastRow? = when {
    isUnsupported -> SheetLastRow.Note(UeWords.cantBrowseFolders(language))
    hasRead && !isLoading && failure == null && folders.isEmpty() ->
        SheetLastRow.Note(language.t("No folders here", "这里没有文件夹"))
    else -> null
}

private fun SheetListScope.folders(browser: RemoteFolderBrowser, onOpen: (String) -> Unit) {
    section(key = "folders") {
        browser.parentPath?.let { parent ->
            item(key = "parent") {
                PocketIonListRow(
                    title = "..",
                    subtitle = tr("Folder above", "上一级文件夹"),
                    onClick = { onOpen(parent) },
                    leadingContent = { PocketIonLeadingIconBox(Icons.Rounded.ArrowUpward, PocketIonAccentSlot.NEUTRAL) },
                    modifier = Modifier.testTag("row-parent-folder"),
                )
            }
        }
        items(browser.folders, key = { it.path }) { folder ->
            PocketIonListRow(
                title = folder.name,
                showChevron = true,
                onClick = { onOpen(folder.path) },
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = SolidGlyphs.Folder,
                        slot = PocketIonAccentSlot.NEUTRAL,
                        iconTint = if (folder.isHidden) LocalPocketIonStyle.current.colors.inkMuted else null,
                    )
                },
                modifier = Modifier.testTag("folder-row-${folder.name}"),
            )
        }
    }
    section(key = "hidden") {
        item(key = "hidden") {
            val haptics = rememberAntigravityHaptics()
            val hidden = browser.hiddenCount
            PocketIonListRow(
                title = tr("Show hidden folders", "显示隐藏文件夹"),
                subtitle = tr("$hidden hidden in this folder", "此文件夹含 $hidden 个隐藏项").takeIf { hidden > 0 },
                onClick = {
                    haptics.changed(!browser.showsHidden)
                    browser.showsHidden = !browser.showsHidden
                },
                leadingContent = { PocketIonLeadingIconBox(SolidGlyphs.Eye, PocketIonAccentSlot.NEUTRAL) },
                trailingContent = {
                    PocketIonSwitch(
                        checked = browser.showsHidden,
                        onCheckedChange = { browser.showsHidden = it },
                        modifier = Modifier.testTag("btn-toggle-hidden-folders"),
                    )
                },
            )
        }
    }
}

@Composable
private fun NewFolderRow(browser: RemoteFolderBrowser, onCreate: (String) -> Unit) {
    var asksForName by remember { mutableStateOf(false) }
    PocketIonListRow(
        title = tr("New folder", "新建文件夹"),
        enabled = browser.canMakeFolder,
        onClick = { asksForName = true },
        leadingContent = { PocketIonLeadingIconBox(Icons.Rounded.CreateNewFolder, PocketIonAccentSlot.NEUTRAL) },
        modifier = Modifier.testTag("btn-new-folder"),
    )
    // Over the sheet, so composed in it.
    if (asksForName) {
        NewFolderDialog(
            parent = browser.path.ifEmpty { "/" },
            onCreate = { name ->
                asksForName = false
                onCreate(name)
            },
            onDismiss = { asksForName = false },
        )
    }
}

@Composable
private fun TypedPathRow(browser: RemoteFolderBrowser, onGo: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(style.spacing.s8)) {
        OutlinedTextField(
            value = browser.typedPath,
            onValueChange = { browser.typedPath = it },
            placeholder = {
                Text(text = tr("/path/to/folder", "输入文件夹的完整路径"), style = style.typography.mono14, color = colors.inkMuted)
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onGo() }),
            shape = RoundedCornerShape(style.radii.md12),
            textStyle = style.typography.mono14.copy(color = colors.inkReading),
            colors = folderFieldColors(),
            modifier = Modifier.weight(1f).testTag("input-folder-picker-manual-path"),
        )
        PocketIonTextActionButton(
            text = tr("Go", "前往"),
            onClick = onGo,
            enabled = browser.typedPath.isNotBlank() && !browser.isWorking,
            isLoading = browser.pathCheck == PathCheck.GO,
            modifier = Modifier.testTag("btn-folder-picker-go"),
        )
    }
}

@Composable
private fun folderFieldColors() = LocalPocketIonStyle.current.colors.let { colors ->
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedBorderColor = colors.slotIonBlue,
        unfocusedBorderColor = colors.cardBorder,
        focusedLabelColor = colors.slotIonBlue,
        unfocusedLabelColor = colors.inkSecondary,
        focusedTextColor = colors.inkReading,
        unfocusedTextColor = colors.inkReading,
        cursorColor = colors.slotIonBlue,
    )
}

@Composable
private fun ChooseFolderBar(place: String, problem: String?, enabled: Boolean, isWorking: Boolean, onChoose: () -> Unit) {
    val style = LocalPocketIonStyle.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(style.spacing.s10)) {
        Text(
            text = place,
            style = style.typography.mono12,
            color = style.colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = style.spacing.s4),
        )
        if (problem != null) {
            Text(
                text = problem,
                style = style.typography.bodySmall,
                color = style.colors.slotCoralText,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag("folder-picker-inline-error"),
            )
        }
        PocketIonPrimaryButton(
            text = tr("Use this folder", "使用此文件夹"),
            onClick = onChoose,
            enabled = enabled,
            isLoading = isWorking,
            size = PocketIonButtonSize.MEDIUM_56,
            modifier = Modifier.fillMaxWidth().testTag("btn-confirm-select-folder"),
        )
    }
}

@Composable
private fun NewFolderDialog(parent: String, onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    val style = LocalPocketIonStyle.current
    var typed by remember { mutableStateOf("") }
    val name = typed.trim()
    fun create() {
        if (name.isNotEmpty()) onCreate(name)
    }
    PocketIonModalDialog(
        title = tr("New folder", "新建文件夹"),
        onDismiss = onDismiss,
        actions = {
            PocketIonConfirmActions(
                confirmText = tr("Create", "创建"),
                onConfirm = ::create,
                onDismiss = onDismiss,
                isConfirmEnabled = name.isNotEmpty(),
                confirmTestTag = "btn-confirm-create-folder",
            )
        },
        body = {
            PocketIonDialogText(tr("Create a new folder inside $parent.", "将在 $parent 下创建新文件夹。"))
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                label = { Text(tr("Folder name", "文件夹名称")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { create() }),
                shape = RoundedCornerShape(style.radii.md12),
                colors = folderFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("input-new-folder-name"),
            )
        },
    )
}

@Composable
private fun MissingFolderDialog(path: String, onCreate: () -> Unit, onDismiss: () -> Unit) {
    val name = RemoteFolderPathUtils.basename(path)
    PocketIonConfirmDialog(
        title = tr("Create folder?", "创建该文件夹？"),
        message = tr(
            "The folder “$name” does not exist at $path. Create it now?",
            "文件夹“$name”不存在（$path），是否立即创建？",
        ),
        confirmText = tr("Create and select", "创建并选择"),
        onConfirm = onCreate,
        onDismiss = onDismiss,
    )
}
