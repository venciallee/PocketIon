package dev.antigravity.android.ui.automations

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonMenuDivider
import dev.antigravity.android.core.ui.components.PocketIonMenuItem
import dev.antigravity.android.core.ui.components.PocketIonPageSection
import dev.antigravity.android.core.ui.components.PocketIonPageSectionHeader
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DeviceSwitchEntryPoint
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationListPresentation
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.TriggerCredentialExpiryStatus
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Automations (UE `v2-and-automations`): the list of what runs by itself. The bar names the page, `+` opens the New
 * Automation form, and Create with Prompt is the one-line way to say the same. A row opens its automation; a long press
 * offers Run now, Pause, Restart and Delete. The computer is named once, beside the first section title.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationsScreen(
    coordinator: AntigravityCoreCoordinator,
    onOpenSidebar: () -> Unit = {},
    onOpenAutomationDetail: (String) -> Unit = {},
    onNewAutomation: () -> Unit = {},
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
    val lang = LocalAppLanguage.current
    val pairedLocalHosts = remember(connectionState.availableRelayInstances, connectionState.knownHosts, activeHost) {
        coordinator.pairedLocalHosts()
    }
    val selectedHostScope = connectionState.selectedHostScope
    val hostLabel = automationHostLabel(connectionState, pairedLocalHosts, coordinator.isVerificationMode, lang)
    val canSwitchHost = !coordinator.isVerificationMode && pairedLocalHosts.size > 1
    val hostAccessory: @Composable () -> Unit = {
        AutomationHostAccessory(
            label = hostLabel,
            pairedHosts = pairedLocalHosts,
            selectedScope = selectedHostScope,
            isOnline = { connectionState.isLocalHostOnline(it.instanceId, it.hostname) },
            onSelectScope = if (canSwitchHost) {
                { target ->
                    coordinator.selectHostScope(
                        targetScope = target,
                        entryPoint = DeviceSwitchEntryPoint.AUTOMATIONS_PICKER,
                        clickedAtMonotonicMs = coordinator.deviceSwitchTelemetry.nowMs(),
                    )
                }
            } else {
                null
            },
        )
    }

    // Filters only name kinds that exist; when the picked kind runs out the page shows everything again.
    val presentKinds = listOf(
        AutomationSectionKind.SCHEDULED to scheduledItems,
        AutomationSectionKind.ALWAYS_ON to alwaysOnItems,
        AutomationSectionKind.PAUSED to pausedItems,
    ).filter { (_, items) -> items.isNotEmpty() }
    val showsFilters = AutomationListPresentation.showsFilters(scheduledItems.size, alwaysOnItems.size, pausedItems.size)
    val activeFilter = sectionFilter?.takeIf { kind -> showsFilters && presentKinds.any { it.first == kind } }
    val visibleSections = presentKinds.filter { (kind, _) -> activeFilter == null || activeFilter == kind }

    val cloudHostLabel = UeWords.cloud(lang)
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
    fun mutate(action: suspend (AntigravityKmpRpcClient?) -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            action(if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient())
        }
    }
    fun actionsFor(item: AutomationItem) = AutomationRowActions(
        onOpen = { onOpenAutomationDetail(item.id) },
        onRunNow = {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { coordinator.runAutomationNow(automationId = item.id) }
        },
        onPause = { mutate { rpc -> coordinator.workspaceStore.pauseAutomation(client = rpc, automationId = item.id) } },
        onResume = { mutate { rpc -> coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = item.id) } },
        onRestart = { mutate { rpc -> coordinator.workspaceStore.restartAutomation(client = rpc, automationId = item.id) } },
        onDelete = { deletingAutomation = item },
    )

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
                coordinator.refreshAutomationsFromPull()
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
            Column(modifier = Modifier.fillMaxSize()) {
                PocketIonTopAppBar(
                    title = tr("Automations", "自动化"),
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
                            icon = LineGlyphs.Plus,
                            contentDescription = UeWords.newAutomation(lang),
                            onClick = onNewAutomation,
                            tint = colors.inkReading,
                            modifier = Modifier.testTag("btn-new-automation"),
                        )
                    },
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = spacing.s16, end = spacing.s16, top = spacing.s8, bottom = spacing.s32),
                    verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
                ) {
                    if (showsFilters) {
                        AutomationFilterStrip(
                            selected = activeFilter,
                            present = presentKinds.map { it.first },
                            onSelect = { sectionFilter = it },
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                    }

                    // An empty list has one way to start, its own card (atc60).
                    if (coordinator.isVerificationMode || automations.isNotEmpty()) {
                        AutomationPromptField(
                            text = promptInput,
                            onTextChange = { promptInput = it },
                            onSubmit = ::submitQuickCreate,
                        )
                    }

                    // Load error + Cloud Trigger OAuth / credential expiry / auth notice banners (live mode)
                    if (!coordinator.isVerificationMode) {
                        val unavailableHosts = workspaceState.unavailableAutomationHostNames
                        val signInHosts = workspaceState.signInRequiredAutomationHostNames
                        val loadErr = workspaceState.automationsLoadError
                            ?: workspaceState.lastCapabilityError
                            ?: signInHosts.takeIf { it.isNotEmpty() }?.let { hosts ->
                                ComputerWords.fillAll(
                                    tr(
                                        "Sign in to Google again to load automations on {name}.",
                                        "请重新登录 Google，以加载 {name} 上的自动化。",
                                    ),
                                    hosts,
                                    lang,
                                )
                            }
                            ?: unavailableHosts.takeIf { it.isNotEmpty() }?.let { hosts ->
                                ComputerWords.fillAll(
                                    tr(
                                        "Couldn’t refresh automations on {name}. Showing the last known list.",
                                        "无法刷新 {name} 上的自动化，当前显示上次的结果。",
                                    ),
                                    hosts,
                                    lang,
                                )
                            }
                        if (!loadErr.isNullOrBlank()) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("automations-error-banner"),
                                shape = RoundedCornerShape(radii.card),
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
                                        text = UeWords.retry(lang),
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

                        workspaceState.automationSetupIssue?.let { issue ->
                            val runsOn = workspaceState.automations.firstOrNull { it.id == issue.automationId }
                            AutomationSetupNotice(
                                issue = issue,
                                // Without its automation the list doesn't say where it runs.
                                computerName = runsOn?.let { automationComputerName(it, connectionState) },
                                onDismiss = coordinator.workspaceStore::dismissAutomationSetupIssue,
                            )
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

                    // Non-blocking background sync indicator
                    if (!coordinator.isVerificationMode && workspaceState.isLoadingAutomations && !isPullRefreshing) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("automations-syncing-indicator"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            PocketIonBrandRingSpinner(
                                size = style.iconSizes.badge,
                                animated = true,
                            )
                            Text(
                                text = tr("Syncing automations…", "正在同步自动化…"),
                                style = style.typography.labelMedium,
                                color = colors.inkMuted,
                                modifier = Modifier.weight(1f),
                            )
                            // With nothing listed yet there is no section to carry it, and a slow computer needs a way out.
                            if (visibleSections.isEmpty()) hostAccessory()
                        }
                    }

                    if (!coordinator.isVerificationMode && automations.isEmpty() && !workspaceState.isLoadingAutomations) {
                        AutomationsEmptyState(
                            hasLoaded = workspaceState.hasLoadedAutomations,
                            isComplete = workspaceState.hasCompleteAutomationList,
                            offlineHosts = workspaceState.offlineAutomationHostNames,
                            // With an error, the banner above already offers a retry.
                            offersRetry = !workspaceState.hasLoadedAutomations &&
                                workspaceState.automationsLoadError == null && workspaceState.lastCapabilityError == null,
                            onRetry = {
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    coordinator.refreshAutomations(silent = false)
                                }
                            },
                            hostAccessory = hostAccessory,
                            onCreateWithPrompt = {
                                val seed = promptInput.trim()
                                promptInput = ""
                                onCreateWithPrompt(seed)
                            },
                        )
                    }

                    visibleSections.forEachIndexed { sectionIndex, (kind, items) ->
                        PocketIonPageSection(
                            title = automationSectionTitle(kind, items.size),
                            trailing = if (sectionIndex == 0) hostAccessory else null,
                        ) {
                            PocketIonSegmentedGroup {
                                items.forEachIndexed { index, item ->
                                    AutomationRow(
                                        item = item,
                                        hostSuffix = if (hasMultiOriginAutomations) hostDisplayNameFor(item) else null,
                                        segmentPosition = PocketIonSegmentedPosition.forIndex(index, items.size),
                                        isMenuExpanded = expandedMenuAutomationId == item.id,
                                        onMenuExpandedChange = { expandedMenuAutomationId = if (it) item.id else null },
                                        animated = !coordinator.isVerificationMode,
                                        actions = actionsFor(item),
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
private fun automationSectionTitle(kind: AutomationSectionKind, count: Int): String = when (kind) {
    AutomationSectionKind.SCHEDULED -> tr("Scheduled · $count", "定时运行 · $count")
    AutomationSectionKind.ALWAYS_ON -> "${UeWords.alwaysOn(LocalAppLanguage.current)} · $count"
    AutomationSectionKind.PAUSED -> tr("Paused · $count", "已暂停 · $count")
}

/** Nothing to list: why that is, what an automation is, and the one way to make the first. */
@Composable
internal fun AutomationsEmptyState(
    hasLoaded: Boolean,
    isComplete: Boolean,
    offlineHosts: List<String>,
    offersRetry: Boolean,
    onRetry: () -> Unit,
    hostAccessory: @Composable () -> Unit,
    onCreateWithPrompt: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
        PocketIonPageSectionHeader(title = tr("Scheduled", "定时运行"), trailing = hostAccessory)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("automations-empty-card"),
            shape = RoundedCornerShape(style.radii.card),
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
                    horizontalArrangement = Arrangement.spacedBy(spacing.s16),
                ) {
                    PocketIonLeadingIconBox(icon = SolidGlyphs.Clock, slot = PocketIonAccentSlot.VIOLET)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.s2)) {
                        Text(
                            text = when {
                                isComplete -> tr("No automations yet", "暂无自动化")
                                hasLoaded -> tr("No automations to show", "暂无可显示的自动化")
                                else -> tr("Automations haven’t loaded yet", "自动化尚未加载")
                            },
                            style = style.typography.titleMedium,
                            color = colors.inkReading,
                            modifier = Modifier.testTag("automations-empty-title"),
                        )
                        if (offlineHosts.isNotEmpty()) {
                            Text(
                                text = ComputerWords.fillAll(
                                    tr("Can’t read automations on {name} while offline.", "{name} 离线，无法读取其自动化。"),
                                    offlineHosts,
                                    LocalAppLanguage.current,
                                ),
                                style = style.typography.bodyMedium,
                                color = colors.slotAmberText,
                            )
                        }
                    }
                    if (offersRetry) {
                        PocketIonTextActionButton(text = UeWords.retry(LocalAppLanguage.current), onClick = onRetry)
                    }
                }
                Text(
                    text = tr(
                        "Run a prompt on a schedule, like a morning summary of yesterday’s changes. Runs show up here.",
                        "按计划定时执行提示词，例如每天早上汇总昨天的变更。运行记录将显示在此处。",
                    ),
                    style = style.typography.bodyMedium,
                    color = colors.inkSecondary,
                )
                PocketIonPrimaryButton(
                    text = tr("Create with a prompt", "用提示词创建"),
                    leadingIcon = SolidGlyphs.Sparkle,
                    size = PocketIonButtonSize.REGULAR_48,
                    onClick = onCreateWithPrompt,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn-empty-agent-automation"),
                )
            }
        }
    }
}

@Composable
private fun localizedCloudTriggerNotice(raw: String): String = when (raw) {
    "Refreshed credentials for all automations." ->
        tr("Refreshed credentials for all automations.", "已刷新全部自动化的凭证。")
    "Account connection was not completed." ->
        tr("Account connection was not completed.", "账号关联尚未完成。")
    "Failed to refresh credentials" ->
        UeWords.couldnt(tr("refresh credentials", "刷新凭证"), LocalAppLanguage.current)
    "OAuth authorization URL is not available for remote automations." ->
        tr(
            "Couldn’t open the sign-in page for Cloud automations. Retry later.",
            "无法打开云端自动化的授权页面。请稍后重试，或在网页端完成关联。",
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
            "Connect an account for $enNames so the agent can run automations while you’re offline.",
            "关联 $zhNames 账号，以便在你离线时运行云端自动化。",
        )
    } else {
        tr(
            "Connect an account so the agent can run automations while you’re offline.",
            "关联账号，以便在你离线时运行云端自动化。",
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banner-cloud-trigger-oauth-consent"),
        shape = RoundedCornerShape(style.radii.card),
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
            "一个或多个云端自动化的凭证已过期。",
        )
    } else {
        tr(
            "Credentials for one or more automations expire in less than a week.",
            "一个或多个云端自动化的凭证将在一周内过期。",
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banner-cloud-trigger-credential-expiry"),
        shape = RoundedCornerShape(style.radii.card),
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
    val colors = LocalPocketIonStyle.current.colors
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
    DismissibleNotice(
        text = localizedCloudTriggerNotice(notice),
        icon = icon,
        accent = accent,
        accentText = accentText,
        testTag = "banner-cloud-trigger-auth-notice",
        onDismiss = onDismiss,
    )
}

/** A line in the list that the user can close. */
@Composable
internal fun DismissibleNotice(
    text: String,
    icon: ImageVector,
    accent: Color,
    accentText: Color,
    testTag: String,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(style.radii.card),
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
                text = text,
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
                    contentDescription = UeWords.close(LocalAppLanguage.current),
                    tint = colors.inkMuted,
                    modifier = Modifier.size(style.iconSizes.badge),
                )
            }
        }
    }
}

