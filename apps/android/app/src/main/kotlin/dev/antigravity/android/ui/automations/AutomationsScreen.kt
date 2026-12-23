package dev.antigravity.android.ui.automations

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DeviceSwitchEntryPoint
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.TriggerCredentialExpiryStatus
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val AUTOMATION_TIME_CHOICES = listOf(
    "12:00 AM", "1:00 AM", "2:00 AM", "3:00 AM", "4:00 AM", "5:00 AM",
    "6:00 AM", "7:00 AM", "8:00 AM", "9:00 AM", "10:00 AM", "11:00 AM",
    "12:00 PM", "1:00 PM", "2:00 PM", "3:00 PM", "4:00 PM", "5:00 PM",
    "6:00 PM", "7:00 PM", "8:00 PM", "9:00 PM", "10:00 PM", "11:00 PM",
)

/**
 * PocketIon v2 Android Automations Hub (Board `130_Android_自动化.html` / `v2-and-automations.png`):
 * - Minimal TopAppBar (`Menu` left, `+` create right) + large display `Automations` title
 * - M3 FilterChip strip (`All`, `Scheduled`, `Always on`, `Paused`)
 * - Compact M3 `Create with Prompt` outlined text field + quick create pill
 * - Cloud Trigger OAuth consent / credential expiry / auth notice banners
 * - Android 16 M3 Expressive segmented card groups (`2dp` gap, `20/4dp` corners, `40×40 r12`
 *   Violet / Emerald / Neutral icon tiles) with compact inline Run, Overflow, and Emerald Switch controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationsScreen(
    coordinator: AntigravityCoreCoordinator,
    onOpenSidebar: () -> Unit = {},
    onOpenAutomationDetail: (String) -> Unit = {},
    onEditAutomation: (String) -> Unit = {},
    onCreateWithPrompt: (String) -> Unit = {},
    initialExpandedMenuAutomationId: String? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    DisposableEffect(lifecycleOwner, coordinator) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !coordinator.isVerificationMode) {
                coordinator.resumeCloudTriggerOAuthPollingIfAwaiting()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(workspaceState.cloudTriggerAuthNotice, workspaceState.cloudTriggerAuthNoticeIsError) {
        val notice = workspaceState.cloudTriggerAuthNotice
        if (!notice.isNullOrEmpty() && !workspaceState.cloudTriggerAuthNoticeIsError) {
            delay(6_000L)
            if (coordinator.workspaceStore.state.value.cloudTriggerAuthNotice == notice) {
                coordinator.clearCloudTriggerAuthNotice()
            }
        }
    }

    val automations = remember(workspaceState.automations, connectionState.selectedHostScope, coordinator.isVerificationMode) {
        val raw = workspaceState.automations
        if (coordinator.isVerificationMode) {
            raw
        } else {
            when (val scope = connectionState.selectedHostScope) {
                is AgentsHostFilterScope.LocalHost -> raw.filter { item ->
                    item.originInstanceUuid.isNullOrBlank() ||
                        item.originInstanceUuid == scope.id
                }
                else -> raw
            }
        }
    }
    LaunchedEffect(
        connectionState.isConnected,
        connectionState.hasPairedBackend,
        connectionState.isDeviceNetworkReachable,
        connectionState.activeHost?.instanceId,
        connectionState.selectedHostScope,
    ) {
        val canFetch = connectionState.isConnected ||
            (connectionState.hasPairedBackend && connectionState.isDeviceNetworkReachable)
        if (!coordinator.isVerificationMode && canFetch) {
            coordinator.refreshAutomations(
                silent = automations.isNotEmpty(),
            )
        }
    }

    var promptInput by rememberSaveable { mutableStateOf("") }
    var sectionFilter by rememberSaveable { mutableStateOf<AutomationSectionKind?>(null) }
    var expandedMenuAutomationId by remember(initialExpandedMenuAutomationId) {
        mutableStateOf(initialExpandedMenuAutomationId)
    }
    var deletingAutomation by remember { mutableStateOf<AutomationItem?>(null) }
    var isPullRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()

    val scheduledItems = remember(automations) {
        automations.filter { it.section == AutomationSectionKind.SCHEDULED }
    }
    val alwaysOnItems = remember(automations) {
        automations.filter { it.section == AutomationSectionKind.ALWAYS_ON }
    }
    val pausedItems = remember(automations) {
        automations.filter { it.section == AutomationSectionKind.PAUSED }
    }

    val activeHost = connectionState.activeHost
    val activeHostName = activeHost?.hostname?.takeIf { it.isNotBlank() }
    val pairedLocalHosts = remember(connectionState.availableRelayInstances, connectionState.knownHosts, activeHost) {
        coordinator.pairedLocalHosts()
    }
    val showsHostScopeSwitcher = !coordinator.isVerificationMode && pairedLocalHosts.size > 1
    var isHostScopeMenuExpanded by remember { mutableStateOf(false) }
    val selectedHostScope = connectionState.selectedHostScope
    val activeHostScopeChipLabel = when (selectedHostScope) {
        AgentsHostFilterScope.AllHosts -> tr("All hosts", "全部主机")
        AgentsHostFilterScope.AntigravityCloud -> tr("Cloud", "云端")
        is AgentsHostFilterScope.LocalHost -> selectedHostScope.name.takeIf { it.isNotBlank() } ?: tr("Host", "主机")
    }
    val onlineLocalCount = remember(
        pairedLocalHosts,
        connectionState.availableRelayInstances,
        connectionState.knownHosts,
        activeHost,
    ) {
        pairedLocalHosts.count { host ->
            connectionState.isLocalHostOnline(host.instanceId, host.hostname)
        }
    }
    val runningOnHostLabel: String? = when (selectedHostScope) {
        is AgentsHostFilterScope.LocalHost -> {
            val displayName = selectedHostScope.name.ifBlank { activeHostName ?: "Host" }
            val isOnline = connectionState.isLocalHostOnline(selectedHostScope.id, displayName)
            if (isOnline) tr("Running on $displayName", "运行主机：$displayName")
            else tr("$displayName offline", "$displayName 已离线")
        }
        AgentsHostFilterScope.AllHosts -> {
            if (pairedLocalHosts.size > 1) {
                if (onlineLocalCount > 0) {
                    tr("All hosts · $onlineLocalCount online", "全部主机 · $onlineLocalCount 台在线")
                } else if (connectionState.isCloudOnline) {
                    tr("Running on Cloud", "运行主机：云端")
                } else {
                    tr("All hosts offline", "全部主机已离线")
                }
            } else {
                activeHostName?.let { tr("Running on $it", "运行主机：$it") }
            }
        }
        AgentsHostFilterScope.AntigravityCloud -> {
            if (pairedLocalHosts.size > 1 && onlineLocalCount > 0) {
                tr("All hosts · $onlineLocalCount online", "全部主机 · $onlineLocalCount 台在线")
            } else if (connectionState.isCloudOnline) {
                tr("Running on Cloud", "运行主机：云端")
            } else {
                activeHostName?.let { tr("Running on $it", "运行主机：$it") }
            }
        }
    }
    val cloudHostLabel = tr("Cloud", "云端")
    val hasMultiOriginAutomations = remember(automations, selectedHostScope, pairedLocalHosts) {
        val distinctOrigins = automations.mapNotNull { it.originInstanceUuid?.trim()?.takeIf { id -> id.isNotEmpty() } }.toSet()
        distinctOrigins.size > 1 || (selectedHostScope == AgentsHostFilterScope.AllHosts && pairedLocalHosts.size > 1)
    }
    fun hostDisplayNameFor(item: AutomationItem): String? {
        val origin = item.originInstanceUuid?.trim().orEmpty()
        if (origin.isEmpty()) return null
        if (origin == "cloud:aicode") return cloudHostLabel
        connectionState.availableRelayInstances.firstOrNull { it.uuid == origin && it.name.isNotBlank() }?.let { return it.name }
        pairedLocalHosts.firstOrNull { it.instanceId == origin && it.hostname.isNotBlank() }?.let { return it.hostname }
        if (activeHost?.instanceId == origin && !activeHostName.isNullOrBlank()) return activeHostName
        return null
    }
    fun appendHostSuffixIfMultiOrigin(base: String, item: AutomationItem): String {
        if (!hasMultiOriginAutomations) return base
        val hostName = hostDisplayNameFor(item)?.takeIf { it.isNotBlank() } ?: return base
        return if (base.contains(hostName, ignoreCase = true)) base else "$base · $hostName"
    }

    fun submitQuickCreate() {
        val text = promptInput.trim()
        if (!coordinator.isVerificationMode) {
            promptInput = ""
            onCreateWithPrompt(text)
            return
        }
        if (text.isEmpty()) return
        promptInput = ""
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.workspaceStore.createAutomationFromPrompt(
                client = null,
                prompt = text,
                projectSlug = workspaceState.selectedProjectId,
            )
        }
    }

    fun triggerPullRefresh() {
        if (isPullRefreshing || coordinator.isVerificationMode) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            isPullRefreshing = true
            try {
                val needsReconnect = connectionState.hasPairedBackend &&
                    connectionState.isDeviceNetworkReachable &&
                    (!connectionState.isConnected || connectionState.activeHost?.isOnline == false)
                if (needsReconnect) {
                    coordinator.reconnectNow()
                }
                coordinator.refreshAutomations(silent = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Connection and automation refresh errors are surfaced via store state.
            } finally {
                isPullRefreshing = false
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
    ) {
        PullToRefreshBox(
            isRefreshing = isPullRefreshing,
            onRefresh = ::triggerPullRefresh,
            state = pullRefreshState,
            indicator = {
                AntigravityPullToRefreshIndicator(
                    state = pullRefreshState,
                    isRefreshing = isPullRefreshing,
                    animated = !coordinator.isVerificationMode,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("automations-pull-refresh"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = spacing.s32),
                verticalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                // 1. Minimal Top Bar (Board 130: Hamburger left | + create right)
                PocketIonTopAppBar(
                    title = "",
                    navigationIcon = {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.Menu,
                            contentDescription = tr("Open sidebar", "打开侧边栏"),
                            onClick = onOpenSidebar,
                            tint = colors.inkReading,
                            modifier = Modifier.testTag("btn-sidebar"),
                        )
                    },
                    actions = {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = tr("New automation", "新建自动化"),
                            onClick = { onCreateWithPrompt("") },
                            tint = colors.inkReading,
                            modifier = Modifier.testTag("btn-new-automation"),
                        )
                    },
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s12),
                    verticalArrangement = Arrangement.spacedBy(spacing.s12),
                ) {
                    // 2. Large Display Heading (Board 130)
                    Text(
                        text = tr("Automations", "自动化"),
                        style = style.typography.headlineMedium,
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = spacing.s12),
                    )

                    // 3. Single-line M3 FilterChip strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = spacing.s4),
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                    ) {
                        AutomationFilterChip(
                            label = tr("All", "全部"),
                            selected = sectionFilter == null,
                            onClick = { sectionFilter = null },
                            modifier = Modifier.testTag("filter-auto-all"),
                        )
                        AutomationFilterChip(
                            label = tr("Scheduled", "定时"),
                            selected = sectionFilter == AutomationSectionKind.SCHEDULED,
                            onClick = { sectionFilter = AutomationSectionKind.SCHEDULED },
                            modifier = Modifier.testTag("filter-auto-scheduled"),
                        )
                        if (coordinator.isVerificationMode || alwaysOnItems.isNotEmpty()) {
                            AutomationFilterChip(
                                label = tr("Always on", "持续运行"),
                                selected = sectionFilter == AutomationSectionKind.ALWAYS_ON,
                                onClick = { sectionFilter = AutomationSectionKind.ALWAYS_ON },
                                modifier = Modifier.testTag("filter-auto-always-on"),
                            )
                        }
                        AutomationFilterChip(
                            label = tr("Paused", "已暂停"),
                            selected = sectionFilter == AutomationSectionKind.PAUSED,
                            onClick = { sectionFilter = AutomationSectionKind.PAUSED },
                            modifier = Modifier.testTag("filter-auto-paused"),
                        )
                        if (showsHostScopeSwitcher) {
                            Box {
                                FilterChip(
                                    selected = selectedHostScope !is AgentsHostFilterScope.AllHosts,
                                    onClick = { isHostScopeMenuExpanded = true },
                                    modifier = Modifier.testTag("automations-host-scope-picker"),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.LaptopMac,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = activeHostScopeChipLabel,
                                            style = style.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    shape = RoundedCornerShape(radii.capsule),
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = colors.surfaceElevated,
                                        labelColor = colors.inkSecondary,
                                        iconColor = colors.inkSecondary,
                                        selectedContainerColor = colors.surfaceElevated,
                                        selectedLabelColor = colors.inkReading,
                                        selectedLeadingIconColor = colors.inkReading,
                                        selectedTrailingIconColor = colors.inkReading,
                                    ),
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                )
                                DropdownMenu(
                                    expanded = isHostScopeMenuExpanded,
                                    onDismissRequest = { isHostScopeMenuExpanded = false },
                                    containerColor = colors.surfaceElevated,
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = tr("All hosts", "全部主机"),
                                                style = style.typography.bodyMedium,
                                                color = colors.inkReading,
                                            )
                                        },
                                        trailingIcon = if (selectedHostScope is AgentsHostFilterScope.AllHosts) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colors.slotIonBlue,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
                                            isHostScopeMenuExpanded = false
                                            coordinator.selectHostScope(
                                                targetScope = AgentsHostFilterScope.AllHosts,
                                                entryPoint = DeviceSwitchEntryPoint.AUTOMATIONS_PICKER,
                                                clickedAtMonotonicMs = clickedAt,
                                            )
                                        },
                                    )
                                    HorizontalDivider(color = colors.subtleDivider)
                                    pairedLocalHosts.forEach { host ->
                                        val isSelected = selectedHostScope is AgentsHostFilterScope.LocalHost &&
                                            selectedHostScope.id == host.instanceId
                                        val isOnline = connectionState.isLocalHostOnline(host.instanceId, host.hostname)
                                        val suffix = if (isOnline) "" else tr(" (Offline)", "（离线）")
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "${host.hostname}$suffix",
                                                    style = style.typography.bodyMedium,
                                                    color = if (isOnline) colors.inkReading else colors.inkMuted,
                                                )
                                            },
                                            trailingIcon = if (isSelected) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        tint = colors.slotIonBlue,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                            onClick = {
                                                val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
                                                isHostScopeMenuExpanded = false
                                                coordinator.selectHostScope(
                                                    targetScope = AgentsHostFilterScope.LocalHost(host.instanceId, host.hostname),
                                                    entryPoint = DeviceSwitchEntryPoint.AUTOMATIONS_PICKER,
                                                    clickedAtMonotonicMs = clickedAt,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. Create with Prompt M3 OutlinedTextField (Board 130).
                    // Hidden in live empty state so the empty card below owns the single primary CTA (atc60).
                    if (coordinator.isVerificationMode || automations.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.s4)
                                .testTag("automation-create-card"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            OutlinedTextField(
                                value = promptInput,
                                onValueChange = { promptInput = it },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("input-automation-prompt"),
                                singleLine = true,
                                shape = RoundedCornerShape(radii.sm8),
                                label = {
                                    Text(
                                        text = tr("Create with Prompt", "通过提示词创建"),
                                        style = style.typography.labelMedium,
                                    )
                                },
                                placeholder = {
                                    Text(
                                        text = tr("Every weekday at 9, summarize…", "每个工作日 9 点总结…"),
                                        style = style.typography.bodyMedium,
                                        color = colors.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                textStyle = style.typography.bodyMedium.copy(color = colors.inkReading),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submitQuickCreate() }),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = colors.slotIonBlue,
                                    unfocusedBorderColor = colors.cardBorder,
                                    focusedLabelColor = colors.slotIonBlue,
                                    unfocusedLabelColor = colors.inkSecondary,
                                    focusedContainerColor = colors.canvasObsidian,
                                    unfocusedContainerColor = colors.canvasObsidian,
                                    cursorColor = colors.slotIonBlue,
                                ),
                            )

                            PocketIonPrimaryButton(
                                text = tr("Create", "创建"),
                                onClick = ::submitQuickCreate,
                                size = PocketIonButtonSize.SMALL_40,
                                modifier = Modifier
                                    .padding(top = spacing.s6)
                                    .testTag("btn-create-automation"),
                            )
                        }
                    }

                    // 5. Load error + Cloud Trigger OAuth / credential expiry / auth notice banners (live mode)
                    if (!coordinator.isVerificationMode) {
                        val unavailableHosts = workspaceState.unavailableAutomationHostNames
                        val signInHosts = workspaceState.signInRequiredAutomationHostNames
                        val loadErr = workspaceState.automationsLoadError
                            ?: workspaceState.lastCapabilityError
                            ?: signInHosts.takeIf { it.isNotEmpty() }?.let {
                            tr(
                                "Sign in to Google again to load automations on ${it.joinToString(", ")}.",
                                "请重新登录 Google，以加载 ${it.joinToString("、")} 上的自动化任务。",
                            )
                        }
                            ?: unavailableHosts.takeIf { it.isNotEmpty() }?.let {
                            tr(
                                "Couldn't refresh automations on ${it.joinToString(", ")}. Showing the last known list.",
                                "未能刷新 ${it.joinToString("、")} 上的自动化任务，当前显示上次的结果。",
                            )
                        }
                        if (!loadErr.isNullOrBlank()) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("automations-error-banner"),
                                shape = RoundedCornerShape(radii.lg16),
                                color = colors.slotCoral.copy(alpha = 0.12f),
                                border = BorderStroke(style.metrics.dividerThickness, colors.slotCoral.copy(alpha = 0.30f)),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = spacing.s12, vertical = spacing.s10),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = colors.slotCoralText,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = loadErr,
                                        style = style.typography.secondary,
                                        color = colors.inkReading,
                                        modifier = Modifier.weight(1f),
                                    )
                                    PocketIonTextActionButton(
                                        text = tr("Retry", "重试"),
                                        onClick = {
                                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                coordinator.refreshAutomations(silent = false)
                                            }
                                        },
                                        modifier = Modifier.testTag("btn-retry-automations"),
                                    )
                                }
                            }
                        }

                        val authNotice = workspaceState.cloudTriggerAuthNotice
                        if (!authNotice.isNullOrEmpty()) {
                            CloudTriggerAuthNoticeBanner(
                                notice = authNotice,
                                isError = workspaceState.cloudTriggerAuthNoticeIsError,
                                onDismiss = { coordinator.clearCloudTriggerAuthNotice() },
                            )
                        }

                        val authState = workspaceState.cloudTriggerAuthState
                        if (authState.needsOAuthConsent(automations)) {
                            CloudTriggerOAuthConsentBanner(
                                pendingOptionNames = authState.pendingOptionNames(automations),
                                isBusy = workspaceState.isAuthorizingCloudTriggers,
                                onConnect = {
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        try {
                                            val validatedUrl = coordinator.beginCloudTriggerOAuthAuthorization()
                                            if (validatedUrl != null) {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(validatedUrl)).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                runCatching { context.startActivity(intent) }
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            // Handled via workspaceStore.cloudTriggerAuthNotice
                                        }
                                    }
                                },
                            )
                        } else {
                            val expiryStatus = remember(automations) {
                                CloudTriggerAuthState.credentialExpiryStatus(
                                    automations = automations,
                                    nowEpochMs = currentTimeMillis(),
                                )
                            }
                            if (expiryStatus != TriggerCredentialExpiryStatus.NONE) {
                                CloudTriggerCredentialExpiryBanner(
                                    status = expiryStatus,
                                    isBusy = workspaceState.isRenewingTriggerCredentials,
                                    onRefresh = {
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                coordinator.renewAllCloudTriggerCredentials()
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Handled via workspaceStore.cloudTriggerAuthNotice
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }

                    // 6. Non-blocking background sync indicator
                    if (!coordinator.isVerificationMode && workspaceState.isLoadingAutomations && !isPullRefreshing) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.s12)
                                .testTag("automations-syncing-indicator"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            PocketIonBrandRingSpinner(
                                size = style.iconSizes.badge,
                                animated = true,
                            )
                            Text(
                                text = tr("Syncing automations…", "正在同步自动化任务…"),
                                style = style.typography.labelMedium,
                                color = colors.inkMuted,
                            )
                        }
                    }

                    // 7. Live Empty State (never overlap with active syncing indicator)
                    if (!coordinator.isVerificationMode && automations.isEmpty() && !workspaceState.isLoadingAutomations) {
                        val offlineHosts = workspaceState.offlineAutomationHostNames
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("automations-empty-card"),
                            shape = RoundedCornerShape(radii.xl20),
                            color = colors.surfaceElevated,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(spacing.s16),
                                verticalArrangement = Arrangement.spacedBy(spacing.s12),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                                ) {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.Schedule,
                                        slot = PocketIonAccentSlot.VIOLET,
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s2),
                                    ) {
                                        Text(
                                            text = when {
                                                workspaceState.hasCompleteAutomationList -> tr("No automations yet", "暂无自动化任务")
                                                workspaceState.hasLoadedAutomations -> tr("No automations to show", "暂无可显示的自动化任务")
                                                else -> tr("Automations haven't loaded yet", "自动化任务尚未加载")
                                            },
                                            style = style.typography.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.inkReading,
                                            modifier = Modifier.testTag("automations-empty-title"),
                                        )
                                        if (offlineHosts.isNotEmpty()) {
                                            Text(
                                                text = tr(
                                                    "Can't read automations on ${offlineHosts.joinToString(", ")} while offline",
                                                    "${offlineHosts.joinToString("、")} 离线，无法读取其自动化任务",
                                                ),
                                                style = style.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                                color = colors.slotAmberText,
                                            )
                                        } else if (activeHost != null && activeHostName != null) {
                                            val activeOnline = connectionState.isLocalHostOnline(
                                                instanceId = activeHost.instanceId,
                                                hostname = activeHostName,
                                            )
                                            val fallbackOnline = if (activeOnline) {
                                                null
                                            } else {
                                                coordinator.pairedLocalHosts().firstOrNull { host ->
                                                    connectionState.isLocalHostOnline(host.instanceId, host.hostname)
                                                }
                                            }
                                            val effectiveOnlineHost = if (activeOnline) activeHostName else fallbackOnline?.hostname
                                            if (effectiveOnlineHost != null) {
                                                Text(
                                                    text = tr("Running on $effectiveOnlineHost", "运行主机：$effectiveOnlineHost"),
                                                    style = style.typography.labelMedium,
                                                    color = colors.inkMuted,
                                                )
                                            } else {
                                                Text(
                                                    text = tr("$activeHostName is offline", "$activeHostName 已离线"),
                                                    style = style.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                                    color = colors.slotAmberText,
                                                )
                                            }
                                        }
                                    }
                                    // With an error, the banner above already offers a retry.
                                    val hasErrorBanner = workspaceState.automationsLoadError != null ||
                                        workspaceState.lastCapabilityError != null
                                    if (!workspaceState.hasLoadedAutomations && !hasErrorBanner) {
                                        PocketIonTextActionButton(
                                            text = tr("Retry", "重试"),
                                            onClick = {
                                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                    coordinator.refreshAutomations(silent = false)
                                                }
                                            },
                                        )
                                    }
                                }
                                Text(
                                    text = tr(
                                        "Run a prompt on a schedule, like a morning summary of yesterday's changes. Runs show up here.",
                                        "按计划定时执行提示词，例如每天早上汇总昨天的变更。运行记录将显示在此处。",
                                    ),
                                    style = style.typography.secondary,
                                    color = colors.inkSecondary,
                                )
                                PocketIonPrimaryButton(
                                    text = tr("Create with Prompt", "用提示词创建"),
                                    leadingIcon = Icons.Rounded.AutoAwesome,
                                    size = PocketIonButtonSize.REGULAR_48,
                                    onClick = {
                                        val seed = promptInput.trim()
                                        promptInput = ""
                                        onCreateWithPrompt(seed)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("btn-empty-agent-automation"),
                                )
                            }
                        }
                    }

                    // 8. Scheduled Section (Board 130: Violet 40×40 r12 clock boxes in M3 Segmented Group)
                    if ((sectionFilter == null || sectionFilter == AutomationSectionKind.SCHEDULED) &&
                        (coordinator.isVerificationMode || scheduledItems.isNotEmpty())
                    ) {
                        AutomationSectionHeader(
                            title = tr("Scheduled · ${scheduledItems.size}", "定时运行 · ${scheduledItems.size}"),
                            trailing = runningOnHostLabel,
                        )
                        if (scheduledItems.isNotEmpty()) {
                            PocketIonSegmentedGroup {
                                scheduledItems.forEachIndexed { idx, item ->
                                    val isStarting = item.recentRuns.firstOrNull()?.status == AutomationRunStatus.STARTING
                                    val subtitleText = when {
                                        item.isRunningNow && isStarting -> tr("Starting…", "正在启动…")
                                        item.isRunningNow -> tr("Running now…", "正在运行…")
                                        item.nextRunText.isNotBlank() && item.nextRunText != "Paused" ->
                                            appendHostSuffixIfMultiOrigin("${item.scheduleSummary} · ${item.nextRunText}", item)
                                        else -> appendHostSuffixIfMultiOrigin(item.scheduleSummary, item)
                                    }
                                    AutomationSegmentedRow(
                                        item = item,
                                        subtitle = subtitleText,
                                        subtitleColor = when {
                                            item.isRunningNow -> colors.statusRunning
                                            item.needsReview -> colors.slotAmberText
                                            else -> colors.inkSecondary
                                        },
                                        iconSlot = PocketIonAccentSlot.VIOLET,
                                        segmentPosition = PocketIonSegmentedPosition.forIndex(idx, scheduledItems.size),
                                        showRunButton = true,
                                        isEnabled = true,
                                        showRestartAction = false,
                                        isMenuExpanded = expandedMenuAutomationId == item.id,
                                        onOpenDetail = { onOpenAutomationDetail(item.id) },
                                        onRunNow = {
                                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                coordinator.runAutomationNow(automationId = item.id)
                                            }
                                        },
                                        onOpenOverflow = { expandedMenuAutomationId = item.id },
                                        onDismissOverflow = { expandedMenuAutomationId = null },
                                        onToggleEnabled = { enabled ->
                                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                                if (enabled) {
                                                    coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = item.id)
                                                } else {
                                                    coordinator.workspaceStore.pauseAutomation(client = rpc, automationId = item.id)
                                                }
                                            }
                                        },
                                        onRestart = {},
                                        onRequestDelete = { deletingAutomation = item },
                                    )
                                }
                            }
                        }
                    }

                    // 9. Always on Section (preserved Always-On sidecars: Emerald/Amber badge)
                    if ((sectionFilter == null || sectionFilter == AutomationSectionKind.ALWAYS_ON) &&
                        (coordinator.isVerificationMode || alwaysOnItems.isNotEmpty())
                    ) {
                        AutomationSectionHeader(
                            title = tr("Always on · ${alwaysOnItems.size}", "持续运行 · ${alwaysOnItems.size}"),
                        )
                        if (alwaysOnItems.isNotEmpty()) {
                            PocketIonSegmentedGroup {
                                alwaysOnItems.forEachIndexed { idx, item ->
                                    AutomationSegmentedRow(
                                        item = item,
                                        subtitle = appendHostSuffixIfMultiOrigin("${item.scheduleSummary} · ${item.lastRunText}", item),
                                        subtitleColor = if (item.needsReview) colors.slotAmberText else colors.inkSecondary,
                                        iconSlot = if (item.needsReview) PocketIonAccentSlot.AMBER else PocketIonAccentSlot.EMERALD,
                                        segmentPosition = PocketIonSegmentedPosition.forIndex(idx, alwaysOnItems.size),
                                        showRunButton = false,
                                        isEnabled = true,
                                        showRestartAction = true,
                                        isMenuExpanded = expandedMenuAutomationId == item.id,
                                        onOpenDetail = { onOpenAutomationDetail(item.id) },
                                        onRunNow = {},
                                        onOpenOverflow = { expandedMenuAutomationId = item.id },
                                        onDismissOverflow = { expandedMenuAutomationId = null },
                                        onToggleEnabled = { enabled ->
                                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                                if (enabled) {
                                                    coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = item.id)
                                                } else {
                                                    coordinator.workspaceStore.pauseAutomation(client = rpc, automationId = item.id)
                                                }
                                            }
                                        },
                                        onRestart = {
                                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                                coordinator.workspaceStore.restartAutomation(client = rpc, automationId = item.id)
                                            }
                                        },
                                        onRequestDelete = { deletingAutomation = item },
                                    )
                                }
                            }
                        }
                    }

                    // 10. Paused Section (Board 130: Neutral 40×40 r12 clock boxes)
                    if ((sectionFilter == null || sectionFilter == AutomationSectionKind.PAUSED) &&
                        (coordinator.isVerificationMode || pausedItems.isNotEmpty())
                    ) {
                        AutomationSectionHeader(
                            title = tr("Paused · ${pausedItems.size}", "已暂停 · ${pausedItems.size}"),
                        )
                        if (pausedItems.isNotEmpty()) {
                            PocketIonSegmentedGroup {
                                pausedItems.forEachIndexed { idx, item ->
                                    AutomationSegmentedRow(
                                        item = item,
                                        subtitle = appendHostSuffixIfMultiOrigin(item.scheduleSummary, item),
                                        subtitleColor = colors.inkMuted,
                                        iconSlot = PocketIonAccentSlot.NEUTRAL,
                                        segmentPosition = PocketIonSegmentedPosition.forIndex(idx, pausedItems.size),
                                        showRunButton = item.isScheduleBuiltin,
                                        isEnabled = false,
                                        showRestartAction = false,
                                        isMenuExpanded = expandedMenuAutomationId == item.id,
                                        onOpenDetail = { onOpenAutomationDetail(item.id) },
                                        onRunNow = {},
                                        onOpenOverflow = { expandedMenuAutomationId = item.id },
                                        onDismissOverflow = { expandedMenuAutomationId = null },
                                        onToggleEnabled = { enabled ->
                                            if (enabled) {
                                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                    val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                                    coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = item.id)
                                                }
                                            }
                                        },
                                        onRestart = {},
                                        onRequestDelete = { deletingAutomation = item },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val pendingDelete = deletingAutomation
        if (pendingDelete != null) {
            DeleteAutomationConfirmDialog(
                title = pendingDelete.title,
                animated = !coordinator.isVerificationMode,
                onDismiss = { deletingAutomation = null },
                onConfirm = {
                    val targetId = pendingDelete.id
                    deletingAutomation = null
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            coordinator.deleteAutomation(automationId = targetId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Rollback & error surfaced via coordinator.workspaceStore
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun AutomationSectionHeader(
    title: String,
    trailing: String? = null,
) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = style.spacing.s12)
            .padding(top = style.spacing.s6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
    ) {
        Text(
            text = title,
            style = style.typography.eyebrow,
            color = style.colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = style.typography.labelMedium,
                color = style.colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AutomationSegmentedRow(
    item: AutomationItem,
    subtitle: String,
    subtitleColor: Color,
    iconSlot: PocketIonAccentSlot,
    segmentPosition: PocketIonSegmentedPosition,
    showRunButton: Boolean,
    isEnabled: Boolean,
    showRestartAction: Boolean,
    isMenuExpanded: Boolean,
    onOpenDetail: () -> Unit,
    onRunNow: () -> Unit,
    onOpenOverflow: () -> Unit,
    onDismissOverflow: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRestart: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
            .clip(pocketIonSegmentedShape(segmentPosition))
            .background(colors.surfaceElevated)
            .antigravityTactilePress(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onOpenDetail,
            )
            .padding(start = spacing.androidRowLeadingInset, end = spacing.s8, top = spacing.s10, bottom = spacing.s10)
            .testTag("automation-card-${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s10),
    ) {
        PocketIonLeadingIconBox(
            icon = Icons.Rounded.Schedule,
            slot = iconSlot,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
        ) {
            Text(
                text = item.title,
                style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                color = if (isEnabled) colors.inkReading else colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = style.typography.rowSubtitle,
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        AutomationRowActionControls(
            item = item,
            showRunButton = showRunButton,
            isEnabled = isEnabled,
            showRestartAction = showRestartAction,
            isMenuExpanded = isMenuExpanded,
            onRunNow = onRunNow,
            onOpenOverflow = onOpenOverflow,
            onDismissOverflow = onDismissOverflow,
            onToggleEnabled = onToggleEnabled,
            onRestart = onRestart,
            onRequestDelete = onRequestDelete,
        )
    }
}

@Composable
private fun localizedCloudTriggerNotice(raw: String): String = when (raw) {
    "Refreshed credentials for all automations." ->
        tr("Refreshed credentials for all automations.", "已刷新全部自动化任务的凭证。")
    "Account connection was not completed." ->
        tr("Account connection was not completed.", "账号关联尚未完成。")
    "Failed to refresh credentials" ->
        tr("Failed to refresh credentials", "刷新凭证失败。")
    "OAuth authorization URL is not available for remote automations." ->
        tr(
            "OAuth authorization URL is not available for remote automations.",
            "当前无法获取云端自动化授权链接，请稍后重试或在网页端完成关联。",
        )
    else -> raw
}

@Composable
private fun CloudTriggerOAuthConsentBanner(
    pendingOptionNames: List<String>,
    isBusy: Boolean,
    onConnect: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val message = if (pendingOptionNames.isNotEmpty()) {
        val enNames = pendingOptionNames.joinToString(", ")
        val zhNames = pendingOptionNames.joinToString("、")
        tr(
            "Connect an account for $enNames so the agent can run automations while you're offline.",
            "关联 $zhNames 账号，以便在你离线时运行云端自动化任务。",
        )
    } else {
        tr(
            "Connect an account so the agent can run automations while you're offline.",
            "关联账号，以便在你离线时运行云端自动化任务。",
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banner-cloud-trigger-oauth-consent"),
        shape = RoundedCornerShape(style.radii.lg16),
        color = colors.slotAmber.copy(alpha = if (colors.isDark) 0.12f else 0.08f),
        border = BorderStroke(style.metrics.dividerThickness, colors.slotAmber.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s12, vertical = spacing.s10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = colors.slotAmberText,
                modifier = Modifier.size(style.iconSizes.row),
            )
            Text(
                text = message,
                style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
            PocketIonSecondaryButton(
                text = if (isBusy) tr("Refreshing…", "正在关联…") else tr("Connect", "关联"),
                onClick = onConnect,
                enabled = !isBusy,
                isLoading = isBusy,
                size = PocketIonButtonSize.SMALL_40,
                modifier = Modifier.testTag("btn-cloud-trigger-oauth-connect"),
            )
        }
    }
}

@Composable
private fun CloudTriggerCredentialExpiryBanner(
    status: TriggerCredentialExpiryStatus,
    isBusy: Boolean,
    onRefresh: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isExpired = status == TriggerCredentialExpiryStatus.EXPIRED
    val accent = if (isExpired) colors.slotCoral else colors.slotAmber
    val accentText = if (isExpired) colors.slotCoralText else colors.slotAmberText
    val message = if (isExpired) {
        tr(
            "Credentials for one or more automations have expired.",
            "一个或多个云端自动化任务的凭证已过期。",
        )
    } else {
        tr(
            "Credentials for one or more automations expire in less than a week.",
            "一个或多个云端自动化任务的凭证将在一周内过期。",
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banner-cloud-trigger-credential-expiry"),
        shape = RoundedCornerShape(style.radii.lg16),
        color = accent.copy(alpha = if (colors.isDark) 0.12f else 0.08f),
        border = BorderStroke(style.metrics.dividerThickness, accent.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s12, vertical = spacing.s10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = accentText,
                modifier = Modifier.size(style.iconSizes.row),
            )
            Text(
                text = message,
                style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
            PocketIonSecondaryButton(
                text = if (isBusy) tr("Refreshing…", "刷新中…") else tr("Refresh", "刷新凭证"),
                onClick = onRefresh,
                enabled = !isBusy,
                isLoading = isBusy,
                size = PocketIonButtonSize.SMALL_40,
                modifier = Modifier.testTag("btn-cloud-trigger-renew-credentials"),
            )
        }
    }
}

@Composable
private fun CloudTriggerAuthNoticeBanner(
    notice: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isSuccess = notice == "Refreshed credentials for all automations."
    val accent = when {
        isError -> colors.slotCoral
        isSuccess -> colors.slotEmerald
        else -> colors.slotAmber
    }
    val accentText = when {
        isError -> colors.slotCoralText
        isSuccess -> colors.slotEmeraldText
        else -> colors.slotAmberText
    }
    val icon = when {
        isError -> Icons.Rounded.WarningAmber
        isSuccess -> Icons.Rounded.CheckCircle
        else -> Icons.Rounded.Info
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banner-cloud-trigger-auth-notice"),
        shape = RoundedCornerShape(style.radii.lg16),
        color = accent.copy(alpha = if (colors.isDark) 0.12f else 0.08f),
        border = BorderStroke(style.metrics.dividerThickness, accent.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s12, vertical = spacing.s10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentText,
                modifier = Modifier.size(style.iconSizes.row),
            )
            Text(
                text = localizedCloudTriggerNotice(notice),
                style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(spacing.s28),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = tr("Dismiss", "关闭"),
                    tint = colors.inkMuted,
                    modifier = Modifier.size(style.iconSizes.badge),
                )
            }
        }
    }
}

@Composable
private fun AutomationFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(style.radii.sm8),
        label = {
            Text(
                text = label,
                style = style.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
            )
        },
        leadingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(style.iconSizes.badge),
                )
            }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = colors.tonalButtonBackground,
            selectedLabelColor = colors.inkReading,
            selectedLeadingIconColor = colors.inkReading,
            containerColor = Color.Transparent,
            labelColor = colors.inkSecondary,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = colors.cardBorder,
            selectedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
private fun AutomationRowActionControls(
    item: AutomationItem,
    showRunButton: Boolean,
    isEnabled: Boolean,
    showRestartAction: Boolean,
    isMenuExpanded: Boolean,
    onRunNow: () -> Unit,
    onOpenOverflow: () -> Unit,
    onDismissOverflow: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRestart: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s2),
    ) {
        if (showRunButton) {
            val runDisabled = !isEnabled || item.isRunningNow
            IconButton(
                onClick = onRunNow,
                enabled = !runDisabled,
                modifier = Modifier
                    .size(36.dp)
                    .alpha(if (runDisabled && !item.isRunningNow) 0.35f else 1f)
                    .testTag("btn-run-${item.id}"),
            ) {
                if (item.isRunningNow) {
                    PocketIonBrandRingSpinner(
                        size = style.iconSizes.badge,
                        animated = true,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = tr("Run ${item.title} now", "立即运行 ${item.title}"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(style.iconSizes.row),
                    )
                }
            }
        }

        Box {
            IconButton(
                onClick = onOpenOverflow,
                modifier = Modifier
                    .size(36.dp)
                    .background(
                        color = if (isMenuExpanded) colors.surfaceWell else Color.Transparent,
                        shape = RoundedCornerShape(style.radii.sm8),
                    )
                    .testTag("btn-overflow-${item.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = tr("Actions", "更多操作"),
                    tint = if (isMenuExpanded) colors.inkReading else colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }

            DropdownMenu(
                expanded = isMenuExpanded,
                onDismissRequest = onDismissOverflow,
                containerColor = colors.surfacePopover,
                shape = RoundedCornerShape(style.radii.md12),
                modifier = Modifier
                    .width(168.dp)
                    .testTag("automation-overflow-menu"),
            ) {
                if (showRestartAction) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = tr("Restart", "重启"),
                                style = style.typography.bodyMedium,
                                color = colors.inkReading,
                                maxLines = 1,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(style.iconSizes.row),
                            )
                        },
                        onClick = {
                            onDismissOverflow()
                            onRestart()
                        },
                        modifier = Modifier.testTag("menu-restart-automation"),
                    )
                    HorizontalDivider(color = colors.subtleDivider)
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = tr("Delete", "删除"),
                            style = style.typography.bodyMedium,
                            color = colors.destructiveForeground,
                            maxLines = 1,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = colors.destructiveForeground,
                            modifier = Modifier.size(style.iconSizes.row),
                        )
                    },
                    onClick = {
                        onDismissOverflow()
                        onRequestDelete()
                    },
                    modifier = Modifier.testTag("menu-delete-automation"),
                )
            }
        }

        AutomationEmeraldSwitch(
            checked = isEnabled,
            onCheckedChange = onToggleEnabled,
            modifier = Modifier
                .scale(0.82f)
                .testTag("toggle-automation-${item.id}"),
        )
    }
}

@Composable
private fun AutomationEmeraldSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.inkOnPrimaryCta,
            checkedTrackColor = colors.slotEmerald,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = colors.inkSecondary,
            uncheckedTrackColor = colors.surfaceWell,
            uncheckedBorderColor = colors.cardBorder,
        ),
    )
}

@Composable
private fun DeleteAutomationConfirmDialog(
    title: String,
    animated: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    PocketIonConfirmDialog(
        title = tr("Delete automation", "删除自动化"),
        message = tr(
            "Are you sure you want to delete \"$title\"? Existing conversation history will remain intact.",
            "确定要删除“$title”吗？已有对话记录将保留。",
        ),
        confirmText = tr("Delete", "删除"),
        cancelText = tr("Cancel", "取消"),
        icon = Icons.Rounded.DeleteOutline,
        isDestructive = true,
        animated = animated,
        dialogTestTag = "dialog-delete-automation",
        cancelTestTag = "btn-cancel-delete-automation",
        confirmTestTag = "btn-confirm-delete-automation",
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

@Composable
private fun AutomationNotFound(
    showsMessage: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(style.colors.canvasObsidian)
            .statusBarsPadding(),
    ) {
        if (!showsMessage) return@Column
        PocketIonTopAppBar(
            title = "",
            navigationIcon = { AntigravityBackButton(onClick = onBack, modifier = Modifier.testTag("btn-back")) },
        )
        Text(
            text = tr("Automation not found", "未找到该自动化任务"),
            style = style.typography.rowTitle,
            color = style.colors.inkReading,
            modifier = Modifier.padding(horizontal = style.spacing.s24),
        )
        Text(
            text = tr(
                "This automation may have been deleted on another device.",
                "该自动化任务可能已在其他设备上删除。",
            ),
            style = style.typography.secondary,
            color = style.colors.inkSecondary,
            modifier = Modifier.padding(horizontal = style.spacing.s24, vertical = style.spacing.s6),
        )
    }
}

/** Says why an action on this automation failed, or that an accepted run has not been reported yet. */
@Composable
private fun AutomationActionFeedback(error: String?, isAwaitingRunReport: Boolean) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val hasError = !error.isNullOrBlank()
    if (!hasError && !isAwaitingRunReport) return
    val text = if (hasError) {
        error.orEmpty()
    } else {
        tr(
            "The host accepted this run but hasn't reported it yet. It will appear under Runs once it starts.",
            "主机已接受本次运行，但尚未上报记录。开始执行后会显示在下方运行记录中。",
        )
    }
    val slotColor = if (hasError) colors.slotCoral else colors.slotAmber
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.radii.lg16))
            .background(slotColor.copy(alpha = 0.12f))
            .padding(horizontal = style.spacing.s12, vertical = style.spacing.s10)
            .testTag(if (hasError) "automation-detail-error" else "automation-detail-awaiting-run"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s10),
    ) {
        Icon(
            imageVector = if (hasError) Icons.Rounded.WarningAmber else Icons.Rounded.Schedule,
            contentDescription = null,
            tint = if (hasError) colors.slotCoralText else colors.slotAmberText,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = text,
            style = style.typography.secondary,
            color = colors.inkReading,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * PocketIon v2 Android Automation Detail (Board `131_Android_自动化详情.html` / `v2-and-automation-detail.png`):
 * - Minimal TopAppBar (`Back` left, `Edit` + `MoreVert` right) + large display title
 * - Status + Action row: Emerald M3 Switch (`Active`/`Paused`) left + `Run Now` primary pill right
 * - 2-row Metadata `PocketIonSegmentedGroup` (`Schedule`, `Agent`) + Next Run caption
 * - `Instructions` surface (`r=20dp`, `surfaceElevated`) with `Edit` action
 * - `Runs · N` `PocketIonSegmentedGroup` with status indicators, optional `Retry` pill, and empty state.
 */
@Composable
fun AutomationDetailScreen(
    coordinator: AntigravityCoreCoordinator,
    automationId: String = "auto-nightly-audit",
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onOpenConversation: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    // Never fall back to a different automation: "Run Now" and "Delete" act on what is shown here.
    val automation = remember(workspaceState.automations, automationId) {
        workspaceState.automations.firstOrNull { it.id == automationId }
    }
    var isLeavingAfterDelete by remember { mutableStateOf(false) }
    if (automation == null) {
        AutomationNotFound(
            showsMessage = !isLeavingAfterDelete,
            onBack = onBack,
            modifier = modifier,
        )
        return
    }

    val isPaused = automation.section == AutomationSectionKind.PAUSED
    var detailMenuExpanded by remember { mutableStateOf(false) }
    var showDetailDeleteConfirm by remember { mutableStateOf(false) }
    var showAllRuns by remember(automationId) { mutableStateOf(false) }

    val runsOnHostLabel = remember(automation, connectionState) {
        val originUuid = automation.originInstanceUuid?.trim().orEmpty()
        val resolved = if (originUuid.isNotEmpty()) {
            connectionState.availableRelayInstances
                .firstOrNull { it.uuid == originUuid }?.name?.takeIf { it.isNotBlank() }
                ?: connectionState.knownHosts
                    .firstOrNull { it.instanceId == originUuid }?.hostname?.takeIf { it.isNotBlank() }
        } else null
        resolved
            ?: connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() }
            ?: "Desktop"
    }

    val nextRunDisplay = when {
        isPaused || automation.nextRunText == "Paused" -> tr("Paused", "已暂停")
        automation.nextRunText == "Tonight, 02:00" -> tr(
            "Tonight, ${automation.timeLabel} (${automation.timezoneLabel})",
            "今晚 ${automation.timeLabel}（${automation.timezoneLabel}）",
        )
        automation.nextRunText.isNotBlank() -> {
            val tz = automation.timezoneLabel.trim()
            if (tz.isNotEmpty()
                && !automation.nextRunText.contains("(")
                && !automation.nextRunText.contains("GMT")
                && !automation.nextRunText.contains("UTC")
            ) {
                "${automation.nextRunText} ($tz)"
            } else {
                automation.nextRunText
            }
        }
        automation.timeLabel.isNotBlank() -> {
            val tz = automation.timezoneLabel.trim()
            if (tz.isNotEmpty()) "${automation.timeLabel} ($tz)" else automation.timeLabel
        }
        else -> tr("Scheduled", "已计划")
    }

    val togglePaused: () -> Unit = {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            if (isPaused) {
                coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = automation.id)
            } else {
                coordinator.workspaceStore.pauseAutomation(client = rpc, automationId = automation.id)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = spacing.s32),
            verticalArrangement = Arrangement.spacedBy(spacing.s14),
        ) {
            // 1. Minimal Top App Bar (Board 131: Back | Edit + Overflow)
            PocketIonTopAppBar(
                title = "",
                navigationIcon = {
                    AntigravityBackButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-back"),
                    )
                },
                actions = {
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Edit,
                        contentDescription = tr("Edit automation", "编辑自动化"),
                        onClick = { onEdit(automation.id) },
                        tint = colors.inkReading,
                        modifier = Modifier.testTag("btn-edit-automation"),
                    )
                    Box {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = tr("Actions", "更多操作"),
                            onClick = { detailMenuExpanded = true },
                            tint = colors.inkReading,
                            modifier = Modifier.testTag("btn-detail-overflow-automation"),
                        )
                        DropdownMenu(
                            expanded = detailMenuExpanded,
                            onDismissRequest = { detailMenuExpanded = false },
                            containerColor = colors.surfacePopover,
                            shape = RoundedCornerShape(radii.md12),
                            modifier = Modifier
                                .width(168.dp)
                                .testTag("automation-detail-overflow-menu"),
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("Delete", "删除"),
                                        style = style.typography.bodyMedium,
                                        color = colors.destructiveForeground,
                                        maxLines = 1,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = colors.destructiveForeground,
                                        modifier = Modifier.size(style.iconSizes.row),
                                    )
                                },
                                onClick = {
                                    detailMenuExpanded = false
                                    showDetailDeleteConfirm = true
                                },
                                modifier = Modifier.testTag("menu-detail-delete-automation"),
                            )
                        }
                    }
                },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s12),
                verticalArrangement = Arrangement.spacedBy(spacing.s14),
            ) {
                // 2. Large Display Title (Board 131)
                Text(
                    text = automation.title,
                    style = style.typography.headlineMedium,
                    color = colors.inkReading,
                    modifier = Modifier.padding(horizontal = spacing.s12),
                )

                // 3. Control Row: Emerald Switch + Active/Paused left | Run Now pill right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = style.metrics.minTouchTarget)
                            .clip(RoundedCornerShape(radii.capsule))
                            .clickable(role = Role.Switch, onClick = togglePaused)
                            .padding(end = spacing.s10)
                            .testTag("btn-automation-pause-resume"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                    ) {
                        AutomationEmeraldSwitch(
                            checked = !isPaused,
                            onCheckedChange = { togglePaused() },
                        )
                        Text(
                            text = when {
                                isPaused -> tr("Paused", "已暂停")
                                automation.section == AutomationSectionKind.ALWAYS_ON -> tr("Always on", "持续运行")
                                else -> tr("Active", "已启用")
                            },
                            style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                            color = if (isPaused) colors.inkSecondary else colors.inkReading,
                        )
                    }

                    val isStarting = automation.recentRuns.firstOrNull()?.status == AutomationRunStatus.STARTING
                    PocketIonPrimaryButton(
                        text = when {
                            automation.isRunningNow && isStarting -> tr("Starting…", "正在启动…")
                            automation.isRunningNow -> tr("Running…", "运行中…")
                            else -> tr("Run Now", "立即运行")
                        },
                        leadingIcon = if (automation.isRunningNow) null else Icons.Rounded.PlayArrow,
                        isLoading = automation.isRunningNow,
                        size = PocketIonButtonSize.SMALL_40,
                        onClick = {
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                coordinator.runAutomationNow(automationId = automation.id)
                            }
                        },
                        modifier = Modifier.testTag("btn-automation-run-now"),
                    )
                }

                AutomationActionFeedback(
                    error = workspaceState.automationActionError(automation.id),
                    isAwaitingRunReport = automation.isAwaitingRunReport,
                )

                // 4. Metadata 2-Row Segmented Card (Board 131: Schedule + Agent)
                PocketIonSegmentedGroup {
                    PocketIonListRow(
                        title = automation.repeatsLabel.ifBlank { automation.scheduleSummary },
                        subtitle = tr("Schedule", "计划"),
                        segmentPosition = PocketIonSegmentedPosition.TOP,
                        showChevron = true,
                        leadingContent = {
                            PocketIonLeadingIconBox(
                                icon = Icons.Rounded.Schedule,
                                slot = PocketIonAccentSlot.NEUTRAL,
                            )
                        },
                        onClick = { onEdit(automation.id) },
                    )
                    PocketIonListRow(
                        title = "${automation.modelLabel} · $runsOnHostLabel",
                        subtitle = tr("Agent · ${automation.projectSlug}", "代理 · ${automation.projectSlug}"),
                        segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                        showChevron = true,
                        leadingContent = {
                            PocketIonLeadingIconBox(
                                icon = Icons.Rounded.AutoAwesome,
                                slot = PocketIonAccentSlot.NEUTRAL,
                            )
                        },
                        onClick = { onEdit(automation.id) },
                    )
                }

                // 5. Next Run Caption (keeps exact standalone nextRunDisplay node for atc20b)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                ) {
                    Text(
                        text = tr("Next run", "下次运行"),
                        style = style.typography.labelMedium,
                        color = colors.inkMuted,
                    )
                    Text(
                        text = "·",
                        style = style.typography.labelMedium,
                        color = colors.inkMuted,
                    )
                    Text(
                        text = nextRunDisplay,
                        style = style.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // 6. Instructions Section (Board 131)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s12)
                        .padding(top = spacing.s4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tr("Instructions", "执行指令"),
                        style = style.typography.eyebrow,
                        color = colors.inkSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = tr("Edit", "编辑"),
                        style = style.typography.eyebrow.copy(fontWeight = FontWeight.Medium),
                        color = colors.slotIonBlueText,
                        modifier = Modifier
                            .clip(RoundedCornerShape(radii.sm8))
                            .clickable { onEdit(automation.id) }
                            .padding(horizontal = spacing.s6, vertical = spacing.s2),
                    )
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("automation-prompt-card"),
                    shape = RoundedCornerShape(radii.xl20),
                    color = colors.surfaceElevated,
                ) {
                    Text(
                        text = automation.prompt,
                        style = style.typography.bodyLarge,
                        color = colors.inkReading,
                        modifier = Modifier.padding(spacing.s16),
                    )
                }

                // 7. Runs Section (Board 131)
                val visibleRuns = if (showAllRuns) automation.recentRuns else automation.recentRuns.take(5)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s12)
                        .padding(top = spacing.s4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tr("Runs · ${automation.recentRuns.size}", "运行记录 · ${automation.recentRuns.size}"),
                        style = style.typography.eyebrow,
                        color = colors.inkSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    if (automation.recentRuns.size > 5) {
                        Text(
                            text = if (showAllRuns) tr("Show less", "收起") else tr("All runs", "全部记录"),
                            style = style.typography.eyebrow.copy(fontWeight = FontWeight.Medium),
                            color = colors.slotIonBlueText,
                            modifier = Modifier
                                .clip(RoundedCornerShape(radii.sm8))
                                .clickable { showAllRuns = !showAllRuns }
                                .padding(horizontal = spacing.s6, vertical = spacing.s2),
                        )
                    }
                }

                if (automation.recentRuns.isEmpty()) {
                    PocketIonSegmentedGroup {
                        PocketIonListRow(
                            title = tr("No runs yet", "暂无运行记录"),
                            subtitle = tr("Tap Run now or wait for the next trigger.", "点击“立即运行”或等待下次触发后显示"),
                            segmentPosition = PocketIonSegmentedPosition.SINGLE,
                            leadingContent = {
                                PocketIonLeadingIconBox(
                                    icon = Icons.Rounded.Schedule,
                                    slot = PocketIonAccentSlot.NEUTRAL,
                                )
                            },
                            modifier = Modifier.testTag("automation-recent-runs-empty"),
                        )
                    }
                } else {
                    PocketIonSegmentedGroup {
                        visibleRuns.forEachIndexed { idx, run ->
                            val targetCascadeId = run.cascadeId?.takeIf { it.isNotBlank() }
                                ?: automation.lastRunCascadeId?.takeIf { it.isNotBlank() }
                            val runTitle = if (run.status == AutomationRunStatus.STARTING) {
                                tr("Starting · just now", "正在启动 · 刚刚")
                            } else {
                                run.timestampLabel
                            }
                            val runSummary = if (run.status == AutomationRunStatus.STARTING &&
                                run.summary == "Waiting for host to record this run…"
                            ) {
                                tr("Waiting for host to record this run…", "已派发主机，等待运行记录落盘…")
                            } else {
                                run.summary
                            }
                            val statusSlot = when (run.status) {
                                AutomationRunStatus.SUCCEEDED -> PocketIonAccentSlot.EMERALD
                                AutomationRunStatus.NEEDS_REVIEW -> PocketIonAccentSlot.AMBER
                                AutomationRunStatus.FAILED -> PocketIonAccentSlot.CORAL
                                AutomationRunStatus.STARTING,
                                AutomationRunStatus.RUNNING,
                                -> PocketIonAccentSlot.ION_BLUE
                            }
                            val pos = PocketIonSegmentedPosition.forIndex(idx, visibleRuns.size)

                            PocketIonListRow(
                                title = runTitle,
                                subtitle = runSummary,
                                segmentPosition = pos,
                                showChevron = targetCascadeId != null && !run.canRetry,
                                leadingContent = {
                                    Box(
                                        modifier = Modifier
                                            .size(style.metrics.androidIconBoxSize)
                                            .clip(RoundedCornerShape(radii.md12))
                                            .background(statusSlot.androidIconBoxFill(colors)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        when (run.status) {
                                            AutomationRunStatus.SUCCEEDED -> Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = statusSlot.textColor(colors),
                                                modifier = Modifier.size(style.iconSizes.row),
                                            )
                                            AutomationRunStatus.NEEDS_REVIEW -> StatusDot(
                                                color = colors.slotAmber,
                                                size = spacing.s10,
                                                glow = false,
                                            )
                                            AutomationRunStatus.FAILED -> Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = null,
                                                tint = colors.slotCoralText,
                                                modifier = Modifier.size(style.iconSizes.row),
                                            )
                                            AutomationRunStatus.STARTING -> PocketIonBrandRingSpinner(
                                                size = style.iconSizes.badge,
                                                animated = !coordinator.isVerificationMode,
                                            )
                                            AutomationRunStatus.RUNNING -> StatusDot(
                                                color = colors.statusRunning,
                                                size = spacing.s10,
                                                glow = true,
                                            )
                                        }
                                    }
                                },
                                trailingContent = if (run.canRetry) {
                                    {
                                        PocketIonSecondaryButton(
                                            text = tr("Retry", "重试"),
                                            size = PocketIonButtonSize.SMALL_40,
                                            onClick = {
                                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                    coordinator.retryAutomationRun(
                                                        automationId = automation.id,
                                                        runId = run.id,
                                                    )
                                                }
                                            },
                                            modifier = Modifier.testTag("btn-retry-${run.id}"),
                                        )
                                    }
                                } else null,
                                onClick = targetCascadeId?.let { cid ->
                                    { onOpenConversation(cid) }
                                },
                                modifier = Modifier.testTag("automation-run-${run.id}"),
                            )
                        }
                    }
                }
            }
        }

        if (showDetailDeleteConfirm) {
            DeleteAutomationConfirmDialog(
                title = automation.title,
                animated = !coordinator.isVerificationMode,
                onDismiss = { showDetailDeleteConfirm = false },
                onConfirm = {
                    showDetailDeleteConfirm = false
                    isLeavingAfterDelete = true
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            coordinator.deleteAutomation(automationId = automation.id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Rollback & error surfaced via coordinator.workspaceStore
                        }
                    }
                    onBack()
                },
            )
        }
    }
}

