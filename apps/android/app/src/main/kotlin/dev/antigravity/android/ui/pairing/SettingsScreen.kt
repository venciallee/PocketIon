package dev.antigravity.android.ui.pairing

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import dev.antigravity.android.ui.chat.DesktopCompatUpdateGuideSheet
import dev.antigravity.android.ui.chat.versionStatusColor
import dev.antigravity.shared.protocol.DesktopVersionCompatibilityEvaluator
import dev.antigravity.shared.protocol.DesktopVersionSettingsStatus
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.BuildConfig
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.AntigravityThinSpinner
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonBrandMark
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.icons.toAccentSlot
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.ui.hostStatusSlot
import dev.antigravity.android.ui.hostStatusText
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DeviceSwitchEntryPoint
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.SettingsState
import dev.antigravity.shared.domain.canRemoveOfflineHost
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppAppearanceMode
import dev.antigravity.shared.model.AppAppearancePreferences
import dev.antigravity.shared.model.AppDistributionChannel
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.PocketIonAppMetadata
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.localizedSummaryDescription
import dev.antigravity.shared.model.localizedTitle
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class AndroidSettingsSubpage {
    NONE,
    HOSTS,
    APPEARANCE,
    PERMISSIONS,
    NOTIFICATIONS,
    MID_TURN,
    ABOUT,
}

private const val ANTIGRAVITY_CLOUD_HOST_ID = "antigravity-cloud"

