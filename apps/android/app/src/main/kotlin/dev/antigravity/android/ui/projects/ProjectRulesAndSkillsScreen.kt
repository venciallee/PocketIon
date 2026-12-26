package dev.antigravity.android.ui.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPageNote
import dev.antigravity.android.core.ui.components.PocketIonPageSection
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.PluginCatalogItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** Search shows up once the list outgrows one screen. */
private const val PLUGIN_SEARCH_THRESHOLD = 10

/**
 * Plugins (UE `v2-and-plugins`) and a project's Rules & skills:
 * - Plugins: Installed, Built-in and Custom agents, each row its name and what it does. On is the normal state and gets
 *   no word; `Off` is said in grey. Where the host allows it, the rows carry a real switch instead. One note at the end
 *   says which computer they come from.
 * - Rules & skills: the token budget (only when the host reports it), then Skills, Rules, Plugins and Agents.
 */
@Composable
fun ProjectRulesAndSkillsScreen(
    coordinator: AntigravityCoreCoordinator,
    projectName: String = "",
    workspaceUri: String? = null,
    originInstanceUuid: String? = null,
    isCloudProject: Boolean = false,
    isGlobalCustomizations: Boolean = false,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val catalog = settingsState.customizations
    val loadPhase = settingsState.customizationsLoadPhase
    val scope = rememberCoroutineScope()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var pendingEnablePlugin by remember { mutableStateOf<PluginCatalogItem?>(null) }

    val effectiveWorkspaceUri = if (isGlobalCustomizations) null else workspaceUri
    val effectiveInstanceUuid = if (isGlobalCustomizations) null else originInstanceUuid
    val scopeKey = if (isGlobalCustomizations) "global" else "project:${workspaceUri ?: projectName}"
    val connectivitySyncKey = connectionState.customizationsConnectivityKey(
        scopeKey = scopeKey,
        explicitInstanceUuid = effectiveInstanceUuid,
    )

    LaunchedEffect(connectivitySyncKey, coordinator.isVerificationMode) {
        if (!coordinator.isVerificationMode) {
            try {
                coordinator.refreshCustomizations(
                    workspaceUri = effectiveWorkspaceUri,
                    instanceUuidOverride = effectiveInstanceUuid,
                    isCloudProject = if (isGlobalCustomizations) false else isCloudProject,
                )
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Error state is surfaced via settingsState.customizationsLoadPhase.
            }
        }
    }

    val activeHostLabel = settingsState.customizationsHostName?.takeIf { it.isNotBlank() }
        ?: if (loadPhase == CustomizationsLoadPhase.DISCONNECTED) {
            null
        } else {
            connectionState.activeHost?.hostname?.takeIf {
                it.isNotBlank() && (connectionState.hasPairedBackend || connectionState.isConnected)
            }
        }

    val showTopRefreshAction = loadPhase.showsTopRefreshButton(
        isCatalogEmpty = catalog.isEmpty,
        isVerificationMode = coordinator.isVerificationMode,
    )

    val showLiveStateCard = !coordinator.isVerificationMode && when (loadPhase) {
        CustomizationsLoadPhase.IDLE,
        CustomizationsLoadPhase.LOADING,
        -> catalog.isEmpty
        CustomizationsLoadPhase.DISCONNECTED,
        CustomizationsLoadPhase.UNSUPPORTED,
        CustomizationsLoadPhase.ERROR,
        -> true
        CustomizationsLoadPhase.LOADED -> catalog.isEmpty
    }

    val normalizedQuery = searchQuery.trim().lowercase()
    val filteredPlugins = if (normalizedQuery.isEmpty()) {
        catalog.plugins
    } else {
        catalog.plugins.filter { plugin ->
            plugin.name.lowercase().contains(normalizedQuery) ||
                plugin.summary.lowercase().contains(normalizedQuery) ||
                plugin.scope.lowercase().contains(normalizedQuery) ||
                plugin.directoryName.lowercase().contains(normalizedQuery)
        }
    }
    val filteredAgents = if (normalizedQuery.isEmpty()) {
        catalog.customAgents
    } else {
        catalog.customAgents.filter { it.lowercase().contains(normalizedQuery) }
    }

    val triggerRefresh: () -> Unit = {
        scope.launch {
            try {
                coordinator.refreshCustomizations(
                    workspaceUri = effectiveWorkspaceUri,
                    instanceUuidOverride = effectiveInstanceUuid,
                    isCloudProject = if (isGlobalCustomizations) false else isCloudProject,
                    probeIfOffline = true,
                )
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Error state is surfaced via settingsState.customizationsLoadPhase.
            }
        }
    }

    fun setPluginEnabled(plugin: PluginCatalogItem, isEnabled: Boolean) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coordinator.togglePlugin(pluginId = plugin.id, isEnabled = isEnabled)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Rollback and the error message are surfaced by the coordinator.
            }
        }
    }

    /** Turning a plugin on gives the agent new tools on that computer, so it asks first. */
    val onTogglePlugin: (PluginCatalogItem, Boolean) -> Unit = { plugin, isEnabled ->
        if (isEnabled && !coordinator.isVerificationMode) {
            pendingEnablePlugin = plugin
        } else {
            setPluginEnabled(plugin, isEnabled)
        }
    }

    val tabs = listOf(
        tr("Skills ${catalog.skills.size}", "技能 ${catalog.skills.size}"),
        tr("Rules ${catalog.rules.size}", "规则 ${catalog.rules.size}"),
        tr("Plugins ${catalog.plugins.size}", "插件 ${catalog.plugins.size}"),
        tr("Agents ${catalog.customAgents.size}", "代理 ${catalog.customAgents.size}"),
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("rules-skills-screen"),
    ) {
        PocketIonTopAppBar(
            title = if (isGlobalCustomizations) tr("Plugins", "插件") else tr("Rules & skills", "规则与技能"),
            navigationIcon = {
                AntigravityBackButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("btn-back"),
                )
            },
            actions = {
                if (showTopRefreshAction) {
                    if (settingsState.isRefreshingCustomizations) {
                        Box(
                            modifier = Modifier
                                .size(style.metrics.minTouchTarget)
                                .testTag("btn-refresh-customizations"),
                            contentAlignment = Alignment.Center,
                        ) {
                            PocketIonBrandRingSpinner(
                                size = style.iconSizes.row,
                                animated = true,
                            )
                        }
                    } else {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = tr("Refresh plugins", "刷新插件列表"),
                            onClick = triggerRefresh,
                            tint = colors.inkReading,
                            modifier = Modifier.testTag("btn-refresh-customizations"),
                        )
                    }
                }
            },
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = spacing.s16, end = spacing.s16, top = spacing.s8, bottom = spacing.s24),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
        ) {
            if (!isGlobalCustomizations) {
                val access = if (catalog.supportsPluginToggle) {
                    tr("view and switch only", "仅支持查看与开关")
                } else {
                    tr("view only", "仅支持查看")
                }
                PocketIonPageNote(if (projectName.isNotBlank()) "$projectName · $access" else access)
            }

            if (isGlobalCustomizations) {
                // An active query keeps its field even when it leaves only a few results.
                if (catalog.plugins.size >= PLUGIN_SEARCH_THRESHOLD || searchQuery.isNotEmpty()) {
                    AntigravityMaterialSearchBarPill(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = tr("Search plugins…", "搜索已安装插件…"),
                        inputTestTag = "customizations-search-field",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (showLiveStateCard) {
                    LiveCustomizationsStateCard(
                        loadPhase = loadPhase,
                        hostName = activeHostLabel,
                        errorMessage = settingsState.customizationsErrorMessage,
                        isGlobalMode = true,
                        onRetry = triggerRefresh,
                    )
                } else {
                    val installedPlugins = filteredPlugins.filterNot { it.isBuiltIn }
                    val builtInPlugins = filteredPlugins.filter { it.isBuiltIn }

                    if (installedPlugins.isEmpty() && builtInPlugins.isEmpty() && filteredAgents.isEmpty()) {
                        PocketIonStateCard(
                            title = tr("No matching plugins", "没有匹配的插件"),
                            subtitle = tr(
                                "No installed plugins match \"$searchQuery\".",
                                "没有已安装插件匹配“$searchQuery”。",
                            ),
                            icon = LineGlyphs.Search,
                            iconSlot = PocketIonAccentSlot.NEUTRAL,
                            modifier = Modifier.testTag("customizations-empty-card"),
                        )
                    } else {
                        if (installedPlugins.isNotEmpty()) {
                            PluginSection(
                                title = tr("Installed", "已安装"),
                                plugins = installedPlugins,
                                supportsToggle = catalog.supportsPluginToggle,
                                onToggle = onTogglePlugin,
                            )
                        }
                        if (builtInPlugins.isNotEmpty()) {
                            PluginSection(
                                title = tr("Built-in", "内置"),
                                plugins = builtInPlugins,
                                supportsToggle = catalog.supportsPluginToggle,
                                onToggle = onTogglePlugin,
                            )
                        }
                        if (filteredAgents.isNotEmpty()) {
                            PocketIonPageSection(title = tr("Custom agents", "自定义智能体")) {
                                CustomAgentRows(filteredAgents)
                            }
                        }
                    }
                }
            } else {
                // Project Rules & Skills Mode (Board 139 1:1)
                if (catalog.loadedTokensLabel.isNotBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rules-token-budget-card"),
                        shape = RoundedCornerShape(radii.card),
                        color = colors.surfaceElevated,
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = spacing.s16, vertical = spacing.s12),
                            verticalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = tr("Loaded every turn", "每轮自动加载"),
                                    style = style.typography.bodyMedium.wholeLines(),
                                    color = colors.inkReading,
                                )
                                Text(
                                    text = catalog.loadedTokensLabel,
                                    style = style.typography.bodyMedium.wholeLines(),
                                    color = colors.inkSecondary,
                                )
                            }

                            // Board 139 3-color bar: Rules (Violet) + Skills (Cyan) + Plugins (Ion Blue) + track
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(spacing.s6)
                                    .clip(RoundedCornerShape(radii.xs4)),
                                horizontalArrangement = Arrangement.spacedBy(spacing.s2),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(0.31f)
                                        .fillMaxHeight()
                                        .background(colors.slotViolet),
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(0.14f)
                                        .fillMaxHeight()
                                        .background(colors.slotCyan),
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(0.17f)
                                        .fillMaxHeight()
                                        .background(colors.slotIonBlue),
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(0.38f)
                                        .fillMaxHeight()
                                        .background(colors.ringTrack),
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(spacing.s14),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TokenLegendItem(color = colors.slotViolet, label = tr("Rules", "规则"))
                                TokenLegendItem(color = colors.slotCyan, label = tr("Skills", "技能"))
                                TokenLegendItem(color = colors.slotIonBlue, label = tr("Plugins", "插件"))
                            }
                        }
                    }
                }

                if (showLiveStateCard) {
                    LiveCustomizationsStateCard(
                        loadPhase = loadPhase,
                        hostName = activeHostLabel,
                        errorMessage = settingsState.customizationsErrorMessage,
                        isGlobalMode = false,
                        onRetry = triggerRefresh,
                    )
                } else {
                    // 4-Way M3 Connected Segmented Control (Board 139)
                    PocketIonSegmentedControl(
                        options = tabs.indices.toList(),
                        selectedOption = selectedTabIndex,
                        labelFor = { tabs[it] },
                        onSelect = { selectedTabIndex = it },
                        optionTestTag = { "customizations-tab-$it" },
                    )

                    when (selectedTabIndex) {
                        0 -> {
                            val visibleSkills = if (coordinator.isVerificationMode) catalog.skills.take(4) else catalog.skills
                            if (catalog.hasSkillFailure && !settingsState.isRefreshingCustomizations) {
                                TabEmptyHint(
                                    tr(
                                        "Couldn't get the latest skills. Refresh to try again.",
                                        "没能获取最新技能，请刷新重试。",
                                    ),
                                )
                            } else if (visibleSkills.isEmpty() && settingsState.isRefreshingCustomizations) {
                                PocketIonSkeletonListCard(
                                    label = tr("skills", "技能"),
                                    lines = 2,
                                    hasLead = true,
                                    modifier = Modifier.testTag("skills-loading"),
                                )
                            } else if (visibleSkills.isEmpty()) {
                                TabEmptyHint(tr("No plugin skills reported for this project.", "当前项目暂无插件技能。"))
                            }
                            if (visibleSkills.isNotEmpty()) {
                                PocketIonSegmentedGroup {
                                    visibleSkills.forEachIndexed { idx, skill ->
                                        val isPluginSkill = skill.scope.equals("Plugin", ignoreCase = true)
                                        val showBadge = skill.scope.equals("Global", ignoreCase = true) || isPluginSkill
                                        PocketIonListRow(
                                            title = skill.name,
                                            titleWeight = FontWeight.Normal,
                                            subtitle = skill.description,
                                            segmentPosition = PocketIonSegmentedPosition.forIndex(idx, visibleSkills.size),
                                            leadingContent = {
                                                PocketIonLeadingIconBox(
                                                    icon = if (isPluginSkill) SolidGlyphs.Puzzle else SolidGlyphs.Sparkle,
                                                    slot = PocketIonAccentSlot.CYAN,
                                                )
                                            },
                                            trailingContent = if (showBadge) {
                                                { ScopePill(label = localizedScopeLabel(skill.scope)) }
                                            } else null,
                                            modifier = Modifier.testTag("skill-row-${skill.name}"),
                                        )
                                    }
                                }
                            }
                        }

                        1 -> {
                            if (catalog.rules.isEmpty()) {
                                TabEmptyHint(tr("No plugin rules reported for this project.", "当前项目暂无插件规则。"))
                            } else {
                                PocketIonSegmentedGroup {
                                    catalog.rules.forEachIndexed { idx, rule ->
                                        PocketIonListRow(
                                            title = rule.name,
                                            titleWeight = FontWeight.Normal,
                                            subtitle = rule.preview,
                                            segmentPosition = PocketIonSegmentedPosition.forIndex(idx, catalog.rules.size),
                                            leadingContent = {
                                                PocketIonLeadingIconBox(
                                                    icon = Icons.Rounded.Description,
                                                    slot = PocketIonAccentSlot.VIOLET,
                                                )
                                            },
                                            trailingContent = {
                                                ScopePill(label = localizedScopeLabel(rule.scope))
                                            },
                                            modifier = Modifier.testTag("rule-row-${rule.name}"),
                                        )
                                    }
                                }
                            }
                        }

                        2 -> {
                            if (catalog.plugins.isEmpty()) {
                                TabEmptyHint(tr("No plugins reported for this project.", "当前项目暂无已安装的插件。"))
                            }
                        }

                        else -> {
                            if (catalog.customAgents.isEmpty()) {
                                TabEmptyHint(tr("No custom agents configured on this host.", "当前主机暂未配置自定义智能体。"))
                            } else {
                                CustomAgentRows(catalog.customAgents)
                            }
                        }
                    }

                    // Plugins in this project section (shown below Skills and on Plugins tab)
                    if ((selectedTabIndex == 0 || selectedTabIndex == 2) && catalog.plugins.isNotEmpty()) {
                        PluginSection(
                            title = tr("Plugins in this project", "此项目中的插件"),
                            plugins = catalog.plugins,
                            supportsToggle = catalog.supportsPluginToggle,
                            onToggle = onTogglePlugin,
                        )
                    }
                }
            }

            customizationsNote(
                supportsToggle = catalog.supportsPluginToggle,
                hostName = activeHostLabel,
                showsStateCard = showLiveStateCard,
            )?.let { PocketIonPageNote(it) }
        }
    }

    pendingEnablePlugin?.let { plugin ->
        PocketIonConfirmDialog(
            title = tr("Enable ${plugin.name}?", "启用 ${plugin.name}？"),
            message = tr(
                "Enabling this plugin grants the agent new tools and capabilities on the connected host.",
                "启用此插件将为已连接主机上的代理授予新工具与能力。",
            ),
            confirmText = tr("Enable Plugin", "启用插件"),
            cancelText = tr("Cancel", "取消"),
            icon = SolidGlyphs.Puzzle,
            isDestructive = false,
            animated = true,
            dialogTestTag = "dialog-enable-plugin",
            cancelTestTag = "btn-cancel-enable-plugin",
            confirmTestTag = "btn-confirm-enable-plugin",
            onDismiss = { pendingEnablePlugin = null },
            onConfirm = {
                pendingEnablePlugin = null
                setPluginEnabled(plugin, isEnabled = true)
            },
        )
    }
}