/**
 * PocketIon v2 Android Edit Automation Modal Sheet (Board `132_Android_编辑自动化.html` / `v2-and-automation-edit.png`):
 * - Material 3 Expressive modal bottom sheet (`PocketIonModalSheet`, `r=28dp` top corners, `36×4dp` handle,
 *   `Edit Automation` title, `Save` action, `Close` button `btn-close-edit-automation`)
 * - Name `OutlinedTextField` (`input-edit-automation-name`)
 * - Nested 3-row `PocketIonSegmentedGroup` (`surfacePopover` on `surfaceSheetContainer`):
 *   read-only `This computer` host row (RPC cannot migrate hosts), dynamic `Model` dropdown (`picker-automation-model`),
 *   and `Project` dropdown
 * - `Trigger` card (`label-automation-trigger`) with inline cadence & full 24h time dropdown selectors
 * - `Instructions` multi-line `OutlinedTextField` (`input-edit-automation-prompt`)
 * - Unattended footer caption + confirmation-gated `Delete automation` destructive action (`btn-delete-automation`).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AutomationEditScreen(
    coordinator: AntigravityCoreCoordinator,
    automationId: String = "auto-nightly-audit",
    onDismiss: () -> Unit,
    onDeleted: () -> Unit = onDismiss,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val automation = remember(workspaceState.automations, automationId) {
        workspaceState.automations.firstOrNull { it.id == automationId }
            ?: workspaceState.automations.firstOrNull()
    }
    val isAlwaysOnAutomation = automation?.section == AutomationSectionKind.ALWAYS_ON
    val preservedSection = automation?.section ?: AutomationSectionKind.SCHEDULED

    val catalogModels = remember(settingsState.models) {
        settingsState.models.ifEmpty { CascadeModelConfig.liveDefaultCatalog }
    }
    val enabledModels = remember(catalogModels) {
        catalogModels.filter { !it.isDisabled }
    }
    val defaultModel = remember(catalogModels, enabledModels, settingsState.selectedModelId) {
        catalogModels.firstOrNull { it.containsModelId(settingsState.selectedModelId) }
            ?: enabledModels.firstOrNull()
    }
    val defaultModelDisplayName = defaultModel?.displayName ?: "Gemini 4 Neon"
    val initialMatchedModel = remember(automationId, automation?.modelLabel, enabledModels) {
        val raw = automation?.modelLabel?.trim().orEmpty()
        if (raw.isEmpty()) {
            null
        } else {
            enabledModels.firstOrNull {
                it.modelId.equals(raw, ignoreCase = true) ||
                    it.displayName.equals(raw, ignoreCase = true) ||
                    it.canonicalDisplayName.equals(raw, ignoreCase = true)
            }
        }
    }

    val desktopFallback = tr("Desktop", "桌面端")
    val boundHostName = remember(automation, connectionState, desktopFallback) {
        val originUuid = automation?.originInstanceUuid?.trim().orEmpty()
        val resolved = if (originUuid.isNotEmpty()) {
            connectionState.availableRelayInstances
                .firstOrNull { it.uuid == originUuid }?.name?.takeIf { it.isNotBlank() }
                ?: connectionState.knownHosts
                    .firstOrNull { it.instanceId == originUuid }?.hostname?.takeIf { it.isNotBlank() }
        } else null
        resolved
            ?: connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() }
            ?: desktopFallback
    }

    var name by remember(automationId) { mutableStateOf(automation?.title ?: "") }
    var prompt by remember(automationId) { mutableStateOf(automation?.prompt ?: "") }
    var projectSlug by remember(automationId) { mutableStateOf(automation?.projectSlug ?: "") }
    var projectMenuExpanded by remember { mutableStateOf(false) }
    var repeatCadence by remember(automationId) { mutableStateOf("Every day") }
    var cadenceMenuExpanded by remember { mutableStateOf(false) }
    var timeLabel by remember(automationId) { mutableStateOf(automation?.timeLabel?.ifBlank { "2:00 AM" } ?: "2:00 AM") }
    var timeMenuExpanded by remember { mutableStateOf(false) }
    var selectedModelArg by remember(automationId) { mutableStateOf<String?>(initialMatchedModel?.modelId) }
    var selectedModelLabel by remember(automationId) {
        mutableStateOf(initialMatchedModel?.displayName ?: defaultModelDisplayName)
    }
    var modelMenuExpanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val projectChoices = remember(workspaceState.projects, projectSlug) {
        val names = workspaceState.projects.map { it.name }.filter { it.isNotBlank() }.distinct()
        when {
            names.isEmpty() -> if (projectSlug.isNotBlank()) listOf(projectSlug) else emptyList()
            projectSlug in names -> names
            projectSlug.isBlank() -> names
            else -> listOf(projectSlug) + names
        }
    }

    val cadenceOptions = listOf(
        "Every hour" to tr("Every hour", "每小时"),
        "Every day" to tr("Every day", "每天"),
        "Weekdays" to tr("Weekdays", "工作日"),
        "Every week" to tr("Every week", "每周"),
    )
    val currentCadenceDisplay = cadenceOptions.firstOrNull { it.first == repeatCadence }?.second ?: repeatCadence

    val timeChoices = remember(timeLabel) {
        if (timeLabel in AUTOMATION_TIME_CHOICES) AUTOMATION_TIME_CHOICES else listOf(timeLabel) + AUTOMATION_TIME_CHOICES
    }

    fun computeCronExpression(): String {
        val tzId = java.util.TimeZone.getDefault().id
        val cleaned = timeLabel.trim().uppercase()
        val isPm = cleaned.endsWith("PM")
        val isAm = cleaned.endsWith("AM")
        val parts = cleaned.removeSuffix("AM").removeSuffix("PM").trim().split(":")
        var hour = parts.firstOrNull()?.toIntOrNull() ?: 2
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0
        if (isPm && hour < 12) hour += 12
        if (isAm && hour == 12) hour = 0
        val clampedHour = hour.coerceIn(0, 23)
        val clampedMinute = minute.coerceIn(0, 59)
        return when (repeatCadence) {
            "Every hour" -> "CRON_TZ=$tzId $clampedMinute * * * *"
            "Weekdays" -> "CRON_TZ=$tzId $clampedMinute $clampedHour * * 1-5"
            "Every week" -> "CRON_TZ=$tzId $clampedMinute $clampedHour * * 1"
            else -> "CRON_TZ=$tzId $clampedMinute $clampedHour * * *"
        }
    }

    fun saveAndDismiss() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            coordinator.workspaceStore.updateAutomation(
                client = rpc,
                automationId = automationId,
                title = name,
                prompt = prompt,
                projectSlug = projectSlug,
                section = preservedSection,
                repeatsLabel = repeatCadence,
                timeLabel = timeLabel,
                modelLabel = selectedModelLabel,
                modelArg = selectedModelArg,
                cronExpression = computeCronExpression(),
            )
        }
        onDismiss()
    }

    Box(modifier = modifier.fillMaxSize()) {
        PocketIonModalSheet(
            title = tr("Edit Automation", "编辑自动化"),
            onDismiss = onDismiss,
            showCloseButton = true,
            closeTestTag = "btn-close-edit-automation",
            animated = !coordinator.isVerificationMode,
            sheetModifier = Modifier.fillMaxHeight(0.92f),
            backdrop = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.canvasObsidian),
                )
            },
            headerTrailingContent = {
                PocketIonTextActionButton(
                    text = tr("Save", "保存"),
                    onClick = ::saveAndDismiss,
                    tint = colors.slotIonBlueText,
                    modifier = Modifier.testTag("btn-save-automation"),
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.s4),
                verticalArrangement = Arrangement.spacedBy(spacing.s14),
            ) {
                // 1. Name OutlinedTextField (Board 132)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr("Name", "名称")) },
                    singleLine = true,
                    shape = RoundedCornerShape(radii.sm8),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input-edit-automation-name"),
                    textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.slotIonBlue,
                        unfocusedBorderColor = colors.cardBorder,
                        focusedLabelColor = colors.slotIonBlue,
                        unfocusedLabelColor = colors.inkSecondary,
                        focusedContainerColor = colors.surfaceSheetContainer,
                        unfocusedContainerColor = colors.surfaceSheetContainer,
                        cursorColor = colors.slotIonBlue,
                    ),
                )

                // 2. Nested 3-Row Segmented Card (Board 132: This computer [read-only] | Model | Project)
                PocketIonSegmentedGroup {
                    // Row 1: Bound host — explicitly read-only (updateAutomation RPC cannot migrate triggers across hosts)
                    PocketIonListRow(
                        title = tr("This computer", "本机电脑"),
                        trailingValue = boundHostName,
                        segmentPosition = PocketIonSegmentedPosition.TOP,
                        containerColor = colors.surfacePopover,
                        leadingContent = {
                            PocketIonLeadingIconBox(
                                icon = Icons.Rounded.LaptopMac,
                                slot = PocketIonAccentSlot.EMERALD,
                            )
                        },
                    )

                    // Row 2: Model selector
                    Box(modifier = Modifier.fillMaxWidth()) {
                        val modelDisplayText = if (selectedModelArg == null) {
                            tr("$selectedModelLabel (Default)", "$selectedModelLabel（默认）")
                        } else {
                            selectedModelLabel
                        }
                        PocketIonListRow(
                            title = tr("Model", "模型"),
                            trailingValue = modelDisplayText,
                            segmentPosition = PocketIonSegmentedPosition.MIDDLE,
                            containerColor = colors.surfacePopover,
                            showChevron = true,
                            leadingContent = {
                                PocketIonLeadingIconBox(
                                    icon = Icons.Rounded.AutoAwesome,
                                    slot = PocketIonAccentSlot.NEUTRAL,
                                )
                            },
                            onClick = { modelMenuExpanded = true },
                            modifier = Modifier.testTag("picker-automation-model"),
                        )
                        DropdownMenu(
                            expanded = modelMenuExpanded,
                            onDismissRequest = { modelMenuExpanded = false },
                            containerColor = colors.surfacePopover,
                            shape = RoundedCornerShape(radii.md12),
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("$defaultModelDisplayName (Default)", "$defaultModelDisplayName（默认）"),
                                        style = style.typography.bodyMedium,
                                        color = colors.inkReading,
                                    )
                                },
                                trailingIcon = if (selectedModelArg == null) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = colors.slotIonBlue,
                                            modifier = Modifier.size(style.iconSizes.row),
                                        )
                                    }
                                } else null,
                                onClick = {
                                    selectedModelArg = null
                                    selectedModelLabel = defaultModelDisplayName
                                    modelMenuExpanded = false
                                },
                                modifier = Modifier.testTag("model-option-default"),
                            )
                            HorizontalDivider(color = colors.subtleDivider)
                            enabledModels.forEach { model ->
                                val isSelected = selectedModelArg == model.modelId
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = model.displayName,
                                            style = style.typography.bodyMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    trailingIcon = if (isSelected) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = colors.slotIonBlue,
                                                modifier = Modifier.size(style.iconSizes.row),
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        selectedModelArg = model.modelId
                                        selectedModelLabel = model.displayName
                                        modelMenuExpanded = false
                                    },
                                    modifier = Modifier.testTag("model-option-${model.modelId}"),
                                )
                            }
                        }
                    }

                    // Row 3: Project selector
                    Box(modifier = Modifier.fillMaxWidth()) {
                        PocketIonListRow(
                            title = tr("Project", "项目"),
                            trailingValue = projectSlug.ifBlank { tr("Select", "选择") },
                            segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                            containerColor = colors.surfacePopover,
                            showChevron = true,
                            leadingContent = {
                                PocketIonLeadingIconBox(
                                    icon = Icons.Rounded.Folder,
                                    slot = PocketIonAccentSlot.NEUTRAL,
                                )
                            },
                            onClick = { projectMenuExpanded = true },
                            modifier = Modifier.testTag("picker-automation-project"),
                        )
                        DropdownMenu(
                            expanded = projectMenuExpanded,
                            onDismissRequest = { projectMenuExpanded = false },
                            containerColor = colors.surfacePopover,
                            shape = RoundedCornerShape(radii.md12),
                        ) {
                            projectChoices.forEach { slug ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = slug,
                                            style = style.typography.bodyMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    trailingIcon = if (slug == projectSlug) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = colors.slotIonBlue,
                                                modifier = Modifier.size(style.iconSizes.row),
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        projectSlug = slug
                                        projectMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }

                // Helper caption under Environment/Model/Project card
                Text(
                    text = if (isAlwaysOnAutomation) {
                        tr(
                            "Runs continuously on $boundHostName with your local files and tools.",
                            "在 $boundHostName 上持续运行，可使用本机文件与工具。",
                        )
                    } else {
                        tr(
                            "Uses your local files and tools on $boundHostName. Schedules only.",
                            "在 $boundHostName 上使用本机文件与工具，仅支持定时触发。",
                        )
                    },
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = spacing.s8),
                )

                // 3. Trigger Section (Board 132: cadence + time inline dropdowns inside surfacePopover card)
                Text(
                    text = tr("Trigger", "触发方式"),
                    style = style.typography.eyebrow,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = spacing.s8),
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("label-automation-trigger"),
                    shape = RoundedCornerShape(radii.lg16),
                    color = colors.surfacePopover,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(spacing.s14),
                        verticalArrangement = Arrangement.spacedBy(spacing.s12),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(style.iconSizes.row),
                            )
                            Text(
                                text = if (isAlwaysOnAutomation) tr("Always on", "常驻") else tr("Scheduled", "定时执行"),
                                style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                                color = colors.inkReading,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = automation?.timezoneLabel ?: "GMT+8:00",
                                style = style.typography.labelMedium,
                                color = colors.inkMuted,
                            )
                        }

                        if (!isAlwaysOnAutomation) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                            ) {
                                // Cadence selector pill
                                Box {
                                    SchedulePickerPill(
                                        label = currentCadenceDisplay,
                                        onClick = { cadenceMenuExpanded = true },
                                    )
                                    DropdownMenu(
                                        expanded = cadenceMenuExpanded,
                                        onDismissRequest = { cadenceMenuExpanded = false },
                                        containerColor = colors.surfaceElevated,
                                        shape = RoundedCornerShape(radii.md12),
                                    ) {
                                        cadenceOptions.forEach { (option, displayLabel) ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = displayLabel,
                                                        style = style.typography.bodyMedium,
                                                        color = colors.inkReading,
                                                    )
                                                },
                                                trailingIcon = if (repeatCadence == option) {
                                                    {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Check,
                                                            contentDescription = null,
                                                            tint = colors.slotIonBlue,
                                                            modifier = Modifier.size(style.iconSizes.row),
                                                        )
                                                    }
                                                } else null,
                                                onClick = {
                                                    repeatCadence = option
                                                    cadenceMenuExpanded = false
                                                },
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = tr("at", "于"),
                                    style = style.typography.secondary,
                                    color = colors.inkSecondary,
                                )

                                // Time selector pill (full 24h choices)
                                Box {
                                    SchedulePickerPill(
                                        label = timeLabel,
                                        onClick = { timeMenuExpanded = true },
                                    )
                                    DropdownMenu(
                                        expanded = timeMenuExpanded,
                                        onDismissRequest = { timeMenuExpanded = false },
                                        containerColor = colors.surfaceElevated,
                                        shape = RoundedCornerShape(radii.md12),
                                    ) {
                                        timeChoices.forEach { choice ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = choice,
                                                        style = style.typography.bodyMedium,
                                                        color = colors.inkReading,
                                                    )
                                                },
                                                trailingIcon = if (choice == timeLabel) {
                                                    {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Check,
                                                            contentDescription = null,
                                                            tint = colors.slotIonBlue,
                                                            modifier = Modifier.size(style.iconSizes.row),
                                                        )
                                                    }
                                                } else null,
                                                onClick = {
                                                    timeLabel = choice
                                                    timeMenuExpanded = false
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Instructions Multi-line OutlinedTextField (Board 132)
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text(tr("Instructions", "执行指令")) },
                    minLines = 3,
                    shape = RoundedCornerShape(radii.sm8),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input-edit-automation-prompt"),
                    textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.slotIonBlue,
                        unfocusedBorderColor = colors.slotIonBlue.copy(alpha = 0.65f),
                        focusedLabelColor = colors.slotIonBlue,
                        unfocusedLabelColor = colors.slotIonBlueText,
                        focusedContainerColor = colors.surfaceSheetContainer,
                        unfocusedContainerColor = colors.surfaceSheetContainer,
                        cursorColor = colors.slotIonBlue,
                    ),
                )

                // 5. Footer Caption
                Text(
                    text = tr(
                        "Each run opens a new conversation. Unattended runs deny approval gates automatically and mark the run as Needs review.",
                        "每次运行都会创建新对话。无人值守模式下需要审批的操作将自动拒绝，并标记为「待审查」。",
                    ),
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = spacing.s8),
                )

                // 6. Destructive Delete Action
                PocketIonDestructiveButton(
                    text = tr("Delete automation", "删除自动化"),
                    textOnly = true,
                    size = PocketIonButtonSize.REGULAR_48,
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.testTag("btn-delete-automation"),
                )

                Spacer(modifier = Modifier.height(spacing.s8))
            }
        }

        if (showDeleteConfirm) {
            DeleteAutomationConfirmDialog(
                title = name.ifBlank { automation?.title.orEmpty() },
                animated = !coordinator.isVerificationMode,
                onDismiss = { showDeleteConfirm = false },
                onConfirm = {
                    showDeleteConfirm = false
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            coordinator.deleteAutomation(automationId = automationId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Rollback & error surfaced via coordinator.workspaceStore
                        }
                    }
                    onDeleted()
                },
            )
        }
    }
}

@Composable
private fun SchedulePickerPill(
    label: String,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(style.radii.sm8),
        color = colors.surfaceElevated,
        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 36.dp)
                .padding(horizontal = spacing.s12, vertical = spacing.s6),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s4),
        ) {
            Text(
                text = label,
                style = style.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(style.iconSizes.badge),
            )
        }
    }
}