/**
 * PocketIon v2 Android Settings & Subpages (Boards `133`–`138` + `140`):
 * - Android 16 Material 3 Expressive segmented cards (`2dp` gaps, `20/4dp` corners, zero dividers)
 * - `40×40dp r12` 7-slot tinted icon boxes (Violet Appearance, Cyan Language/Feedback, Ion Blue Permissions/Mid-turn,
 *   Coral Notifications, Amber Rate, Emerald Hosts, Neutral About)
 * - Neutral `Scan QR` top-bar tonal pill, centered independence disclaimer footer, and shared-axis X subpage transitions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAndCustomizationsScreen(
    coordinator: AntigravityCoreCoordinator,
    onOpenPairing: () -> Unit,
    onScanNewQr: () -> Unit = onOpenPairing,
    onExitDemoMode: () -> Unit = onOpenPairing,
    onBack: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val density = LocalDensity.current
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val latestAppUpdate by coordinator.latestAppUpdateResult.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var activeSubpage by rememberSaveable { mutableStateOf(AndroidSettingsSubpage.NONE) }
    var languageMenuExpanded by remember { mutableStateOf(false) }
    val selectedHostId = when (val hostScope = connectionState.selectedHostScope) {
        is AgentsHostFilterScope.AntigravityCloud -> ANTIGRAVITY_CLOUD_HOST_ID
        is AgentsHostFilterScope.LocalHost -> hostScope.id
        else -> connectionState.activeHost?.instanceId ?: "macbook-pro-local"
    }
    val health by coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()
    val selectedStatus = connectionState.displaySyncState(connectionState.selectedHostScope, health, coordinator.isVerificationMode)
    var didRefreshHosts by remember { mutableStateOf(false) }
    var isPullRefreshingHosts by remember { mutableStateOf(false) }
    var diagnosticsExpanded by rememberSaveable { mutableStateOf(false) }
    var didCopyDiagnostics by remember { mutableStateOf(false) }
    var showRateFallbackSheet by remember { mutableStateOf(false) }
    var showVersionsGuideSheet by remember { mutableStateOf(false) }
    var showFeedbackSheet by remember { mutableStateOf(false) }
    val githubHandle by dev.antigravity.android.ui.feedback.GitHubFeedbackClient.connectedHandle.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(context) {
        dev.antigravity.android.ui.feedback.GitHubFeedbackClient.refreshConnectionState(context)
    }
    val distributionChannel = remember(context) { detectAndroidDistributionChannel(context) }
    val clipboardManager = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current

    val appearance = settingsState.appearance
    val activeHost = connectionState.activeHost
    val isDemoMode = connectionState.isDemoMode
    val isNoInternet = !coordinator.isVerificationMode &&
        connectionState.hasPairedBackend &&
        !connectionState.isDeviceNetworkReachable
    val isConnectingHero = !coordinator.isVerificationMode &&
        connectionState.isDeviceNetworkReachable &&
        (connectionState.isConnecting || connectionState.lifecyclePhase is ConnectionLifecyclePhase.Connecting)
    val isSelectedCloudScope = connectionState.selectedHostScope is AgentsHostFilterScope.AntigravityCloud
    val isCloudOnlyOnline = !coordinator.isVerificationMode &&
        connectionState.selectedHostScope == AgentsHostFilterScope.AllHosts && connectionState.isCloudOnlyOnline
    val isOnlineConnected = !isDemoMode && !isCloudOnlyOnline &&
        (coordinator.isVerificationMode || (connectionState.hasPairedBackend && selectedStatus != HostBusinessSyncState.UNAVAILABLE))
    var showAllHosts by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteHost by remember { mutableStateOf<RemoteHostInstance?>(null) }

    DisposableEffect(activeSubpage) {
        val isHostsOpen = activeSubpage == AndroidSettingsSubpage.HOSTS
        if (!isHostsOpen) {
            showAllHosts = false
        }
        coordinator.setHostPickerVisible(isHostsOpen)
        onDispose {
            if (isHostsOpen) {
                coordinator.setHostPickerVisible(false)
            }
        }
    }
    val isGoogleAuthExpired = !coordinator.isVerificationMode &&
        !isConnectingHero &&
        activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
        (connectionState.requiresCloudSignIn ||
            connectionState.statusText.contains("Expired", ignoreCase = true) ||
            connectionState.errorText?.contains("unauthorized", ignoreCase = true) == true)

    LaunchedEffect(connectionState.hasPairedBackend, activeHost?.channel) {
        if (!coordinator.isVerificationMode &&
            connectionState.hasPairedBackend &&
            !connectionState.isConnecting &&
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        ) {
            try {
                coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort live host liveness check on Settings entry.
            }
        }
    }

    val displayHosts = remember(
        connectionState.knownHosts,
        connectionState.availableRelayInstances,
        connectionState.selectedHostScope,
        connectionState.activeHost,
        connectionState.isDeviceNetworkReachable,
        coordinator.isVerificationMode,
    ) {
        if (coordinator.isVerificationMode) {
            connectionState.knownHosts.filterNot { host ->
                host.instanceId == "cloud-vm-us-central1"
            }
        } else if (connectionState.availableRelayInstances.isNotEmpty()) {
            val sortedRelay = RelayInstanceInfo.sortForDisplay(connectionState.availableRelayInstances)
            val fromRelay = sortedRelay.map { inst ->
                val existing = connectionState.knownHosts.firstOrNull { it.instanceId == inst.uuid }
                RemoteHostInstance(
                    instanceId = inst.uuid,
                    hostname = inst.name,
                    version = inst.version.ifBlank { existing?.version.orEmpty() },
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = existing?.endpointUrl ?: "https://antigravity.google.com/r/${inst.uuid}",
                    isOnline = connectionState.isDeviceNetworkReachable && inst.status.isReachable,
                    latencyMs = existing?.latencyMs ?: 0,
                )
            }
            val relayIds = fromRelay.map { it.instanceId }.toSet()
            val selectedLocalId = (connectionState.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
            val remainingKnown = connectionState.knownHosts
                .filterNot {
                    it.instanceId == "unpaired" ||
                        it.instanceId == ANTIGRAVITY_CLOUD_HOST_ID ||
                        it.hostname.equals("cloud", ignoreCase = true) ||
                        it.instanceId in relayIds ||
                        (it.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                            it.instanceId != selectedLocalId &&
                            it.instanceId != connectionState.activeHost?.instanceId)
                }
                .map { host ->
                    host.copy(isOnline = connectionState.isLocalHostOnline(host.instanceId, host.hostname))
                }
            fromRelay + remainingKnown
        } else {
            connectionState.knownHosts
                .filterNot {
                    it.instanceId == "unpaired" ||
                        it.instanceId == ANTIGRAVITY_CLOUD_HOST_ID ||
                        it.hostname.equals("cloud", ignoreCase = true)
                }
                .map { host ->
                    host.copy(isOnline = connectionState.isLocalHostOnline(host.instanceId, host.hostname))
                }
        }
    }

    val isUnpaired = !coordinator.isVerificationMode &&
        !connectionState.hasPairedBackend &&
        !isDemoMode &&
        !isConnectingHero
    val heroSlot = when {
        isDemoMode -> PocketIonAccentSlot.ION_BLUE
        isUnpaired -> PocketIonAccentSlot.ION_BLUE
        isOnlineConnected -> selectedStatus.hostStatusSlot(isSelectedCloudScope)
        isCloudOnlyOnline -> selectedStatus.hostStatusSlot(cloud = true)
        isConnectingHero -> PocketIonAccentSlot.ION_BLUE
        else -> PocketIonAccentSlot.CORAL
    }
    val heroTint = heroSlot.fillColor(colors)

    BackHandler(enabled = showVersionsGuideSheet || showRateFallbackSheet || activeSubpage != AndroidSettingsSubpage.NONE) {
        when {
            showVersionsGuideSheet -> showVersionsGuideSheet = false
            showRateFallbackSheet -> showRateFallbackSheet = false
            else -> activeSubpage = AndroidSettingsSubpage.NONE
        }
    }

    val slideOffsetPx = remember(density) {
        with(density) { AntigravityMotion.Navigation.SharedAxisOffset.roundToPx() }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = activeSubpage,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                AntigravityMotion.Navigation.sharedAxisXTransition(
                    forward = targetState != AndroidSettingsSubpage.NONE,
                    slideOffsetPx = slideOffsetPx,
                    reducedMotion = style.reducedMotion,
                )
            },
            label = "settingsSubpageTransition",
        ) { page ->
        when (page) {
            AndroidSettingsSubpage.ABOUT -> {
                AboutPocketIonScreen(
                    coordinator = coordinator,
                    onBack = { activeSubpage = AndroidSettingsSubpage.NONE },
                )
            }

            AndroidSettingsSubpage.APPEARANCE -> {
                SettingsAppearanceSubpage(
                    coordinator = coordinator,
                    appearance = appearance,
                    onBack = { activeSubpage = AndroidSettingsSubpage.NONE },
                )
            }

            AndroidSettingsSubpage.PERMISSIONS -> {
                SettingsPermissionsSubpage(
                    coordinator = coordinator,
                    settingsState = settingsState,
                    connectionState = connectionState,
                    isDemoMode = isDemoMode,
                    onBack = { activeSubpage = AndroidSettingsSubpage.NONE },
                )
            }

            AndroidSettingsSubpage.NOTIFICATIONS -> {
                SettingsNotificationsSubpage(
                    coordinator = coordinator,
                    appearance = appearance,
                    onBack = { activeSubpage = AndroidSettingsSubpage.NONE },
                    onRequestNotificationPermission = onRequestNotificationPermission,
                )
            }

            AndroidSettingsSubpage.MID_TURN -> {
                SettingsMidTurnSubpage(
                    coordinator = coordinator,
                    appearance = appearance,
                    onBack = { activeSubpage = AndroidSettingsSubpage.NONE },
                )
            }

            AndroidSettingsSubpage.NONE -> {
                val hostDisplayName = when (val scope = connectionState.selectedHostScope) {
                    is AgentsHostFilterScope.AntigravityCloud -> "Antigravity Cloud"
                    is AgentsHostFilterScope.LocalHost -> scope.name.ifBlank { activeHost?.hostname?.takeIf { it.isNotBlank() } ?: tr("Desktop", "桌面端") }
                    AgentsHostFilterScope.AllHosts -> if (displayHosts.size > 1) tr("All Hosts", "全部主机") else activeHost?.hostname?.takeIf { it.isNotBlank() } ?: tr("Desktop", "桌面端")
                }
                val hostSubtitleText = when {
                    isConnectingHero -> tr("Connecting…", "连接中…")
                    isDemoMode -> tr("Offline Demo", "离线演示")
                    isOnlineConnected -> "$hostDisplayName · ${selectedStatus.hostStatusText(lang)}"
                    isCloudOnlyOnline -> "Antigravity Cloud · ${selectedStatus.hostStatusText(lang)}"
                    isNoInternet -> tr("No Internet", "无网络")
                    isGoogleAuthExpired -> tr("Sign-in Expired", "登录已过期")
                    isUnpaired -> tr("Not Connected", "未连接")
                    else -> tr("$hostDisplayName · Offline", "$hostDisplayName · 离线")
                }
                val hostIcon = when {
                    isDemoMode -> Icons.Rounded.PlayArrow
                    isOnlineConnected -> Icons.Rounded.LaptopMac
                    isCloudOnlyOnline -> Icons.Rounded.CloudDone
                    isGoogleAuthExpired -> Icons.Rounded.Warning
                    isUnpaired -> Icons.Rounded.QrCodeScanner
                    else -> Icons.Rounded.WifiOff
                }
                val activePermissionSummary = settingsState.permissionPresetFor(isRemote = false).localizedTitle(lang)
                val notificationsSummary = if (appearance.notificationsEnabled) tr("On", "已开启") else tr("Off", "已关闭")
                val midTurnSummary = if (appearance.queuedMessageDeliveryStrategy == MessageDeliveryStrategy.NEXT_INVOCATION) {
                    tr("Steer", "立即插话")
                } else {
                    tr("Queue", "排队等待")
                }
                val showRecoveryBanner = isGoogleAuthExpired || isNoInternet || isUnpaired ||
                    (!isOnlineConnected && !isCloudOnlyOnline && !isDemoMode && !isConnectingHero)

                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("settings-customizations-screen"),
                    containerColor = colors.canvasObsidian,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        PocketIonTopAppBar(
                            title = tr("Settings", "设置"),
                            navigationIcon = {
                                AntigravityBackButton(
                                    onClick = onBack,
                                    modifier = Modifier.testTag("btn-settings-back"),
                                )
                            },
                            actions = {
                                PocketIonSecondaryButton(
                                    text = tr("Scan QR", "扫码配对"),
                                    leadingIcon = Icons.Rounded.QrCodeScanner,
                                    size = PocketIonButtonSize.SMALL_40,
                                    onClick = onScanNewQr,
                                    modifier = Modifier
                                        .padding(end = spacing.s8)
                                        .testTag("btn-scan-new-qr"),
                                )
                            },
                            modifier = Modifier.statusBarsPadding(),
                        )
                    },
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = spacing.s16)
                            .padding(top = spacing.s8, bottom = spacing.s24),
                        verticalArrangement = Arrangement.spacedBy(spacing.s10),
                    ) {
                        if (showRecoveryBanner) {
                            val bannerTone = when {
                                isGoogleAuthExpired -> PocketIonBannerTone.ERROR
                                isUnpaired -> PocketIonBannerTone.INFO
                                connectionState.isCloudOnlyOnline -> PocketIonBannerTone.INFO
                                else -> PocketIonBannerTone.ERROR
                            }
                            val bannerTitle = when {
                                connectionState.isCloudOnlyOnline -> tr("Connected to Antigravity Cloud", "已连接 Antigravity Cloud")
                                isGoogleAuthExpired -> tr(
                                    "Google sign-in expired · Tap to sign in again",
                                    "Google 登录已过期 · 点击重新登录",
                                )
                                isNoInternet -> tr(
                                    "No internet connection · Tap to inspect diagnostics",
                                    "无网络连接 · 点击查看诊断",
                                )
                                isUnpaired -> tr(
                                    "Not paired yet · Tap to scan desktop QR code",
                                    "尚未配对主机 · 点击扫码配对",
                                )
                                else -> tr(
                                    "Host offline · Tap to retry or switch host",
                                    "主机当前离线 · 点击重试或切换主机",
                                )
                            }
                            PocketIonStatusBanner(
                                title = bannerTitle,
                                tone = bannerTone,
                                actionText = if (isUnpaired) tr("Scan", "扫码") else tr("Open", "查看"),
                                onActionClick = {
                                    if (isUnpaired) {
                                        onScanNewQr()
                                    } else {
                                        activeSubpage = AndroidSettingsSubpage.HOSTS
                                    }
                                },
                                modifier = Modifier.testTag("banner-settings-connection-alert"),
                            )
                        }

                        // 1. Preferences (Appearance, Language, Notifications — UE v2-ds-settings-3)
                        SettingsSectionHeader(tr("Preferences", "偏好设置"))
                        PocketIonSegmentedGroup {
                            PocketIonListRow(
                                title = tr("Appearance", "外观"),
                                trailingValue = appearance.appearanceMode.localizedTitle(lang),
                                segmentPosition = PocketIonSegmentedPosition.TOP,
                                showChevron = true,
                                leadingContent = {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.Contrast,
                                        slot = PocketIonAccentSlot.VIOLET,
                                    )
                                },
                                onClick = { activeSubpage = AndroidSettingsSubpage.APPEARANCE },
                                modifier = Modifier.testTag("row-settings-appearance"),
                            )
                            Box(modifier = Modifier.fillMaxWidth()) {
                                PocketIonListRow(
                                    title = tr("Language", "语言"),
                                    trailingValue = appearance.language.displayTitle,
                                    segmentPosition = PocketIonSegmentedPosition.MIDDLE,
                                    showChevron = true,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.Language,
                                            slot = PocketIonAccentSlot.CYAN,
                                        )
                                    },
                                    onClick = { languageMenuExpanded = true },
                                    modifier = Modifier.testTag("row-settings-language"),
                                )
                                DropdownMenu(
                                    expanded = languageMenuExpanded,
                                    onDismissRequest = { languageMenuExpanded = false },
                                    containerColor = colors.surfacePopover,
                                ) {
                                    AppLanguage.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = option.displayTitle,
                                                    style = style.typography.bodyMedium.copy(
                                                        fontWeight = if (appearance.language == option) {
                                                            FontWeight.SemiBold
                                                        } else {
                                                            FontWeight.Normal
                                                        },
                                                    ),
                                                    color = if (appearance.language == option) {
                                                        colors.slotIonBlueText
                                                    } else {
                                                        colors.inkReading
                                                    },
                                                )
                                            },
                                            onClick = {
                                                coordinator.settingsStore.setAppLanguage(option)
                                                languageMenuExpanded = false
                                            },
                                            modifier = Modifier.testTag("language-option-${option.name.lowercase()}"),
                                        )
                                    }
                                }
                            }
                        
                            PocketIonListRow(
                                title = tr("Notifications & live progress", "通知与实时进度"),
                                trailingValue = notificationsSummary,
                                segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                showChevron = true,
                                leadingContent = {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.Notifications,
                                        slot = PocketIonAccentSlot.CORAL,
                                    )
                                },
                                onClick = { activeSubpage = AndroidSettingsSubpage.NOTIFICATIONS },
                                modifier = Modifier.testTag("row-settings-notifications"),
                            )
                        }

                        // 2. Agent (Permissions, Mid-turn messages — UE v2-ds-settings-3)
                        SettingsSectionHeader(tr("Agent", "代理"))
                        PocketIonSegmentedGroup {
                            PocketIonListRow(
                                title = tr("Permissions", "权限策略"),
                                trailingValue = activePermissionSummary,
                                segmentPosition = PocketIonSegmentedPosition.TOP,
                                showChevron = true,
                                leadingContent = {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.VerifiedUser,
                                        slot = PocketIonAccentSlot.ION_BLUE,
                                    )
                                },
                                onClick = { activeSubpage = AndroidSettingsSubpage.PERMISSIONS },
                                modifier = Modifier.testTag("row-settings-permissions"),
                            )
                            PocketIonListRow(
                                title = tr("Mid-turn messages", "运行中消息"),
                                trailingValue = midTurnSummary,
                                segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                showChevron = true,
                                leadingContent = {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.History,
                                        slot = PocketIonAccentSlot.ION_BLUE,
                                    )
                                },
                                onClick = { activeSubpage = AndroidSettingsSubpage.MID_TURN },
                                modifier = Modifier.testTag("row-settings-midturn"),
                            )
                        }

                        // 3. System (Hosts & Connection, Versions, Help & about — UE v2-ds-settings-3)
                        val versionAssessment = DesktopVersionCompatibilityEvaluator.evaluate(
                            serverVersion = activeHost?.version,
                            isHostOffline = !(activeHost?.isOnline ?: false) && !connectionState.isConnected,
                        )
                        val versionStatusText = when (versionAssessment.settingsStatus) {
                            DesktopVersionSettingsStatus.COMPATIBLE -> tr("Compatible", "兼容")
                            DesktopVersionSettingsStatus.UPDATE_PC -> tr("Update PC", "升级电脑端")
                            DesktopVersionSettingsStatus.UPDATE_APP -> tr("Update app", "更新手机端")
                            DesktopVersionSettingsStatus.CHECK_VERSIONS -> tr("Check versions", "检查版本")
                        }
                        val versionSubtitle = when (versionAssessment.settingsStatus) {
                            DesktopVersionSettingsStatus.COMPATIBLE -> tr(
                                "Antigravity ${versionAssessment.serverVersion ?: "–"} · app ${BuildConfig.VERSION_NAME}",
                                "Antigravity ${versionAssessment.serverVersion ?: "–"} · 手机端 ${BuildConfig.VERSION_NAME}",
                            )
                            DesktopVersionSettingsStatus.UPDATE_PC -> tr(
                                "Antigravity ${versionAssessment.serverVersion ?: "–"} · recommended ${versionAssessment.range.maxVerifiedDesktopVersion}",
                                "Antigravity ${versionAssessment.serverVersion ?: "–"} · 建议 ${versionAssessment.range.maxVerifiedDesktopVersion}",
                            )
                            DesktopVersionSettingsStatus.UPDATE_APP -> tr(
                                "Antigravity ${versionAssessment.serverVersion ?: "–"} · newer than tested",
                                "Antigravity ${versionAssessment.serverVersion ?: "–"} · 高于已验证版本",
                            )
                            DesktopVersionSettingsStatus.CHECK_VERSIONS -> tr(
                                "Antigravity version unknown",
                                "桌面端版本未知",
                            )
                        }
                        SettingsSectionHeader(tr("System", "系统"))
                        PocketIonSegmentedGroup {
                            SettingsHostsSummaryRow(
                                title = tr("Hosts & Connection", "主机与连接"),
                                subtitle = hostSubtitleText,
                                statusDotColor = heroTint,
                                icon = hostIcon,
                                iconSlot = heroSlot,
                                onClick = { activeSubpage = AndroidSettingsSubpage.HOSTS },
                                modifier = Modifier.testTag("row-settings-hosts"),
                            )
                            PocketIonListRow(
                                title = tr("Versions", "版本兼容"),
                                subtitle = versionSubtitle,
                                trailingValue = versionStatusText,
                                segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                showChevron = true,
                                leadingContent = {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.Info,
                                        slot = PocketIonAccentSlot.NEUTRAL,
                                    )
                                },
                                onClick = { showVersionsGuideSheet = true },
                                modifier = Modifier.testTag("row-settings-versions"),
                            )
                        }

                        // 4. Help & about (Cyan Feedback, Amber Rate PocketIon, Neutral About)
                        SettingsSectionHeader(tr("Help & about", "帮助与关于"))
                        PocketIonSegmentedGroup {
                            PocketIonListRow(
                                title = tr("Feedback", "问题反馈"),
                                trailingValue = "/feedback",
                                segmentPosition = PocketIonSegmentedPosition.TOP,
                                showChevron = true,
                                leadingContent = {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.Sms,
                                        slot = PocketIonAccentSlot.CYAN,
                                    )
                                },
                                onClick = {
                                    showFeedbackSheet = true
                                },
                                modifier = Modifier.testTag("row-settings-feedback"),
                            )
                            if (!githubHandle.isNullOrBlank()) {
                                PocketIonListRow(
                                    title = tr("GitHub account", "已连接 GitHub"),
                                    subtitle = "@$githubHandle",
                                    segmentPosition = PocketIonSegmentedPosition.MIDDLE,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.VerifiedUser,
                                            slot = PocketIonAccentSlot.EMERALD,
                                        )
                                    },
                                    trailingContent = {
                                        PocketIonSecondaryButton(
                                            text = tr("Disconnect", "断开"),
                                            onClick = {
                                                dev.antigravity.android.ui.feedback.GitHubFeedbackClient.disconnect(context)
                                            },
                                            size = PocketIonButtonSize.SMALL_40,
                                            modifier = Modifier.testTag("btn-settings-github-disconnect"),
                                        )
                                    },
                                    onClick = {
                                        dev.antigravity.android.ui.feedback.GitHubFeedbackClient.disconnect(context)
                                    },
                                )
                            }
                            PocketIonListRow(
                                title = tr("Rate PocketIon", "去评分"),
                                segmentPosition = PocketIonSegmentedPosition.MIDDLE,
                                showChevron = true,
                                leadingContent = {
                                    PocketIonLeadingIconBox(
                                        icon = Icons.Rounded.Star,
                                        slot = PocketIonAccentSlot.AMBER,
                                    )
                                },
                                onClick = {
                                    if (distributionChannel == AppDistributionChannel.ANDROID_GOOGLE_PLAY) {
                                        openPlayStoreListing(context) { url ->
                                            runCatching { uriHandler.openUri(url) }
                                        }
                                    } else {
                                        showRateFallbackSheet = true
                                    }
                                },
                                modifier = Modifier.testTag("row-settings-rate"),
                            )
                            PocketIonListRow(
                                title = tr("About PocketIon", "关于 PocketIon"),
                                trailingValue = "v${BuildConfig.VERSION_NAME}",
                                segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                showChevron = true,
                                leadingContent = {
                                    PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                                        PocketIonBrandMark(
                                            size = style.iconSizes.toolbar,
                                            tint = colors.slotNeutralText,
                                        )
                                    }
                                },
                                trailingContent = if (latestAppUpdate?.isUpdateAvailable == true) {
                                    {
                                        StatusDot(
                                            color = colors.slotIonBlue,
                                            size = spacing.s6,
                                            glow = false,
                                        )
                                    }
                                } else null,
                                onClick = {
                                    showRateFallbackSheet = false
                                    activeSubpage = AndroidSettingsSubpage.ABOUT
                                },
                                modifier = Modifier.testTag("row-settings-about"),
                            )
                        }

                        // 5. Centered Independence Disclaimer (Boards 133/134)
                        Text(
                            text = tr(
                                "Independent client for Antigravity · not affiliated with Google",
                                "Antigravity 的独立第三方客户端 · 与 Google 无关联",
                            ),
                            style = style.typography.bodySmall,
                            color = colors.inkMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = spacing.s4),
                        )
                    }
                }
            }

            AndroidSettingsSubpage.HOSTS -> {
                val showCloudRow = coordinator.isVerificationMode ||
                    connectionState.isCloudOnlyOnline ||
                    connectionState.hasPairedBackend
                val showDisconnectAction = connectionState.hasPairedBackend || isDemoMode || coordinator.isVerificationMode
                val pullRefreshState = rememberPullToRefreshState()

                val refreshHosts: () -> Unit = {
                    if (!isPullRefreshingHosts && !connectionState.isRefreshingRelayHosts) {
                        didRefreshHosts = true
                        scope.launch {
                            isPullRefreshingHosts = true
                            try {
                                if (!coordinator.isVerificationMode) {
                                    coordinator.refreshAvailableRelayHosts(verifyEndToEnd = true)
                                    coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Surfaced cleanly in connectionState
                            } finally {
                                isPullRefreshingHosts = false
                            }
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("settings-subpage-hosts"),
                    containerColor = colors.canvasObsidian,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        PocketIonTopAppBar(
                            title = tr("Hosts & Connection", "主机与连接"),
                            navigationIcon = {
                                AntigravityBackButton(
                                    onClick = { activeSubpage = AndroidSettingsSubpage.NONE },
                                    modifier = Modifier.testTag("btn-settings-subpage-back"),
                                )
                            },
                            modifier = Modifier.statusBarsPadding(),
                        )
                    },
                ) { innerPadding ->
                    PullToRefreshBox(
                        isRefreshing = isPullRefreshingHosts || connectionState.isRefreshingRelayHosts,
                        onRefresh = refreshHosts,
                        state = pullRefreshState,
                        indicator = {
                            AntigravityPullToRefreshIndicator(
                                state = pullRefreshState,
                                isRefreshing = isPullRefreshingHosts || connectionState.isRefreshingRelayHosts,
                                animated = !coordinator.isVerificationMode,
                                modifier = Modifier.align(Alignment.TopCenter),
                            )
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .navigationBarsPadding(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = spacing.s16)
                                .padding(top = spacing.s8, bottom = spacing.s28),
                            verticalArrangement = Arrangement.spacedBy(spacing.s12),
                        ) {
                            // Contextual recovery banner when offline / expired / demo / unpaired
                            if (isDemoMode) {
                                PocketIonStatusBanner(
                                    title = tr("Offline Demo Mode", "离线演示模式"),
                                    subtitle = tr(
                                        "Sample workspace · Zero network activity",
                                        "本地示例工作区 · 零网络请求",
                                    ),
                                    tone = PocketIonBannerTone.INFO,
                                    actionText = tr("Exit Demo", "退出演示"),
                                    onActionClick = onExitDemoMode,
                                    modifier = Modifier.testTag("btn-settings-exit-demo"),
                                )
                            } else if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !isOnlineConnected) {
                                val isZh = (lang == AppLanguage.ZH_HANS)
                                var countdownRemainingSec by remember(connectionState.nextReconnectAtEpochMs, isOnlineConnected) {
                                    mutableStateOf(
                                        connectionState.nextReconnectAtEpochMs?.let { nextAt ->
                                            ceil((nextAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                        },
                                    )
                                }
                                LaunchedEffect(connectionState.nextReconnectAtEpochMs, isOnlineConnected) {
                                    if (isOnlineConnected) return@LaunchedEffect
                                    val targetAt = connectionState.nextReconnectAtEpochMs ?: return@LaunchedEffect
                                    var rem = ceil((targetAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                    countdownRemainingSec = rem
                                    while (rem > 0) {
                                        delay(1_000L)
                                        val wallRem = ceil((targetAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                        rem = minOf(rem - 1, wallRem).coerceAtLeast(0)
                                        countdownRemainingSec = rem
                                    }
                                }
                                val statusReason = when {
                                    isConnectingHero -> connectionState.statusText.ifBlank {
                                        tr("Checking host reachability…", "正在检查主机连通性…")
                                    }
                                    isNoInternet -> tr(
                                        "Paused while offline · Auto-resumes when network returns",
                                        "离线时已暂停 · 网络恢复后自动继续",
                                    )
                                    isGoogleAuthExpired -> tr(
                                        "Sign in with Google again to restore sync",
                                        "请重新登录 Google 以恢复同步",
                                    )
                                    else -> {
                                        val baseReason = ConnectionPowerPolicy.formatConciseOfflineReason(
                                            isDeviceNetworkReachable = connectionState.isDeviceNetworkReachable,
                                            requiresCloudSignIn = connectionState.requiresCloudSignIn,
                                            errorText = connectionState.errorText,
                                            isChinese = isZh,
                                        )
                                        val remSec = countdownRemainingSec
                                            ?: (connectionState.lifecyclePhase as? ConnectionLifecyclePhase.OfflineBackoff)?.let { phase ->
                                                ceil(phase.nextRetrySeconds).toInt()
                                            }
                                        if (remSec != null) {
                                            "$baseReason · ${ConnectionPowerPolicy.formatRetryCountdownLabel(remSec, isChinese = isZh)}"
                                        } else {
                                            baseReason
                                        }
                                    }
                                }
                                PocketIonStatusBanner(
                                    title = when {
                                        isConnectingHero -> tr("Connecting…", "正在连接…")
                                        isNoInternet -> tr("No Internet Connection", "无网络连接")
                                        isGoogleAuthExpired -> tr("Google Sign-In Expired", "Google 登录已过期")
                                        connectionState.isCloudOnlyOnline -> tr("Connected to Antigravity Cloud", "已连接 Antigravity Cloud")
                                        else -> tr("Local Host Offline", "本地主机离线")
                                    },
                                    subtitle = statusReason,
                                    tone = when {
                                        isConnectingHero -> PocketIonBannerTone.SYNCING
                                        isGoogleAuthExpired -> PocketIonBannerTone.ERROR
                                        connectionState.isCloudOnlyOnline -> PocketIonBannerTone.INFO
                                        else -> PocketIonBannerTone.OFFLINE
                                    },
                                    actionText = if (!isConnectingHero && !isNoInternet) {
                                        if (connectionState.isCloudOnlyOnline) tr("Reconnect Local", "重连本地") else tr("Reconnect", "重连")
                                    } else null,
                                    onActionClick = if (!isConnectingHero && !isNoInternet) {
                                        {
                                            scope.launch {
                                                try {
                                                    coordinator.reconnectNow()
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (_: Throwable) {
                                                    // Reflected in connectionState
                                                }
                                            }
                                        }
                                    } else null,
                                    modifier = Modifier.testTag("btn-reconnect-host"),
                                )
                            }

                            // 1. Hosts Section Header (Board 135: "Hosts" | "Pull to refresh")
                            val refreshLabel = when {
                                connectionState.isRefreshingRelayHosts || isPullRefreshingHosts -> tr("Probing…", "探测中…")
                                didRefreshHosts -> tr("Refreshed", "已刷新")
                                else -> tr("Pull to refresh", "下拉刷新")
                            }
                            SettingsSectionHeader(
                                label = tr("Hosts", "主机"),
                                trailingText = refreshLabel,
                                onTrailingClick = refreshHosts,
                                trailingTestTag = "btn-refresh-hosts",
                            )

                            // 2. Hosts Segmented Card Stack (Board 135: local online -> Antigravity Cloud -> offline)
                            val totalHostRows = displayHosts.size + if (showCloudRow) 1 else 0
                            if (totalHostRows > 0) {
                                fun localHostSyncState(host: RemoteHostInstance): HostBusinessSyncState =
                                    if (coordinator.isVerificationMode) {
                                        if (host.isOnline) HostBusinessSyncState.FRESH else HostBusinessSyncState.UNAVAILABLE
                                    } else {
                                        connectionState.displaySyncState(
                                            AgentsHostFilterScope.LocalHost(host.instanceId, host.hostname),
                                            health,
                                            false,
                                        )
                                    }

                                val (onlineLocalHosts, offlineLocalHosts) = displayHosts.partition { host ->
                                    localHostSyncState(host) != HostBusinessSyncState.UNAVAILABLE
                                }
                                val sortedLocalHosts = onlineLocalHosts + offlineLocalHosts
                                val maxCollapsed = RelayInstanceInfo.DEFAULT_COLLAPSED_DISPLAY_LIMIT
                                val collapsedLocalHosts = if (sortedLocalHosts.size <= maxCollapsed) {
                                    sortedLocalHosts
                                } else {
                                    val head = sortedLocalHosts.take(maxCollapsed)
                                    val tailSelected = sortedLocalHosts.drop(maxCollapsed).filter { it.instanceId == selectedHostId }
                                    head + tailSelected
                                }
                                val canCollapseHosts = collapsedLocalHosts.size < sortedLocalHosts.size
                                val visibleLocalHosts = if (showAllHosts || !canCollapseHosts) sortedLocalHosts else collapsedLocalHosts
                                val visibleOnlineLocal = visibleLocalHosts.filter { host ->
                                    localHostSyncState(host) != HostBusinessSyncState.UNAVAILABLE
                                }
                                val visibleOfflineLocal = visibleLocalHosts.filter { host ->
                                    localHostSyncState(host) == HostBusinessSyncState.UNAVAILABLE
                                }
                                // Preserve exact Board 135 order: online local hosts -> Antigravity Cloud -> offline hosts
                                val orderedEntries = buildList<HostListEntry> {
                                    visibleOnlineLocal.forEach { add(HostListEntry.Local(it, isOnline = true)) }
                                    if (showCloudRow) {
                                        add(HostListEntry.Cloud)
                                    }
                                    visibleOfflineLocal.forEach { add(HostListEntry.Local(it, isOnline = false)) }
                                }
                                val totalCardRows = orderedEntries.size + if (canCollapseHosts) 1 else 0

                                PocketIonSegmentedGroup(
                                    modifier = Modifier.testTag("card-host-capability-profile"),
                                ) {
                                    orderedEntries.forEachIndexed { idx, entry ->
                                        val pos = PocketIonSegmentedPosition.forIndex(idx, totalCardRows)
                                        when (entry) {
                                            is HostListEntry.Cloud -> {
                                                val isCloudSelected = selectedHostId == ANTIGRAVITY_CLOUD_HOST_ID
                                                val cloudState = connectionState.displaySyncState(
                                                    AgentsHostFilterScope.AntigravityCloud, health, coordinator.isVerificationMode,
                                                )
                                                val cloudSubtitle = when {
                                                    !connectionState.isDeviceNetworkReachable ->
                                                        tr("Remote · No internet", "云端 · 无网络")
                                                    connectionState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                                                        connectionState.requiresCloudSignIn ->
                                                        tr("Remote · Sign-in required", "云端 · 需要登录")
                                                    connectionState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                                                        !connectionState.isCloudOnline ->
                                                        tr("Remote · Offline", "云端 · 离线")
                                                    else -> cloudState.hostStatusText(lang)
                                                }
                                                PocketIonListRow(
                                                    title = "Antigravity Cloud",
                                                    subtitle = cloudSubtitle,
                                                    segmentPosition = pos,
                                                    selected = isCloudSelected,
                                                    showCheckmark = isCloudSelected,
                                                    leadingContent = {
                                                        PocketIonLeadingIconBox(
                                                            icon = Icons.Rounded.CloudDone,
                                                            slot = cloudState.hostStatusSlot(cloud = true),
                                                        )
                                                    },
                                                    onClick = {
                                                        val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
                                                        coordinator.selectHostScope(
                                                            targetScope = AgentsHostFilterScope.AntigravityCloud,
                                                            entryPoint = DeviceSwitchEntryPoint.SETTINGS_HOSTS,
                                                            clickedAtMonotonicMs = clickedAt,
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("settings-host-$ANTIGRAVITY_CLOUD_HOST_ID"),
                                                )
                                            }

                                            is HostListEntry.Local -> {
                                                val host = entry.host
                                                val status = localHostSyncState(host)
                                                val hostOnline = entry.isOnline
                                                val isDeleting = host.instanceId in connectionState.deletingHostIds
                                                val isSelected = selectedHostId == host.instanceId
                                                val versionBadge = RemoteHostInstance.formatHostVersionBadge(host.version, lang)
                                                val versionA11y = RemoteHostInstance.formatHostVersionAccessibilityLabel(host.version, lang)
                                                val subtitle = if (isDeleting) {
                                                    tr("Removing…", "正在移除…")
                                                } else if (hostOnline && status != HostBusinessSyncState.FRESH) {
                                                    status.hostStatusText(lang)
                                                } else if (hostOnline) {
                                                    val base = if (isSelected) {
                                                        tr("This Computer · Connected", "本机电脑 · 已连接")
                                                    } else {
                                                        tr("This Computer · Online", "本机电脑 · 在线")
                                                    }
                                                    if (versionBadge != null) "$base · $versionBadge" else base
                                                } else {
                                                    tr(
                                                        "Paired Mac/PC offline · Connect to sync",
                                                        "配对电脑离线 · 连接后同步",
                                                    )
                                                }

                                                PocketIonListRow(
                                                    title = host.hostname,
                                                    subtitle = subtitle,
                                                    segmentPosition = pos,
                                                    selected = isSelected,
                                                    showCheckmark = isSelected && versionBadge == null && hostOnline && !isDeleting,
                                                    leadingContent = {
                                                        PocketIonLeadingIconBox(
                                                            icon = Icons.Rounded.LaptopMac,
                                                            slot = status.hostStatusSlot(),
                                                        )
                                                    },
                                                    trailingContent = if (isDeleting || !hostOnline || versionBadge != null) {
                                                        {
                                                            Row(
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                                                            ) {
                                                                if (isDeleting) {
                                                                    AntigravityThinSpinner(
                                                                        size = style.metrics.progressRingInlineSize,
                                                                        strokeWidth = style.metrics.progressRingStrokeWidth,
                                                                        tint = colors.slotIonBlue,
                                                                    )
                                                                } else if (!hostOnline) {
                                                                    HostOfflinePill(label = tr("Offline", "离线"))
                                                                    if (connectionState.canRemoveOfflineHost(host.instanceId)) {
                                                                        IconButton(
                                                                            onClick = { pendingDeleteHost = host },
                                                                            modifier = Modifier
                                                                                .size(40.dp)
                                                                                .testTag("btn-delete-host-${host.instanceId}"),
                                                                        ) {
                                                                            Icon(
                                                                                imageVector = Icons.Rounded.DeleteOutline,
                                                                                contentDescription = tr("Remove ${host.hostname}", "移除 ${host.hostname}"),
                                                                                tint = colors.inkSecondary,
                                                                                modifier = Modifier.size(18.dp),
                                                                            )
                                                                        }
                                                                    }
                                                                }
                                                                if (versionBadge != null && (hostOnline || isSelected)) {
                                                                    Surface(
                                                                        shape = RoundedCornerShape(style.radii.sm8),
                                                                        color = colors.surfaceWell,
                                                                        modifier = Modifier
                                                                            .testTag("settings-host-version-${host.instanceId}")
                                                                            .semantics(mergeDescendants = true) {
                                                                                contentDescription = versionA11y ?: versionBadge
                                                                            },
                                                                    ) {
                                                                        Text(
                                                                            text = versionBadge,
                                                                            style = style.typography.monoCompact,
                                                                            color = colors.inkSecondary,
                                                                            modifier = Modifier.padding(
                                                                                horizontal = spacing.s8,
                                                                                vertical = spacing.s4,
                                                                            ),
                                                                        )
                                                                    }
                                                                }
                                                                if (isSelected && !isDeleting) {
                                                                    Icon(
                                                                        imageVector = Icons.Rounded.Check,
                                                                        contentDescription = null,
                                                                        tint = colors.slotIonBlue,
                                                                        modifier = Modifier.size(style.iconSizes.row),
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    } else null,
                                                    onClick = {
                                                        if (!isDeleting) {
                                                            val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
                                                            coordinator.selectHostScope(
                                                                targetScope = AgentsHostFilterScope.LocalHost(id = host.instanceId, name = host.hostname),
                                                                entryPoint = DeviceSwitchEntryPoint.SETTINGS_HOSTS,
                                                                clickedAtMonotonicMs = clickedAt,
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("settings-host-${host.instanceId}"),
                                                )
                                            }
                                        }
                                    }
                                    if (canCollapseHosts) {
                                        val togglePos = PocketIonSegmentedPosition.forIndex(orderedEntries.size, totalCardRows)
                                        PocketIonListRow(
                                            title = if (showAllHosts) {
                                                tr("Show less", "收起离线主机")
                                            } else {
                                                tr("Show all (${sortedLocalHosts.size})", "显示全部 (${sortedLocalHosts.size})")
                                            },
                                            segmentPosition = togglePos,
                                            trailingContent = {
                                                Icon(
                                                    imageVector = if (showAllHosts) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                    contentDescription = null,
                                                    tint = colors.inkSecondary,
                                                    modifier = Modifier.size(style.iconSizes.toolbar),
                                                )
                                            },
                                            onClick = { showAllHosts = !showAllHosts },
                                            modifier = Modifier.testTag("btn-toggle-all-hosts"),
                                        )
                                    }
                                }
                            }

                            pendingDeleteHost?.let { target ->
                                AlertDialog(
                                    onDismissRequest = { pendingDeleteHost = null },
                                    title = {
                                        Text(
                                            text = tr("Remove \"${target.hostname}\"?", "移除「${target.hostname}」？"),
                                            style = style.typography.titleMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    text = {
                                        Text(
                                            text = if (target.channel == RemoteConnectionChannel.DIRECT_HOST) {
                                                tr(
                                                    "Removes this computer and its cached conversations from this device. To add it back, scan its QR code again.",
                                                    "将从这台设备上移除该电脑及其缓存的会话。如需重新添加，请再次扫描它的二维码。",
                                                )
                                            } else {
                                                tr(
                                                    "Removes this offline computer from your account's Remote Control list. It will reappear automatically if you turn Remote Control back on.",
                                                    "将从账号的远程控制列表中移除这台离线电脑。如果之后在该电脑重新开启远程控制，它会自动重新出现。",
                                                )
                                            },
                                            style = style.typography.bodyMedium,
                                            color = colors.inkSecondary,
                                        )
                                    },
                                    confirmButton = {
                                        TextButton(
                                            onClick = {
                                                val uuidToDelete = target.instanceId
                                                pendingDeleteHost = null
                                                scope.launch {
                                                    try {
                                                        coordinator.deleteOfflineHost(uuidToDelete)
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (_: Throwable) {
                                                        // Error banner surfaced via connectionState.errorText
                                                    }
                                                }
                                            },
                                            modifier = Modifier.testTag("btn-confirm-delete-host"),
                                        ) {
                                            Text(
                                                text = tr("Remove", "移除"),
                                                color = colors.slotCoral,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { pendingDeleteHost = null }) {
                                            Text(
                                                text = tr("Cancel", "取消"),
                                                color = colors.inkSecondary,
                                            )
                                        }
                                    },
                                    containerColor = colors.surfaceSheet,
                                )
                            }

                            // 3. Actions Segmented Card (Board 135: Scan New QR + Connection Diagnostics)
                            val recentEventCount = connectionState.recentDiagnosticEvents.size
                            val diagnosticsSubtitle = when {
                                syncState.isUsingShortPollingFallback -> tr(
                                    "HTTP polling fallback active · Tap to inspect",
                                    "当前使用 HTTP 短链兜底 · 点击查看详情",
                                )
                                recentEventCount > 0 -> tr(
                                    "$recentEventCount recent connection events",
                                    "最近 $recentEventCount 条连接事件",
                                )
                                else -> tr("No recent connection events", "暂无近期连接事件")
                            }

                            PocketIonSegmentedGroup(
                                modifier = Modifier.testTag("card-connection-diagnostics"),
                            ) {
                                PocketIonListRow(
                                    title = tr("Scan New QR", "扫描新二维码"),
                                    subtitle = tr("Pair another Mac or PC", "配对另一台 Mac 或 PC"),
                                    segmentPosition = PocketIonSegmentedPosition.TOP,
                                    showChevron = true,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.QrCodeScanner,
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                    onClick = onScanNewQr,
                                    modifier = Modifier.testTag("btn-scan-new-qr"),
                                )
                                PocketIonListRow(
                                    title = tr("Connection Diagnostics", "连接诊断"),
                                    subtitle = diagnosticsSubtitle,
                                    segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.Info,
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                    trailingContent = {
                                        Icon(
                                            imageVector = if (diagnosticsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(style.iconSizes.toolbar),
                                        )
                                    },
                                    onClick = { diagnosticsExpanded = !diagnosticsExpanded },
                                    modifier = Modifier.testTag("btn-connection-diagnostics-toggle"),
                                )
                            }

                            AnimatedVisibility(
                                visible = diagnosticsExpanded,
                                enter = AntigravityMotion.Disclosure.expandEnterTransition(
                                    profile = style.profile,
                                    reducedMotion = style.reducedMotion,
                                ),
                                exit = AntigravityMotion.Disclosure.collapseExitTransition(
                                    reducedMotion = style.reducedMotion,
                                ),
                            ) {
                                var diagnosticsRefreshTick by remember { mutableStateOf(0) }
                                LaunchedEffect(diagnosticsExpanded) {
                                    while (diagnosticsExpanded) {
                                        delay(2_000L)
                                        diagnosticsRefreshTick += 1
                                    }
                                }
                                val report = remember(
                                    diagnosticsRefreshTick,
                                    connectionState.recentDiagnosticEvents,
                                    connectionState.lifecyclePhase,
                                    connectionState.statusText,
                                    connectionState.selectedHostScope,
                                    connectionState.activeHost,
                                    connectionState.knownHosts,
                                    connectionState.availableRelayInstances,
                                    syncState.isStreamHealthy,
                                    syncState.isUsingShortPollingFallback,
                                ) {
                                    coordinator.connectionDiagnosticsReport()
                                }
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("connection-diagnostics-report"),
                                    shape = RoundedCornerShape(style.radii.lg16),
                                    color = colors.surfaceCodeBlock,
                                    border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(spacing.s14),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s10),
                                    ) {
                                        Text(
                                            text = report.ifBlank { tr("No recent connection events.", "暂无近期连接事件。") },
                                            style = style.typography.mono12,
                                            color = colors.inkSecondary,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                        ) {
                                            PocketIonSecondaryButton(
                                                text = if (didCopyDiagnostics) tr("Copied", "已复制") else tr("Copy Report", "复制诊断报告"),
                                                leadingIcon = if (didCopyDiagnostics) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                                size = PocketIonButtonSize.SMALL_40,
                                                onClick = {
                                                    clipboardManager.setText(AnnotatedString(report))
                                                    didCopyDiagnostics = true
                                                    scope.launch {
                                                        try {
                                                            delay(1_500L)
                                                            didCopyDiagnostics = false
                                                        } catch (e: CancellationException) {
                                                            throw e
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.testTag("btn-copy-connection-diagnostics"),
                                            )
                                        }
                                    }
                                }
                            }

                            // 4. Sign Out & Disconnect Destructive Pill CTA (Board 135: 48dp coral wash)
                            if (showDisconnectAction) {
                                PocketIonDestructiveButton(
                                    text = if (isDemoMode) {
                                        tr("Exit Offline Demo Mode", "退出离线演示模式")
                                    } else {
                                        tr("Sign Out & Disconnect", "退出登录并断开主机")
                                    },
                                    size = PocketIonButtonSize.REGULAR_48,
                                    onClick = {
                                        if (isDemoMode) {
                                            onExitDemoMode()
                                        } else {
                                            scope.launch {
                                                runCatching { coordinator.disconnectAndClearCredentials() }
                                                onOpenPairing()
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("btn-sign-out-disconnect"),
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        // Bottom Sheet: Rate Fallback for Sideload APK builds
        if (showVersionsGuideSheet && activeSubpage == AndroidSettingsSubpage.NONE) {
            val modalAssessment = DesktopVersionCompatibilityEvaluator.evaluate(
                serverVersion = activeHost?.version,
                isHostOffline = !(activeHost?.isOnline ?: false) && !connectionState.isConnected,
            )
            DesktopCompatUpdateGuideSheet(
                assessment = modalAssessment,
                hostName = activeHost?.hostname?.takeIf { it.isNotBlank() } ?: tr("Desktop", "桌面端"),
                appVersion = BuildConfig.VERSION_NAME,
                lang = lang,
                onRetryCheck = {
                    scope.launch {
                        runCatching { coordinator.refreshWorkspacesAndSummaries() }
                    }
                },
                onDismiss = { showVersionsGuideSheet = false },
            )
        }
        if (showRateFallbackSheet && activeSubpage == AndroidSettingsSubpage.NONE) {
            PocketIonModalSheet(
                title = tr("Enjoying PocketIon?", "喜欢 PocketIon 吗？"),
                subtitle = tr(
                    "Installed outside Google Play. Star PocketIon on GitHub or open the Play listing.",
                    "当前安装包来自开源渠道（非 Google Play）。欢迎前往 GitHub 点亮 Star，或打开 Google Play 页面。",
                ),
                onDismiss = { showRateFallbackSheet = false },
                closeTestTag = "btn-close-rate-sheet",
            ) {
                PocketIonPrimaryButton(
                    text = tr("Star PocketIon on GitHub", "前往 GitHub 点亮 Star"),
                    leadingIcon = Icons.Rounded.Star,
                    onClick = {
                        showRateFallbackSheet = false
                        runCatching { uriHandler.openUri(PocketIonAppMetadata.GITHUB_REPO_URL) }
                    },
                    size = PocketIonButtonSize.REGULAR_48,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn-about-rate-github"),
                )
                PocketIonSecondaryButton(
                    text = tr("Open Google Play Listing", "打开 Google Play 商店"),
                    onClick = {
                        showRateFallbackSheet = false
                        openPlayStoreListing(context) { url ->
                            runCatching { uriHandler.openUri(url) }
                        }
                    },
                    size = PocketIonButtonSize.REGULAR_48,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn-about-rate-play"),
                )
            }
        }

        if (showFeedbackSheet) {
            val lastErrCode by coordinator.lastRecordedErrorCode.collectAsStateWithLifecycle()
            val lastErrTs by coordinator.lastRecordedErrorEpochMs.collectAsStateWithLifecycle()
            val connLabel = when {
                !connectionState.hasPairedBackend -> "Offline"
                activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY -> "Cloud relay"
                else -> "LAN"
            }
            val relTime = lastErrTs?.let { ts ->
                val sec = ((currentTimeMillis() - ts) / 1000L).coerceAtLeast(0L)
                when {
                    sec < 60L -> "${sec}s ago"
                    sec < 3600L -> "${sec / 60L}m ago"
                    else -> "${sec / 3600L}h ago"
                }
            }
            dev.antigravity.android.ui.feedback.FeedbackIssueSheet(
                environment = dev.antigravity.shared.model.FeedbackEnvironmentSnapshot(
                    deviceModel = android.os.Build.MODEL ?: "Android",
                    osVersion = "Android ${android.os.Build.VERSION.RELEASE ?: ""}".trim(),
                    appVersion = BuildConfig.VERSION_NAME,
                    appBuild = BuildConfig.VERSION_CODE.toString(),
                    desktopVersion = activeHost?.version,
                    connectionLabel = connLabel,
                    lastErrorCode = lastErrCode,
                    lastErrorRelativeTime = relTime,
                ),
                initialTitle = null,
                onCompleted = { outcome ->
                    when (outcome) {
                        is dev.antigravity.shared.model.FeedbackSubmissionOutcome.Posted -> {
                            coordinator.postActionFeedback(
                                dev.antigravity.shared.model.ActionFeedback.feedbackPosted(
                                    id = "feedback-posted-${outcome.issue.number}",
                                    issueNumber = outcome.issue.number,
                                ),
                            ) {
                                runCatching { uriHandler.openUri(outcome.issue.htmlUrl) }
                            }
                        }
                        is dev.antigravity.shared.model.FeedbackSubmissionOutcome.OpenedInBrowser -> {
                            if (outcome.bodyCopiedSeparately) {
                                coordinator.postActionFeedback(
                                    dev.antigravity.shared.model.ActionFeedback.feedbackBodyCopied(
                                        id = "feedback-body-copied",
                                    ),
                                )
                            }
                        }
                    }
                },
                onDismiss = { showFeedbackSheet = false },
            )
        }
    }
}

private sealed interface HostListEntry {
    data class Local(val host: RemoteHostInstance, val isOnline: Boolean) : HostListEntry
    data object Cloud : HostListEntry
}

@Composable
private fun SettingsSectionHeader(
    label: String,
    trailingText: String? = null,
    onTrailingClick: (() -> Unit)? = null,
    trailingTestTag: String? = null,
) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = style.spacing.s16, vertical = style.spacing.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = style.colors.inkSecondary,
        )
        if (!trailingText.isNullOrBlank()) {
            val trailingMod = Modifier
                .clip(RoundedCornerShape(style.radii.sm8))
                .then(
                    if (onTrailingClick != null) {
                        Modifier.clickable(onClick = onTrailingClick)
                    } else {
                        Modifier
                    },
                )
                .then(if (trailingTestTag != null) Modifier.testTag(trailingTestTag) else Modifier)
                .padding(horizontal = style.spacing.s4, vertical = style.spacing.s2)
            Text(
                text = trailingText,
                style = style.typography.secondary,
                color = style.colors.inkSecondary,
                modifier = trailingMod,
            )
        }
    }
}

@Composable
private fun SettingsHostsSummaryRow(
    title: String,
    subtitle: String,
    statusDotColor: Color,
    icon: ImageVector,
    iconSlot: PocketIonAccentSlot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
            .clip(pocketIonSegmentedShape(PocketIonSegmentedPosition.SINGLE))
            .background(colors.surfaceElevated)
            .antigravityTactilePress(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = spacing.androidRowLeadingInset, vertical = spacing.s10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.androidRowLeadToTextGap),
    ) {
        PocketIonLeadingIconBox(
            icon = icon,
            slot = iconSlot,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
        ) {
            Text(
                text = title,
                style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s6),
            ) {
                StatusDot(color = statusDotColor, size = spacing.s6, glow = false)
                Text(
                    text = subtitle,
                    style = style.typography.rowSubtitle,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(style.iconSizes.toolbar),
        )
    }
}

@Composable
private fun HostOfflinePill(label: String) {
    val style = LocalPocketIonStyle.current
    Surface(
        shape = RoundedCornerShape(style.radii.sm8),
        color = style.colors.slotNeutral.copy(alpha = if (style.colors.isDark) 0.15f else 0.10f),
    ) {
        Text(
            text = label,
            style = style.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = style.colors.slotNeutralText,
            modifier = Modifier.padding(horizontal = style.spacing.s8, vertical = style.spacing.s4),
        )
    }
}

@Composable
private fun SettingsSubpageScaffold(
    title: String,
    testTag: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(testTag),
        containerColor = colors.canvasObsidian,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            PocketIonTopAppBar(
                title = title,
                navigationIcon = {
                    AntigravityBackButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-settings-subpage-back"),
                    )
                },
                modifier = Modifier.statusBarsPadding(),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.s16)
                .padding(top = spacing.s8, bottom = spacing.s28),
            verticalArrangement = Arrangement.spacedBy(spacing.s14),
            content = content,
        )
    }
}

/**
 * Board `137_Android_外观.html` (`v2-and-settings-appearance.png`):
 * - 3 visual 150dp theme preview cards (`System`, `Light`, `Dark`) with selected border + checkmark
 * - Android-native caption (fixes Board 137 `"Follow iOS"` copy bug!)
 * - Preserves Android Material You `Dynamic color` (`switch-dynamic-color`) in M3 segmented card
 * - Zero fake/unbacked switches (`Text size`/`Show thinking`/`Reduce motion` not backed by KMP yet).
 */