/** The one line at the end: where the list comes from and what can be done about it from here. */
@Composable
private fun customizationsNote(supportsToggle: Boolean, hostName: String?, showsStateCard: Boolean): String? = when {
    showsStateCard -> null
    supportsToggle -> tr(
        "Turning a plugin off is instant. Turning one on gives the agent new tools, so it asks for confirmation first.",
        "关闭插件立即生效；开启插件会为代理授予新工具，因此会先请求确认。",
    )
    hostName == null -> tr(
        "Add plugins or change them in Antigravity on your computer.",
        "请在电脑上的 Antigravity 中添加或更改插件。",
    )
    else -> tr(
        "These come from $hostName. Add plugins or change them in Antigravity on that computer.",
        "这些内容来自 $hostName。请在该电脑上的 Antigravity 中添加或更改插件。",
    )
}

@Composable
private fun PluginSection(
    title: String,
    plugins: List<PluginCatalogItem>,
    supportsToggle: Boolean,
    onToggle: (PluginCatalogItem, Boolean) -> Unit,
) {
    PocketIonPageSection(title = title) {
        PocketIonSegmentedGroup {
            plugins.forEachIndexed { index, plugin ->
                PluginCatalogRow(
                    plugin = plugin,
                    segmentPosition = PocketIonSegmentedPosition.forIndex(index, plugins.size),
                    supportsToggle = supportsToggle,
                    onToggle = { isEnabled -> onToggle(plugin, isEnabled) },
                )
            }
        }
    }
}

