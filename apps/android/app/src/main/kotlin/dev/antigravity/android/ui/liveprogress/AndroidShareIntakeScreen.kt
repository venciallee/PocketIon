package dev.antigravity.android.ui.liveprogress

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.platform.AndroidSharePayloadParser
import dev.antigravity.android.core.platform.SharedIncomingPayload
import dev.antigravity.android.core.ui.components.PocketIonOutlinedChip
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.chat.ComposerAttachmentsStrip
import dev.antigravity.android.ui.chat.loadMediaAttachments
import dev.antigravity.android.ui.chat.rebalanceInlineImageChipsIfNeeded
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DeviceSwitchEntryPoint
import dev.antigravity.shared.domain.defaultProject
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Formats an incoming Android `ACTION_SEND` / `ACTION_SEND_MULTIPLE` payload into clean
 * user-reviewable prose (subject + body). File/image `content://` URIs are kept separately
 * as removable attachment chips so raw URI strings do not pollute the prompt text.
 */
fun formatSharedPayloadForDraft(payload: SharedIncomingPayload): String = buildString {
    val subject = payload.subject?.trim().orEmpty()
    val body = payload.text.trim()
    if (subject.isNotEmpty()) {
        append(subject)
        if (body.isNotEmpty()) append("\n")
    }
    if (body.isNotEmpty()) {
        append(body)
    }
}.trim()

/**
 * `v2-and-share.dc.html` / `v2-and-share.png` — Android Share into PocketIon (1:1 M3 Expressive):
 * - Clean `#08090A` canvas (never hijacks an existing open conversation)
 * - Top bar: Drawer, centered Host outlined chip (`32dp r8`), Search
 * - Share hero: greeting eyebrow, `"Shared into a new conversation"` (`28/36sp`), guidance subtitle
 * - Target Project & Branch `32dp r8` outlined chips positioned directly above the composer
 * - Focused expanded `#222326 r=28dp` composer with `2dp` Ion Blue focus ring (`#8EB4FF`),
 *   styled subject/body/URL preview, removable shared attachment chips, bottom `48dp` `+` button,
 *   and detached `48×48dp r=16dp` monochrome squircle Send FAB.
 */