@Composable
private fun SettingsAppearanceSubpage(
    coordinator: AntigravityCoreCoordinator,
    appearance: AppAppearancePreferences,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current

    SettingsSubpageScaffold(
        title = tr("Appearance", "外观"),
        testTag = "settings-subpage-appearance",
        onBack = onBack,
        modifier = modifier,
    ) {
        // 3 Visual Theme Preview Cards (System | Light | Dark — Board 137 order)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            val modes = listOf(
                AppAppearanceMode.SYSTEM,
                AppAppearanceMode.LIGHT,
                AppAppearanceMode.DARK,
            )
            modes.forEach { mode ->
                val selected = appearance.appearanceMode == mode
                AppearancePreviewCard(
                    mode = mode,
                    label = mode.localizedTitle(lang),
                    selected = selected,
                    onClick = {
                        coordinator.settingsStore.updateAppearance { it.copy(appearanceMode = mode) }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("appearance-mode-${mode.name.lowercase()}"),
                )
            }
        }

        // Fixed Android-native caption (replaces UE board's "Follow iOS")
        Text(
            text = tr(
                "Follow system or lock Dark / Light mode. Obsidian (dark) and Ion Porcelain (light) share the same accent slots.",
                "跟随系统或锁定深色 / 浅色模式。黑曜石深色与青瓷浅色共享同一套强调色槽位。",
            ),
            style = style.typography.secondary,
            color = colors.inkSecondary,
            modifier = Modifier.padding(horizontal = spacing.s4),
        )

        // Material You Dynamic Color (Android 12–15+ requirement)
        SettingsSectionHeader(tr("Color", "配色"))
        PocketIonSegmentedGroup {
            PocketIonListRow(
                title = tr("Dynamic color", "动态取色"),
                subtitle = tr(
                    "Material You from wallpaper · status colors stay fixed",
                    "跟随壁纸自动适配 Material You · 状态色保持固定",
                ),
                segmentPosition = PocketIonSegmentedPosition.SINGLE,
                onClick = {
                    coordinator.settingsStore.updateAppearance {
                        it.copy(useDynamicColor = !it.useDynamicColor)
                    }
                },
                trailingContent = {
                    PocketIonExpressiveSwitch(
                        checked = appearance.useDynamicColor,
                        onCheckedChange = { enabled ->
                            coordinator.settingsStore.updateAppearance {
                                it.copy(useDynamicColor = enabled)
                            }
                        },
                        testTag = "switch-dynamic-color",
                    )
                },
            )
        }
    }
}