@Composable
private fun CustomAgentRows(agents: List<String>) {
    PocketIonSegmentedGroup {
        agents.forEachIndexed { index, agent ->
            PocketIonListRow(
                title = agent,
                titleWeight = FontWeight.Normal,
                segmentPosition = PocketIonSegmentedPosition.forIndex(index, agents.size),
                leadingContent = {
                    PocketIonLeadingIconBox(icon = Icons.Rounded.Memory, slot = PocketIonAccentSlot.ION_BLUE)
                },
                modifier = Modifier.testTag("agent-row-$agent"),
            )
        }
    }
}

@Composable
private fun LiveCustomizationsStateCard(
    loadPhase: CustomizationsLoadPhase,
    hostName: String?,
    errorMessage: String?,
    isGlobalMode: Boolean,
    onRetry: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    when (loadPhase) {
        CustomizationsLoadPhase.IDLE,
        CustomizationsLoadPhase.LOADING,
        -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("customizations-loading-card"),
                shape = RoundedCornerShape(style.radii.card),
                color = colors.surfaceElevated,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s16, vertical = spacing.s28),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.s12),
                ) {
                    PocketIonBrandRingSpinner(
                        size = style.iconSizes.androidBar,
                        animated = true,
                    )
                    Text(
                        text = if (hostName != null) {
                            tr("Loading installed plugins from $hostName…", "正在从 $hostName 读取已安装插件…")
                        } else {
                            tr("Loading installed plugins…", "正在读取已安装插件…")
                        },
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        CustomizationsLoadPhase.DISCONNECTED -> {
            CustomizationsRetryStateCard(
                title = tr("Desktop Host Unavailable", "桌面端主机不可用"),
                subtitle = errorMessage ?: tr(
                    "Connect to Antigravity Desktop to view installed plugins.",
                    "连接 Antigravity 桌面端后即可查看已安装的插件。",
                ),
                icon = Icons.Rounded.WifiOff,
                iconSlot = PocketIonAccentSlot.AMBER,
                onRetry = onRetry,
            )
        }

        CustomizationsLoadPhase.UNSUPPORTED -> {
            CustomizationsRetryStateCard(
                title = tr("Not Supported by This Host", "当前主机暂不支持"),
                subtitle = errorMessage ?: tr(
                    "This Antigravity Desktop host does not expose remote plugin inventory.",
                    "当前连接的 Antigravity 桌面端主机暂不支持远程查询插件列表。",
                ),
                icon = SolidGlyphs.Puzzle,
                iconSlot = PocketIonAccentSlot.NEUTRAL,
                onRetry = onRetry,
            )
        }

        CustomizationsLoadPhase.ERROR -> {
            CustomizationsRetryStateCard(
                title = tr("Failed to Load Plugins", "加载插件失败"),
                subtitle = errorMessage ?: tr(
                    "Unable to fetch installed plugins from Antigravity Desktop.",
                    "无法从 Antigravity 桌面端读取已安装的插件。",
                ),
                icon = Icons.Rounded.ErrorOutline,
                iconSlot = PocketIonAccentSlot.CORAL,
                onRetry = onRetry,
            )
        }

        CustomizationsLoadPhase.LOADED -> {
            PocketIonStateCard(
                title = if (isGlobalMode) {
                    tr("No Plugins Installed", "暂未安装任何插件")
                } else {
                    tr("No Rules or Plugins Found", "未发现规则或插件")
                },
                subtitle = if (hostName != null) {
                    tr(
                        "No installed plugins were reported by $hostName. Install plugins in Antigravity Desktop → Plugins.",
                        "$hostName 未返回已安装的插件。请在 Antigravity 桌面端 → 插件中安装。",
                    )
                } else {
                    tr(
                        "Install plugins in Antigravity Desktop → Plugins.",
                        "请在 Antigravity 桌面端 → 插件中安装。",
                    )
                },
                icon = SolidGlyphs.Puzzle,
                iconSlot = PocketIonAccentSlot.NEUTRAL,
                modifier = Modifier.testTag("customizations-empty-card"),
            )
        }
    }
}

