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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonLoadingContent
import dev.antigravity.android.core.ui.components.PocketIonPageNote
import dev.antigravity.android.core.ui.components.PocketIonPageSection
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.android.ui.LoadFailedCard
import dev.antigravity.android.ui.LoadFailedLine
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.PluginCatalogItem
import dev.antigravity.shared.model.PluginWords
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SkillSummary
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeWords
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
    val haptics = rememberAntigravityHaptics()
    val uriHandler = LocalUriHandler.current

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedCloudTabIndex by rememberSaveable { mutableIntStateOf(1) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var pendingEnablePlugin by remember { mutableStateOf<PluginCatalogItem?>(null) }

    val isCloudGlobalMode = isGlobalCustomizations &&
        (catalog.isCloudCatalog || connectionState.selectedHostScope == AgentsHostFilterScope.AntigravityCloud)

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

    val activeHostLabel = if (isCloudGlobalMode) {
        "Cloud"
    } else {
        settingsState.customizationsHostName?.takeIf { it.isNotBlank() }
            ?: if (loadPhase == CustomizationsLoadPhase.DISCONNECTED) {
                null
            } else {
                connectionState.activeHost?.hostname?.takeIf {
                    it.isNotBlank() && (connectionState.hasPairedBackend || connectionState.isConnected)
                }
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
                plugin.directoryName.lowercase().contains(normalizedQuery) ||
                plugin.connectedAccount?.lowercase()?.contains(normalizedQuery) == true
        }
    }
    val filteredAgents = if (normalizedQuery.isEmpty()) {
        catalog.customAgents
    } else {
        catalog.customAgents.filter { it.lowercase().contains(normalizedQuery) }
    }

    suspend fun refresh() {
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
    val triggerRefresh: () -> Unit = { scope.launch { refresh() } }

    // The card whose Retry runs. It stays, with a ring in its button, and never turns into bars.
    var retriedPhase by remember { mutableStateOf<CustomizationsLoadPhase?>(null) }
    var isRetryingSkills by remember { mutableStateOf(false) }
    val isWaiting = loadPhase == CustomizationsLoadPhase.IDLE || loadPhase == CustomizationsLoadPhase.LOADING
    val cardPhase = when {
        !showLiveStateCard -> null
        isWaiting -> retriedPhase ?: CustomizationsLoadPhase.LOADING
        else -> loadPhase
    }
    val retryCard: () -> Unit = {
        retriedPhase = loadPhase.takeUnless { isWaiting }
        scope.launch {
            try {
                refresh()
            } finally {
                retriedPhase = null
            }
        }
    }
    val retrySkills: () -> Unit = {
        // Under the bars nothing has failed yet, so they stay.
        isRetryingSkills = catalog.hasSkillFailure && !settingsState.isRefreshingCustomizations
        scope.launch {
            try {
                refresh()
            } finally {
                isRetryingSkills = false
            }
        }
    }
    val computerName = activeHostLabel.orEmpty()
    // Plugins for a Cloud project belong to a computer, whereas global Cloud plugins use Google sign-in.
    val pluginsFailure = if (connectionState.needsGoogleSignIn && (isCloudGlobalMode || !ComputerWords.isCloud(computerName))) {
        connectionState.failureWithoutClient
    } else {
        settingsState.customizationsFailure
    }

    fun setPluginEnabled(plugin: PluginCatalogItem, isEnabled: Boolean) {
        haptics.changed(isEnabled)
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
        tr("Agents ${catalog.customAgents.size}", "Agent ${catalog.customAgents.size}"),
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
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = tr("Refresh plugins", "刷新插件列表"),
                        onClick = triggerRefresh,
                        tint = colors.inkReading,
                        isLoading = settingsState.isRefreshingCustomizations,
                        modifier = Modifier.testTag("btn-refresh-customizations"),
                    )
                }
            },
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = spacing.s16, end = spacing.s16, top = TopBarPolicy.contentTop().dp, bottom = spacing.s24),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
        ) {
            if (!isGlobalCustomizations) {
                val access = if (catalog.supportsPluginToggle) {
                    UeWords.viewAndSwitch(LocalAppLanguage.current)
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

                LiveCustomizations(
                    cardPhase = cardPhase,
                    computerName = computerName,
                    failure = pluginsFailure,
                    errorMessage = settingsState.customizationsErrorMessage,
                    isRetrying = retriedPhase != null,
                    isCloudGlobal = isCloudGlobalMode,
                    onRetry = retryCard,
                ) {
                    if (isCloudGlobalMode) {
                        CloudGlobalPluginsBody(
                            allPlugins = catalog.plugins,
                            filteredPlugins = filteredPlugins,
                            selectedTabIndex = selectedCloudTabIndex,
                            onSelectTab = { selectedCloudTabIndex = it },
                            searchQuery = searchQuery,
                            onClearSearch = { searchQuery = "" },
                            onOpenAuthorizeUri = { uri ->
                                runCatching { uriHandler.openUri(uri) }
                            },
                        )
                    } else {
                        val installedPlugins = filteredPlugins.filterNot { it.isBuiltIn }
                        val builtInPlugins = filteredPlugins.filter { it.isBuiltIn }

                        if (installedPlugins.isEmpty() && builtInPlugins.isEmpty() && filteredAgents.isEmpty()) {
                            val query = searchQuery.trim()
                            PocketIonStateCard(
                                title = if (query.isEmpty()) {
                                    UeWords.noneYet(tr("plugins", "插件"), LocalAppLanguage.current)
                                } else {
                                    UeWords.noMatches(query, LocalAppLanguage.current)
                                },
                                subtitle = ComputerWords.addInAntigravity(computerName, LocalAppLanguage.current).takeIf { query.isEmpty() },
                                icon = if (query.isEmpty()) SolidGlyphs.Puzzle else LineGlyphs.Search,
                                iconSlot = PocketIonAccentSlot.NEUTRAL,
                                actionText = UeWords.clearSearch(LocalAppLanguage.current).takeIf { query.isNotEmpty() },
                                actionTestTag = "btn-state-clear-search",
                                onActionClick = { searchQuery = "" },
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
                                PocketIonPageSection(title = tr("Custom agents", "自定义 Agent")) {
                                    CustomAgentRows(filteredAgents)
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
                        color = colors.surfaceRowBox,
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
                                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TokenLegendItem(color = colors.slotViolet, label = tr("Rules", "规则"))
                                TokenLegendItem(color = colors.slotCyan, label = tr("Skills", "技能"))
                                TokenLegendItem(color = colors.slotIonBlue, label = tr("Plugins", "插件"))
                            }
                        }
                    }
                }

                LiveCustomizations(
                    cardPhase = cardPhase,
                    computerName = computerName,
                    failure = pluginsFailure,
                    errorMessage = settingsState.customizationsErrorMessage,
                    isRetrying = retriedPhase != null,
                    onRetry = retryCard,
                ) {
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
                            ProjectSkills(
                                skills = if (coordinator.isVerificationMode) catalog.skills.take(4) else catalog.skills,
                                hasFailed = isRetryingSkills ||
                                    (catalog.hasSkillFailure && !settingsState.isRefreshingCustomizations),
                                isLoading = settingsState.isRefreshingCustomizations,
                                computerName = computerName,
                                failure = catalog.skillFailure,
                                isRetrying = isRetryingSkills,
                                onRetry = retrySkills,
                            )
                        }

                        1 -> {
                            if (catalog.rules.isEmpty()) {
                                NothingInTab(tr("rules", "规则"), computerName, Icons.Rounded.Description)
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
                                NothingInTab(tr("plugins", "插件"), computerName, SolidGlyphs.Puzzle)
                            }
                        }

                        else -> {
                            if (catalog.customAgents.isEmpty()) {
                                NothingInTab(tr("custom agents", "自定义 Agent"), computerName, Icons.Rounded.Memory)
                            } else {
                                CustomAgentRows(catalog.customAgents)
                            }
                        }
                    }

                    // Plugins in this project section (shown below Skills and on Plugins tab)
                    if ((selectedTabIndex == 0 || selectedTabIndex == 2) && catalog.plugins.isNotEmpty()) {
                        PluginSection(
                            title = tr("Plugins in this project", "当前项目中的插件"),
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
                isCloudGlobal = isCloudGlobalMode,
            )?.let { PocketIonPageNote(it) }
        }
    }

    pendingEnablePlugin?.let { plugin ->
        PocketIonConfirmDialog(
            title = tr("Enable ${plugin.name}?", "启用 ${plugin.name}？"),
            message = ComputerWords.fill(
                tr(
                    "Enabling this plugin gives the agent new tools on {name}.",
                    "启用后，Agent 会在 {name} 上获得新工具。",
                ),
                activeHostLabel,
                LocalAppLanguage.current,
            ),
            confirmText = tr("Enable plugin", "启用插件"),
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
private fun customizationsNote(
    supportsToggle: Boolean,
    hostName: String?,
    showsStateCard: Boolean,
    isCloudGlobal: Boolean = false,
): String? = when {
    showsStateCard -> null
    isCloudGlobal -> tr(
        "These come from Cloud. Connect or manage Cloud plugins in Antigravity.",
        "这些内容来自云端。请在 Antigravity 中连接或管理云端插件。",
    )
    supportsToggle -> tr(
        "Turning a plugin off is instant. Turning one on gives the agent new tools, so it asks for confirmation first.",
        "关闭插件立即生效；开启插件会让 Agent 获得新工具，因此会先请求确认。",
    )
    hostName == null -> tr(
        "Add plugins or change them in Antigravity on your computer.",
        "请在电脑上的 Antigravity 中添加或更改插件。",
    )
    else -> ComputerWords.fill(
        tr(
            "These come from {name}. Add plugins or change them in Antigravity on that computer.",
            "这些内容来自 {name}。请在该电脑上的 Antigravity 中添加或更改插件。",
        ),
        hostName,
        LocalAppLanguage.current,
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

/** The skills of the project. When the latest could not be read, the ones that are there stay under the line. */
@Composable
private fun ProjectSkills(
    skills: List<SkillSummary>,
    hasFailed: Boolean,
    isLoading: Boolean,
    computerName: String,
    failure: SheetListFailure?,
    isRetrying: Boolean,
    onRetry: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val what = tr("load skills", "加载技能")
    PocketIonLoadingContent(
        isLoading = skills.isEmpty() && isLoading && !hasFailed,
        says = ComputerWords.connectingTo(computerName, language),
        wayOut = PocketIonWayOut(UeWords.retry(language), onRetry),
        placeholder = {
            PocketIonSkeletonListCard(
                label = tr("skills", "技能"),
                lines = 2,
                hasLead = true,
                modifier = Modifier.testTag("skills-loading"),
            )
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.sectionGap)) {
            when {
                hasFailed && skills.isEmpty() -> LoadFailedCard(
                    content = PageContent.FAILED,
                    computerName = computerName,
                    what = what,
                    failure = failure,
                    onRetry = onRetry,
                    isTryingAgain = isRetrying,
                    retryTestTag = "btn-skills-retry",
                    modifier = Modifier.testTag("skills-not-loaded"),
                )
                hasFailed -> LoadFailedLine(
                    text = UeWords.couldnt(what, language),
                    failure = failure,
                    retryTestTag = "btn-skills-retry",
                    onRetry = onRetry,
                    isWorking = isRetrying,
                    modifier = Modifier.testTag("skills-load-failed"),
                )
                skills.isEmpty() && !isLoading -> NothingInTab(tr("skills", "技能"), computerName, SolidGlyphs.Sparkle)
            }
            if (skills.isNotEmpty()) SkillRows(skills)
        }
    }
}

@Composable
private fun SkillRows(skills: List<SkillSummary>) {
    PocketIonSegmentedGroup {
        skills.forEachIndexed { idx, skill ->
            val isPluginSkill = skill.scope.equals("Plugin", ignoreCase = true)
            val showBadge = skill.scope.equals("Global", ignoreCase = true) || isPluginSkill
            PocketIonListRow(
                title = skill.name,
                titleWeight = FontWeight.Normal,
                subtitle = skill.description,
                segmentPosition = PocketIonSegmentedPosition.forIndex(idx, skills.size),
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

/**
 * The plugins, bars while they load, or why there are none.
 *
 * @param cardPhase null: there is [content] to show
 */
@Composable
internal fun LiveCustomizations(
    cardPhase: CustomizationsLoadPhase?,
    computerName: String,
    failure: SheetListFailure?,
    errorMessage: String?,
    isRetrying: Boolean,
    isCloudGlobal: Boolean = false,
    onRetry: () -> Unit,
    content: @Composable () -> Unit,
) {
    val language = LocalAppLanguage.current
    PocketIonLoadingContent(
        isLoading = cardPhase == CustomizationsLoadPhase.LOADING,
        says = ComputerWords.connectingTo(computerName, language),
        wayOut = PocketIonWayOut(UeWords.retry(language), onRetry),
        placeholder = {
            PocketIonSkeletonListCard(
                label = tr("plugins", "插件"),
                lines = 2,
                hasLead = true,
                modifier = Modifier.testTag("customizations-loading-card"),
            )
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (cardPhase == null) {
            Column(verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.sectionGap)) {
                content()
            }
        } else {
            CustomizationsStateCard(
                phase = cardPhase,
                computerName = computerName,
                failure = failure,
                errorMessage = errorMessage,
                isRetrying = isRetrying,
                isCloudGlobal = isCloudGlobal,
                onRetry = onRetry,
            )
        }
    }
}

/**
 * Why there are no plugins, with the one thing to do about it.
 *
 * @param computerName its own name, empty when there is none
 * @param errorMessage what the store says about a computer that can't be asked, in the app's language
 */
@Composable
internal fun CustomizationsStateCard(
    phase: CustomizationsLoadPhase,
    computerName: String,
    failure: SheetListFailure?,
    errorMessage: String?,
    isRetrying: Boolean,
    isCloudGlobal: Boolean = false,
    onRetry: () -> Unit,
) {
    val language = LocalAppLanguage.current
    // It would say the same the next time.
    val isCloud = ComputerWords.isCloud(computerName)
    // A sign-in that ran out, or that the computer refused, says more than that it can't be reached.
    val isUnreachable = phase == CustomizationsLoadPhase.DISCONNECTED && failure?.kind != SheetListFailure.Kind.SIGN_IN
    when (phase) {
        CustomizationsLoadPhase.IDLE, CustomizationsLoadPhase.LOADING -> Unit

        CustomizationsLoadPhase.DISCONNECTED, CustomizationsLoadPhase.ERROR -> if (isUnreachable) PocketIonStateCard(
            title = if (isCloudGlobal) {
                tr("Sign in to use Cloud plugins", "登录以使用云端插件")
            } else {
                PluginWords.disconnectedTitle(computerName, language)
            },
            subtitle = errorMessage ?: if (isCloudGlobal) {
                PluginWords.cloudRequiresSignIn(language)
            } else {
                PluginWords.notPaired(language)
            },
            icon = if (isCloud) SolidGlyphs.Puzzle else Icons.Rounded.WifiOff,
            iconSlot = PocketIonAccentSlot.NEUTRAL,
            isWorking = isRetrying,
            actionText = UeWords.retry(language).takeUnless { isCloud },
            actionTestTag = "btn-retry-customizations",
            onActionClick = onRetry,
            modifier = Modifier.testTag("customizations-status-card"),
        ) else LoadFailedCard(
            content = if (failure?.isRefusal == true) PageContent.REFUSED else PageContent.FAILED,
            computerName = computerName,
            what = tr("load plugins", "加载插件"),
            failure = failure,
            onRetry = onRetry,
            isTryingAgain = isRetrying,
            retryTestTag = "btn-retry-customizations",
            modifier = Modifier.testTag("customizations-status-card"),
        )

        CustomizationsLoadPhase.UNSUPPORTED -> PocketIonStateCard(
            title = PluginWords.unsupportedTitle(computerName, language),
            subtitle = errorMessage ?: PluginWords.unsupported(language),
            icon = SolidGlyphs.Puzzle,
            iconSlot = PocketIonAccentSlot.NEUTRAL,
            isWorking = isRetrying,
            actionText = UeWords.retry(language),
            actionTestTag = "btn-retry-customizations",
            onActionClick = onRetry,
            modifier = Modifier.testTag("customizations-status-card"),
        )

        CustomizationsLoadPhase.LOADED -> NothingInTab(
            what = tr("plugins", "插件"),
            computerName = computerName,
            icon = SolidGlyphs.Puzzle,
            modifier = Modifier.testTag("customizations-empty-card"),
        )
    }
}

@Composable
internal fun CloudGlobalPluginsBody(
    allPlugins: List<PluginCatalogItem>,
    filteredPlugins: List<PluginCatalogItem>,
    selectedTabIndex: Int,
    onSelectTab: (Int) -> Unit,
    searchQuery: String,
    onClearSearch: () -> Unit,
    onOpenAuthorizeUri: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val tabLabels = listOf(tr("Browse", "浏览"), tr("Installed", "已安装"))
    if (allPlugins.isNotEmpty()) {
        PocketIonSegmentedControl(
            options = tabLabels.indices.toList(),
            selectedOption = selectedTabIndex.coerceIn(0, 1),
            labelFor = { tabLabels[it] },
            onSelect = onSelectTab,
            optionTestTag = { if (it == 0) "cloud-plugins-tab-browse" else "cloud-plugins-tab-installed" },
        )
    }

    val isInstalledTab = selectedTabIndex == 1
    val displayed = if (isInstalledTab) {
        filteredPlugins.filter { it.isInstalled }
    } else {
        filteredPlugins
    }
    val query = searchQuery.trim()

    if (displayed.isEmpty()) {
        when {
            query.isNotEmpty() -> PocketIonStateCard(
                title = UeWords.noMatches(query, language),
                icon = LineGlyphs.Search,
                iconSlot = PocketIonAccentSlot.NEUTRAL,
                actionText = UeWords.clearSearch(language),
                actionTestTag = "btn-state-clear-search",
                onActionClick = onClearSearch,
                modifier = Modifier.testTag("customizations-empty-card"),
            )
            isInstalledTab && allPlugins.isNotEmpty() -> PocketIonStateCard(
                title = tr("No plugins installed yet", "还没有已安装的插件"),
                subtitle = tr(
                    "Browse available Cloud plugins to connect them.",
                    "在「浏览」中查看并连接可用的云端插件。",
                ),
                icon = SolidGlyphs.Puzzle,
                iconSlot = PocketIonAccentSlot.NEUTRAL,
                actionText = tr("Browse", "浏览"),
                actionTestTag = "btn-browse-cloud-plugins",
                onActionClick = { onSelectTab(0) },
                modifier = Modifier.testTag("customizations-empty-card"),
            )
            else -> NothingInTab(
                what = tr("plugins", "插件"),
                computerName = "Cloud",
                icon = SolidGlyphs.Puzzle,
                modifier = Modifier.testTag("customizations-empty-card"),
            )
        }
    } else {
        PocketIonSegmentedGroup {
            displayed.forEachIndexed { index, plugin ->
                CloudPluginCatalogRow(
                    plugin = plugin,
                    segmentPosition = PocketIonSegmentedPosition.forIndex(index, displayed.size),
                    onOpenAuthorizeUri = onOpenAuthorizeUri,
                )
            }
        }
    }
}

@Composable
private fun CloudPluginCatalogRow(
    plugin: PluginCatalogItem,
    segmentPosition: PocketIonSegmentedPosition,
    onOpenAuthorizeUri: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val hasError = !plugin.mcpStartupError.isNullOrBlank() || plugin.isAuthExpired
    val componentSummary = buildPluginComponentSummary(plugin)
    val subtitleText = when {
        !plugin.mcpStartupError.isNullOrBlank() -> plugin.mcpStartupError.orEmpty()
        plugin.isAuthExpired -> {
            val acct = plugin.connectedAccount?.takeIf { it.isNotBlank() }
            if (acct != null) {
                tr("Reconnect required · $acct", "需要重新连接 · $acct")
            } else {
                tr("Reconnect required", "需要重新连接")
            }
        }
        plugin.summary.isNotBlank() -> plugin.summary
        !plugin.connectedAccount.isNullOrBlank() -> plugin.connectedAccount.orEmpty()
        componentSummary.isNotBlank() -> componentSummary
        else -> tr("Cloud plugin", "云端插件")
    }
    val slot = when {
        hasError -> PocketIonAccentSlot.CORAL
        plugin.authRequired && plugin.accountSignedIn -> PocketIonAccentSlot.EMERALD
        plugin.authRequired -> PocketIonAccentSlot.ION_BLUE
        plugin.isInstalled -> PocketIonAccentSlot.CYAN
        else -> PocketIonAccentSlot.NEUTRAL
    }
    val validAuthUri = plugin.authorizeUri?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }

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
        trailingContent = when {
            plugin.authRequired && plugin.accountSignedIn -> {
                {
                    CloudPluginStatusPill(
                        label = tr("Connected", "已连接"),
                        dotColor = style.colors.slotEmerald,
                        icon = null,
                        modifier = Modifier.testTag("status-plugin-${plugin.id}"),
                    )
                }
            }
            plugin.authRequired -> {
                if (validAuthUri != null) {
                    {
                        val language = LocalAppLanguage.current
                        PocketIonSecondaryButton(
                            text = if (plugin.isAuthExpired) UeWords.reconnect(language) else UeWords.connect(language),
                            size = PocketIonButtonSize.SMALL_40,
                            onClick = { onOpenAuthorizeUri(validAuthUri) },
                            modifier = Modifier.testTag("btn-connect-plugin-${plugin.id}"),
                        )
                    }
                } else {
                    {
                        val language = LocalAppLanguage.current
                        Text(
                            text = UeWords.notConnected(language),
                            style = style.typography.bodyMedium,
                            color = style.colors.inkSecondary,
                            maxLines = 1,
                            modifier = Modifier.testTag("status-plugin-${plugin.id}"),
                        )
                    }
                }
            }
            plugin.isInstalled -> {
                {
                    CloudPluginStatusPill(
                        label = tr("Installed", "已安装"),
                        dotColor = null,
                        icon = Icons.Rounded.Check,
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
private fun CloudPluginStatusPill(
    label: String,
    dotColor: Color?,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    Surface(
        shape = CircleShape,
        color = style.colors.surfaceWell,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
            modifier = Modifier.padding(horizontal = style.spacing.s12, vertical = style.spacing.s4),
        ) {
            if (dotColor != null) {
                StatusDot(color = dotColor, size = style.spacing.s6, glow = false)
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = style.colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.inline),
                )
            }
            Text(
                text = label,
                style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = style.colors.inkReading,
                maxLines = 1,
            )
        }
    }
}

/** @param what "rules" · "规则": things that are added in Antigravity on the computer, and shown here */
@Composable
private fun NothingInTab(what: String, computerName: String, icon: ImageVector, modifier: Modifier = Modifier) {
    val language = LocalAppLanguage.current
    PocketIonStateCard(
        title = UeWords.noneYet(what, language),
        subtitle = ComputerWords.addInAntigravity(computerName, language),
        icon = icon,
        iconSlot = PocketIonAccentSlot.NEUTRAL,
        modifier = modifier,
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
        isFelt = false,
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
            add(tr("${plugin.agentCount} ${if (plugin.agentCount == 1) "agent" else "agents"}", "${plugin.agentCount} 个 Agent"))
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
    "plugin" -> UeWords.pluginCard(LocalAppLanguage.current)
    "built-in", "builtin" -> tr("Built-in", "内置")
    "workspace", "project" -> tr("Project", "项目")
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