@Composable
private fun AppearancePreviewCard(
    mode: AppAppearanceMode,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lightPalette = remember { AntigravityDesignTokens.extendedColors(darkTheme = false) }
    val darkPalette = remember { AntigravityDesignTokens.extendedColors(darkTheme = true) }
    val interactionSource = remember { MutableInteractionSource() }
    val borderColor by animateColorAsState(
        targetValue = if (selected) colors.inkReading else colors.cardBorder,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "appearancePreviewBorder",
    )
    val previewShape = RoundedCornerShape(style.radii.cardCompact)

    Column(
        modifier = modifier
            .antigravityTactilePress(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.s8),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(previewShape)
                .border(2.dp, borderColor, previewShape),
        ) {
            when (mode) {
                AppAppearanceMode.SYSTEM -> {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(lightPalette.canvasObsidian),
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(darkPalette.canvasObsidian),
                        )
                    }
                    AppearanceMiniSkeleton(
                        headerColor = colors.inkSecondary,
                        blockColor = colors.inkMuted.copy(alpha = 0.35f),
                    )
                }

                AppAppearanceMode.LIGHT -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(lightPalette.canvasObsidian),
                    )
                    AppearanceMiniSkeleton(
                        headerColor = lightPalette.inkReading,
                        blockColor = lightPalette.surfaceCard,
                    )
                }

                AppAppearanceMode.DARK -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(darkPalette.canvasObsidian),
                    )
                    AppearanceMiniSkeleton(
                        headerColor = darkPalette.inkReading,
                        blockColor = darkPalette.surfaceBubble,
                    )
                }
            }
        }

        Text(
            text = label,
            style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.inkReading,
            maxLines = 1,
        )

        Box(
            modifier = Modifier.height(style.iconSizes.row),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = tr("Selected", "已选"),
                    tint = colors.inkReading,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }
        }
    }
}