@Composable
fun AndroidShareIntakeScreen(
    coordinator: AntigravityCoreCoordinator,
    payload: SharedIncomingPayload,
    onDismiss: () -> Unit,
    onOpenConversation: (cascadeId: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenDrawer: () -> Unit = onDismiss,
    onOpenSearch: () -> Unit = onDismiss,
    onOpenAddContext: () -> Unit = {},
    sendScope: CoroutineScope? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val type = style.typography
    val haptics = rememberAntigravityHaptics()
    val scope = rememberCoroutineScope()

    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()

    val hasSubject = !payload.subject.isNullOrBlank()
    var draftText by remember(payload) { mutableStateOf(formatSharedPayloadForDraft(payload)) }
    // The shared files only: what is attached to the draft of another conversation stays there.
    var attachments by remember(payload) { mutableStateOf(emptyList<ComposerAttachmentChip>()) }
    var isLoadingFiles by remember(payload) { mutableStateOf(payload.uris.isNotEmpty()) }
    var failedNames by remember(payload) { mutableStateOf(emptyList<String>()) }
    var hostMenuExpanded by remember { mutableStateOf(false) }
    var projectMenuExpanded by remember { mutableStateOf(false) }
    var branchMenuExpanded by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }

    val hostScope = connectionState.selectedHostScope
    val isHostOnline = coordinator.isVerificationMode || connectionState.isHostScopeOnline(hostScope)
    val knownLocalHosts = remember(connectionState.knownHosts) {
        connectionState.knownHosts.filter { it.instanceId.isNotBlank() && it.hostname.isNotBlank() }
    }
    val allProjects = remember(workspaceState.projects, syncState.projects, hostScope, connectionState.knownHosts, connectionState.activeHost) {
        (workspaceState.projects + syncState.projects)
            .distinctBy { it.id }
            .filter { project ->
                !project.isNoProject && coordinator.projectMatchesHostScope(project, hostScope)
            }
    }
    val selectedProject = remember(allProjects, workspaceState.selectedProjectId, hostScope, connectionState) {
        allProjects.firstOrNull { it.id == workspaceState.selectedProjectId }
            ?: connectionState.defaultProject(allProjects, hostScope)
    }
    val branchOptions = remember(selectedProject) {
        selectedProject?.selectableBranchOptions
            ?.filterNot { it == ProjectWorkspace.NEW_WORKTREE_OPTION }
            .orEmpty()
    }
    var selectedBranch by remember(selectedProject?.id) {
        mutableStateOf(selectedProject?.defaultBranchName ?: "main")
    }

    val lang = LocalAppLanguage.current
    val hostLabel = remember(hostScope, connectionState.activeHost, lang) {
        when (hostScope) {
            is AgentsHostFilterScope.LocalHost -> ComputerWords.label(hostScope.name, lang)
            is AgentsHostFilterScope.AntigravityCloud -> UeWords.cloud(lang)
            is AgentsHostFilterScope.AllHosts -> ComputerWords.label(connectionState.activeHost?.hostname, lang)
        }
    }
    val projectLabel = selectedProject?.name?.takeIf { it.isNotBlank() }
        ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME

    val greetingText = remember(connectionState.userDisplayName, coordinator.isVerificationMode) {
        val rawName = connectionState.userDisplayName?.trim().takeUnless { it.isNullOrEmpty() }
            ?: if (coordinator.isVerificationMode) "Alex" else null
        if (rawName != null) "Welcome back, $rawName" else "Welcome back"
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(payload) {
        runCatching { focusRequester.requestFocus() }
    }

    val context = LocalContext.current
    LaunchedEffect(payload) {
        if (payload.uris.isEmpty()) return@LaunchedEffect
        val loaded = loadMediaAttachments(
            context = context,
            uris = payload.uris.map(Uri::parse),
            existing = emptyList(),
            preferImageKind = payload.mimeType?.startsWith("image/") == true,
        )
        attachments = rebalanceInlineImageChipsIfNeeded(loaded.chips)
        failedNames = loaded.failedNames
        isLoadingFiles = false
    }
    val failedFileCount = failedNames.size + payload.refusedFileCount

    BackHandler(enabled = !isSending) {
        onDismiss()
    }

    val visualTransformation = remember(
        hasSubject,
        colors.inkReading,
        colors.inkBody,
        colors.statusRunning,
    ) {
        SharedPromptVisualTransformation(
            highlightFirstLineAsSubject = hasSubject,
            subjectColor = colors.inkReading,
            bodyColor = colors.inkBody,
            urlColor = colors.statusRunning,
        )
    }

    val canSend = !isSending && !isLoadingFiles && (draftText.isNotBlank() || attachments.isNotEmpty())

    fun submitSharedConversation() {
        if (!canSend) return
        haptics.sent()
        isSending = true
        val filesToSend = attachments
        val titleCandidate = payload.subject?.trim()?.takeIf { it.isNotEmpty() }
            ?: draftText.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(60)
            ?: filesToSend.first().label
        val isCloudProject = selectedProject?.runtime == ProjectRuntimeTarget.CLOUD ||
            hostScope is AgentsHostFilterScope.AntigravityCloud
        val targetOriginUuid = if (isCloudProject) {
            selectedProject?.originInstanceUuid
        } else {
            selectedProject?.originInstanceUuid
                ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
                ?: connectionState.activeHost?.instanceId?.takeIf { it.isNotBlank() }
        }
        val targetOriginHostName = if (isCloudProject) {
            "Antigravity"
        } else {
            selectedProject?.hostName?.takeIf { it.isNotBlank() && it != "Cloud" }
                ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.name?.takeIf { it.isNotBlank() }
                ?: connectionState.activeHost?.hostname
        }
        val draftId = coordinator.createLocalDraftConversation(
            workspaceUri = selectedProject?.workspaceUri.orEmpty(),
            projectSlug = selectedProject?.name ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
            title = titleCandidate,
            isCloud = isCloudProject,
            cloudProjectId = selectedProject?.cloudProjectId,
            originInstanceUuid = targetOriginUuid,
            originHostName = targetOriginHostName,
            branchName = selectedBranch.takeIf { it.isNotBlank() },
            localProjectId = if (isCloudProject) null else selectedProject?.localProjectId,
        )
        coordinator.chatStore.setHomeDraftInputText("")
        onOpenConversation(draftId)
        // This page closes now, so the send must not end with it.
        (sendScope ?: scope).launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coordinator.sendMessage(
                    cascadeId = draftId,
                    message = draftText.trim(),
                    workspaceUri = selectedProject?.workspaceUri.orEmpty(),
                    attachments = filesToSend,
                    modelId = settingsState.selectedModelId,
                    effort = settingsState.selectedEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = isCloudProject,
                    cloudProjectId = selectedProject?.cloudProjectId,
                    permissionPreset = settingsState.effectivePermissionPresetFor(
                        cascadeId = null,
                        isRemote = isCloudProject,
                    ),
                    instanceUuidOverride = targetOriginUuid,
                    isOptimisticDraft = true,
                    localProjectId = if (isCloudProject) null else selectedProject?.localProjectId,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Error surfaces cleanly inside the opened conversation via Durable Outbox / stepLoadErrorText.
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("android-share-intake-screen"),
    ) {
        // 1. Top bar with the computer in the place of a title
        PocketIonTopAppBar(
            title = "",
            titleStaysInBar = true,
            navigationIcon = {
                PocketIonTopBarIconButton(
                    icon = Icons.Rounded.Menu,
                    contentDescription = tr("Open navigation drawer", "打开导航抽屉"),
                    onClick = onOpenDrawer,
                    modifier = Modifier.testTag("share-btn-drawer"),
                )
            },
            titleContent = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    PocketIonOutlinedChip(
                        label = hostLabel,
                        onClick = { hostMenuExpanded = true },
                        leadingDotSlot = if (isHostOnline) PocketIonAccentSlot.EMERALD else PocketIonAccentSlot.NEUTRAL,
                        showDropdownChevron = true,
                        contentDescription = tr("Computer", "电脑"),
                        modifier = Modifier.testTag("share-chip-host"),
                    )
                    DropdownMenu(
                        expanded = hostMenuExpanded,
                        onDismissRequest = { hostMenuExpanded = false },
                        containerColor = colors.surfaceMenu,
                    ) {
                        knownLocalHosts.forEach { host ->
                            val selected = hostScope is AgentsHostFilterScope.LocalHost &&
                                hostScope.id == host.instanceId
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = host.hostname,
                                        style = type.bodyMedium,
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = SolidGlyphs.Laptop,
                                        contentDescription = null,
                                        tint = if (selected) colors.statusDone else colors.inkSecondary,
                                    )
                                },
                                trailingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = colors.statusDone,
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
                                    if (!selected) haptics.changed()
                                    hostMenuExpanded = false
                                    coordinator.selectHostScope(
                                        targetScope = AgentsHostFilterScope.LocalHost(
                                            id = host.instanceId,
                                            name = host.hostname,
                                        ),
                                        entryPoint = DeviceSwitchEntryPoint.SHARE_INTAKE,
                                        clickedAtMonotonicMs = clickedAt,
                                    )
                                },
                            )
                        }
                        val isCloudScope = hostScope is AgentsHostFilterScope.AntigravityCloud
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = UeWords.cloud(lang),
                                    style = type.bodyMedium,
                                    color = colors.inkReading,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = SolidGlyphs.Cloud,
                                    contentDescription = null,
                                    tint = if (isCloudScope) colors.statusRunning else colors.inkSecondary,
                                )
                            },
                            trailingIcon = if (isCloudScope) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.statusDone,
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
                                if (!isCloudScope) haptics.changed()
                                hostMenuExpanded = false
                                coordinator.selectHostScope(
                                    targetScope = AgentsHostFilterScope.AntigravityCloud,
                                    entryPoint = DeviceSwitchEntryPoint.SHARE_INTAKE,
                                    clickedAtMonotonicMs = clickedAt,
                                )
                            },
                        )
                    }
                }
            },
            actions = {
                PocketIonTopBarIconButton(
                    icon = LineGlyphs.Search,
                    contentDescription = tr("Search", "搜索"),
                    onClick = onOpenSearch,
                    modifier = Modifier.testTag("share-btn-search"),
                )
            },
        )

        // 2. Share Context Hero (`v2-and-share.png`: top ~46dp below bar, left/right 20dp)
        Spacer(modifier = Modifier.height(spacing.s40))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s20),
            verticalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            Text(
                text = greetingText,
                style = type.bodyMedium,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tr("Shared into a new conversation", "已分享到新对话"),
                style = type.headlineMedium,
                color = colors.inkReading,
            )
            Text(
                text = tr(
                    "Review the text, pick where it runs, then send.",
                    "检查内容，选择运行位置后发送。",
                ),
                style = type.bodyMedium,
                color = colors.inkSecondary,
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        // 3. Target Project & Branch Outlined Chips (`32dp r8`, directly above composer)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s12),
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                PocketIonOutlinedChip(
                    label = projectLabel,
                    onClick = { projectMenuExpanded = true },
                    leadingIcon = Icons.Rounded.FolderOpen,
                    showDropdownChevron = true,
                    contentDescription = tr("Project", "项目"),
                    modifier = Modifier.testTag("share-chip-project"),
                )
                DropdownMenu(
                    expanded = projectMenuExpanded,
                    onDismissRequest = { projectMenuExpanded = false },
                    containerColor = colors.surfaceMenu,
                ) {
                    allProjects.forEach { project ->
                        val isCurrent = project.id == selectedProject?.id
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = project.name,
                                    style = type.bodyMedium,
                                    color = colors.inkReading,
                                )
                            },
                            trailingIcon = if (isCurrent) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.statusDone,
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                if (!isCurrent) haptics.changed()
                                projectMenuExpanded = false
                                coordinator.selectProjectForCurrentScope(project.id)
                            },
                        )
                    }
                }
            }

            if (branchOptions.isNotEmpty()) {
                Box {
                    PocketIonOutlinedChip(
                        label = selectedBranch,
                        onClick = { branchMenuExpanded = true },
                        leadingIcon = Icons.Rounded.AccountTree,
                        showDropdownChevron = true,
                        contentDescription = tr("Branch", "分支"),
                        modifier = Modifier.testTag("share-chip-branch"),
                    )
                    DropdownMenu(
                        expanded = branchMenuExpanded,
                        onDismissRequest = { branchMenuExpanded = false },
                        containerColor = colors.surfaceMenu,
                    ) {
                        branchOptions.forEach { branch ->
                            val isCurrent = branch == selectedBranch
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = branch,
                                        style = type.bodyMedium,
                                        color = colors.inkReading,
                                    )
                                },
                                trailingIcon = if (isCurrent) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = colors.statusDone,
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    if (!isCurrent) haptics.changed()
                                    branchMenuExpanded = false
                                    selectedBranch = branch
                                },
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(spacing.s12))

        // 4. Focused Expanded M3 Composer (`2dp #8EB4FF` outline) + Detached `48dp r=16dp` Send FAB
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = spacing.s12, end = spacing.s12, bottom = spacing.s24),
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            verticalAlignment = Alignment.Bottom,
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .testTag("share-composer-card"),
                shape = RoundedCornerShape(radii.xxl28),
                color = colors.surfacePopover,
                border = BorderStroke(spacing.s2, colors.statusRunning),
                shadowElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = spacing.s4,
                            end = spacing.s4,
                            top = spacing.s8,
                            bottom = spacing.s4,
                        ),
                    verticalArrangement = Arrangement.spacedBy(spacing.s4),
                ) {
                    ComposerAttachmentsStrip(
                        chips = attachments,
                        onRemoveChip = { id -> attachments = attachments.filterNot { it.id == id } },
                        isImporting = isLoadingFiles,
                        modifier = Modifier.padding(horizontal = spacing.s10, vertical = spacing.s2),
                    )
                    if (failedFileCount > 0) {
                        val failure = remember(failedNames, failedFileCount) {
                            ActionFeedback.failedAttachments(id = "", names = failedNames, count = failedFileCount)
                        }
                        ShareProblem(tr(failure.textEn, failure.textZh), Modifier.testTag("share-files-failed"))
                    }
                    if (payload.extraFileCount > 0) {
                        val limit = AndroidSharePayloadParser.MAX_FILES
                        ShareProblem(tr("Only the first $limit files were added", "只添加了前 $limit 个文件"))
                    }

                    BasicTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp, max = 220.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = spacing.s12, vertical = spacing.s6)
                            .focusRequester(focusRequester)
                            .testTag("share-composer-input"),
                        textStyle = type.bodyLarge.copy(
                            color = colors.inkReading,
                            lineHeight = 22.4.sp,
                        ),
                        cursorBrush = SolidColor(colors.statusRunning),
                        visualTransformation = visualTransformation,
                        decorationBox = { innerTextField ->
                            if (draftText.isEmpty()) {
                                Text(
                                    text = tr("Add instructions or review shared text…", "补充说明或编辑分享内容…"),
                                    style = type.bodyLarge,
                                    color = colors.inkMuted,
                                )
                            }
                            innerTextField()
                        },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                    ) {
                        PocketIonTopBarIconButton(
                            icon = LineGlyphs.Plus,
                            contentDescription = tr(
                                "Add context, model and permissions",
                                "添加上下文、模型与权限",
                            ),
                            onClick = onOpenAddContext,
                            iconSize = style.iconSizes.composer,
                            modifier = Modifier.testTag("share-btn-add-context"),
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            // Detached 48x48dp M3 Expressive Squircle Send FAB (`r=16dp`, monochrome `#F4F5F6`/`#08090A`)
            val sendLabel = UeWords.send(LocalAppLanguage.current)
            Surface(
                onClick = ::submitSharedConversation,
                enabled = canSend,
                modifier = Modifier
                    .size(spacing.s48)
                    .defaultMinSize(minWidth = style.metrics.minTouchTarget, minHeight = style.metrics.minTouchTarget)
                    .semantics {
                        role = Role.Button
                        contentDescription = sendLabel
                    }
                    .testTag("share-btn-send"),
                shape = RoundedCornerShape(radii.fab),
                color = if (canSend) colors.monochromeCtaBackground else colors.surfaceWell,
                contentColor = if (canSend) colors.monochromeCtaForeground else colors.inkMuted,
                shadowElevation = 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = null,
                        modifier = Modifier.size(style.iconSizes.composer),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareProblem(text: String, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodySmall,
        color = style.colors.statusError,
        modifier = modifier.padding(horizontal = style.spacing.s12, vertical = style.spacing.s2),
    )
}

/**
 * Highlights the shared subject line (`FontWeight.Medium`, primary ink), body lines (`inkBody`),
 * and inline `http(s)://` URLs (`statusRunning` monospace `14sp`) while preserving a strict 1:1
 * character index mapping for native text editing (`OffsetMapping.Identity`).
 */
private class SharedPromptVisualTransformation(
    private val highlightFirstLineAsSubject: Boolean,
    private val subjectColor: Color,
    private val bodyColor: Color,
    private val urlColor: Color,
) : VisualTransformation {

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (raw.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val firstNewline = raw.indexOf('\n')
        val styled = buildAnnotatedString {
            append(raw)
            if (highlightFirstLineAsSubject && firstNewline > 0) {
                addStyle(
                    SpanStyle(color = subjectColor, fontWeight = FontWeight.Medium),
                    start = 0,
                    end = firstNewline,
                )
                if (firstNewline + 1 < raw.length) {
                    addStyle(
                        SpanStyle(color = bodyColor),
                        start = firstNewline + 1,
                        end = raw.length,
                    )
                }
            } else {
                addStyle(SpanStyle(color = bodyColor), start = 0, end = raw.length)
            }
            URL_REGEX.findAll(raw).forEach { match ->
                addStyle(
                    SpanStyle(
                        color = urlColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                    ),
                    start = match.range.first,
                    end = match.range.last + 1,
                )
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    companion object {
        private val URL_REGEX = Regex("""https?://\S+""")
    }
}
