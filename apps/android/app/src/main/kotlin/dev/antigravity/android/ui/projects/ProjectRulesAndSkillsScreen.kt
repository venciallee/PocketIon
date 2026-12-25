package dev.antigravity.android.ui.projects

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStatusPill
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.PluginCatalogItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * PocketIon v2 Android `Rules & skills` (Board `139_Android_Rules_amp_skills.html`) & Global `Plugins` viewer:
 * - Minimal 64dp TopAppBar + large M3 display title (`Rules & skills`) & scope subtitle
 * - Token budget card (Violet Rules · Cyan Skills · Ion Blue Plugins), shown strictly when `loadedTokensLabel.isNotBlank()`
 * - 4-way M3 Connected Segmented Control (`Skills` | `Rules` | `Plugins` | `Agents`)
 * - Android 16 M3 Expressive segmented cards (`2dp` gap, `20/4dp` corners, `40×40dp r12` 7-slot icon boxes)
 * - Capability-gated Emerald M3 Expressive plugin switches (or read-only `On`/`Off` status pills).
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
            .verticalScroll(rememberScrollState())
            .padding(bottom = spacing.s24)
            .testTag("rules-skills-screen"),
    ) {
        // Minimal Top App Bar (Board 139: back arrow + optional live refresh action)
        PocketIonTopAppBar(
            title = "",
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
                .fillMaxWidth()
                .padding(horizontal = spacing.s12),
            verticalArrangement = Arrangement.spacedBy(spacing.s14),
        ) {
            // Large Display Header (Board 139)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s16),
                verticalArrangement = Arrangement.spacedBy(spacing.s4),
            ) {
                Text(
                    text = if (isGlobalCustomizations) tr("Plugins", "插件") else tr("Rules & skills", "规则与技能"),
                    style = style.typography.headlineMedium,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("customizations-title"),
                )
                if (!isGlobalCustomizations) {
                    val subtitleSuffix = if (catalog.supportsPluginToggle) {
                        tr("view and switch only", "仅支持查看与开关")
                    } else {
                        tr("view only", "仅支持查看")
                    }
                    Text(
                        text = if (projectName.isNotBlank()) "$projectName · $subtitleSuffix" else subtitleSuffix,
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (isGlobalCustomizations) {
                // Global Plugins Search Bar
                AntigravityMaterialSearchBarPill(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = tr("Search plugins…", "搜索已安装插件…"),
                    inputTestTag = "customizations-search-field",
                    modifier = Modifier.fillMaxWidth(),
                )

                // Compact info note
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s4),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier
                            .padding(top = spacing.s2)
                            .size(style.iconSizes.badge),
                    )
                    Text(
                        text = if (activeHostLabel != null) {
                            tr(
                                "Showing installed plugins on $activeHostLabel. Installing from Marketplace stays in Antigravity Desktop.",
                                "展示 $activeHostLabel 已安装的插件；从市场安装或编辑请在 Antigravity 桌面端操作。",
                            )
                        } else {
                            tr(
                                "Showing remote installed plugins. Installing from Marketplace stays in Antigravity Desktop.",
                                "展示远程桌面已安装的插件；从市场安装或编辑请在 Antigravity 桌面端操作。",
                            )
                        },
                        style = style.typography.secondary,
                        color = colors.inkSecondary,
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
                            icon = Icons.Rounded.Search,
                            iconSlot = PocketIonAccentSlot.NEUTRAL,
                            modifier = Modifier.testTag("customizations-empty-card"),
                        )
                    } else {
                        if (installedPlugins.isNotEmpty()) {
                            RulesSectionHeader(tr("Installed plugins", "已安装插件"))
                            PocketIonSegmentedGroup {
                                installedPlugins.forEachIndexed { idx, plugin ->
                                    PluginCatalogRow(
                                        plugin = plugin,
                                        segmentPosition = PocketIonSegmentedPosition.forIndex(idx, installedPlugins.size),
                                        supportsToggle = catalog.supportsPluginToggle,
                                        showComponentSummary = true,
                                        onToggle = { enabled ->
                                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                runCatching {
                                                    coordinator.togglePlugin(pluginId = plugin.id, isEnabled = enabled)
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (builtInPlugins.isNotEmpty()) {
                            RulesSectionHeader(tr("Built-in plugins", "内置插件"))
                            PocketIonSegmentedGroup {
                                builtInPlugins.forEachIndexed { idx, plugin ->
                                    PluginCatalogRow(
                                        plugin = plugin,
                                        segmentPosition = PocketIonSegmentedPosition.forIndex(idx, builtInPlugins.size),
                                        supportsToggle = catalog.supportsPluginToggle,
                                        showComponentSummary = true,
                                        onToggle = { enabled ->
                                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                runCatching {
                                                    coordinator.togglePlugin(pluginId = plugin.id, isEnabled = enabled)
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (filteredAgents.isNotEmpty()) {
                            RulesSectionHeader(tr("Custom agents", "自定义智能体"))
                            PocketIonSegmentedGroup {
                                filteredAgents.forEachIndexed { idx, agent ->
                                    PocketIonListRow(
                                        title = agent,
                                        segmentPosition = PocketIonSegmentedPosition.forIndex(idx, filteredAgents.size),
                                        leadingContent = {
                                            PocketIonLeadingIconBox(
                                                icon = Icons.Rounded.Person,
                                                slot = PocketIonAccentSlot.ION_BLUE,
                                            )
                                        },
                                        modifier = Modifier.testTag("agent-row-$agent"),
                                    )
                                }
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
                                    style = style.typography.bodyMedium,
                                    color = colors.inkReading,
                                )
                                Text(
                                    text = catalog.loadedTokensLabel,
                                    style = style.typography.bodyMedium,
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
                    RulesSegmentedTabs(
                        labels = tabs,
                        selectedIndex = selectedTabIndex,
                        onSelect = { selectedTabIndex = it },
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
                            } else if (visibleSkills.isEmpty()) {
                                TabEmptyHint(
                                    if (settingsState.isRefreshingCustomizations) {
                                        tr("Loading skills…", "正在加载技能…")
                                    } else {
                                        tr("No plugin skills reported for this project.", "当前项目暂无插件技能。")
                                    },
                                )
                            }
                            if (visibleSkills.isNotEmpty()) {
                                PocketIonSegmentedGroup {
                                    visibleSkills.forEachIndexed { idx, skill ->
                                        val isPluginSkill = skill.scope.equals("Plugin", ignoreCase = true)
                                        val showBadge = skill.scope.equals("Global", ignoreCase = true) || isPluginSkill
                                        PocketIonListRow(
                                            title = skill.name,
                                            subtitle = skill.description,
                                            segmentPosition = PocketIonSegmentedPosition.forIndex(idx, visibleSkills.size),
                                            leadingContent = {
                                                PocketIonLeadingIconBox(
                                                    icon = if (isPluginSkill) Icons.Rounded.Extension else Icons.Rounded.AutoAwesome,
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
                                PocketIonSegmentedGroup {
                                    catalog.customAgents.forEachIndexed { idx, agent ->
                                        PocketIonListRow(
                                            title = agent,
                                            segmentPosition = PocketIonSegmentedPosition.forIndex(idx, catalog.customAgents.size),
                                            leadingContent = {
                                                PocketIonLeadingIconBox(
                                                    icon = Icons.Rounded.Person,
                                                    slot = PocketIonAccentSlot.ION_BLUE,
                                                )
                                            },
                                            modifier = Modifier.testTag("agent-row-$agent"),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Plugins in this project section (shown below Skills and on Plugins tab)
                    if ((selectedTabIndex == 0 || selectedTabIndex == 2) && catalog.plugins.isNotEmpty()) {
                        RulesSectionHeader(tr("Plugins in this project", "此项目中的插件"))
                        PocketIonSegmentedGroup {
                            catalog.plugins.forEachIndexed { idx, plugin ->
                                PluginCatalogRow(
                                    plugin = plugin,
                                    segmentPosition = PocketIonSegmentedPosition.forIndex(idx, catalog.plugins.size),
                                    supportsToggle = catalog.supportsPluginToggle,
                                    showComponentSummary = false,
                                    onToggle = { enabled ->
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            runCatching {
                                                coordinator.togglePlugin(pluginId = plugin.id, isEnabled = enabled)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Android-native honest capability footer (zero iOS "Face ID" leakage)
            Text(
                text = if (catalog.supportsPluginToggle) {
                    tr(
                        "Turning a plugin off is instant. Turning one on grants the agent its tools. Marketplace installs, editing rules / SKILL.md and API keys stay in Antigravity Desktop.",
                        "关闭插件即时生效；开启插件会向代理开放对应工具。插件市场安装、编辑规则 / SKILL.md 与 API 密钥请在 Antigravity 桌面端操作。",
                    )
                } else {
                    tr(
                        "Read-only view of plugins installed on Antigravity Desktop. Switching plugins, Marketplace installs, editing rules / SKILL.md and API keys stay in Antigravity Desktop → Plugins.",
                        "当前为只读视图，展示 Antigravity 桌面端已安装的插件。启停插件、插件市场安装、编辑规则 / SKILL.md 与 API 密钥请在 Antigravity 桌面端 → 插件中操作。",
                    )
                },
                style = style.typography.secondary,
                color = colors.inkSecondary,
                modifier = Modifier.padding(horizontal = spacing.s4, vertical = spacing.s4),
            )
        }
    }
}

@Composable
private fun RulesSectionHeader(label: String) {
    val style = LocalPocketIonStyle.current
    Text(
        text = label,
        style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = style.colors.inkSecondary,
        modifier = Modifier.padding(horizontal = style.spacing.s16),
    )
}

@Composable
private fun RulesSegmentedTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val metrics = style.metrics
    val shape = RoundedCornerShape(style.radii.buttonSmall)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(metrics.buttonSmallHeight)
            .clip(shape)
            .border(metrics.dividerThickness, colors.cardBorder, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { idx, label ->
            val isSelected = idx == selectedIndex
            val segBg by animateColorAsState(
                targetValue = if (isSelected) {
                    colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                } else {
                    Color.Transparent
                },
                animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
                label = "rulesTabBg",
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
                        role = Role.Tab,
                        onClick = { onSelect(idx) },
                    )
                    .semantics { selected = isSelected }
                    .padding(horizontal = style.spacing.s4)
                    .testTag("customizations-tab-$idx"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s4, Alignment.CenterHorizontally),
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
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
                icon = Icons.Rounded.Extension,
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
                icon = Icons.Rounded.Extension,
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
    showComponentSummary: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val hasError = !plugin.mcpStartupError.isNullOrBlank() || plugin.summary.contains("API key", ignoreCase = true)
    val componentSummary = buildPluginComponentSummary(plugin)
    val baseSummary = plugin.mcpStartupError?.takeIf { it.isNotBlank() }
        ?: plugin.summary.takeIf { it.isNotBlank() }
        ?: componentSummary.ifBlank { tr("Installed plugin", "已安装插件") }
    val subtitleText = if (
        showComponentSummary &&
        !hasError &&
        componentSummary.isNotBlank() &&
        plugin.summary.isNotBlank() &&
        !plugin.summary.contains(componentSummary, ignoreCase = true)
    ) {
        "$baseSummary · $componentSummary"
    } else {
        baseSummary
    }

    PocketIonListRow(
        title = plugin.name,
        subtitle = subtitleText,
        segmentPosition = segmentPosition,
        leadingContent = {
            PocketIonLeadingIconBox(
                icon = Icons.Rounded.Extension,
                slot = if (hasError) PocketIonAccentSlot.CORAL else PocketIonAccentSlot.CYAN,
            )
        },
        trailingContent = {
            if (supportsToggle) {
                Switch(
                    checked = plugin.isEnabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("switch-plugin-${plugin.id}"),
                    thumbContent = if (plugin.isEnabled) {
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
            } else {
                PocketIonStatusPill(
                    text = if (plugin.isEnabled) tr("On", "已启用") else tr("Off", "已停用"),
                    slot = if (plugin.isEnabled) PocketIonAccentSlot.EMERALD else PocketIonAccentSlot.NEUTRAL,
                    modifier = Modifier.testTag("status-plugin-${plugin.id}"),
                )
            }
        },
        modifier = Modifier.testTag("plugin-row-${plugin.id}"),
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
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
    ) {
        StatusDot(color = color, size = style.spacing.s8, glow = false)
        Text(
            text = label,
            style = style.typography.labelMedium,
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