@Composable
private fun AppearanceMiniSkeleton(
    headerColor: Color,
    blockColor: Color,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = spacing.s10, vertical = spacing.s12),
        verticalArrangement = Arrangement.spacedBy(spacing.s6),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .height(spacing.s10)
                .clip(RoundedCornerShape(style.radii.capsule))
                .background(headerColor),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(spacing.s28)
                .clip(RoundedCornerShape(style.radii.sm8))
                .background(blockColor),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(spacing.s28)
                .clip(RoundedCornerShape(style.radii.sm8))
                .background(blockColor),
        )
        Spacer(modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(spacing.s20)
                .clip(RoundedCornerShape(style.radii.capsule))
                .background(blockColor),
        )
    }
}

/**
 * Board `136_Android_权限策略.html` (`v2-and-settings-permissions.png`):
 * - Synced host caption + M3 Connected Segmented Control (`This Mac/PC` | `Cloud`) cleanly switching active scope
 * - Segmented `72dp` preset rows with Permission Risk Ramp slots (Emerald Request Review · Ion Blue Auto · Amber Turbo)
 * - Selected row highlight + monochrome checkmark; `Default` neutral chip on runtime default.
 */
@Composable
private fun SettingsPermissionsSubpage(
    coordinator: AntigravityCoreCoordinator,
    settingsState: SettingsState,
    connectionState: ConnectionState,
    isDemoMode: Boolean = false,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    var isRemoteScope by rememberSaveable { mutableStateOf(false) }

    val isLivePaired = !coordinator.isVerificationMode && !isDemoMode &&
        (connectionState.hasPairedBackend || connectionState.isConnected)
    val isDesktopOnlineForSync = !isLivePaired ||
        (connectionState.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY &&
            (connectionState.isConnected || connectionState.activeHost?.isOnline == true)) ||
        connectionState.hasAnyOnlineLocalHost ||
        (connectionState.isConnected && connectionState.activeHost?.isOnline == true)
    val activePermissionPreset = settingsState.permissionPresetFor(isRemote = isRemoteScope)
    val isSynced = if (isRemoteScope) {
        settingsState.remotePermissionSyncedFromHost
    } else {
        settingsState.localPermissionSyncedFromHost
    }
    val isUpdating = settingsState.isSyncingPermissions ||
        (if (isRemoteScope) settingsState.isUpdatingRemotePermission else settingsState.isUpdatingLocalPermission)
    val syncedHostName = settingsState.syncedPermissionHostName
        ?: connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() }
        ?: tr("Desktop", "桌面端")

    LaunchedEffect(isLivePaired, isDesktopOnlineForSync, connectionState.selectedHostScope) {
        if (isLivePaired && isDesktopOnlineForSync) {
            try {
                coordinator.refreshPermissionSettings()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via settingsState.permissionSyncError
            }
        }
    }

    SettingsSubpageScaffold(
        title = tr("Permissions", "权限"),
        testTag = "settings-subpage-permissions",
        onBack = onBack,
        modifier = modifier,
    ) {
        val permissionsSubtitle = when {
            !isLivePaired -> tr(
                "Synced with $syncedHostName · default for new conversations",
                "已与 $syncedHostName 同步 · 新会话默认策略",
            )
            !isDesktopOnlineForSync -> tr(
                "Paired Mac/PC offline · Connect to sync",
                "配对电脑离线 · 连接后可同步",
            )
            isUpdating -> tr("Syncing with $syncedHostName…", "正在与 $syncedHostName 同步…")
            isSynced -> tr(
                "Synced with $syncedHostName · default for new conversations",
                "已与 $syncedHostName 同步 · 新会话默认策略",
            )
            else -> tr("Default policy for new conversations", "新会话的默认权限策略")
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Text(
                text = permissionsSubtitle,
                style = style.typography.secondary,
                color = if (isLivePaired && !isDesktopOnlineForSync) colors.slotAmberText else colors.inkSecondary,
                modifier = Modifier.weight(1f),
            )
            if (isUpdating) {
                AntigravityThinSpinner(
                    size = style.metrics.progressRingInlineSize,
                    strokeWidth = style.metrics.progressRingStrokeWidth,
                    tint = colors.slotIonBlue,
                )
            }
        }

        // M3 Connected Segmented Control (Board 136: This Mac/PC | Cloud)
        PermissionScopeSegmentedControl(
            isRemoteScope = isRemoteScope,
            onSelectScope = { isRemoteScope = it },
        )

        val presets = AgentPermissionPreset.availablePresets(isRemote = isRemoteScope)
        val defaultPresetForScope = AgentPermissionPreset.defaultPreset(isRemote = isRemoteScope)
        val presetTagPrefix = if (isRemoteScope) "permission-preset-remote-" else "permission-preset-"

        PocketIonSegmentedGroup(
            modifier = Modifier.alpha(if (isLivePaired && !isDesktopOnlineForSync) 0.62f else 1f),
        ) {
            presets.forEachIndexed { idx, preset ->
                val selected = activePermissionPreset == preset
                val isRuntimeDefault = preset == defaultPresetForScope
                val pos = PocketIonSegmentedPosition.forIndex(idx, presets.size)

                PocketIonListRow(
                    title = preset.localizedTitle(lang),
                    subtitle = preset.localizedSummaryDescription(lang),
                    segmentPosition = pos,
                    selected = selected,
                    showCheckmark = selected,
                    leadingContent = {
                        PocketIonLeadingIconBox(
                            icon = preset.semanticIcon.toMaterialIcon(),
                            slot = preset.toAccentSlot(),
                        )
                    },
                    trailingContent = if (isRuntimeDefault && !selected) {
                        {
                            HostOfflinePill(label = tr("Default", "默认"))
                        }
                    } else null,
                    onClick = {
                        scope.launch {
                            try {
                                coordinator.updateGlobalPermissionPreset(
                                    preset = preset,
                                    isRemote = isRemoteScope,
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Rolled back & surfaced in settingsState.permissionSyncError
                            }
                        }
                    },
                    modifier = Modifier.testTag("$presetTagPrefix${preset.rawValue}"),
                )
            }
        }

        settingsState.permissionSyncError?.takeIf { it.isNotBlank() }?.let { syncErr ->
            PocketIonStatusBanner(
                title = syncErr,
                tone = PocketIonBannerTone.WARNING,
                actionText = if (isDesktopOnlineForSync) tr("Retry", "重试") else null,
                onActionClick = if (isDesktopOnlineForSync) {
                    {
                        scope.launch {
                            try {
                                coordinator.refreshPermissionSettings()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Surfaced in settingsState.permissionSyncError
                            }
                        }
                    }
                } else null,
                modifier = Modifier.testTag("settings-permissions-sync-error"),
            )
        }

        val permissionsFooterText = when {
            isLivePaired && !isDesktopOnlineForSync -> tr(
                "Your paired Mac/PC is offline. Connect it to sync permission settings.",
                "已配对的 Mac/PC 当前离线，连接后即可同步权限设置。",
            )
            isRemoteScope -> tr(
                "Cloud conversations run in an isolated VM. Auto runs only on your own Mac/PC.",
                "云端会话运行在隔离虚拟机中；Auto 模式仅适用于你自己的 Mac/PC。",
            )
            else -> tr(
                "Auto runs only on your own Mac/PC. Changing this here also changes Antigravity on $syncedHostName.",
                "Auto 模式仅在你自己的 Mac/PC 上运行。在此更改会同步更新 $syncedHostName 上的 Antigravity 设置。",
            )
        }
        Text(
            text = permissionsFooterText,
            style = style.typography.secondary,
            color = colors.inkSecondary,
            modifier = Modifier.padding(horizontal = spacing.s4),
        )
    }
}