@Composable
private fun CustomizationsRetryStateCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconSlot: PocketIonAccentSlot,
    onRetry: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customizations-status-card"),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16, vertical = spacing.s20),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            PocketIonLeadingIconBox(
                icon = icon,
                slot = iconSlot,
            )
            Text(
                text = title,
                style = style.typography.bodyEmphasis,
                color = colors.inkReading,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = style.typography.secondary,
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
            )
            PocketIonPrimaryButton(
                text = tr("Retry", "重试"),
                onClick = onRetry,
                size = PocketIonButtonSize.SMALL_40,
                modifier = Modifier
                    .padding(top = spacing.s4)
                    .testTag("btn-retry-customizations"),
            )
        }
    }
}

@Composable
private fun TabEmptyHint(message: String) {
    val style = LocalPocketIonStyle.current
    Text(
        text = message,
        style = style.typography.bodyMedium,
        color = style.colors.inkSecondary,
        modifier = Modifier.padding(horizontal = style.spacing.s16, vertical = style.spacing.s16),
    )
}

@Composable
private fun PluginCatalogRow(
    plugin: PluginCatalogItem,
    segmentPosition: PocketIonSegmentedPosition,
    supportsToggle: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val hasError = !plugin.mcpStartupError.isNullOrBlank() || plugin.summary.contains("API key", ignoreCase = true)
    val componentSummary = buildPluginComponentSummary(plugin)
    val subtitleText = plugin.mcpStartupError?.takeIf { it.isNotBlank() }
        ?: plugin.summary.takeIf { it.isNotBlank() }
        ?: componentSummary.ifBlank { tr("Installed plugin", "已安装插件") }
    val slot = when {
        hasError -> PocketIonAccentSlot.CORAL
        plugin.isEnabled -> PocketIonAccentSlot.CYAN
        else -> PocketIonAccentSlot.NEUTRAL
    }

    PocketIonListRow(
        title = plugin.name,
        titleWeight = FontWeight.Normal,
        subtitle = subtitleText,
        segmentPosition = segmentPosition,
        leadingContent = {
            PocketIonLeadingIconBox(
                icon = SolidGlyphs.Puzzle,
                slot = slot,
            )
        },
        // On is the normal state and gets no word.
        trailingContent = when {
            supportsToggle -> {
                { PluginSwitch(plugin, onToggle) }
            }
            !plugin.isEnabled -> {
                {
                    Text(
                        text = tr("Off", "已停用"),
                        style = style.typography.bodyMedium,
                        color = style.colors.inkSecondary,
                        maxLines = 1,
                        modifier = Modifier.testTag("status-plugin-${plugin.id}"),
                    )
                }
            }
            else -> null
        },
        modifier = Modifier.testTag("plugin-row-${plugin.id}"),
    )
}

