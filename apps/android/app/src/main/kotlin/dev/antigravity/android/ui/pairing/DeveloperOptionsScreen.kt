package dev.antigravity.android.ui.pairing

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.BuildConfig
import dev.antigravity.android.core.platform.AndroidJankMonitor
import dev.antigravity.android.core.platform.AndroidJankSnapshot
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonFilterPill
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonOutlinedField
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.CacheHitCountersSnapshot
import dev.antigravity.shared.domain.DeveloperDiagnosticsFormatter
import dev.antigravity.shared.domain.DeveloperProtocolLogFilter
import dev.antigravity.shared.domain.ProjectionCacheStats
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.protocol.NetworkTransferDiagnostics
import dev.antigravity.shared.protocol.SessionTrafficSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Developer Options diagnostics screen unlocked via 5 rapid taps on Version in About.
 *
 * Surfaces sanitized network diagnostics, cumulative session traffic, Choreographer frame jank
 * metrics, cache/memory footprint with safe cache clearing, a filterable protocol log viewer,
 * and one-tap sanitized diagnostic bundle export.
 */
@Composable
fun DeveloperOptionsScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val clipboard = LocalClipboardManager.current
    val toast = LocalPocketIonToast.current
    val scope = rememberCoroutineScope()

    val jankMonitorEnabled by coordinator.jankMonitorEnabled.collectAsStateWithLifecycle()
    val relayProbeEnabled by coordinator.relaySegmentProbeEnabled.collectAsStateWithLifecycle()
    val jankSnapshot by AndroidJankMonitor.snapshot.collectAsStateWithLifecycle()

    var refreshTick by remember { mutableIntStateOf(0) }
    var isNetworkReportExpanded by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(DeveloperProtocolLogFilter.ALL) }
    var logSearchQuery by remember { mutableStateOf("") }
    var showClearCacheConfirm by remember { mutableStateOf(false) }
    var isClearingCache by remember { mutableStateOf(false) }
    var projectionStats by remember { mutableStateOf(ProjectionCacheStats()) }

    LaunchedEffect(Unit) {
        while (true) {
            projectionStats = runCatching { coordinator.localProjectionCacheStats() }.getOrDefault(ProjectionCacheStats())
            delay(2_000L)
            refreshTick += 1
        }
    }

    val trafficSnapshot = remember(refreshTick) { coordinator.sessionTrafficSnapshot() }
    val largeTransferLines = remember(refreshTick) { coordinator.recentLargeTransferLines() }
    val cacheCounters = remember(refreshTick) { coordinator.operationCacheCountersSnapshot() }
    val memorySummary = remember(refreshTick) { AndroidJankMonitor.readMemorySummary() }
    val protocolLogs = remember(refreshTick) { coordinator.recentProtocolTraceEntries() }
    val fullConnectionReport = remember(refreshTick, isNetworkReportExpanded) {
        if (isNetworkReportExpanded) coordinator.connectionDiagnosticsReport() else ""
    }

    val androidRelease = remember {
        Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: "${Build.VERSION.SDK_INT}"
    }
    val appVersionText = remember { "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" }
    val osVersionText = remember(androidRelease) { "Android $androidRelease (API ${Build.VERSION.SDK_INT})" }

    BackHandler(onBack = onBack)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen-developer-options"),
        containerColor = colors.canvasObsidian,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            PocketIonTopAppBar(
                title = tr("Developer options", "开发者选项"),
                navigationIcon = {
                    AntigravityBackButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-developer-options-back"),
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
                .padding(top = TopBarPolicy.contentTop().dp, bottom = spacing.s24),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
        ) {
            PocketIonPrimaryButton(
                text = tr("Copy sanitized diagnostic bundle", "一键复制脱敏诊断包"),
                leadingIcon = Icons.Rounded.ContentCopy,
                onClick = {
                    val cacheSummary = formatCacheSummaryLine(cacheCounters, projectionStats)
                    val bundle = coordinator.formatSanitizedDiagnosticBundle(
                        appVersion = appVersionText,
                        osVersion = osVersionText,
                        memorySummary = memorySummary,
                        jankReport = AndroidJankMonitor.formatReportLines(),
                        cacheSummary = cacheSummary,
                    )
                    clipboard.setText(AnnotatedString(bundle))
                    toast.showDone(
                        textEn = "Copied sanitized diagnostic bundle",
                        textZh = "已复制脱敏诊断包",
                        kind = ActionFeedbackKind.COPY_ID,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn-dev-copy-bundle"),
            )

            DevTrafficSection(
                traffic = trafficSnapshot,
                onReset = {
                    coordinator.resetSessionTrafficStats()
                    refreshTick += 1
                    toast.showDone(
                        textEn = "Traffic counters cleared",
                        textZh = "已清零本次流量统计",
                    )
                },
            )

            DevJankSection(
                jank = jankSnapshot,
                isEnabled = jankMonitorEnabled,
                onToggle = { coordinator.setJankMonitorEnabled(it) },
                onReset = {
                    AndroidJankMonitor.reset()
                    refreshTick += 1
                },
            )

            DevNetworkSection(
                relayProbeEnabled = relayProbeEnabled,
                largeTransferLines = largeTransferLines,
                isExpanded = isNetworkReportExpanded,
                fullReport = fullConnectionReport,
                onToggleRelayProbe = { coordinator.setDeveloperRelaySegmentProbeEnabled(it) },
                onToggleExpand = { isNetworkReportExpanded = !isNetworkReportExpanded },
            )

            DevCacheMemorySection(
                memorySummary = memorySummary,
                cacheCounters = cacheCounters,
                projectionStats = projectionStats,
                onRequestClearCache = { showClearCacheConfirm = true },
            )

            DevProtocolLogSection(
                allEntries = protocolLogs,
                selectedFilter = selectedFilter,
                searchQuery = logSearchQuery,
                onSelectFilter = { selectedFilter = it },
                onSearchChange = { logSearchQuery = it },
                onRefresh = { refreshTick += 1 },
            )

            PocketIonSegmentedGroup {
                PocketIonListRow(
                    title = tr("Hide developer options", "隐藏开发者选项"),
                    subtitle = tr(
                        "Turn off monitoring and hide this entry in About",
                        "关闭性能监控并在关于页隐藏此入口",
                    ),
                    segmentPosition = PocketIonSegmentedPosition.SINGLE,
                    leadingContent = {
                        PocketIonLeadingIconBox(
                            icon = Icons.Rounded.VisibilityOff,
                            slot = PocketIonAccentSlot.NEUTRAL,
                        )
                    },
                    onClick = {
                        coordinator.setDeveloperOptionsEnabled(false)
                        toast.showDone(
                            textEn = "Developer options hidden",
                            textZh = "已隐藏开发者选项",
                        )
                        onBack()
                    },
                    modifier = Modifier.testTag("row-dev-hide-options"),
                )
            }
        }
    }

    if (showClearCacheConfirm) {
        PocketIonConfirmDialog(
            title = tr("Clear local cache?", "清空本地缓存？"),
            message = tr(
                "Removes cached conversation histories and skill lists on this device. Your sign-in, paired computers, and unsent messages stay intact.",
                "将清除本机缓存的对话历史与技能列表；不会退出登录，也不会删除已配对电脑或未发送消息。",
            ),
            confirmText = tr("Clear cache", "清空缓存"),
            isDestructive = true,
            isConfirmLoading = isClearingCache,
            onDismiss = { if (!isClearingCache) showClearCacheConfirm = false },
            onConfirm = {
                if (isClearingCache) return@PocketIonConfirmDialog
                isClearingCache = true
                scope.launch {
                    val reclaimed = runCatching {
                        coordinator.clearLocalCachesPreservingSession().reclaimedBytes
                    }.getOrDefault(0L)
                    projectionStats = runCatching { coordinator.localProjectionCacheStats() }.getOrDefault(ProjectionCacheStats())
                    isClearingCache = false
                    showClearCacheConfirm = false
                    refreshTick += 1
                    val sizeText = NetworkTransferDiagnostics.formatByteSize(reclaimed)
                    toast.showDone(
                        textEn = "Local cache cleared ($sizeText freed)",
                        textZh = "已清空本地缓存（释放 $sizeText）",
                    )
                }
            },
            dialogTestTag = "dialog-dev-clear-cache",
            confirmTestTag = "btn-dev-clear-cache-confirm",
        )
    }
}

@Composable
private fun DevSectionLabel(text: String) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.labelMedium,
        color = style.colors.inkSecondary,
        modifier = Modifier.padding(horizontal = style.spacing.s4),
    )
}