@Composable
private fun PermissionScopeSegmentedControl(
    isRemoteScope: Boolean,
    onSelectScope: (Boolean) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val metrics = style.metrics
    val shape = RoundedCornerShape(style.radii.buttonSmall)
    val options = listOf(
        Triple(false, tr("This Mac/PC", "本机电脑"), "settings-permissions-scope-local"),
        Triple(true, tr("Cloud", "云端"), "settings-permissions-scope-remote"),
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(metrics.buttonSmallHeight)
            .clip(shape)
            .border(metrics.dividerThickness, colors.cardBorder, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { idx, (remoteFlag, label, tag) ->
            val isSelected = isRemoteScope == remoteFlag
            val segBg by animateColorAsState(
                targetValue = if (isSelected) {
                    colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                } else {
                    Color.Transparent
                },
                animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
                label = "permScopeBg",
            )
            val segFg = if (isSelected) {
                if (colors.isDark) colors.inkReading else colors.slotIonBlueText
            } else {
                colors.inkBody
            }

            if (idx > 0) {
                Box(
                    modifier = Modifier
                        .width(metrics.dividerThickness)
                        .height(metrics.buttonSmallHeight)
                        .background(colors.cardBorder),
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(metrics.buttonSmallHeight)
                    .background(segBg)
                    .clickable(
                        role = Role.RadioButton,
                        onClick = { onSelectScope(remoteFlag) },
                    )
                    .semantics { selected = isSelected }
                    .testTag(tag),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s6, Alignment.CenterHorizontally),
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = segFg,
                        modifier = Modifier.size(style.iconSizes.badge),
                    )
                }
                Text(
                    text = label,
                    style = style.typography.labelLarge.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = segFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Board `138_Android_通知与实时进度.html` (`v2-and-settings-notifications.png`):
 * - Segmented Alerts group (Coral bell + Neutral bell + Emerald M3 Expressive switches)
 * - Segmented Live progress group with Android-native copy (`Live Updates` / `Status bar & Lock Screen progress` —
 *   fixes Board 138 iOS `"Live Activities"` / `"Dynamic Island"` leakage, and omits unbacked `"Show commands"` switch!)
 * - Mid-turn messages lives exclusively in its dedicated top-level Settings subpage (`SettingsMidTurnSubpage`).
 */
@Composable
private fun SettingsNotificationsSubpage(
    coordinator: AntigravityCoreCoordinator,
    appearance: AppAppearancePreferences,
    onBack: () -> Unit,
    onRequestNotificationPermission: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors

    SettingsSubpageScaffold(
        title = tr("Notifications", "通知与实时进度"),
        testTag = "settings-subpage-notifications",
        onBack = onBack,
        modifier = modifier,
    ) {
        // Group 1: Alerts
        PocketIonSegmentedGroup {
            PocketIonListRow(
                title = tr("Approval & completion alerts", "审批与完成提醒"),
                subtitle = tr("Waiting approval, run complete, or error", "在等待审批、任务完成或出错时推送通知"),
                segmentPosition = PocketIonSegmentedPosition.TOP,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.Notifications,
                        slot = PocketIonAccentSlot.CORAL,
                    )
                },
                onClick = {
                    val next = !appearance.notificationsEnabled
                    coordinator.settingsStore.updateAppearance { it.copy(notificationsEnabled = next) }
                    if (next) onRequestNotificationPermission()
                },
                trailingContent = {
                    PocketIonExpressiveSwitch(
                        checked = appearance.notificationsEnabled,
                        onCheckedChange = { enabled ->
                            coordinator.settingsStore.updateAppearance { it.copy(notificationsEnabled = enabled) }
                            if (enabled) onRequestNotificationPermission()
                        },
                        testTag = "switch-notif-approval",
                    )
                },
            )
            PocketIonListRow(
                title = tr("Quiet on manual stop", "手动停止时静音"),
                subtitle = tr("Skip alert when you stop a run yourself", "由你主动停止运行时不发送提醒"),
                segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.Notifications,
                        slot = PocketIonAccentSlot.NEUTRAL,
                    )
                },
                onClick = {
                    coordinator.settingsStore.updateAppearance {
                        it.copy(suppressManualStopNotification = !it.suppressManualStopNotification)
                    }
                },
                trailingContent = {
                    PocketIonExpressiveSwitch(
                        checked = appearance.suppressManualStopNotification,
                        onCheckedChange = { enabled ->
                            coordinator.settingsStore.updateAppearance {
                                it.copy(suppressManualStopNotification = enabled)
                            }
                        },
                        testTag = "switch-notif-quiet-stop",
                    )
                },
            )
        }

        // Group 2: Live progress (Android-native Live Updates — zero iOS Dynamic Island copy!)
        SettingsSectionHeader(tr("Live progress", "实时进度"))
        PocketIonSegmentedGroup {
            PocketIonListRow(
                title = tr("Live Updates", "实时进度通知"),
                subtitle = tr("Status bar & Lock Screen progress", "在状态栏与锁屏中实时显示运行进度"),
                segmentPosition = PocketIonSegmentedPosition.SINGLE,
                leadingContent = {
                    PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                        PocketIonBrandMark(
                            size = style.iconSizes.toolbar,
                            tint = colors.slotNeutralText,
                        )
                    }
                },
                onClick = {
                    val next = !appearance.liveUpdatesEnabled
                    coordinator.settingsStore.updateAppearance { it.copy(liveUpdatesEnabled = next) }
                    if (next) onRequestNotificationPermission()
                },
                trailingContent = {
                    PocketIonExpressiveSwitch(
                        checked = appearance.liveUpdatesEnabled,
                        onCheckedChange = { enabled ->
                            coordinator.settingsStore.updateAppearance { it.copy(liveUpdatesEnabled = enabled) }
                            if (enabled) onRequestNotificationPermission()
                        },
                        testTag = "switch-notif-live-updates",
                    )
                },
            )
        }
    }
}

