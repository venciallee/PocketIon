package dev.antigravity.android.ui.chat

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Terminal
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonHostLabel
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetLastRow
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.isLargeText
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.icons.toAccentSlot
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerNameRef
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.localizedTitle
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val BROWSER_COMMAND = "/browser"
private const val MENTION_TOKEN = "@"
private const val DRIVE_TOKEN = "@drive:"
private const val MAX_PHOTOS = 5
private val TileHeight = 64.dp

/** What was opened from the first page, in the same sheet. */
private sealed interface AddContextPage {
    data class Picker(val category: ContextCandidateCategory) : AddContextPage
    data object Permission : AddContextPage
}

/**
 * What to put next to a message (`v2-and-add-context`): something from this phone, from the project, or a command, and what
 * the agent may do on its own. A row says what its tap does. Files, folders and the permission open in the same sheet.
 *
 * @param actionScope outlives the sheet, so that closing it doesn't stop a permission on its way to the computer.
 */
@Composable
fun AddContextSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    isCloudSessionOverride: Boolean? = null,
    isNewConversationContext: Boolean = false,
    workspaceUriOverride: String? = null,
    instanceUuidOverride: String? = null,
    onInsertInlineNames: ((List<ComposerNameRef>) -> Unit)? = null,
    onTriggerMentions: ((String) -> Unit)? = null,
    onTriggerActions: (() -> Unit)? = null,
    onActivateBrowserWorkflow: (() -> Unit)? = null,
    onOpenDriveSetup: (() -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
    actionScope: CoroutineScope? = null,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeCascadeId by remember(coordinator) {
        coordinator.chatState.map { it.activeCascadeId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.activeCascadeId })
    val sync by coordinator.syncState.collectAsStateWithLifecycle()
    // A new conversation begins in the project chosen on Home, not in that of the last conversation.
    val conversation = remember(sync.summaries, activeCascadeId, isNewConversationContext) {
        if (isNewConversationContext) null else sync.summaries.firstOrNull { it.cascadeId == activeCascadeId }
    }
    val place = rememberAddContextPlace(
        coordinator = coordinator,
        conversation = conversation,
        workspaceUriOverride = workspaceUriOverride,
        isCloudOverride = isCloudSessionOverride,
        instanceUuidOverride = instanceUuidOverride,
        isNewConversation = isNewConversationContext,
    )
    val permissionTarget = PermissionTarget(
        isRemote = place.isCloud,
        isGlobal = isNewConversationContext,
        cascadeId = activeCascadeId.takeIf { it.isNotBlank() && !isNewConversationContext },
    )
    var page by remember { mutableStateOf<AddContextPage?>(null) }
    val firstFolder = rememberFirstFolder(coordinator, place)

    fun addFromPhone(uris: List<Uri>, preferImageKind: Boolean) {
        if (uris.isEmpty()) return
        scope.launch {
            coordinator.addFromPhone(context, uris, preferImageKind)
            onDismiss()
        }
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxItems = MAX_PHOTOS)) {
        addFromPhone(it, preferImageKind = true)
    }
    val phoneFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        addFromPhone(it, preferImageKind = false)
    }
    val actions = AddContextActions(
        coordinator = coordinator,
        isNewConversation = isNewConversationContext,
        onDismiss = onDismiss,
        onTriggerMentions = onTriggerMentions,
        onTriggerActions = onTriggerActions,
        onActivateBrowserWorkflow = onActivateBrowserWorkflow,
        onOpenDriveSetup = onOpenDriveSetup,
        onOpen = { page = it },
    )
    val rows = rememberAddContextRows(coordinator, place, actions)
    val preset = rememberActivePreset(coordinator, permissionTarget, conversation)

    Box(modifier = modifier) {
        PocketIonModalSheet(
            kind = SheetKind.Short,
            header = SheetHeader.Title(language.t("Add context", "添加上下文")),
            onDismiss = onDismiss,
            modifier = Modifier.testTag("add-context-popover"),
            lastRow = firstFolder.lastRow(language),
            isPageShort = page == AddContextPage.Permission,
            page = page?.let { opened ->
                {
                    when (opened) {
                        is AddContextPage.Picker -> AddContextPickerPage(
                            coordinator = coordinator,
                            place = place,
                            category = opened.category,
                            onInsertInlineNames = onInsertInlineNames,
                            onBack = { page = null },
                            onDismiss = onDismiss,
                        )
                        AddContextPage.Permission -> PermissionsPage(
                            coordinator = coordinator,
                            target = permissionTarget,
                            actionScope = actionScope,
                            onBack = { page = null },
                            onDismiss = onDismiss,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                }
            },
        ) {
            item(key = "phone") {
                PhoneTiles(
                    onPhotos = {
                        photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onFiles = { phoneFiles.launch(arrayOf("image/*", "application/pdf", "*/*")) },
                )
            }
            projectAndTools(place, rows, language)
            section(
                title = if (isNewConversationContext) {
                    language.t("New conversations", "新对话")
                } else {
                    language.t("This conversation", "当前对话")
                },
                key = "conversation",
            ) {
                item(key = "permission") { PermissionRow(preset) { page = AddContextPage.Permission } }
            }
        }
    }
}

// region Where it comes from

@Composable
private fun rememberAddContextPlace(
    coordinator: AntigravityCoreCoordinator,
    conversation: CascadeSummary?,
    workspaceUriOverride: String?,
    isCloudOverride: Boolean?,
    instanceUuidOverride: String?,
    isNewConversation: Boolean = false,
): AddContextPlace {
    val workspace by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val project = remember(workspace.selectedProjectId, workspace.projects) {
        workspace.projects.firstOrNull { !it.isNoProject && it.id == workspace.selectedProjectId }
            ?.takeUnless { AntigravityCloudDetector.isNoProjectSlug(workspace.selectedProjectId) }
    }
    val workspaceUri = workspaceUriOverride?.takeIf { it.isNotBlank() }
        ?: conversation?.workspaceUri?.takeIf { it.isNotBlank() }
        ?: project?.workspaceUri.orEmpty()
    val instanceUuid = instanceUuidOverride?.takeIf { it.isNotBlank() }
        ?: conversation?.originInstanceUuid?.takeIf { it.isNotBlank() }
        ?: project?.originInstanceUuid?.takeIf { it.isNotBlank() }
        ?: (connection.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
    val computer = connection.knownHosts.firstOrNull { it.instanceId == instanceUuid }?.hostname?.takeIf { it.isNotBlank() }
        ?: connection.activeHost?.hostname.orEmpty()
    return AddContextPlace(
        workspaceUri = workspaceUri,
        isCloud = isCloudOverride
            ?: conversation?.isCloud
            ?: project?.let { it.runtime == ProjectRuntimeTarget.CLOUD }
            ?: (connection.selectedHostScope is AgentsHostFilterScope.AntigravityCloud),
        instanceUuid = instanceUuid,
        computer = computer,
        isComputerOnline = coordinator.isVerificationMode ||
            connection.isLocalHostOnline(instanceUuid ?: connection.activeHost?.instanceId.orEmpty(), computer),
        project = workspace.projects.firstOrNull { it.workspaceUri == workspaceUri && !it.isNoProject }?.name
            ?: workspaceUri.takeIf { it.isNotBlank() }?.let(RemoteFolderPathUtils::basename).orEmpty(),
        isNewConversation = isNewConversation,
    )
}

/** The project's first folder is on its way before anybody taps Project files. */
private class FirstFolder(val failure: Exception?, val retry: () -> Unit) {
    fun lastRow(language: AppLanguage): SheetLastRow? = failure?.let {
        SheetLastRow.Failed(UeWords.couldnt(language.t("load project files", "加载项目文件"), language), onRetry = retry)
    }
}

@Composable
private fun rememberFirstFolder(coordinator: AntigravityCoreCoordinator, place: AddContextPlace): FirstFolder {
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val sync by coordinator.syncState.collectAsStateWithLifecycle()
    val workspace by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    var failure by remember(place) { mutableStateOf<Exception?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(place, connection.isConnected, sync.workspaces, workspace.projects, tries) {
        if (coordinator.isVerificationMode || place.isCloud || !connection.isConnected) return@LaunchedEffect
        val root = coordinator.resolveWorkspaceBrowseRootUri(place.workspaceUri, place.instanceUuid)
        if (root.isNullOrBlank()) return@LaunchedEffect
        failure = try {
            coordinator.browseWorkspaceDirectoryForMention(
                directoryPath = "",
                workspaceRootUri = root,
                isCloudSession = false,
                instanceUuidOverride = place.instanceUuid,
                forceRefresh = false,
            )
            null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("AddContext", "The project's first folder didn't come", error)
            error
        }
    }
    return FirstFolder(failure) { tries += 1 }
}

private suspend fun AntigravityCoreCoordinator.addFromPhone(context: Context, uris: List<Uri>, preferImageKind: Boolean) {
    val store = workspaceStore
    val loaded = loadMediaAttachments(
        context = context,
        uris = uris,
        existing = store.state.value.attachedComposerChips,
        preferImageKind = preferImageKind,
    )
    loaded.chips.forEach(store::addComposerChip)
    store.setComposerChips(rebalanceInlineImageChipsIfNeeded(store.state.value.attachedComposerChips))
    if (loaded.failedNames.isNotEmpty()) {
        postActionFeedback(ActionFeedback.failedAttachments(id = UUID.randomUUID().toString(), names = loaded.failedNames))
    }
}

// endregion

// region Rows

private data class AddContextRow(
    val icon: ImageVector,
    val slot: PocketIonAccentSlot,
    val title: String,
    val subtitle: String,
    val tag: String,
    /** Something opens. Without it the tap adds to the message, and a check says when it has. */
    val opens: Boolean = true,
    val isAdded: Boolean = false,
    val onClick: () -> Unit,
)

/** What a tap does. Without a callback the message's own draft is changed. */
private class AddContextActions(
    private val coordinator: AntigravityCoreCoordinator,
    private val isNewConversation: Boolean,
    private val onDismiss: () -> Unit,
    private val onTriggerMentions: ((String) -> Unit)?,
    private val onTriggerActions: (() -> Unit)?,
    private val onActivateBrowserWorkflow: (() -> Unit)?,
    private val onOpenDriveSetup: (() -> Unit)?,
    private val onOpen: (AddContextPage) -> Unit,
) {
    fun browse(category: ContextCandidateCategory) = onOpen(AddContextPage.Picker(category))

    /** The demo has its own list. Otherwise the message's `@` list opens over the composer. */
    fun mention() = if (coordinator.isVerificationMode) browse(ContextCandidateCategory.MENTIONS) else trigger(MENTION_TOKEN)

    fun searchDrive() = when {
        !coordinator.isVerificationMode -> trigger(DRIVE_TOKEN)
        onOpenDriveSetup != null -> {
            // First this one goes: a route's own dismissal would take the page that opens back again.
            onDismiss()
            onOpenDriveSetup.invoke()
        }
        else -> browse(ContextCandidateCategory.DRIVE)
    }

    fun runCommand() {
        if (onTriggerActions != null) {
            onTriggerActions.invoke()
        } else {
            val base = if (isNewConversation) coordinator.chatState.value.homeDraft else coordinator.chatState.value.draft
            val snap = base.toInlineTextSnapshot()
            val needsSpace = snap.text.isNotEmpty() && !snap.text.last().isWhitespace()
            val res = ComposerDraft.insertingTextInInlineText(snap, snap.text.length, if (needsSpace) " /" else "/")
            if (isNewConversation) coordinator.chatStore.setHomeDraft(res.draft) else coordinator.chatStore.setDraft(res.draft)
        }
        onDismiss()
    }

    fun useBrowser() {
        if (onActivateBrowserWorkflow != null) {
            onActivateBrowserWorkflow.invoke()
        } else {
            val ref = ComposerNameRef.fromCommandToken(BROWSER_COMMAND, coordinator.knownCommands())
                ?: ComposerNameRef(
                    kind = dev.antigravity.shared.model.PromptCapsuleKind.SLASH_COMMAND,
                    label = BROWSER_COMMAND,
                    address = "browser",
                    scopeKind = dev.antigravity.shared.model.ContextScopeKind.SLASH_COMMAND,
                )
            val base = if (isNewConversation) coordinator.chatState.value.homeDraft else coordinator.chatState.value.draft
            val res = ComposerDraft.insertingFromSheetInInlineText(base.toInlineTextSnapshot(), null, false, ref)
            if (isNewConversation) coordinator.chatStore.setHomeDraft(res.draft) else coordinator.chatStore.setDraft(res.draft)
        }
        onDismiss()
    }

    private fun trigger(token: String) {
        if (onTriggerMentions != null) {
            onTriggerMentions.invoke(token)
        } else {
            val base = if (isNewConversation) coordinator.chatState.value.homeDraft else coordinator.chatState.value.draft
            val snap = base.toInlineTextSnapshot()
            val needsSpace = snap.text.isNotEmpty() && !snap.text.last().isWhitespace()
            val res = ComposerDraft.insertingTextInInlineText(snap, snap.text.length, (if (needsSpace) " " else "") + token)
            if (isNewConversation) coordinator.chatStore.setHomeDraft(res.draft) else coordinator.chatStore.setDraft(res.draft)
        }
        onDismiss()
    }
}

/** Files, Folder and Drive need a computer, so a conversation in the cloud doesn't have them. */
@Composable
private fun rememberAddContextRows(
    coordinator: AntigravityCoreCoordinator,
    place: AddContextPlace,
    actions: AddContextActions,
): List<AddContextRow> {
    val language = LocalAppLanguage.current
    val settings by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val hasDrive = remember(settings.customizations.plugins) {
        MentionContextEngine.hasGoogleDrivePluginEnabled(settings.customizations.plugins)
    }
    val isBrowserAdded by remember(coordinator, place.isNewConversation) {
        coordinator.chatState.map { state ->
            val targetDraft = if (place.isNewConversation) state.homeDraft else state.draft
            targetDraft.names.any { it.copyToken.equals(BROWSER_COMMAND, ignoreCase = true) }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, place.isNewConversation) {
            val targetDraft = if (place.isNewConversation) coordinator.chatState.value.homeDraft else coordinator.chatState.value.draft
            targetDraft.names.any { it.copyToken.equals(BROWSER_COMMAND, ignoreCase = true) }
        },
    )
    return buildList {
        if (coordinator.isVerificationMode || !place.isCloud) {
            add(filesRow(place, language) { actions.browse(ContextCandidateCategory.FILES) })
            add(folderRow(language) { actions.browse(ContextCandidateCategory.FOLDER) })
        }
        add(conversationsRow(language, actions::mention))
        add(commandsRow(place, language, actions::runCommand))
        add(browserRow(language, isBrowserAdded, actions::useBrowser))
        if (!place.isCloud && hasDrive) add(driveRow(language, actions::searchDrive))
    }
}

private fun filesRow(place: AddContextPlace, language: AppLanguage, onClick: () -> Unit) = AddContextRow(
    icon = SolidGlyphs.File,
    slot = PocketIonAccentSlot.VIOLET,
    title = language.t("Project files", "项目文件"),
    subtitle = if (place.project.isBlank()) {
        language.t("@ mention from a project", "从项目中 @ 引用")
    } else {
        language.t("@ mention from ${place.project}", "从 ${place.project} 中 @ 引用")
    },
    tag = "ctx-menu-files",
    onClick = onClick,
)

private fun folderRow(language: AppLanguage, onClick: () -> Unit) = AddContextRow(
    icon = SolidGlyphs.Folder,
    slot = PocketIonAccentSlot.NEUTRAL,
    title = language.t("Folder", "文件夹"),
    subtitle = language.t("Whole directory", "整个目录"),
    tag = "ctx-menu-folder",
    onClick = onClick,
)

private fun conversationsRow(language: AppLanguage, onClick: () -> Unit) = AddContextRow(
    icon = SolidGlyphs.Chat,
    slot = PocketIonAccentSlot.ION_BLUE,
    title = language.t("Conversations", "对话"),
    subtitle = language.t("Reference another conversation", "引用另一个对话"),
    tag = "ctx-menu-mentions",
    onClick = onClick,
)

private fun commandsRow(place: AddContextPlace, language: AppLanguage, onClick: () -> Unit) = AddContextRow(
    icon = Icons.Rounded.Terminal,
    slot = PocketIonAccentSlot.CYAN,
    title = language.t("Actions", "快捷指令"),
    subtitle = if (place.isCloud) {
        language.t("Commands & built-in skills", "指令与内置技能")
    } else {
        language.t("Commands, skills & workflows", "指令、技能与工作流")
    },
    tag = "ctx-menu-actions",
    onClick = onClick,
)

private fun browserRow(language: AppLanguage, isAdded: Boolean, onClick: () -> Unit) = AddContextRow(
    icon = SolidGlyphs.Globe,
    slot = PocketIonAccentSlot.EMERALD,
    title = language.t("Browser", "浏览器"),
    subtitle = language.t("/browser · let the agent open a page", "/browser · 让 Agent 打开网页"),
    tag = "ctx-menu-browser",
    opens = false,
    isAdded = isAdded,
    onClick = onClick,
)

/** Only there once Drive is connected, so it says what a tap does and not "Connect". */
private fun driveRow(language: AppLanguage, onClick: () -> Unit) = AddContextRow(
    icon = SolidGlyphs.Drive,
    slot = PocketIonAccentSlot.VIOLET,
    title = language.t("Drive", "云端硬盘"),
    subtitle = language.t("Search Google Drive with @drive:", "使用 @drive: 搜索云端硬盘文件"),
    tag = "ctx-menu-drive",
    onClick = onClick,
)

private fun SheetListScope.projectAndTools(place: AddContextPlace, rows: List<AddContextRow>, language: AppLanguage) {
    section(
        title = if (place.isCloud) null else language.t("Project & tools", "项目与工具"),
        trailing = if (place.isCloud) {
            null
        } else {
            {
                PocketIonHostLabel(
                    name = ComputerWords.label(place.computer, language),
                    slot = if (place.isComputerOnline) PocketIonAccentSlot.EMERALD else PocketIonAccentSlot.AMBER,
                    modifier = Modifier.testTag("add-context-host"),
                )
            }
        },
        key = "tools",
    ) {
        items(rows, key = { it.tag }) { row -> AddContextListRow(row) }
    }
}

@Composable
private fun AddContextListRow(row: AddContextRow) {
    val added = tr("Added", "已添加")
    PocketIonListRow(
        title = row.title,
        subtitle = row.subtitle,
        showChevron = row.opens,
        showCheckmark = row.isAdded,
        onClick = row.onClick,
        leadingContent = { PocketIonLeadingIconBox(icon = row.icon, slot = row.slot) },
        modifier = Modifier
            .testTag(row.tag)
            .semantics { if (row.isAdded) stateDescription = added },
    )
}

@Composable
private fun rememberActivePreset(
    coordinator: AntigravityCoreCoordinator,
    target: PermissionTarget,
    conversation: CascadeSummary?,
): AgentPermissionPreset {
    val settings by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    if (target.isGlobal) return settings.permissionPresetFor(isRemote = target.isRemote)
    return settings.effectivePermissionPresetFor(
        cascadeId = target.cascadeId,
        isRemote = target.isRemote,
        summaryOverride = conversation?.permissionPreset,
    )
}

@Composable
private fun PermissionRow(preset: AgentPermissionPreset, onClick: () -> Unit) {
    PocketIonListRow(
        title = tr("Permission", "权限"),
        trailingValue = preset.localizedTitle(LocalAppLanguage.current),
        showChevron = true,
        onClick = onClick,
        leadingContent = { PocketIonLeadingIconBox(icon = preset.semanticIcon.toMaterialIcon(), slot = preset.toAccentSlot()) },
        modifier = Modifier.testTag("ctx-menu-permission"),
    )
}

// endregion

// region From this phone

/** Side by side. With large text one above the other, or half the width leaves a word a few letters a line. */
@Composable
private fun PhoneTiles(onPhotos: () -> Unit, onFiles: () -> Unit) {
    val gap = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s8)
    if (isLargeText()) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = gap) {
            PhotosTile(onPhotos, Modifier.fillMaxWidth())
            FilesTile(onFiles, Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = gap) {
            PhotosTile(onPhotos, Modifier.weight(1f).fillMaxHeight())
            FilesTile(onFiles, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun PhotosTile(onClick: () -> Unit, modifier: Modifier) = PhoneTile(
    icon = SolidGlyphs.Photo,
    slot = PocketIonAccentSlot.CORAL,
    title = tr("Photos", "相册"),
    subtitle = tr("Library", "图库"),
    onClick = onClick,
    modifier = modifier.testTag("ctx-menu-photos"),
)

@Composable
private fun FilesTile(onClick: () -> Unit, modifier: Modifier) = PhoneTile(
    icon = SolidGlyphs.File,
    slot = PocketIonAccentSlot.CYAN,
    title = tr("Files", "文件"),
    subtitle = tr("On this phone", "在此手机上"),
    onClick = onClick,
    modifier = modifier.testTag("ctx-menu-device-file"),
)

@Composable
private fun PhoneTile(
    icon: ImageVector,
    slot: PocketIonAccentSlot,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val lines = if (isLargeText()) Int.MAX_VALUE else 1
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(style.radii.card),
        color = style.colors.surfacePopover,
        modifier = modifier
            .heightIn(min = TileHeight),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = spacing.s12, vertical = spacing.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            PocketIonLeadingIconBox(icon = icon, slot = slot)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = style.typography.rowTitle.copy(fontWeight = FontWeight.SemiBold).wholeLines(),
                    color = style.colors.inkReading,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = style.typography.bodySmall.wholeLines(),
                    color = style.colors.inkSecondary,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// endregion