@Composable
private fun DevTrafficSection(
    traffic: SessionTrafficSnapshot,
    onReset: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
        DevSectionLabel(tr("Network traffic", "本次运行流量"))
        PocketIonSegmentedGroup {
            PocketIonListRow(
                title = tr(
                    "Total ${NetworkTransferDiagnostics.formatByteSize(traffic.totalBytes)}",
                    "总流量 ${NetworkTransferDiagnostics.formatByteSize(traffic.totalBytes)}",
                ),
                subtitle = tr(
                    "Up ${NetworkTransferDiagnostics.formatByteSize(traffic.uploadBytes)} · Down ${NetworkTransferDiagnostics.formatByteSize(traffic.downloadBytes)} · ${traffic.requestCount} reqs · >=1MB: ${traffic.largeTransferCount}",
                    "上行 ${NetworkTransferDiagnostics.formatByteSize(traffic.uploadBytes)} · 下行 ${NetworkTransferDiagnostics.formatByteSize(traffic.downloadBytes)} · ${traffic.requestCount} 次请求 · >=1MB: ${traffic.largeTransferCount}",
                ),
                segmentPosition = PocketIonSegmentedPosition.TOP,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.SwapVert,
                        slot = PocketIonAccentSlot.ION_BLUE,
                    )
                },
                trailingContent = {
                    PocketIonSecondaryButton(
                        text = tr("Reset", "清零"),
                        size = PocketIonButtonSize.SMALL_40,
                        onClick = onReset,
                        modifier = Modifier.testTag("btn-dev-reset-traffic"),
                    )
                },
            )
            val detailLines = buildList {
                add(
                    tr(
                        "Peak: up ${NetworkTransferDiagnostics.formatByteSize(traffic.maxRequestBytes)}, down ${NetworkTransferDiagnostics.formatByteSize(traffic.maxResponseBytes)}",
                        "单次峰值：上行 ${NetworkTransferDiagnostics.formatByteSize(traffic.maxRequestBytes)}，下行 ${NetworkTransferDiagnostics.formatByteSize(traffic.maxResponseBytes)}",
                    ),
                )
                if (traffic.byChannel.isNotEmpty()) {
                    add(
                        "Channel: " + traffic.byChannel.joinToString(" | ") { b ->
                            "${b.key} ${NetworkTransferDiagnostics.formatByteSize(b.totalBytes)} (${b.requests})"
                        },
                    )
                }
                if (traffic.byCategory.isNotEmpty()) {
                    add(
                        "Category: " + traffic.byCategory.joinToString(" | ") { b ->
                            "${b.key} ${NetworkTransferDiagnostics.formatByteSize(b.totalBytes)} (${b.requests})"
                        },
                    )
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(
                    topStart = style.radii.xs4,
                    topEnd = style.radii.xs4,
                    bottomStart = style.radii.lg16,
                    bottomEnd = style.radii.lg16,
                ),
                color = colors.surfaceCodeBlock,
                border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            ) {
                Text(
                    text = detailLines.joinToString("\n"),
                    style = style.typography.mono12,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(spacing.s12),
                )
            }
        }
    }
}