@Composable
private fun PluginSwitch(plugin: PluginCatalogItem, onToggle: (Boolean) -> Unit) {
    PocketIonSwitch(
        checked = plugin.isEnabled,
        onCheckedChange = onToggle,
        modifier = Modifier.testTag("switch-plugin-${plugin.id}"),
    )
}

@Composable
private fun buildPluginComponentSummary(plugin: PluginCatalogItem): String {
    val parts = buildList {
        if (plugin.skillCount > 0) {
            add(tr("${plugin.skillCount} ${if (plugin.skillCount == 1) "skill" else "skills"}", "${plugin.skillCount} 个技能"))
        }
        if (plugin.mcpServerCount > 0) {
            add(tr("${plugin.mcpServerCount} ${if (plugin.mcpServerCount == 1) "MCP" else "MCPs"}", "${plugin.mcpServerCount} 个 MCP"))
        }
        if (plugin.ruleCount > 0) {
            add(tr("${plugin.ruleCount} ${if (plugin.ruleCount == 1) "rule" else "rules"}", "${plugin.ruleCount} 条规则"))
        }
        if (plugin.agentCount > 0) {
            add(tr("${plugin.agentCount} ${if (plugin.agentCount == 1) "agent" else "agents"}", "${plugin.agentCount} 个智能体"))
        }
        if (plugin.hasHooks) {
            add(tr("hooks", "钩子"))
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun localizedScopeLabel(scope: String): String = when (scope.lowercase()) {
    "global" -> tr("Global", "全局")
    "plugin" -> tr("Plugin", "插件")
    "built-in", "builtin" -> tr("Built-in", "内置")
    "workspace", "project" -> tr(scope, "工作区")
    else -> scope
}

@Composable
private fun TokenLegendItem(color: Color, label: String) {
    val style = LocalPocketIonStyle.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s4),
    ) {
        StatusDot(color = color, size = style.spacing.s6, glow = false)
        Text(
            text = label,
            style = style.typography.bodySmall.wholeLines(),
            color = style.colors.inkSecondary,
        )
    }
}

@Composable
private fun ScopePill(label: String) {
    val style = LocalPocketIonStyle.current
    Surface(
        shape = RoundedCornerShape(style.radii.sm8),
        color = style.colors.surfaceWell,
    ) {
        Text(
            text = label,
            style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = style.colors.inkSecondary,
            modifier = Modifier.padding(horizontal = style.spacing.s8, vertical = style.spacing.s4),
        )
    }
}