@Composable
internal fun DeleteAutomationConfirmDialog(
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
        confirmText = UeWords.delete(LocalAppLanguage.current),
        cancelText = UeWords.cancel(LocalAppLanguage.current),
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
            text = tr("Automation not found", "未找到该自动化"),
            style = style.typography.rowTitle,
            color = style.colors.inkReading,
            modifier = Modifier.padding(horizontal = style.spacing.s24),
        )
        Text(
            text = tr(
                "This automation may have been deleted on another device.",
                "该自动化可能已在其他设备上删除。",
            ),
            style = style.typography.secondary,
            color = style.colors.inkSecondary,
            modifier = Modifier.padding(horizontal = style.spacing.s24, vertical = style.spacing.s6),
        )
    }
}

/** Says why an action on this automation failed, or that an accepted run has not been reported yet. */
@Composable
internal fun AutomationActionFeedback(error: String?, isAwaitingRunReport: Boolean, computerName: String?) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val hasError = !error.isNullOrBlank()
    if (!hasError && !isAwaitingRunReport) return
    val text = if (hasError) {
        error.orEmpty()
    } else {
        ComputerWords.fill(
            tr(
                "{name} accepted this run but hasn’t reported it yet. It shows up under Runs once it starts.",
                "{name} 已接受本次运行，但还没有上报。开始后会显示在运行记录中。",
            ),
            computerName,
            LocalAppLanguage.current,
        )
    }
    val slotColor = if (hasError) colors.slotCoral else colors.slotAmber
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.radii.card))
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
    /** Outlives the page, which closes while the automation is being deleted. */
    deleteScope: CoroutineScope = rememberCoroutineScope(),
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

    val runsOnHostName = remember(automation, connectionState) {
        if (automation.isCloudAutomation) return@remember "Cloud"
        val originUuid = automation.originInstanceUuid?.trim().orEmpty()
        val resolved = if (originUuid.isNotEmpty()) {
            connectionState.availableRelayInstances
                .firstOrNull { it.uuid == originUuid }?.name?.takeIf { it.isNotBlank() }
                ?: connectionState.knownHosts
                    .firstOrNull { it.instanceId == originUuid }?.hostname?.takeIf { it.isNotBlank() }
        } else null
        resolved
            ?: connectionState.activeHost?.hostname
    }
    val lang = LocalAppLanguage.current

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
            verticalArrangement = Arrangement.spacedBy(spacing.s4),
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
                        icon = LineGlyphs.Edit,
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
                        PocketIonDropdownMenu(
                            expanded = detailMenuExpanded,
                            onDismissRequest = { detailMenuExpanded = false },
                            width = 220.dp,
                            modifier = Modifier.testTag("automation-detail-overflow-menu"),
                        ) {
                            if (automation.section == AutomationSectionKind.ALWAYS_ON) {
                                PocketIonMenuItem(
                                    label = tr("Restart", "重启"),
                                    icon = LineGlyphs.Refresh,
                                    onClick = {
                                        detailMenuExpanded = false
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                            coordinator.workspaceStore.restartAutomation(client = rpc, automationId = automation.id)
                                        }
                                    },
                                    modifier = Modifier.testTag("menu-detail-restart-automation"),
                                )
                                PocketIonMenuDivider()
                            }
                            PocketIonMenuItem(
                                label = UeWords.delete(lang),
                                icon = LineGlyphs.Trash,
                                isDestructive = true,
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

            // The page keeps what belongs together 12 apart; between two sections this comes on top.
            val untilNextSection = spacing.sectionGap - spacing.s12
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s12),
                verticalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                // 2. Large Display Title (Board 131)
                Text(
                    text = automation.title,
                    style = style.typography.headlineMedium.copy(lineHeight = 40.sp).wholeLines(),
                    color = colors.inkReading,
                    modifier = Modifier.padding(horizontal = spacing.s16),
                )

                // 3. Control Row: Emerald Switch + Active/Paused left | Run Now pill right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(style.metrics.buttonSmallHeight),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .height(style.metrics.buttonSmallHeight)
                            .clip(RoundedCornerShape(radii.capsule))
                            .clickable(role = Role.Switch, onClick = togglePaused)
                            .padding(end = spacing.s10)
                            .testTag("btn-automation-pause-resume"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                    ) {
                        PocketIonSwitch(
                            checked = !isPaused,
                            onCheckedChange = { togglePaused() },
                        )
                        Text(
                            text = when {
                                isPaused -> tr("Paused", "已暂停")
                                automation.section == AutomationSectionKind.ALWAYS_ON -> UeWords.alwaysOn(lang)
                                else -> tr("Active", "已启用")
                            },
                            style = style.typography.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isPaused) colors.inkSecondary else colors.inkReading,
                        )
                    }

                    val isStarting = automation.recentRuns.firstOrNull()?.status == AutomationRunStatus.STARTING
                    PocketIonPrimaryButton(
                        text = when {
                            automation.isRunningNow && isStarting -> tr("Starting…", "正在启动…")
                            automation.isRunningNow -> tr("Running…", "运行中…")
                            else -> UeWords.runNow(lang)
                        },
                        leadingIcon = if (automation.isRunningNow) null else LineGlyphs.Play,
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
                    computerName = runsOnHostName,
                )

                // 4. Metadata 2-Row Segmented Card (Board 131: Schedule + Agent)
                PocketIonSegmentedGroup {
                    PocketIonListRow(
                        title = automation.repeatsLabel.ifBlank { automation.scheduleSummary },
                        subtitle = UeWords.schedule(lang),
                        segmentPosition = PocketIonSegmentedPosition.TOP,
                        showChevron = true,
                        leadingContent = {
                            PocketIonLeadingIconBox(
                                icon = SolidGlyphs.Clock,
                                slot = PocketIonAccentSlot.NEUTRAL,
                            )
                        },
                        onClick = { onEdit(automation.id) },
                    )
                    PocketIonListRow(
                        title = "${automation.modelLabel} · ${ComputerWords.label(runsOnHostName, lang)}",
                        subtitle = if (AutomationListPresentation.namesNoProject(automation.projectSlug)) {
                            tr("Agent", "Agent")
                        } else {
                            tr("Agent · ${automation.projectSlug}", "Agent · ${automation.projectSlug}")
                        },
                        segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                        showChevron = true,
                        leadingContent = {
                            PocketIonLeadingIconBox(
                                icon = SolidGlyphs.Sparkle,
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
                        .padding(horizontal = spacing.s16),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                ) {
                    Text(
                        text = tr("Next run", "下次运行"),
                        style = style.typography.bodyMedium.wholeLines(),
                        color = colors.inkSecondary,
                    )
                    Text(
                        text = "·",
                        style = style.typography.bodyMedium.wholeLines(),
                        color = colors.inkSecondary,
                    )
                    Text(
                        text = nextRunDisplay,
                        style = style.typography.bodyMedium.wholeLines(),
                        color = colors.inkSecondary,
                    )
                }

                // 6. Instructions Section (Board 131)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = untilNextSection)
                        .padding(horizontal = spacing.s16),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tr("Instructions", "执行指令"),
                        style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold).wholeLines(),
                        color = colors.inkSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = UeWords.edit(lang),
                        style = style.typography.titleSmall,
                        color = colors.slotIonBlueText,
                        modifier = Modifier
                            .clip(RoundedCornerShape(radii.sm8))
                            .clickable { onEdit(automation.id) }
                            .padding(vertical = spacing.s2),
                    )
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("automation-prompt-card"),
                    shape = RoundedCornerShape(radii.card),
                    color = colors.surfaceElevated,
                ) {
                    Text(
                        text = automation.prompt,
                        style = style.typography.bodyLarge,
                        color = colors.inkBody,
                        modifier = Modifier.padding(horizontal = spacing.s20, vertical = spacing.s14),
                    )
                }

                // 7. Runs Section (Board 131)
                val visibleRuns = if (showAllRuns) automation.recentRuns else automation.recentRuns.take(5)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = untilNextSection)
                        .padding(horizontal = spacing.s16),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tr("Runs · ${automation.recentRuns.size}", "运行记录 · ${automation.recentRuns.size}"),
                        style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold).wholeLines(),
                        color = colors.inkSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    if (automation.recentRuns.size > 5) {
                        Text(
                            text = if (showAllRuns) tr("Show less", "收起") else tr("All runs", "全部记录"),
                            style = style.typography.titleSmall,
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
                            subtitle = tr("Tap Run now or wait for the next trigger.", "点按“立即运行”或等待下次触发后显示"),
                            segmentPosition = PocketIonSegmentedPosition.SINGLE,
                            leadingContent = {
                                PocketIonLeadingIconBox(
                                    icon = SolidGlyphs.Clock,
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
                            val runSummary = if (run.status == AutomationRunStatus.STARTING &&
                                run.summary == "Waiting for host to record this run…"
                            ) {
                                ComputerWords.fill(
                                    tr("Waiting for {name} to record this run…", "正在等待 {name} 记录这次运行…"),
                                    runsOnHostName,
                                    lang,
                                )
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
                                title = automationRunTitle(run, LocalPageNow.current, LocalAppLanguage.current),
                                titleSpoken = if (LocalPageNow.current.isKnown(run.atEpochMs)) {
                                    automationRunTitle(run, LocalPageNow.current, LocalAppLanguage.current, UeTime.Style.VOICE)
                                } else {
                                    null
                                },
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
                                                imageVector = LineGlyphs.Tick,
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
                                            text = UeWords.retry(lang),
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
                    deleteScope.launch(start = CoroutineStart.UNDISPATCHED) {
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