@Composable
private fun DevJankSection(
    jank: AndroidJankSnapshot,
    isEnabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onReset: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val pctTenths = (jank.jankPercent * 10.0).roundToInt()
    val maxTenths = (jank.maxFrameMs * 10.0).roundToInt()

    Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
        DevSectionLabel(tr("Jank & frame performance", "卡顿与帧率监控"))
        PocketIonSegmentedGroup {
            PocketIonListRow(
                title = tr("Frame jank monitor", "帧率与卡顿监控"),
                subtitle = if (isEnabled) {
                    tr(
                        "${jank.recentFps} FPS (${jank.refreshRateHz}Hz) · Jank ${pctTenths / 10}.${pctTenths % 10}% · Max ${maxTenths / 10}.${maxTenths % 10}ms",
                        "${jank.recentFps} FPS (${jank.refreshRateHz}Hz) · 卡顿率 ${pctTenths / 10}.${pctTenths % 10}% · 最大帧 ${maxTenths / 10}.${maxTenths % 10}ms",
                    )
                } else {
                    tr("Paused (zero overhead when off)", "已暂停（关闭时零性能开销）")
                },
                segmentPosition = PocketIonSegmentedPosition.TOP,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.Speed,
                        slot = PocketIonAccentSlot.NEUTRAL,
                    )
                },
                trailingContent = {
                    PocketIonSwitch(
                        checked = isEnabled,
                        onCheckedChange = onToggle,
                        modifier = Modifier.testTag("switch-dev-jank-monitor"),
                    )
                },
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(
                    topStart = style.radii.xs4,
                    topEnd = style.radii.xs4,
                    bottomStart = style.radii.lg16,
                    bottomEnd = style.radii.lg16,
                ),
                color = colors.surfaceCodeBlock,
                border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(spacing.s12),
                    verticalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    Text(
                        text = AndroidJankMonitor.formatReportLines(),
                        style = style.typography.mono12,
                        color = colors.inkSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        PocketIonSecondaryButton(
                            text = tr("Reset", "重置"),
                            size = PocketIonButtonSize.SMALL_40,
                            onClick = onReset,
                            modifier = Modifier.testTag("btn-dev-reset-jank"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DevNetworkSection(
    relayProbeEnabled: Boolean,
    largeTransferLines: List<String>,
    isExpanded: Boolean,
    fullReport: String,
    onToggleRelayProbe: (Boolean) -> Unit,
    onToggleExpand: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
        DevSectionLabel(tr("Network diagnostics", "网络诊断"))
        PocketIonSegmentedGroup {
            PocketIonListRow(
                title = tr("Relay hop probe on slow requests", "慢请求分跳探测"),
                subtitle = tr(
                    "Sends up to 3 small probes after slow/failed Relay calls",
                    "Cloud Relay 慢请求/失败后自动探测手机到中继与电脑的延迟",
                ),
                segmentPosition = PocketIonSegmentedPosition.TOP,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.NetworkCheck,
                        slot = PocketIonAccentSlot.NEUTRAL,
                    )
                },
                trailingContent = {
                    PocketIonSwitch(
                        checked = relayProbeEnabled,
                        onCheckedChange = onToggleRelayProbe,
                        modifier = Modifier.testTag("switch-dev-relay-probe"),
                    )
                },
            )
            PocketIonListRow(
                title = tr("Full connection report", "完整连接与传输报告"),
                subtitle = if (largeTransferLines.isNotEmpty()) {
                    tr(
                        "${largeTransferLines.size - 1} recent >=1MB transfer(s) · Tap to expand",
                        "近期有 ${largeTransferLines.size - 1} 条 >=1MB 大传输 · 点击展开",
                    )
                } else {
                    tr("Relay timings, operation trace, delivery & timelines", "Relay 耗时、操作追踪、投递状态与启动时间线")
                },
                segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                showChevron = !isExpanded,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.BugReport,
                        slot = PocketIonAccentSlot.NEUTRAL,
                    )
                },
                onClick = onToggleExpand,
                modifier = Modifier.testTag("row-dev-full-network-report"),
            )
        }
        AnimatedVisibility(
            visible = isExpanded,
            enter = AntigravityMotion.Disclosure.expandEnterTransition(
                profile = style.profile,
                reducedMotion = style.reducedMotion,
            ),
            exit = AntigravityMotion.Disclosure.collapseExitTransition(reducedMotion = style.reducedMotion),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(style.radii.lg16),
                color = colors.surfaceCodeBlock,
                border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            ) {
                Text(
                    text = fullReport.ifBlank { tr("No diagnostics recorded yet", "暂无诊断记录") },
                    style = style.typography.mono12,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(spacing.s12),
                )
            }
        }
    }
}