@Composable
private fun SettingsMidTurnSubpage(
    coordinator: AntigravityCoreCoordinator,
    appearance: AppAppearancePreferences,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current

    SettingsSubpageScaffold(
        title = tr("Mid-turn messages", "运行中消息"),
        testTag = "settings-subpage-midturn",
        onBack = onBack,
        modifier = modifier,
    ) {
        Text(
            text = tr(
                "Default when you send while the agent is running. Long-press Send to pick the other one for a single message.",
                "代理运行时发送追问的默认方式；长按发送按钮可为单条消息切换另一种方式。",
            ),
            style = style.typography.secondary,
            color = colors.inkSecondary,
            modifier = Modifier.padding(horizontal = spacing.s4),
        )

        val deliveryOptions = listOf(
            MessageDeliveryStrategy.WHEN_IDLE,
            MessageDeliveryStrategy.NEXT_INVOCATION,
        )
        PocketIonSegmentedGroup {
            deliveryOptions.forEachIndexed { idx, strategy ->
                val selected = appearance.queuedMessageDeliveryStrategy == strategy
                val optionTag = if (strategy == MessageDeliveryStrategy.NEXT_INVOCATION) "steer" else "queue"
                PocketIonListRow(
                    title = strategy.localizedTitle(lang),
                    subtitle = strategy.localizedDescription(lang),
                    segmentPosition = PocketIonSegmentedPosition.forIndex(idx, deliveryOptions.size),
                    selected = selected,
                    showCheckmark = selected,
                    leadingContent = {
                        PocketIonLeadingIconBox(
                            icon = Icons.Rounded.History,
                            slot = PocketIonAccentSlot.ION_BLUE,
                        )
                    },
                    onClick = {
                        coordinator.settingsStore.updateAppearance {
                            it.copy(queuedMessageDeliveryStrategy = strategy)
                        }
                    },
                    modifier = Modifier.testTag("option-midturn-$optionTag"),
                )
            }
        }
    }
}

@Composable
private fun PocketIonExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    val colors = LocalPocketIonStyle.current.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = Modifier.testTag(testTag),
        thumbContent = if (checked) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                )
            }
        } else null,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.canvasObsidian,
            checkedIconColor = colors.slotEmerald,
            checkedTrackColor = colors.slotEmerald,
            uncheckedThumbColor = colors.inkMuted,
            uncheckedTrackColor = colors.surfaceWell,
            uncheckedBorderColor = colors.inkMuted,
        ),
    )
}
