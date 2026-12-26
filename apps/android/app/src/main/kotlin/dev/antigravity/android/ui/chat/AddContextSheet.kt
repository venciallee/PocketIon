package dev.antigravity.android.ui.chat

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonHostLabel
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonLoadingContent
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPageSection
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStateCardPlace
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.components.TimedLine
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.icons.toAccentSlot
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.LoadFailedCard
import dev.antigravity.android.ui.LoadFailedLine
import dev.antigravity.android.ui.StateCardRoom
import dev.antigravity.android.ui.awaitedComputer
import dev.antigravity.android.ui.conversationPageContent
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.isFailure
import dev.antigravity.android.ui.rememberPageRetry
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.WorkspaceFileSearchItem
import dev.antigravity.shared.model.WorkspaceFileSearchResult
import dev.antigravity.shared.model.localizedTitle
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Add Context (UE v5): two tiles for what is on the phone, `Workspace & tools` with the computer they come from, and the
 * permission new conversations start with. The sheet is as tall as its content. A row says what its tap does; one that
 * adds something carries a check once it has. Files and Folder open the picker below.
 */
@Composable
fun AddContextSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    showHomeBackdrop: Boolean = true,
    isCloudSessionOverride: Boolean? = null,
    isNewConversationContext: Boolean = showHomeBackdrop,
    workspaceUriOverride: String? = null,
    instanceUuidOverride: String? = null,
    onTriggerMentions: ((String) -> Unit)? = null,
    onTriggerActions: (() -> Unit)? = null,
    onActivateBrowserWorkflow: (() -> Unit)? = null,
    onOpenDriveSetup: (() -> Unit)? = null,
    onOpenModelSheet: (() -> Unit)? = null,
    onOpenPermissionsSheet: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val activeCascadeId by remember(coordinator) {
        coordinator.chatState.map { it.activeCascadeId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.activeCascadeId },
    )
    val isBrowserWorkflowAttached by remember(coordinator) {
        coordinator.chatState.map { it.composerWorkflowCommand?.trim() == "/browser" }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.composerWorkflowCommand?.trim() == "/browser" },
    )

    val activeSummary = remember(syncState.summaries, activeCascadeId) {
        syncState.summaries.firstOrNull { it.cascadeId == activeCascadeId }
    }
    val selectedNamedProject = remember(workspaceState.selectedProjectId, workspaceState.projects) {
        if (dev.antigravity.shared.model.AntigravityCloudDetector.isNoProjectSlug(workspaceState.selectedProjectId)) {
            null
        } else {
            workspaceState.projects.firstOrNull { !it.isNoProject && it.id == workspaceState.selectedProjectId }
        }
    }
    val activeWorkspaceUri = workspaceUriOverride?.takeIf { it.isNotBlank() }
        ?: activeSummary?.workspaceUri?.takeIf { it.isNotBlank() }
        ?: selectedNamedProject?.workspaceUri
        ?: ""
    val isCloudSession = isCloudSessionOverride
        ?: activeSummary?.isCloud
        ?: selectedNamedProject?.let { it.runtime == ProjectRuntimeTarget.CLOUD }
        ?: (connectionState.selectedHostScope is dev.antigravity.shared.model.AgentsHostFilterScope.AntigravityCloud)
    val resolvedInstanceUuid = instanceUuidOverride?.takeIf { it.isNotBlank() }
        ?: activeSummary?.originInstanceUuid?.takeIf { it.isNotBlank() }
        ?: selectedNamedProject?.originInstanceUuid?.takeIf { it.isNotBlank() }
        ?: (connectionState.selectedHostScope as? dev.antigravity.shared.model.AgentsHostFilterScope.LocalHost)
            ?.id
            ?.takeIf { it.isNotBlank() }
    val hostName = connectionState.knownHosts
        .firstOrNull { it.instanceId == resolvedInstanceUuid }
        ?.hostname
        ?.takeIf { it.isNotBlank() }
        ?: connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() }
        ?: lang.t("Desktop", "桌面设备")
    val isHostOnline = coordinator.isVerificationMode || connectionState.isLocalHostOnline(
        resolvedInstanceUuid ?: connectionState.activeHost?.instanceId.orEmpty(),
        hostName,
    )
    val isGoogleDriveEnabled = remember(settingsState.customizations.plugins) {
        MentionContextEngine.hasGoogleDrivePluginEnabled(settingsState.customizations.plugins)
    }

    val activePermissionPreset = remember(settingsState, activeCascadeId, activeSummary, isCloudSession, isNewConversationContext) {
        if (isNewConversationContext) {
            settingsState.permissionPresetFor(isRemote = isCloudSession)
        } else {
            val targetCascadeId = activeCascadeId.takeIf { it.isNotBlank() }
            settingsState.effectivePermissionPresetFor(
                cascadeId = targetCascadeId,
                isRemote = isCloudSession,
                summaryOverride = activeSummary?.permissionPreset,
            )
        }
    }

    var drilldownCategory by remember { mutableStateOf<ContextCandidateCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(
        isCloudSession,
        connectionState.isConnected,
        activeWorkspaceUri,
        resolvedInstanceUuid,
        syncState.workspaces,
        workspaceState.projects,
    ) {
        if (coordinator.isVerificationMode || isCloudSession || !connectionState.isConnected) {
            return@LaunchedEffect
        }
        val prewarmRoot = coordinator.resolveWorkspaceBrowseRootUri(
            workspaceUri = activeWorkspaceUri,
            instanceUuidOverride = resolvedInstanceUuid,
        ).orEmpty()
        if (prewarmRoot.isBlank()) {
            return@LaunchedEffect
        }
        try {
            coordinator.browseWorkspaceDirectoryForMention(
                directoryPath = "",
                workspaceRootUri = prewarmRoot,
                isCloudSession = false,
                instanceUuidOverride = resolvedInstanceUuid,
                forceRefresh = false,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    fun addFromPhone(uris: List<Uri>, preferImageKind: Boolean) {
        scope.launch {
            val store = coordinator.workspaceStore
            val loaded = loadMediaAttachments(
                context = context,
                uris = uris,
                existing = store.state.value.attachedComposerChips,
                preferImageKind = preferImageKind,
            )
            loaded.chips.forEach(store::addComposerChip)
            store.setComposerChips(rebalanceInlineImageChipsIfNeeded(store.state.value.attachedComposerChips))
            if (loaded.failedNames.isNotEmpty()) {
                coordinator.postActionFeedback(
                    ActionFeedback.failedAttachments(id = UUID.randomUUID().toString(), names = loaded.failedNames),
                )
            }
            onDismiss()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        addFromPhone(uris, preferImageKind = true)
    }

    val deviceFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        addFromPhone(uris, preferImageKind = false)
    }

    val homeBackdrop: (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)? = if (showHomeBackdrop) {
        {
            AgentsHomeScreen(
                coordinator = coordinator,
                onOpenSidebar = {},
                onOpenConversation = {},
                highlightAddContextButton = true,
                showNeedsApprovalBanner = false,
                showSearchAction = false,
                showHostChevron = false,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        null
    }

    if (drilldownCategory == null) {
        val workspaceEntries = buildList {
            if (coordinator.isVerificationMode || !isCloudSession) {
                add(
                    AddContextRowSpec(
                        icon = SolidGlyphs.File,
                        slot = PocketIonAccentSlot.VIOLET,
                        title = tr("Files", "文件"),
                        subtitle = tr("Browse workspace files", "浏览工作区文件"),
                        testTag = "ctx-menu-files",
                        onClick = {
                            searchQuery = ""
                            drilldownCategory = ContextCandidateCategory.FILES
                        },
                    ),
                )
                add(
                    AddContextRowSpec(
                        icon = SolidGlyphs.Folder,
                        slot = PocketIonAccentSlot.NEUTRAL,
                        title = tr("Folder", "文件夹"),
                        subtitle = tr("Attach a workspace directory", "附加工作区目录"),
                        testTag = "ctx-menu-folder",
                        onClick = {
                            searchQuery = ""
                            drilldownCategory = ContextCandidateCategory.FOLDER
                        },
                    ),
                )
            }
            add(
                AddContextRowSpec(
                    icon = SolidGlyphs.At,
                    slot = PocketIonAccentSlot.ION_BLUE,
                    title = tr("Mentions", "引用"),
                    subtitle = if (isCloudSession) {
                        tr("Rules & past conversations", "规则与历史对话")
                    } else {
                        tr("Rules, conversations & plugins", "规则、历史对话与插件")
                    },
                    testTag = "ctx-menu-mentions",
                    onClick = {
                        if (coordinator.isVerificationMode) {
                            drilldownCategory = ContextCandidateCategory.MENTIONS
                        } else {
                            if (onTriggerMentions != null) {
                                onTriggerMentions("@")
                            } else {
                                coordinator.chatStore.setDraftInputText(
                                    MentionContextEngine.appendMentionTrigger(
                                        coordinator.chatState.value.draftInputText,
                                        token = "@",
                                    ),
                                )
                            }
                            onDismiss()
                        }
                    },
                ),
            )
            add(
                AddContextRowSpec(
                    icon = Icons.Rounded.Terminal,
                    slot = PocketIonAccentSlot.CYAN,
                    title = tr("Actions", "快捷指令"),
                    subtitle = if (isCloudSession) {
                        tr("Commands & built-in skills", "指令与内置技能")
                    } else {
                        tr("Commands, skills & workflows", "指令、技能与工作流")
                    },
                    testTag = "ctx-menu-actions",
                    onClick = {
                        if (onTriggerActions != null) {
                            onTriggerActions()
                        } else {
                            val prepared = MentionContextEngine.prepareSlashTriggerDraft(
                                coordinator.chatState.value.draftInputText,
                            )
                            if (prepared != null) {
                                coordinator.chatStore.setDraftInputText(prepared)
                            }
                        }
                        onDismiss()
                    },
                ),
            )
            add(
                AddContextRowSpec(
                    icon = SolidGlyphs.Globe,
                    slot = PocketIonAccentSlot.EMERALD,
                    title = tr("Browser", "浏览器"),
                    subtitle = tr("Adds /browser to your message", "在消息中添加 /browser"),
                    testTag = "ctx-menu-browser",
                    opensPage = false,
                    isAdded = isBrowserWorkflowAttached,
                    onClick = {
                        if (onActivateBrowserWorkflow != null) {
                            onActivateBrowserWorkflow()
                        } else {
                            coordinator.chatStore.setComposerWorkflowCommand("/browser")
                        }
                        onDismiss()
                    },
                ),
            )
            if (!isCloudSession && isGoogleDriveEnabled) {
                add(
                    AddContextRowSpec(
                        icon = SolidGlyphs.Drive,
                        slot = PocketIonAccentSlot.VIOLET,
                        title = tr("Drive", "云端硬盘"),
                        subtitle = tr("Search Google Drive with @drive:", "使用 @drive: 搜索云端硬盘文件"),
                        testTag = "ctx-menu-drive",
                        onClick = {
                            if (coordinator.isVerificationMode) {
                                if (onOpenDriveSetup != null) {
                                    onOpenDriveSetup()
                                    onDismiss()
                                } else {
                                    drilldownCategory = ContextCandidateCategory.DRIVE
                                }
                            } else {
                                if (onTriggerMentions != null) {
                                    onTriggerMentions("@drive:")
                                } else {
                                    coordinator.chatStore.setDraftInputText(
                                        MentionContextEngine.appendMentionTrigger(
                                            coordinator.chatState.value.draftInputText,
                                            token = "@drive:",
                                        ),
                                    )
                                }
                                onDismiss()
                            }
                        },
                    ),
                )
            }
        }

        PocketIonModalSheet(
            title = tr("Add Context", "添加上下文"),
            onDismiss = onDismiss,
            modifier = modifier.background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
            sheetModifier = Modifier.testTag("add-context-popover"),
            showCloseButton = true,
            closeTestTag = "btn-add-context-close",
            backdrop = homeBackdrop,
            contentPadding = PaddingValues(start = spacing.s16, end = spacing.s16, bottom = spacing.s24),
            alignHeaderToContentEdge = true,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
            ) {
                // What is on this phone
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                ) {
                    AddContextMediaTile(
                        icon = SolidGlyphs.Photo,
                        slot = PocketIonAccentSlot.CORAL,
                        title = tr("Photos", "相册"),
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ctx-menu-photos"),
                    )
                    AddContextMediaTile(
                        icon = SolidGlyphs.File,
                        slot = PocketIonAccentSlot.CYAN,
                        title = tr("Device Files", "本地文件"),
                        onClick = {
                            deviceFilePickerLauncher.launch(arrayOf("image/*", "application/pdf", "*/*"))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ctx-menu-device-file"),
                    )
                }

                if (isCloudSession) {
                    AddContextToolRows(workspaceEntries)
                } else {
                    PocketIonPageSection(
                        title = tr("Workspace & tools", "工作区与工具"),
                        trailing = {
                            PocketIonHostLabel(
                                name = hostName,
                                slot = if (isHostOnline) PocketIonAccentSlot.EMERALD else PocketIonAccentSlot.AMBER,
                                modifier = Modifier.testTag("add-context-host"),
                            )
                        },
                    ) {
                        AddContextToolRows(workspaceEntries)
                    }
                }

                PocketIonPageSection(
                    title = if (isNewConversationContext) {
                        tr("New conversations", "新会话默认")
                    } else {
                        tr("This conversation", "当前会话")
                    },
                ) {
                    PocketIonSegmentedGroup {
                        PocketIonListRow(
                            title = tr("Permission", "权限"),
                            titleWeight = FontWeight.Normal,
                            trailingValue = activePermissionPreset.localizedTitle(lang),
                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                            segmentPosition = PocketIonSegmentedPosition.SINGLE,
                            containerColor = colors.surfacePopover,
                            showChevron = true,
                            onClick = {
                                if (onOpenPermissionsSheet != null) {
                                    onOpenPermissionsSheet()
                                } else {
                                    onDismiss()
                                }
                            },
                            leadingContent = {
                                PocketIonLeadingIconBox(
                                    icon = activePermissionPreset.semanticIcon.toMaterialIcon(),
                                    slot = activePermissionPreset.toAccentSlot(),
                                )
                            },
                            modifier = Modifier.testTag("ctx-menu-permission"),
                        )
                    }
                }
            }
        }
    } else {
        // Multi-select workspace file/folder picker (LazyColumn with stable keys per SKILL.md Section 4)
        var liveSearchResult by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf(WorkspaceFileSearchResult.empty)
        }
        var answered by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf<WorkspaceListQuestion?>(null)
        }
        var searchRetryNonce by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf(0)
        }
        var consumedRetryNonce by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf(0)
        }
        var activeBrowseRootUri by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf("")
        }
        var currentBrowsePath by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf("")
        }
        var isUsingDirectoryBrowse by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf(false)
        }
        var directoryEntries by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf<List<WorkspaceFileSearchItem>>(emptyList())
        }
        var liveSelectedIds by remember(drilldownCategory) { mutableStateOf(emptySet<String>()) }
        var liveSelectedCandidatesById by remember(drilldownCategory) {
            mutableStateOf<Map<String, ContextCandidateItem>>(emptyMap())
        }

        val resolvedBrowseRootUri = remember(
            activeBrowseRootUri,
            activeWorkspaceUri,
            resolvedInstanceUuid,
            syncState.workspaces,
            workspaceState.projects,
        ) {
            if (activeBrowseRootUri.isNotBlank()) {
                activeBrowseRootUri
            } else {
                coordinator.resolveWorkspaceBrowseRootUri(
                    workspaceUri = activeWorkspaceUri,
                    instanceUuidOverride = resolvedInstanceUuid,
                ).orEmpty()
            }
        }
        val normalizedBrowseRootPath = remember(resolvedBrowseRootUri) {
            if (resolvedBrowseRootUri.isBlank()) {
                ""
            } else {
                RemoteFolderPathUtils.fileUriToPath(resolvedBrowseRootUri).trimEnd('/').ifEmpty { "/" }
            }
        }
        val asksComputer = !coordinator.isVerificationMode && !isCloudSession && (
            drilldownCategory == ContextCandidateCategory.FILES ||
                drilldownCategory == ContextCandidateCategory.FOLDER
            )
        val question = WorkspaceListQuestion(
            query = searchQuery,
            browseRootUri = activeBrowseRootUri,
            browsePath = currentBrowsePath,
            instanceUuid = resolvedInstanceUuid,
            retries = searchRetryNonce,
        )
        val computer = connectionState.awaitedComputer(
            name = hostName,
            isOnline = isHostOnline,
            isVerification = coordinator.isVerificationMode,
        )
        val isAnswered = answered == question
        val readFailure = liveSearchResult.whyIncomplete.takeIf { isAnswered }
        val trimmedSearchQuery = searchQuery.trim()
        val isBrowsingDirectory = !coordinator.isVerificationMode &&
            trimmedSearchQuery.isEmpty() &&
            isUsingDirectoryBrowse
        val canNavigateUpDirectory = isBrowsingDirectory && (
            activeBrowseRootUri.isNotBlank() ||
                (currentBrowsePath.isNotBlank() && currentBrowsePath != normalizedBrowseRootPath)
            )
        val breadcrumbs = remember(
            isBrowsingDirectory,
            canNavigateUpDirectory,
            activeBrowseRootUri,
            normalizedBrowseRootPath,
            currentBrowsePath,
            lang,
        ) {
            if (!canNavigateUpDirectory) {
                emptyList()
            } else {
                buildList {
                    if (activeBrowseRootUri.isNotBlank()) {
                        add(
                            WorkspaceDirectoryBreadcrumb(
                                id = "root-workspaces",
                                label = if (lang == AppLanguage.ZH_HANS) "工作区" else "Workspaces",
                                targetPath = "",
                                clearsRoot = true,
                            ),
                        )
                    }
                    if (normalizedBrowseRootPath.isNotBlank()) {
                        val rootName = RemoteFolderPathUtils.basename(normalizedBrowseRootPath).ifEmpty { "/" }
                        add(
                            WorkspaceDirectoryBreadcrumb(
                                id = "root:$normalizedBrowseRootPath",
                                label = rootName,
                                targetPath = if (activeBrowseRootUri.isBlank()) "" else normalizedBrowseRootPath,
                                clearsRoot = false,
                            ),
                        )
                        val prefix = if (normalizedBrowseRootPath == "/") "/" else "$normalizedBrowseRootPath/"
                        if (currentBrowsePath.startsWith(prefix)) {
                            val relative = currentBrowsePath.removePrefix(prefix)
                            var running = if (normalizedBrowseRootPath == "/") "" else normalizedBrowseRootPath
                            for (segment in relative.split('/').filter { it.isNotEmpty() }) {
                                running = "$running/$segment"
                                add(
                                    WorkspaceDirectoryBreadcrumb(
                                        id = "dir:$running",
                                        label = segment,
                                        targetPath = running,
                                        clearsRoot = false,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
        val breadcrumbScrollState = rememberScrollState()
        LaunchedEffect(currentBrowsePath, breadcrumbs.size) {
            if (breadcrumbs.isNotEmpty()) {
                breadcrumbScrollState.animateScrollTo(breadcrumbScrollState.maxValue)
            }
        }

        val navigateIntoDirectory: (WorkspaceFileSearchItem) -> Unit = { item ->
            val nextPath = RemoteFolderPathUtils.fileUriToPath(item.uri).trimEnd('/').ifEmpty { "/" }
            if (resolvedBrowseRootUri.isBlank()) {
                activeBrowseRootUri = item.uri
            }
            currentBrowsePath = nextPath
            directoryEntries = emptyList()
            liveSearchResult = WorkspaceFileSearchResult.empty
        }
        val navigateUpDirectory: () -> Unit = {
            directoryEntries = emptyList()
            liveSearchResult = WorkspaceFileSearchResult.empty
            if (currentBrowsePath.isBlank() || currentBrowsePath == normalizedBrowseRootPath) {
                activeBrowseRootUri = ""
                currentBrowsePath = ""
            } else {
                val parent = RemoteFolderPathUtils.parentPath(currentBrowsePath).orEmpty()
                currentBrowsePath = if (
                    parent.isBlank() ||
                    parent == normalizedBrowseRootPath ||
                    (normalizedBrowseRootPath.isNotBlank() && !parent.startsWith(normalizedBrowseRootPath))
                ) {
                    if (activeBrowseRootUri.isBlank()) "" else normalizedBrowseRootPath
                } else {
                    parent
                }
            }
        }
        val handleBackAction: () -> Unit = {
            if (canNavigateUpDirectory) {
                navigateUpDirectory()
            } else {
                drilldownCategory = null
            }
        }

        LaunchedEffect(
            drilldownCategory,
            searchQuery,
            activeWorkspaceUri,
            activeBrowseRootUri,
            currentBrowsePath,
            isCloudSession,
            resolvedInstanceUuid,
            searchRetryNonce,
            computer.canAnswer,
        ) {
            answered = null
            if (!asksComputer) return@LaunchedEffect
            if (coordinator.connectionStore.activeClient() == null) {
                // Nobody was asked, so nothing can be called empty. It is read as soon as there is somebody.
                liveSearchResult = WorkspaceFileSearchResult(
                    files = liveSearchResult.files,
                    failure = connectionState.failureWithoutClient,
                )
                answered = question
                return@LaunchedEffect
            }
            val failed: (Throwable, List<WorkspaceFileSearchItem>) -> WorkspaceFileSearchResult = { error, files ->
                coordinator.connectionStore.recordDiagnosticEvent("AddContext.failed", error.message.orEmpty())
                WorkspaceFileSearchResult(
                    files = files,
                    failure = SheetListFailure.from(error, coordinator.connectionStore.activeClient()?.channel)
                        ?: SheetListFailure(SheetListFailure.Kind.OTHER),
                )
            }
            val forceRefresh = searchRetryNonce != consumedRetryNonce
            consumedRetryNonce = searchRetryNonce
            val trimmed = searchQuery.trim()
            val effectiveRoot = resolvedBrowseRootUri

            if (trimmed.isEmpty()) {
                val showDirectoryListing: (WorkspaceFileSearchResult) -> Unit = { listing ->
                    isUsingDirectoryBrowse = true
                    directoryEntries = listing.files
                    liveSearchResult = listing
                }
                val browseRes = try {
                    coordinator.browseWorkspaceDirectoryForMentionWithProgress(
                        directoryPath = currentBrowsePath,
                        workspaceRootUri = effectiveRoot.takeIf { it.isNotBlank() },
                        isCloudSession = false,
                        instanceUuidOverride = resolvedInstanceUuid,
                        forceRefresh = forceRefresh,
                        onCachedResult = showDirectoryListing,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Throwable) {
                    failed(err, directoryEntries)
                }
                if (browseRes != null) {
                    showDirectoryListing(browseRes)
                    answered = question
                    return@LaunchedEffect
                }
                // Host does not support ReadDir (or no local workspace root yet): fall back to flat SearchFiles
                isUsingDirectoryBrowse = false
                directoryEntries = emptyList()
                liveSearchResult = try {
                    coordinator.searchWorkspaceFilesForMentionWithProgress(
                        query = "",
                        workspaceUri = effectiveRoot.ifBlank { activeWorkspaceUri },
                        isCloudSession = false,
                        instanceUuidOverride = resolvedInstanceUuid,
                        limit = 50,
                        onPartialResult = { liveSearchResult = it },
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Throwable) {
                    failed(err, liveSearchResult.files)
                }
                answered = question
                return@LaunchedEffect
            }

            liveSearchResult = try {
                coordinator.searchWorkspaceFilesForMentionWithProgress(
                    query = searchQuery,
                    workspaceUri = effectiveRoot.ifBlank { activeWorkspaceUri },
                    isCloudSession = false,
                    instanceUuidOverride = resolvedInstanceUuid,
                    limit = 50,
                    previousFiles = liveSearchResult.files,
                    typingDebounceMs = 180L,
                    onPartialResult = { liveSearchResult = it },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                failed(err, liveSearchResult.files)
            }
            answered = question
        }

        val toDirectoryCandidate: (WorkspaceFileSearchItem) -> ContextCandidateItem = { item ->
            val normPath = item.path.trim()
            val category = if (item.isDirectory) ContextCandidateCategory.FOLDER else ContextCandidateCategory.FILES
            val title = item.displayName.ifBlank { normPath.substringAfterLast('/') }
            val dirSubtitle = normPath.substringBeforeLast('/', "").ifBlank { normPath }
            val wsBase = resolvedBrowseRootUri.ifBlank { activeWorkspaceUri }
            val resolvedUri = item.uri.ifBlank {
                if (normPath.startsWith("/")) {
                    "file://$normPath"
                } else if (wsBase.isNotBlank() && !wsBase.startsWith("cloud://")) {
                    "file://${wsBase.removePrefix("file://").trimEnd('/')}/$normPath"
                } else {
                    "antigravity://file/$normPath"
                }
            }
            ContextCandidateItem(
                id = "file:$normPath",
                category = category,
                title = title,
                subtitle = if (item.isRecent) "Recently opened · $dirSubtitle" else dirSubtitle,
                chipLabel = "@$title",
                targetUri = resolvedUri,
                isRecent = item.isRecent,
            )
        }

        val browseFolders = remember(isBrowsingDirectory, directoryEntries) {
            if (isBrowsingDirectory) directoryEntries.filter { it.isDirectory } else emptyList()
        }
        val browseFiles = remember(isBrowsingDirectory, drilldownCategory, directoryEntries) {
            if (isBrowsingDirectory && drilldownCategory == ContextCandidateCategory.FILES) {
                directoryEntries.filterNot { it.isDirectory }
            } else {
                emptyList()
            }
        }
        val currentFolderCandidate = remember(
            isBrowsingDirectory,
            drilldownCategory,
            currentBrowsePath,
            normalizedBrowseRootPath,
        ) {
            if (!isBrowsingDirectory || drilldownCategory != ContextCandidateCategory.FOLDER || currentBrowsePath.isBlank()) {
                null
            } else {
                val prefix = if (normalizedBrowseRootPath == "/") "/" else "$normalizedBrowseRootPath/"
                val relBase = if (normalizedBrowseRootPath.isNotBlank() && currentBrowsePath.startsWith(prefix)) {
                    currentBrowsePath.removePrefix(prefix)
                } else {
                    RemoteFolderPathUtils.basename(currentBrowsePath)
                }
                if (relBase.isBlank()) {
                    null
                } else {
                    val name = RemoteFolderPathUtils.basename(currentBrowsePath)
                    toDirectoryCandidate(
                        WorkspaceFileSearchItem(
                            path = "$relBase/",
                            displayName = "$name/",
                            uri = RemoteFolderPathUtils.pathToFileUri(currentBrowsePath),
                            isDirectory = true,
                            isRecent = false,
                        ),
                    )
                }
            }
        }

        val effectiveCandidates = remember(
            coordinator.isVerificationMode,
            isBrowsingDirectory,
            workspaceState.contextCandidates,
            drilldownCategory,
            searchQuery,
            liveSearchResult,
            syncState.summaries,
            syncState.workspaces,
            settingsState.customizations,
            isCloudSession,
            activeWorkspaceUri,
            resolvedBrowseRootUri,
        ) {
            if (isBrowsingDirectory) {
                emptyList()
            } else if (coordinator.isVerificationMode) {
                val q = searchQuery.trim().lowercase()
                workspaceState.contextCandidates
                    .distinctBy { it.id }
                    .filter { item ->
                        val catMatch = drilldownCategory == null || item.category == drilldownCategory
                        val qMatch = q.isEmpty() || item.title.lowercase().contains(q) || item.subtitle.lowercase().contains(q)
                        catMatch && qMatch
                    }
            } else {
                coordinator.filteredMentionCandidates(
                    query = searchQuery,
                    isCloudSession = isCloudSession,
                    workspaceUri = resolvedBrowseRootUri.ifBlank { activeWorkspaceUri },
                    hostSearchFiles = liveSearchResult.files,
                    activeCascadeId = activeCascadeId,
                    maxPerSection = 50,
                ).filter { item ->
                    when (drilldownCategory) {
                        null -> true
                        ContextCandidateCategory.MENTIONS ->
                            item.category == ContextCandidateCategory.MENTIONS ||
                                item.category == ContextCandidateCategory.RULES ||
                                item.category == ContextCandidateCategory.PLUGINS
                        else -> item.category == drilldownCategory
                    }
                }
            }
        }
        val hasPickerItems = if (isBrowsingDirectory) {
            browseFolders.isNotEmpty() || browseFiles.isNotEmpty()
        } else {
            effectiveCandidates.isNotEmpty()
        }
        val retry = rememberPageRetry(coordinator, drilldownCategory to activeWorkspaceUri)
        val lineRetry = rememberPageRetry(coordinator, drilldownCategory to activeWorkspaceUri)
        val pageContent = retry.shown(
            now = if (asksComputer) {
                conversationPageContent(
                    hasContent = hasPickerItems,
                    hasRead = isAnswered && readFailure == null,
                    failure = readFailure,
                    computer = computer,
                )
            } else {
                PageContent.of(hasContent = hasPickerItems, answered = true)
            },
            computer = computer,
        )
        // Asks the same question once more, and ends when that one is answered.
        val readAgain: suspend () -> Unit = {
            val retries = searchRetryNonce + 1
            searchRetryNonce = retries
            snapshotFlow { answered }.first { it?.retries == retries }
        }
        val loadAgain: () -> Unit = { retry.run(computer, readAgain) }
        val whatLoads = tr("load files", "加载文件")
        val selectedCount = if (coordinator.isVerificationMode) {
            workspaceState.contextCandidates.count { it.isSelected }
        } else {
            liveSelectedIds.size
        }

        PocketIonModalSheet(
            title = drilldownCategory?.localizedTitle(lang) ?: tr("Add context", "添加上下文"),
            onDismiss = onDismiss,
            modifier = modifier.background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
            sheetModifier = Modifier.testTag("add-context-picker-sheet"),
            onClose = handleBackAction,
            showCloseButton = true,
            closeTestTag = "btn-add-context-back",
            backdrop = homeBackdrop,
            footer = {
                PocketIonPrimaryButton(
                    text = if (selectedCount > 0) {
                        tr("Add to message ($selectedCount)", "添加到消息（$selectedCount）")
                    } else {
                        tr("Done", "完成")
                    },
                    onClick = {
                        if (coordinator.isVerificationMode) {
                            coordinator.workspaceStore.applySelectedContextToComposer()
                        } else {
                            liveSelectedIds
                                .mapNotNull { liveSelectedCandidatesById[it] }
                                .forEach { item ->
                                    coordinator.workspaceStore.addComposerChip(
                                        MentionContextEngine.toAttachmentChip(
                                            candidate = item,
                                            workspaceUri = resolvedBrowseRootUri.ifBlank { activeWorkspaceUri },
                                        ),
                                    )
                                }
                        }
                        onDismiss()
                    },
                    size = PocketIonButtonSize.REGULAR_48,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn-add-context-apply"),
                )
            },
        ) {
            // Inside the sheet, which is a window of its own: Back goes up a folder, then to the list of kinds.
            BackHandler(onBack = handleBackAction)

            AntigravityMaterialSearchBarPill(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = tr("Search...", "搜索…"),
                inputTestTag = "input-context-search",
            )

            if (breadcrumbs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(breadcrumbScrollState)
                        .testTag("ctx-dir-breadcrumbs"),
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
                            shape = RoundedCornerShape(style.radii.chip),
                            color = if (isLast) colors.monochromeCtaBackground else colors.surfaceWell,
                            modifier = Modifier
                                .defaultMinSize(minHeight = style.metrics.attachmentChipHeight)
                                .clip(RoundedCornerShape(style.radii.chip))
                                .clickable(enabled = !isLast) {
                                    if (crumb.clearsRoot) {
                                        activeBrowseRootUri = ""
                                    }
                                    currentBrowsePath = crumb.targetPath
                                    directoryEntries = emptyList()
                                    liveSearchResult = WorkspaceFileSearchResult.empty
                                }
                                .testTag("ctx-dir-breadcrumb-$idx"),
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
                                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (isLast) colors.monochromeCtaForeground else colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (!liveSearchResult.unsupportedMessage.isNullOrBlank()) {
                Text(
                    text = liveSearchResult.unsupportedMessage!!,
                    style = style.typography.secondary,
                    color = colors.slotAmberText,
                    modifier = Modifier
                        .padding(horizontal = spacing.s4)
                        .testTag("ctx-workspace-unsupported-banner"),
                )
            } else if (hasPickerItems && (readFailure != null || lineRetry.isRunning)) {
                LoadFailedLine(
                    text = UeWords.couldnt(whatLoads, lang),
                    retryTestTag = "btn-ctx-workspace-retry",
                    onRetry = { lineRetry.run(computer, readAgain) },
                    isWorking = lineRetry.isRunning,
                    modifier = Modifier.testTag("ctx-workspace-error-banner"),
                )
            }

            val toggleCandidateSelection: (ContextCandidateItem) -> Unit = { item ->
                if (coordinator.isVerificationMode) {
                    coordinator.workspaceStore.toggleContextCandidate(item.id)
                } else if (item.id in liveSelectedIds) {
                    liveSelectedIds = liveSelectedIds - item.id
                    liveSelectedCandidatesById = liveSelectedCandidatesById - item.id
                } else {
                    liveSelectedIds = liveSelectedIds + item.id
                    liveSelectedCandidatesById = liveSelectedCandidatesById + (item.id to item)
                }
            }

            PocketIonLoadingContent(
                isLoading = pageContent == PageContent.BARS,
                says = UeWords.connectingTo(hostName, lang),
                wayOut = PocketIonWayOut(UeWords.retry(lang), loadAgain),
                placeholder = {
                    PocketIonSkeletonListCard(
                        label = if (isBrowsingDirectory) tr("the folder", "文件夹") else tr("files", "文件"),
                        lines = 2,
                        hasLead = true,
                        rowCount = WAITING_ROWS,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp),
            ) {
                if (pageContent.isFailure) {
                    StateCardRoom {
                        LoadFailedCard(
                            content = pageContent,
                            computerName = hostName,
                            what = whatLoads,
                            place = PocketIonStateCardPlace.SHEET,
                            failure = readFailure,
                            isTryingAgain = retry.isRunning,
                            onRetry = loadAgain,
                            retryTestTag = "btn-ctx-workspace-retry",
                            modifier = Modifier.testTag("ctx-workspace-error-card"),
                        )
                    }
                } else if (pageContent == PageContent.EMPTY) {
                    // The line above says that this computer can't list its files, which is not the same as nothing there.
                    if (liveSearchResult.unsupportedMessage.isNullOrBlank()) {
                        StateCardRoom {
                            NothingToAddCard(
                                query = trimmedSearchQuery,
                                category = drilldownCategory,
                                hasFoldersAbove = breadcrumbs.isNotEmpty(),
                                isFolderSelected = currentFolderCandidate != null && currentFolderCandidate.id in liveSelectedIds,
                                onSelectFolder = currentFolderCandidate?.let { folder -> { toggleCandidateSelection(folder) } },
                                onClearSearch = { searchQuery = "" },
                            )
                        }
                    }
                } else if (isBrowsingDirectory) {
                    val totalRows = browseFolders.size + browseFiles.size
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = spacing.s2),
                        verticalArrangement = Arrangement.spacedBy(spacing.androidSegmentedRowGap),
                    ) {
                        itemsIndexed(
                            items = browseFolders,
                            key = { _, dir -> "dir:${dir.path}" },
                        ) { index, dirItem ->
                            val position = PocketIonSegmentedPosition.forIndex(index, totalRows)
                            val rowShape = pocketIonSegmentedShape(position)
                            val cleanName = dirItem.displayName.trimEnd('/').ifBlank { dirItem.displayName }

                            if (drilldownCategory == ContextCandidateCategory.FILES) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
                                        .clip(rowShape)
                                        .background(colors.surfacePopover)
                                        .clickable(role = Role.Button) { navigateIntoDirectory(dirItem) }
                                        .padding(horizontal = spacing.s12, vertical = spacing.s8)
                                        .testTag("ctx-dir-${dirItem.path}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                                ) {
                                    AntigravityFileIcon(
                                        path = cleanName,
                                        isDirectory = true,
                                        container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
                                    )
                                    Text(
                                        text = cleanName,
                                        style = style.typography.mono14.copy(fontWeight = FontWeight.Medium),
                                        color = colors.inkReading,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = LineGlyphs.ChevronRight,
                                        contentDescription = null,
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(style.iconSizes.row),
                                    )
                                }
                            } else {
                                val item = toDirectoryCandidate(dirItem)
                                val isChecked = item.id in liveSelectedIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
                                        .clip(rowShape)
                                        .background(if (isChecked) colors.surfaceRowSelected else colors.surfacePopover)
                                        .clickable(role = Role.Checkbox) { toggleCandidateSelection(item) }
                                        .padding(start = spacing.s12, end = spacing.s4, top = spacing.s8, bottom = spacing.s8)
                                        .testTag("context-candidate-${item.id}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { toggleCandidateSelection(item) },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = colors.monochromeCtaBackground,
                                            checkmarkColor = colors.monochromeCtaForeground,
                                            uncheckedColor = colors.inkSecondary,
                                        ),
                                    )
                                    AntigravityFileIcon(
                                        path = item.subtitle.ifBlank { item.title },
                                        isDirectory = true,
                                        container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s2),
                                    ) {
                                        Text(
                                            text = item.title,
                                            style = style.typography.mono14.copy(fontWeight = FontWeight.Medium),
                                            color = colors.inkReading,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (item.subtitle.isNotBlank()) {
                                            Text(
                                                text = item.subtitle,
                                                style = style.typography.secondary,
                                                color = colors.inkSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { navigateIntoDirectory(dirItem) },
                                        modifier = Modifier.testTag("btn-ctx-open-dir-${item.id}"),
                                    ) {
                                        Icon(
                                            imageVector = LineGlyphs.ChevronRight,
                                            contentDescription = tr("Open $cleanName", "打开 $cleanName"),
                                            tint = colors.inkMuted,
                                        )
                                    }
                                }
                            }
                        }

                        itemsIndexed(
                            items = browseFiles,
                            key = { _, file -> "file:${file.path}" },
                        ) { index, fileItem ->
                            val item = toDirectoryCandidate(fileItem)
                            val isChecked = item.id in liveSelectedIds
                            val position = PocketIonSegmentedPosition.forIndex(browseFolders.size + index, totalRows)
                            val rowShape = pocketIonSegmentedShape(position)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
                                    .clip(rowShape)
                                    .background(if (isChecked) colors.surfaceRowSelected else colors.surfacePopover)
                                    .clickable(role = Role.Checkbox) { toggleCandidateSelection(item) }
                                    .padding(horizontal = spacing.s12, vertical = spacing.s8)
                                    .testTag("context-candidate-${item.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { toggleCandidateSelection(item) },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = colors.monochromeCtaBackground,
                                        checkmarkColor = colors.monochromeCtaForeground,
                                        uncheckedColor = colors.inkSecondary,
                                    ),
                                )
                                AntigravityFileIcon(
                                    path = item.title,
                                    isDirectory = false,
                                    container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                                ) {
                                    Text(
                                        text = item.title,
                                        style = style.typography.mono14.copy(fontWeight = FontWeight.Medium),
                                        color = colors.inkReading,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (item.subtitle.isNotBlank()) {
                                        Text(
                                            text = item.subtitle,
                                            style = style.typography.secondary,
                                            color = colors.inkSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = spacing.s2),
                        verticalArrangement = Arrangement.spacedBy(spacing.androidSegmentedRowGap),
                    ) {
                        itemsIndexed(
                            items = effectiveCandidates,
                            key = { _, item -> item.id },
                        ) { index, item ->
                            val isChecked = if (coordinator.isVerificationMode) {
                                item.isSelected
                            } else {
                                item.id in liveSelectedIds
                            }
                            val position = PocketIonSegmentedPosition.forIndex(index, effectiveCandidates.size)
                            val rowShape = pocketIonSegmentedShape(position)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
                                    .clip(rowShape)
                                    .background(if (isChecked) colors.surfaceRowSelected else colors.surfacePopover)
                                    .clickable(role = Role.Checkbox) { toggleCandidateSelection(item) }
                                    .padding(horizontal = spacing.s12, vertical = spacing.s8)
                                    .testTag("context-candidate-${item.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { toggleCandidateSelection(item) },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = colors.monochromeCtaBackground,
                                        checkmarkColor = colors.monochromeCtaForeground,
                                        uncheckedColor = colors.inkSecondary,
                                    ),
                                )
                                if (item.category == ContextCandidateCategory.FILES || item.category == ContextCandidateCategory.FOLDER) {
                                    AntigravityFileIcon(
                                        path = item.subtitle.ifBlank { item.title },
                                        isDirectory = item.category == ContextCandidateCategory.FOLDER,
                                        container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                                ) {
                                    Text(
                                        text = item.title,
                                        style = style.typography.mono14.copy(fontWeight = FontWeight.Medium),
                                        color = colors.inkReading,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    ContextCandidateSubtitle(item)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** As many grey rows as fit into the list, with the words and Retry under them. */
private const val WAITING_ROWS = 2

/** Why the list isn't all there is. An error from an older store comes without its kind. */
private val WorkspaceFileSearchResult.whyIncomplete: SheetListFailure?
    get() = failure ?: SheetListFailure(SheetListFailure.Kind.OTHER).takeUnless { errorMessage.isNullOrBlank() }

/** What the computer was asked for. Only once this very question is answered can its list be called empty. */
private data class WorkspaceListQuestion(
    val query: String,
    val browseRootUri: String,
    val browsePath: String,
    val instanceUuid: String?,
    val retries: Int,
)

/**
 * Nothing fits the search, or nothing is in the folder.
 *
 * @param hasFoldersAbove another folder can be picked in the path above
 * @param onSelectFolder `null` where the folder that is open can't be added
 */
@Composable
private fun NothingToAddCard(
    query: String,
    category: ContextCandidateCategory?,
    hasFoldersAbove: Boolean,
    isFolderSelected: Boolean,
    onSelectFolder: (() -> Unit)?,
    onClearSearch: () -> Unit,
) {
    val lang = LocalAppLanguage.current
    val modifier = Modifier.testTag("ctx-workspace-empty-state")
    when {
        query.isNotEmpty() -> PocketIonStateCard(
            title = UeWords.noMatches(query, lang),
            place = PocketIonStateCardPlace.SHEET,
            // `btn-clear-search` is the X in the search field.
            actionText = UeWords.clearSearch(lang),
            actionTestTag = "btn-state-clear-search",
            onActionClick = onClearSearch,
            modifier = modifier,
        )
        category == ContextCandidateCategory.FOLDER -> PocketIonStateCard(
            title = tr("No subfolders here", "这里没有子文件夹"),
            subtitle = UeWords.folderItselfCanBeUsed(lang).takeIf { onSelectFolder != null },
            place = PocketIonStateCardPlace.SHEET,
            actionText = if (isFolderSelected) {
                tr("Selected current folder", "已选择当前文件夹")
            } else {
                tr("Select this folder", "选择当前文件夹")
            },
            actionTestTag = "btn-ctx-select-current-folder",
            onActionClick = onSelectFolder,
            modifier = modifier,
        )
        category == ContextCandidateCategory.FILES -> PocketIonStateCard(
            title = tr("This folder is empty", "此文件夹为空"),
            subtitle = UeWords.pickAnotherFolderAbove(lang).takeIf { hasFoldersAbove },
            place = PocketIonStateCardPlace.SHEET,
            modifier = modifier,
        )
        else -> PocketIonStateCard(
            title = tr("Nothing to add yet", "还没有可添加的内容"),
            subtitle = tr("Rules, conversations and plugins show up here.", "规则、对话和插件会显示在这里。"),
            place = PocketIonStateCardPlace.SHEET,
            modifier = modifier,
        )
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
            style = style.typography.secondary,
            color = style.colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    } else {
        TimedLine(
            text = shown,
            spoken = spoken,
            style = style.typography.secondary,
            color = style.colors.inkSecondary,
        )
    }
}

private data class WorkspaceDirectoryBreadcrumb(
    val id: String,
    val label: String,
    val targetPath: String,
    val clearsRoot: Boolean,
)

private data class AddContextRowSpec(
    val icon: ImageVector,
    val slot: PocketIonAccentSlot,
    val title: String,
    val subtitle: String,
    val testTag: String,
    val opensPage: Boolean = true,
    val isAdded: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
private fun AddContextToolRows(entries: List<AddContextRowSpec>) {
    val style = LocalPocketIonStyle.current
    val addedLabel = tr("Added", "已添加")
    // The neutral tile has the colour of a sheet's card, so it needs the next step up to show.
    val neutralTile = style.colors.tonalButtonBackground
    PocketIonSegmentedGroup {
        entries.forEachIndexed { index, entry ->
            PocketIonListRow(
                title = entry.title,
                titleWeight = FontWeight.Normal,
                subtitle = entry.subtitle,
                segmentPosition = PocketIonSegmentedPosition.forIndex(index, entries.size),
                containerColor = style.colors.surfacePopover,
                showChevron = entry.opensPage,
                showCheckmark = entry.isAdded,
                onClick = entry.onClick,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = entry.icon,
                        slot = entry.slot,
                        containerColor = neutralTile.takeIf { entry.slot == PocketIonAccentSlot.NEUTRAL },
                    )
                },
                modifier = Modifier
                    .semantics { if (entry.isAdded) stateDescription = addedLabel }
                    .testTag(entry.testTag),
            )
        }
    }
}

@Composable
private fun AddContextMediaTile(
    icon: ImageVector,
    slot: PocketIonAccentSlot,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfacePopover,
        shadowElevation = 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = spacing.androidRowSingleLineHeight)
            .antigravityTactilePress(
                interactionSource = interactionSource,
                pressedScale = AntigravityMotion.ModelSwitch.PRESS_SCALE,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16, vertical = spacing.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            PocketIonLeadingIconBox(icon = icon, slot = slot)
            Text(
                text = title,
                style = style.typography.bodyLarge,
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