@Composable
private fun DevCacheMemorySection(
    memorySummary: String,
    cacheCounters: CacheHitCountersSnapshot,
    projectionStats: ProjectionCacheStats,
    onRequestClearCache: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val diskSizeText = NetworkTransferDiagnostics.formatByteSize(projectionStats.persistedStepBytes)

    Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
        DevSectionLabel(tr("Cache & memory", "缓存与内存"))
        PocketIonSegmentedGroup {
            PocketIonListRow(
                title = tr("Memory & cache hit rate", "内存与缓存命中率"),
                subtitle = "$memorySummary\nL1=${cacheCounters.l1Hits} · L2=${cacheCounters.l2Hits} · Miss=${cacheCounters.misses} (${cacheCounters.hitRatePercent}%)",
                segmentPosition = PocketIonSegmentedPosition.TOP,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.Memory,
                        slot = PocketIonAccentSlot.NEUTRAL,
                    )
                },
            )
            PocketIonListRow(
                title = tr("Clear local cache", "清空本地缓存"),
                subtitle = tr(
                    "Disk $diskSizeText (${projectionStats.persistedStepSessions} conversations, RAM ${projectionStats.inMemoryStepSessions}) · Keeps sign-in",
                    "磁盘 $diskSizeText（${projectionStats.persistedStepSessions} 个对话，内存 ${projectionStats.inMemoryStepSessions} 个）· 不退出登录",
                ),
                segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.DeleteOutline,
                        slot = PocketIonAccentSlot.CORAL,
                    )
                },
                onClick = onRequestClearCache,
                modifier = Modifier.testTag("row-dev-clear-cache"),
            )
        }
    }
}

