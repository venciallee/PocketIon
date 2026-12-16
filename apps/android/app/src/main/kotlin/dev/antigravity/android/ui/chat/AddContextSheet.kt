package dev.antigravity.android.ui.chat

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStatusPill
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.icons.toAccentSlot
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.WorkspaceFileSearchResult
import dev.antigravity.shared.model.localizedTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * PocketIon v2 Android Add Context Bottom Sheet (`098_Android_弹层.html` / `v2-and-add-context.png`):
 * - Full-width M3 modal bottom sheet (`PocketIonModalSheet`, `shadowElevation = 0.dp`, `28dp` corners)
 * - Top 2-column quick media tiles (`Photos` / `Library`, `Files` / `On this phone`)
 * - Android 16 M3 Expressive segmented stack (`2dp` gaps, `20dp`/`4dp` corners, `40×40dp r12` icon boxes):
 *   `Project files`, `Folder`, `Conversations`, `Browser` (plus `Actions` on Cloud & `Drive` when enabled)
 * - `"This conversation"` segmented stack with `Model` and `Permission` quick-jump rows
 * - Drill-down file/folder picker using `LazyColumn(key = { it.id })` and MIT `AntigravityFileIcon`.
 */
@Composable
fun AddContextSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    showHomeBackdrop: Boolean = true,
    isCloudSessionOverride: Boolean? = null,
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
    val hostName = connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: lang.t("Desktop", "桌面设备")
    val projectDisplayName = remember(selectedNamedProject, activeSummary, activeWorkspaceUri, hostName) {
        selectedNamedProject?.name?.takeIf { it.isNotBlank() }
            ?: activeSummary?.projectSlug?.takeIf { it.isNotBlank() }
            ?: activeWorkspaceUri.trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() }
            ?: hostName
    }
    val isGoogleDriveEnabled = remember(settingsState.customizations.plugins) {
        MentionContextEngine.hasGoogleDrivePluginEnabled(settingsState.customizations.plugins)
    }

    val modelSummaryLabel = remember(
        settingsState.models,
        settingsState.selectedModelId,
        settingsState.selectedEffort,
        settingsState.isEffortLockedForOrchestrator,
        lang,
    ) {
        val catalog = settingsState.models.ifEmpty { CascadeModelConfig.liveDefaultCatalog }
        val activeModel = catalog.firstOrNull { it.containsModelId(settingsState.selectedModelId) }
            ?: catalog.firstOrNull { !it.isOrchestrator && !it.isDisabled }
        when {
            settingsState.isEffortLockedForOrchestrator || activeModel?.isOrchestrator == true ->
                lang.t("Orchestrator", "编排器")
            activeModel != null && activeModel.supportsEffortAdjustment ->
                "${activeModel.canonicalDisplayName} · ${compactEffortLabel(settingsState.selectedEffort, lang)}"
            activeModel != null -> activeModel.canonicalDisplayName
            else -> lang.t("Default", "默认")
        }
    }
    val activePermissionPreset = remember(settingsState, activeCascadeId, activeSummary, isCloudSession, showHomeBackdrop) {
        val targetCascadeId = if (showHomeBackdrop) null else activeCascadeId.takeIf { it.isNotBlank() }
        settingsState.effectivePermissionPresetFor(
            cascadeId = targetCascadeId,
            isRemote = isCloudSession,
            summaryOverride = activeSummary?.permissionPreset,
        )
    }

    var drilldownCategory by remember { mutableStateOf<ContextCandidateCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val existingChips = coordinator.workspaceStore.state.value.attachedComposerChips
                val existingImageCount = existingChips.count {
                    it.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT && !it.inlinePayload.isNullOrEmpty()
                }
                val expectedTotalImages = existingImageCount + uris.size
                val existingLabels = existingChips.mapTo(mutableSetOf()) { it.label }
                for (uri in uris) {
                    val chip = runCatching {
                        loadMediaAttachmentFromUri(
                            context = context,
                            uri = uri,
                            existingLabels = existingLabels,
                            preferImageKind = true,
                            expectedTotalImages = expectedTotalImages,
                        )
                    }.getOrNull()
                    if (chip != null) {
                        existingLabels.add(chip.label)
                        coordinator.workspaceStore.addComposerChip(chip)
                    }
                }
                val rebalanced = rebalanceInlineImageChipsIfNeeded(
                    coordinator.workspaceStore.state.value.attachedComposerChips,
                )
                coordinator.workspaceStore.setComposerChips(rebalanced)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
            onDismiss()
        }
    }

    val deviceFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val existingChips = coordinator.workspaceStore.state.value.attachedComposerChips
                val existingImageCount = existingChips.count {
                    it.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT && !it.inlinePayload.isNullOrEmpty()
                }
                val expectedTotalImages = existingImageCount + uris.size
                val existingLabels = existingChips.mapTo(mutableSetOf()) { it.label }
                for (uri in uris) {
                    val chip = runCatching {
                        loadMediaAttachmentFromUri(
                            context = context,
                            uri = uri,
                            existingLabels = existingLabels,
                            preferImageKind = false,
                            expectedTotalImages = expectedTotalImages,
                        )
                    }.getOrNull()
                    if (chip != null) {
                        existingLabels.add(chip.label)
                        coordinator.workspaceStore.addComposerChip(chip)
                    }
                }
                val rebalanced = rebalanceInlineImageChipsIfNeeded(
                    coordinator.workspaceStore.state.value.attachedComposerChips,
                )
                coordinator.workspaceStore.setComposerChips(rebalanced)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
            onDismiss()
        }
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
                        icon = Icons.Rounded.Description,
                        slot = PocketIonAccentSlot.VIOLET,
                        title = tr("Project files", "项目文件"),
                        subtitle = tr("@ mention from $projectDisplayName", "从 $projectDisplayName 中 @ 引用"),
                        testTag = "ctx-menu-files",
                        onClick = {
                            searchQuery = ""
                            drilldownCategory = ContextCandidateCategory.FILES
                        },
                    ),
                )
                add(
                    AddContextRowSpec(
                        icon = Icons.Rounded.Folder,
                        slot = PocketIonAccentSlot.NEUTRAL,
                        title = tr("Folder", "文件夹"),
                        subtitle = tr("Whole directory", "整个目录"),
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
                    icon = Icons.Rounded.AlternateEmail,
                    slot = PocketIonAccentSlot.ION_BLUE,
                    title = tr("Conversations", "会话"),
                    subtitle = tr("Reference another chat", "引用其他对话"),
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
            if (!coordinator.isVerificationMode) {
                add(
                    AddContextRowSpec(
                        icon = Icons.Rounded.Terminal,
                        slot = PocketIonAccentSlot.CYAN,
                        title = tr("Actions", "快捷指令"),
                        subtitle = tr("/ slash commands & skills", "/ 斜杠指令与技能"),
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
            }
            add(
                AddContextRowSpec(
                    icon = Icons.Rounded.Public,
                    slot = PocketIonAccentSlot.EMERALD,
                    title = tr("Browser", "浏览器"),
                    subtitle = tr("/browser · let the agent open a page", "/browser · 让智能体打开网页"),
                    testTag = "ctx-menu-browser",
                    attachedPill = if (isBrowserWorkflowAttached) tr("Attached", "已附加") else null,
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
            if (coordinator.isVerificationMode || (!isCloudSession && isGoogleDriveEnabled)) {
                add(
                    AddContextRowSpec(
                        icon = Icons.Rounded.CloudQueue,
                        slot = PocketIonAccentSlot.VIOLET,
                        title = tr("Drive", "云端硬盘"),
                        subtitle = if (coordinator.isVerificationMode) {
                            tr("Connect Google Drive", "连接 Google 云端硬盘")
                        } else {
                            tr("@drive: workspace files", "@drive: 云端文档")
                        },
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
            title = tr("Add context", "添加上下文"),
            onDismiss = onDismiss,
            modifier = modifier.background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
            sheetModifier = Modifier.testTag("add-context-popover"),
            showCloseButton = true,
            closeTestTag = "btn-add-context-close",
            backdrop = homeBackdrop,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.s14),
            ) {
                // Top 2-column quick media tiles (`Photos` / `Library`, `Files` / `On this phone`)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                ) {
                    AddContextMediaTile(
                        icon = Icons.Rounded.PhotoLibrary,
                        slot = PocketIonAccentSlot.CORAL,
                        title = tr("Photos", "相册"),
                        subtitle = tr("Library", "图库"),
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
                        icon = Icons.Rounded.Description,
                        slot = PocketIonAccentSlot.CYAN,
                        title = tr("Files", "文件"),
                        subtitle = tr("On this phone", "本机存储"),
                        onClick = {
                            deviceFilePickerLauncher.launch(arrayOf("image/*", "application/pdf", "*/*"))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ctx-menu-device-file"),
                    )
                }

                // Workspace & Tools M3 Expressive segmented stack (2dp gap, 20dp/4dp corners, zero dividers)
                PocketIonSegmentedGroup {
                    workspaceEntries.forEachIndexed { index, entry ->
                        val position = PocketIonSegmentedPosition.forIndex(index, workspaceEntries.size)
                        PocketIonListRow(
                            title = entry.title,
                            subtitle = entry.subtitle,
                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                            segmentPosition = position,
                            containerColor = colors.surfacePopover,
                            showChevron = entry.attachedPill == null,
                            onClick = entry.onClick,
                            leadingContent = {
                                PocketIonLeadingIconBox(
                                    icon = entry.icon,
                                    slot = entry.slot,
                                )
                            },
                            trailingContent = entry.attachedPill?.let { badgeLabel ->
                                {
                                    PocketIonStatusPill(
                                        text = badgeLabel,
                                        slot = PocketIonAccentSlot.EMERALD,
                                    )
                                }
                            },
                            modifier = Modifier.testTag(entry.testTag),
                        )
                    }
                }

                // "This conversation" section (Model + Permission quick-jump rows)
                Text(
                    text = tr("This conversation", "当前会话"),
                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = spacing.s16),
                )

                PocketIonSegmentedGroup {
                    PocketIonListRow(
                        title = tr("Model", "模型"),
                        trailingValue = modelSummaryLabel,
                        rhythm = PocketIonRowRhythm.ANDROID_M3,
                        segmentPosition = PocketIonSegmentedPosition.TOP,
                        containerColor = colors.surfacePopover,
                        showChevron = true,
                        onClick = {
                            if (onOpenModelSheet != null) {
                                onOpenModelSheet()
                            } else {
                                onDismiss()
                            }
                        },
                        leadingContent = {
                            PocketIonLeadingIconBox(
                                icon = Icons.Rounded.AutoAwesome,
                                slot = PocketIonAccentSlot.NEUTRAL,
                            )
                        },
                        modifier = Modifier.testTag("ctx-menu-model"),
                    )
                    PocketIonListRow(
                        title = tr("Permission", "权限"),
                        trailingValue = activePermissionPreset.localizedTitle(lang),
                        rhythm = PocketIonRowRhythm.ANDROID_M3,
                        segmentPosition = PocketIonSegmentedPosition.BOTTOM,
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
    } else {
        // Multi-select workspace file/folder picker (LazyColumn with stable keys per SKILL.md Section 4)
        var liveSearchResult by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf(WorkspaceFileSearchResult.empty)
        }
        var isSearchingLiveFiles by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf(false)
        }
        var searchRetryNonce by remember(drilldownCategory, activeWorkspaceUri) {
            mutableStateOf(0)
        }
        var liveSelectedIds by remember(drilldownCategory) { mutableStateOf(emptySet<String>()) }
        var liveSelectedCandidatesById by remember(drilldownCategory) {
            mutableStateOf<Map<String, ContextCandidateItem>>(emptyMap())
        }

        BackHandler(onBack = { drilldownCategory = null })

        LaunchedEffect(
            drilldownCategory,
            searchQuery,
            activeWorkspaceUri,
            isCloudSession,
            resolvedInstanceUuid,
            searchRetryNonce,
        ) {
            if (coordinator.isVerificationMode || isCloudSession) {
                isSearchingLiveFiles = false
                return@LaunchedEffect
            }
            if (drilldownCategory != ContextCandidateCategory.FILES && drilldownCategory != ContextCandidateCategory.FOLDER) {
                isSearchingLiveFiles = false
                return@LaunchedEffect
            }
            isSearchingLiveFiles = true
            if (searchQuery.isNotBlank()) delay(180L)
            liveSearchResult = try {
                coordinator.searchWorkspaceFilesForMention(
                    query = searchQuery,
                    workspaceUri = activeWorkspaceUri,
                    isCloudSession = false,
                    instanceUuidOverride = resolvedInstanceUuid,
                    limit = 50,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                WorkspaceFileSearchResult(
                    errorMessage = dev.antigravity.shared.protocol.ProtocolCompatibilityEngine.formatUserFacingRpcError(err),
                )
            }
            isSearchingLiveFiles = false
        }

        val effectiveCandidates = remember(
            coordinator.isVerificationMode,
            workspaceState.contextCandidates,
            drilldownCategory,
            searchQuery,
            liveSearchResult,
            syncState.summaries,
            syncState.workspaces,
            settingsState.customizations,
            isCloudSession,
            activeWorkspaceUri,
        ) {
            if (coordinator.isVerificationMode) {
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
                    workspaceUri = activeWorkspaceUri,
                    hostSearchFiles = liveSearchResult.files,
                    activeCascadeId = activeCascadeId,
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
        val selectedCount = if (coordinator.isVerificationMode) {
            workspaceState.contextCandidates.count { it.isSelected }
        } else {
            liveSelectedIds.size
        }

        PocketIonModalSheet(
            title = drilldownCategory?.localizedTitle(lang) ?: tr("Add context", "添加上下文"),
            onDismiss = { drilldownCategory = null },
            modifier = modifier.background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
            sheetModifier = Modifier.testTag("add-context-picker-sheet"),
            enableBackHandler = false,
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
                                            workspaceUri = activeWorkspaceUri,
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
            AntigravityMaterialSearchBarPill(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = tr("Search...", "搜索…"),
                inputTestTag = "input-context-search",
            )

            if (!liveSearchResult.unsupportedMessage.isNullOrBlank()) {
                Text(
                    text = liveSearchResult.unsupportedMessage!!,
                    style = style.typography.secondary,
                    color = colors.slotAmberText,
                    modifier = Modifier
                        .padding(horizontal = spacing.s4)
                        .testTag("ctx-workspace-unsupported-banner"),
                )
            } else if (!liveSearchResult.errorMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.slotCoralText.copy(alpha = 0.10f))
                        .padding(horizontal = spacing.s12, vertical = spacing.s8)
                        .testTag("ctx-workspace-error-banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    Text(
                        text = liveSearchResult.errorMessage!!,
                        style = style.typography.secondary,
                        color = colors.slotCoralText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = tr("Retry", "重试"),
                        style = style.typography.secondary.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.slotCoralText,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(colors.slotCoralText.copy(alpha = 0.14f))
                            .clickable(
                                enabled = !isSearchingLiveFiles,
                                role = Role.Button,
                                onClick = {
                                    liveSearchResult = WorkspaceFileSearchResult.empty
                                    searchRetryNonce += 1
                                },
                            )
                            .padding(horizontal = spacing.s10, vertical = spacing.s4)
                            .testTag("btn-ctx-workspace-retry"),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp),
            ) {
                if (!coordinator.isVerificationMode && isSearchingLiveFiles && effectiveCandidates.isEmpty()) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                    ) {
                        PocketIonBrandRingSpinner(
                            size = style.iconSizes.row,
                            tint = colors.slotIonBlue,
                        )
                        Text(
                            text = if (drilldownCategory == ContextCandidateCategory.FOLDER) {
                                tr("Searching workspace folders…", "正在搜索主机文件夹…")
                            } else {
                                tr("Searching workspace files…", "正在搜索主机文件…")
                            },
                            style = style.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                    }
                } else if (effectiveCandidates.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = spacing.s20)
                            .testTag("ctx-workspace-empty-state"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(spacing.s6),
                    ) {
                        Text(
                            text = if (drilldownCategory == ContextCandidateCategory.FOLDER) {
                                tr("No matching folders found", "未找到匹配的文件夹")
                            } else {
                                tr("No matching files found", "未找到匹配的文件")
                            },
                            style = style.typography.titleMedium,
                            color = colors.inkReading,
                        )
                        Text(
                            text = tr(
                                "Try another keyword or make sure $hostName is online.",
                                "请更换搜索关键词，或确认 $hostName 已在线连接。",
                            ),
                            style = style.typography.secondary,
                            color = colors.inkSecondary,
                        )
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
                            val onToggle = {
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
                            val position = PocketIonSegmentedPosition.forIndex(index, effectiveCandidates.size)
                            val rowShape = pocketIonSegmentedShape(position)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
                                    .clip(rowShape)
                                    .background(if (isChecked) colors.surfaceSelectionTint else colors.surfacePopover)
                                    .clickable(role = Role.Checkbox, onClick = onToggle)
                                    .padding(horizontal = spacing.s12, vertical = spacing.s8)
                                    .testTag("context-candidate-${item.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { onToggle() },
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
                }
            }
        }
    }
}

private data class AddContextRowSpec(
    val icon: ImageVector,
    val slot: PocketIonAccentSlot,
    val title: String,
    val subtitle: String,
    val testTag: String,
    val attachedPill: String? = null,
    val onClick: () -> Unit,
)

@Composable
private fun AddContextMediaTile(
    icon: ImageVector,
    slot: PocketIonAccentSlot,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(style.radii.card)

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = shape,
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        shadowElevation = 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = spacing.s48 + spacing.s16)
            .antigravityTactilePress(
                interactionSource = interactionSource,
                pressedScale = AntigravityMotion.ModelSwitch.PRESS_SCALE,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s12, vertical = spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            PocketIonLeadingIconBox(
                icon = icon,
                slot = slot,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Text(
                    text = title,
                    style = style.typography.bodyEmphasis,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun compactEffortLabel(level: ThinkingEffortLevel, lang: AppLanguage): String = when (level) {
    ThinkingEffortLevel.LOW -> lang.t("Low", "低")
    ThinkingEffortLevel.MEDIUM -> lang.t("Medium", "中")
    ThinkingEffortLevel.HIGH -> lang.t("High", "高")
    ThinkingEffortLevel.EXTRA -> lang.t("Extra High", "极高")
}