@Composable
private fun DevProtocolLogSection(
    allEntries: List<String>,
    selectedFilter: DeveloperProtocolLogFilter,
    searchQuery: String,
    onSelectFilter: (DeveloperProtocolLogFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val filtered = remember(allEntries, selectedFilter, searchQuery) {
        DeveloperDiagnosticsFormatter.filterProtocolLogs(allEntries, selectedFilter, searchQuery)
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            DevSectionLabel(
                tr(
                    "Protocol logs (${filtered.size}/${allEntries.size})",
                    "协议日志过滤 (${filtered.size}/${allEntries.size})",
                ),
            )
            PocketIonSecondaryButton(
                text = tr("Refresh", "刷新"),
                leadingIcon = Icons.Rounded.Refresh,
                size = PocketIonButtonSize.SMALL_40,
                onClick = onRefresh,
                modifier = Modifier.testTag("btn-dev-refresh-logs"),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            for (filter in DeveloperProtocolLogFilter.entries) {
                PocketIonFilterPill(
                    label = filter.label,
                    selected = selectedFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    modifier = Modifier.testTag("chip-dev-log-${filter.label.lowercase()}"),
                )
            }
        }

        PocketIonOutlinedField(
            value = searchQuery,
            onValueChange = onSearchChange,
            label = tr("Filter logs", "按关键词筛选日志"),
            placeholder = tr("e.g. GetCascade, 504, MB", "如 GetCascade、504、MB"),
            modifier = Modifier.testTag("field-dev-log-search"),
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = spacing.s32, max = 320.dp),
            shape = RoundedCornerShape(style.radii.lg16),
            color = colors.surfaceCodeBlock,
            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(spacing.s12),
                verticalArrangement = Arrangement.spacedBy(spacing.s6),
            ) {
                if (filtered.isEmpty()) {
                    Text(
                        text = tr("No matching protocol logs", "暂无匹配的协议日志"),
                        style = style.typography.mono12,
                        color = colors.inkMuted,
                    )
                } else {
                    for (line in filtered) {
                        Text(
                            text = line,
                            style = style.typography.mono12,
                            color = colors.inkSecondary,
                        )
                    }
                }
            }
        }
    }
}

private fun formatCacheSummaryLine(
    counters: CacheHitCountersSnapshot,
    projection: ProjectionCacheStats,
): String =
    "L1=${counters.l1Hits} L2=${counters.l2Hits} miss=${counters.misses} (${counters.hitRatePercent}%) | " +
        "disk=${NetworkTransferDiagnostics.formatByteSize(projection.persistedStepBytes)} " +
        "(${projection.persistedStepSessions} chats, ram=${projection.inMemoryStepSessions})"
