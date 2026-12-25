import SwiftUI
import AntigravityData

/// Zero-`GeometryReader` proportional horizontal bar layout for the token-budget bar (Board `128`).
/// Keeps multi-segment progress widths exact without triggering layout passes inside ScrollViews/Sheets.
private struct TokenBudgetBarLayout: Layout {
    var weights: [CGFloat]
    var spacing: CGFloat = PocketIonSpacing.s2

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 240
        let height = proposal.height ?? 6
        return CGSize(width: width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard !subviews.isEmpty else { return }
        let totalSpacing = spacing * CGFloat(max(0, subviews.count - 1))
        let availableWidth = max(0, bounds.width - totalSpacing)
        let totalWeight = max(0.001, weights.prefix(subviews.count).reduce(0, +))
        var cursorX = bounds.minX
        for (idx, subview) in subviews.enumerated() {
            let weight = idx < weights.count ? max(0, weights[idx]) : 0
            let segmentWidth = availableWidth * (weight / totalWeight)
            subview.place(
                at: CGPoint(x: cursorX, y: bounds.minY),
                anchor: .topLeading,
                proposal: ProposedViewSize(width: segmentWidth, height: bounds.height)
            )
            cursorX += segmentWidth + spacing
        }
    }
}

/// State `UE14_RULES_AND_SKILLS` + Global `Plugins` viewer (UE v2 Board `128` / `v2-ios-rules-skills.png`).
/// Consumes centralized PocketIon v2 Stage 1 + Stage 2 Design System primitives.
public struct CustomizationsSettingsView: View {
    @Bindable public var store: AntigravitySessionStore
    public var scope: CustomizationsPresentationScope
    public var onBack: (() -> Void)?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private enum CustomizationTab: Int, CaseIterable, Identifiable, Hashable {
        case skills = 0
        case rules = 1
        case plugins = 2
        case agents = 3

        var id: Int { rawValue }
    }

    @State private var selectedTab: CustomizationTab = .skills
    @State private var searchQuery: String = ""
    @State private var debouncedSearchQuery: String = ""
    @State private var searchDebounceTask: Task<Void, Never>? = nil
    @State private var pendingEnablePlugin: PluginCatalogItem? = nil

    public init(
        store: AntigravitySessionStore,
        scope: CustomizationsPresentationScope,
        onBack: (() -> Void)? = nil
    ) {
        self.store = store
        self.scope = scope
        self.onBack = onBack
    }

    public init(
        store: AntigravitySessionStore,
        projectName: String = "",
        onBack: (() -> Void)? = nil
    ) {
        self.store = store
        self.scope = .project(
            projectId: projectName,
            projectName: projectName,
            workspaceUri: nil,
            originInstanceUuid: nil,
            isCloud: false
        )
        self.onBack = onBack
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var catalog: CustomizationsCatalog {
        store.customizations
    }

    private var isGlobalMode: Bool {
        scope.isGlobal
    }

    private var projectScopeName: String {
        switch scope {
        case .global:
            return activeHostLabel ?? lang.t("Workspace", "工作区")
        case .project(_, let projectName, _, _, _):
            return projectName.isEmpty ? lang.t("No project", "无项目") : projectName
        }
    }

    private var activeHostLabel: String? {
        if let loadedHost = store.customizationsHostName, !loadedHost.isEmpty {
            return loadedHost
        }
        if store.customizationsLoadPhase == .disconnected {
            return nil
        }
        if store.hasPairedBackend || store.isLiveBackendConnected {
            let name = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
            return name.isEmpty ? nil : name
        }
        return nil
    }

    private var connectivitySyncKey: String {
        store.customizationsConnectivityKey(for: scope)
    }

    private var normalizedQuery: String {
        let active = store.isVerificationMode ? searchQuery : debouncedSearchQuery
        return active.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    private var filteredPlugins: [PluginCatalogItem] {
        guard !normalizedQuery.isEmpty else { return catalog.plugins }
        return catalog.plugins.filter { plugin in
            plugin.name.lowercased().contains(normalizedQuery)
                || plugin.description.lowercased().contains(normalizedQuery)
                || plugin.scope.lowercased().contains(normalizedQuery)
                || plugin.directoryName.lowercased().contains(normalizedQuery)
        }
    }

    private var filteredCustomAgents: [String] {
        guard !normalizedQuery.isEmpty else { return catalog.customAgents }
        return catalog.customAgents.filter { $0.lowercased().contains(normalizedQuery) }
    }

    private var shouldShowTopRefreshButton: Bool {
        store.customizationsLoadPhase.showsTopRefreshButton(
            isCatalogEmpty: catalog.isEmpty,
            isVerificationMode: store.isVerificationMode
        )
    }

    private var isShowingLiveStateCard: Bool {
        guard !store.isVerificationMode else { return false }
        switch store.customizationsLoadPhase {
        case .idle, .loading:
            return catalog.isEmpty
        case .disconnected, .unsupported, .error:
            return true
        case .loaded:
            return catalog.isEmpty
        }
    }

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                titleHeader

                if isGlobalMode {
                    globalCustomizationsBody
                } else {
                    projectRulesAndSkillsBody
                }

                desktopOnlyFootnote
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s28)
        }
        .antigravitySoftTopScrollEdge()
        .safeAreaInset(edge: .top, spacing: 0) {
            topBackBar
        }
        .toolbar {
            if duoLayout.usesVerticalSystemBar && shouldShowTopRefreshButton {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        Task {
                            await store.refreshCustomizations(scope: scope, probeIfOffline: true)
                        }
                    } label: {
                        Label(
                            lang.t("Refresh", "刷新"),
                            systemImage: "arrow.clockwise"
                        )
                    }
                    .disabled(store.isRefreshingCustomizations)
                    .accessibilityIdentifier("toolbar-refresh-customizations")
                }
                .antigravityDuoToolbarVisibilityPriority(.high)
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("rules-skills-screen")
        .task(id: connectivitySyncKey) {
            guard !store.isVerificationMode else { return }
            await store.refreshCustomizations(scope: scope)
        }
        .onChange(of: searchQuery) { _, newValue in
            searchDebounceTask?.cancel()
            let trimmed = newValue.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty || store.isVerificationMode {
                debouncedSearchQuery = newValue
                return
            }
            searchDebounceTask = Task { @MainActor in
                try? await Task.sleep(nanoseconds: 120_000_000)
                guard !Task.isCancelled else { return }
                debouncedSearchQuery = newValue
            }
        }
        .onDisappear {
            searchDebounceTask?.cancel()
            searchDebounceTask = nil
        }
        .pocketIonConfirmDialog(
            isPresented: Binding(
                get: { pendingEnablePlugin != nil },
                set: { presented in
                    if !presented {
                        pendingEnablePlugin = nil
                    }
                }
            ),
            title: lang.t(
                "Enable \(pendingEnablePlugin?.name ?? "Plugin")?",
                "启用 \(pendingEnablePlugin?.name ?? "插件")？"
            ),
            message: lang.t(
                "Enabling this plugin grants the agent new tools and capabilities on the connected host.",
                "启用此插件将为已连接主机上的代理授予新工具与能力。"
            ),
            confirmTitle: lang.t("Enable Plugin", "启用插件"),
            confirmRole: .prominent,
            cancelTitle: lang.t("Cancel", "取消"),
            onConfirm: {
                if let plugin = pendingEnablePlugin {
                    store.togglePlugin(plugin.id, isEnabled: true)
                }
                pendingEnablePlugin = nil
            },
            onCancel: {
                pendingEnablePlugin = nil
            }
        )
    }

    // MARK: - Top Navigation & Title (Board 128)

    private var topBackBar: some View {
        AntigravityFloatingBackBar(
            backAccessibilityLabel: lang.t("Back", "返回"),
            backAccessibilityIdentifier: "btn-back",
            horizontalPadding: PocketIonSpacing.s12,
            onBack: {
                if let onBack {
                    onBack()
                } else {
                    store.presentedSheet = nil
                    if case .rulesAndSkills = store.activeRoute {
                        store.activeRoute = .tabRoot
                    }
                    dismiss()
                }
            }
        ) {
            if shouldShowTopRefreshButton {
                AntigravityGlassIconButton(
                    systemImage: "arrow.clockwise",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: PocketIonMetrics.IconSize.row,
                    isLoading: store.isRefreshingCustomizations,
                    accessibilityLabel: lang.t("Refresh plugins", "刷新插件列表"),
                    accessibilityIdentifier: "btn-refresh-customizations"
                ) {
                    Task {
                        await store.refreshCustomizations(scope: scope, probeIfOffline: true)
                    }
                }
                .disabled(store.isRefreshingCustomizations)
            }
        }
    }

    private var titleHeader: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            Text(
                isGlobalMode
                    ? lang.t("Plugins", "插件")
                    : lang.t("Rules & skills", "规则与技能")
            )
            .pocketIonFont(.title1, maxPointSize: 34)
            .foregroundStyle(AntigravityTheme.inkReading)
            .lineLimit(1)
            .minimumScaleFactor(0.85)
            .accessibilityAddTraits(.isHeader)
            .accessibilityIdentifier("customizations-title")

            if !isGlobalMode {
                Text(
                    lang.t(
                        "\(projectScopeName) · view and switch only",
                        "\(projectScopeName) · 仅查看与开关"
                    )
                )
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s4)
    }

    // MARK: - Global Plugins Mode

    @ViewBuilder
    private var globalCustomizationsBody: some View {
        globalSearchBar
        globalInfoBanner

        if isShowingLiveStateCard {
            liveStateCard
        } else {
            let userInstalled = filteredPlugins.filter { !$0.isBuiltIn }
            let builtIn = filteredPlugins.filter { $0.isBuiltIn }

            if userInstalled.isEmpty && builtIn.isEmpty && filteredCustomAgents.isEmpty {
                emptySearchOrCatalogCard
            } else {
                if !userInstalled.isEmpty {
                    pluginGroupSection(
                        title: lang.t("Installed plugins", "已安装插件"),
                        plugins: userInstalled
                    )
                }
                if !builtIn.isEmpty {
                    pluginGroupSection(
                        title: lang.t("Built-in plugins", "内置插件"),
                        plugins: builtIn
                    )
                }
                if !filteredCustomAgents.isEmpty {
                    customAgentsCompactSection(filteredCustomAgents)
                }
            }
        }
    }

    private var globalSearchBar: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkMuted)
            TextField(
                lang.t("Search plugins…", "搜索已安装插件…"),
                text: $searchQuery
            )
            .pocketIonFont(.subhead, maxPointSize: 18)
            .foregroundStyle(AntigravityTheme.inkReading)
            .autocorrectionDisabled()
            .accessibilityIdentifier("customizations-search-field")

            if !searchQuery.isEmpty {
                Button {
                    searchQuery = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.badge))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s14)
        .padding(.vertical, PocketIonSpacing.s10)
        .background(
            Capsule()
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            Capsule()
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    private var globalInfoBanner: some View {
        HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
            Image(systemName: "info.circle")
                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.top, PocketIonSpacing.s2)
            Text(
                activeHostLabel.map { host in
                    lang.t(
                        "Showing installed plugins on \(host). Installing from Marketplace stays in Antigravity Desktop.",
                        "展示 \(host) 已安装的插件；从市场安装或编辑请在 Antigravity 桌面端操作。"
                    )
                } ?? lang.t(
                    "Showing remote installed plugins. Installing from Marketplace stays in Antigravity Desktop.",
                    "展示远程桌面已安装的插件；从市场安装或编辑请在 Antigravity 桌面端操作。"
                )
            )
            .pocketIonFont(.caption1, maxPointSize: 15)
            .foregroundStyle(AntigravityTheme.inkSecondary)
        }
        .padding(.horizontal, PocketIonSpacing.s4)
    }

    // MARK: - Project Rules & Skills Mode (Board 128 1:1)

    @ViewBuilder
    private var projectRulesAndSkillsBody: some View {
        // Guard strictly so live mode never fabricates token numbers
        if !catalog.loadedTokensLabel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            tokenBudgetCard
        }

        if isShowingLiveStateCard {
            liveStateCard
        } else {
            segmentedTabsBar
            if selectedTab == .plugins {
                if catalog.plugins.isEmpty {
                    tabEmptyCard(
                        icon: "puzzlepiece.extension",
                        message: lang.t("No plugins reported for this project.", "当前项目暂无已安装的插件。")
                    )
                } else {
                    pluginsInProjectSection
                }
            } else {
                activeListCard
                if selectedTab == .skills && !catalog.plugins.isEmpty {
                    pluginsInProjectSection
                }
            }
        }
    }

    // MARK: - Live State Cards

    @ViewBuilder
    private var liveStateCard: some View {
        switch store.customizationsLoadPhase {
        case .idle, .loading:
            PocketIonGroupedCard {
                VStack(spacing: PocketIonSpacing.s12) {
                    PocketIonRingSpinner(
                        isLoading: true,
                        size: PocketIonMetrics.Progress.heroRingSize,
                        tint: AntigravityTheme.brandRingStroke
                    )
                    Text(
                        activeHostLabel.map { host in
                            lang.t("Loading installed plugins from \(host)…", "正在从 \(host) 读取已安装插件…")
                        } ?? lang.t("Loading installed plugins…", "正在读取已安装插件…")
                    )
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, PocketIonSpacing.s32)
                .padding(.horizontal, PocketIonSpacing.s16)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("customizations-loading-card")

        case .disconnected:
            PocketIonStateCard(
                systemImage: "wifi.slash",
                slot: .amber,
                title: lang.t("Desktop Host Unavailable", "桌面端主机不可用"),
                message: store.customizationsErrorMessage ?? lang.t(
                    "Connect to Antigravity Desktop to view installed plugins.",
                    "连接 Antigravity 桌面端后即可查看已安装的插件。"
                ),
                actionTitle: lang.t("Retry", "重试"),
                actionRole: .secondary
            ) {
                Task { await store.refreshCustomizations(scope: scope, probeIfOffline: true) }
            }
            .accessibilityIdentifier("customizations-status-card")

        case .unsupported:
            PocketIonStateCard(
                systemImage: "puzzlepiece.extension.fill",
                slot: .neutral,
                title: lang.t("Not Supported by This Host", "当前主机暂不支持"),
                message: store.customizationsErrorMessage ?? lang.t(
                    "This Antigravity Desktop host does not expose remote plugin inventory.",
                    "当前连接的 Antigravity 桌面端主机暂不支持远程查询插件列表。"
                ),
                actionTitle: lang.t("Retry", "重试"),
                actionRole: .secondary
            ) {
                Task { await store.refreshCustomizations(scope: scope, probeIfOffline: true) }
            }
            .accessibilityIdentifier("customizations-status-card")

        case .error:
            PocketIonStateCard(
                systemImage: "exclamationmark.triangle.fill",
                slot: .coral,
                title: lang.t("Failed to Load Plugins", "加载插件失败"),
                message: store.customizationsErrorMessage ?? lang.t(
                    "Unable to fetch installed plugins from Antigravity Desktop.",
                    "无法从 Antigravity 桌面端读取已安装的插件。"
                ),
                actionTitle: lang.t("Retry", "重试"),
                actionRole: .secondary
            ) {
                Task { await store.refreshCustomizations(scope: scope, probeIfOffline: true) }
            }
            .accessibilityIdentifier("customizations-status-card")

        case .loaded:
            PocketIonStateCard(
                systemImage: "puzzlepiece.extension.fill",
                slot: .neutral,
                title: isGlobalMode
                    ? lang.t("No Plugins Installed", "暂未安装任何插件")
                    : lang.t("No Rules or Plugins Found", "未发现规则或插件"),
                message: activeHostLabel.map { host in
                    lang.t(
                        "No installed plugins were reported by \(host). Install plugins in Antigravity Desktop → Plugins.",
                        "\(host) 未返回已安装的插件。请在 Antigravity 桌面端 → 插件中安装。"
                    )
                } ?? lang.t(
                    "Install plugins in Antigravity Desktop → Plugins.",
                    "请在 Antigravity 桌面端 → 插件中安装。"
                )
            )
            .accessibilityIdentifier("customizations-empty-card")
        }
    }

    private var emptySearchOrCatalogCard: some View {
        PocketIonStateCard(
            systemImage: "magnifyingglass",
            slot: .neutral,
            title: lang.t("No Matching Plugins", "没有匹配的插件"),
            message: lang.t(
                "No installed plugins match \"\(searchQuery)\".",
                "没有已安装插件匹配“\(searchQuery)”。"
            )
        )
        .accessibilityIdentifier("customizations-empty-card")
    }

    private func tabEmptyCard(icon: String, message: String) -> some View {
        PocketIonGroupedCard {
            PocketIonListRow(
                leading: .bareSymbol(systemName: icon, color: AntigravityTheme.inkMuted),
                title: message,
                titleColor: AntigravityTheme.inkSecondary
            )
        }
    }

    // MARK: - Token Budget Card (Board 128: Violet / Cyan / Ion Blue — Zero GeometryReader)

    private var tokenBudgetCard: some View {
        PocketIonGroupedCard {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                HStack {
                    Text(lang.t("Loaded every turn", "每轮自动加载"))
                        .pocketIonFont(.chrome, maxPointSize: 17)
                        .fontWeight(.regular)
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Spacer()
                    Text(catalog.loadedTokensLabel)
                        .pocketIonFont(.chrome, maxPointSize: 17)
                        .fontWeight(.regular)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }

                TokenBudgetBarLayout(weights: [31, 14, 17, 38], spacing: PocketIonSpacing.s2) {
                    Rectangle().fill(PocketIonAccentSlot.violet.swatchColor)
                    Rectangle().fill(PocketIonAccentSlot.cyan.swatchColor)
                    Rectangle().fill(PocketIonAccentSlot.ionBlue.swatchColor)
                    Rectangle().fill(AntigravityTheme.surfaceProgressTrack)
                }
                .frame(height: 6)
                .clipShape(Capsule())

                HStack(spacing: PocketIonSpacing.s14) {
                    legendItem(label: lang.t("Rules", "规则"), slot: .violet)
                    legendItem(label: lang.t("Skills", "技能"), slot: .cyan)
                    legendItem(label: lang.t("Plugins", "插件"), slot: .ionBlue)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("rules-token-budget-card")
    }

    private func legendItem(label: String, slot: PocketIonAccentSlot) -> some View {
        HStack(spacing: PocketIonSpacing.s6) {
            PocketIonStatusDot(slot: slot, diameter: 7)
            Text(label)
                .pocketIonFont(.caption1, maxPointSize: 14)
                .foregroundStyle(AntigravityTheme.inkSecondary)
        }
    }

    // MARK: - 4-Segment Control (Board 128)

    private var segmentedTabsBar: some View {
        AntigravitySegmentedPill(
            options: CustomizationTab.allCases,
            selected: selectedTab,
            minItemHeight: 34,
            cornerRadius: 19,
            label: { tab in
                switch tab {
                case .skills: return lang.t("Skills \(catalog.skills.count)", "技能 \(catalog.skills.count)")
                case .rules: return lang.t("Rules \(catalog.rules.count)", "规则 \(catalog.rules.count)")
                case .plugins: return lang.t("Plugins \(catalog.plugins.count)", "插件 \(catalog.plugins.count)")
                case .agents: return lang.t("Agents \(catalog.customAgents.count)", "智能体 \(catalog.customAgents.count)")
                }
            },
            accessibilityId: { tab in
                "customizations-tab-\(tab.rawValue)"
            },
            onSelect: { tab in
                selectedTab = tab
            }
        )
    }

    // MARK: - Active Tab Catalog Card (Board 128 1:1)

    @ViewBuilder
    private var activeListCard: some View {
        switch selectedTab {
        case .skills:
            if catalog.hasSkillFailure && !store.isRefreshingCustomizations {
                tabEmptyCard(
                    icon: "exclamationmark.triangle",
                    message: lang.t(
                        "Couldn't get the latest skills. Refresh to try again.",
                        "没能获取最新技能，请刷新重试。"
                    )
                )
            } else if catalog.skills.isEmpty {
                tabEmptyCard(
                    icon: "sparkles",
                    message: store.isRefreshingCustomizations
                        ? lang.t("Loading skills…", "正在加载技能…")
                        : lang.t("No plugin skills reported for this project.", "当前项目暂无插件技能。")
                )
            }
            if !catalog.skills.isEmpty {
                PocketIonGroupedCard {
                    ForEach(Array(catalog.skills.enumerated()), id: \.element.id) { idx, skill in
                        let isPluginSkill = skill.scope.caseInsensitiveCompare("Plugin") == .orderedSame
                        PocketIonListRow(
                            leading: .badge(
                                systemName: isPluginSkill ? "puzzlepiece.extension.fill" : "sparkles",
                                slot: .cyan
                            ),
                            title: skill.name,
                            subtitle: skill.description
                        ) {
                            if skill.scope.caseInsensitiveCompare("Global") == .orderedSame
                                || isPluginSkill {
                                scopePill(skill.scope)
                            }
                        }
                        .accessibilityIdentifier("skill-row-\(skill.name)")

                        if idx < catalog.skills.count - 1 {
                            PocketIonInsetDivider()
                        }
                    }
                }
            }

        case .rules:
            if catalog.rules.isEmpty {
                tabEmptyCard(
                    icon: "doc.text",
                    message: lang.t("No plugin rules reported for this project.", "当前项目暂无插件规则。")
                )
            } else {
                PocketIonGroupedCard {
                    ForEach(Array(catalog.rules.enumerated()), id: \.element.id) { idx, rule in
                        PocketIonListRow(
                            leading: .badge(systemName: "doc.text.fill", slot: .violet),
                            title: rule.name,
                            subtitle: rule.preview
                        ) {
                            scopePill(rule.scope)
                        }
                        .accessibilityIdentifier("rule-row-\(rule.name)")

                        if idx < catalog.rules.count - 1 {
                            PocketIonInsetDivider()
                        }
                    }
                }
            }

        case .plugins:
            EmptyView()

        case .agents:
            if catalog.customAgents.isEmpty {
                tabEmptyCard(
                    icon: "cpu",
                    message: lang.t("No custom agents configured on this host.", "当前主机暂未配置自定义智能体。")
                )
            } else {
                customAgentsCard(catalog.customAgents)
            }
        }
    }

    private func customAgentsCompactSection(_ agents: [String]) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            PocketIonSectionEyebrow(lang.t("Custom agents", "自定义智能体"))
            customAgentsCard(agents)
        }
    }

    private func customAgentsCard(_ agents: [String]) -> some View {
        PocketIonGroupedCard {
            ForEach(Array(agents.enumerated()), id: \.element) { idx, agent in
                PocketIonListRow(
                    leading: .badge(systemName: "cpu.fill", slot: .ionBlue),
                    title: agent,
                    subtitle: lang.t("Custom agent", "自定义智能体")
                )
                .accessibilityIdentifier("agent-row-\(agent)")

                if idx < agents.count - 1 {
                    PocketIonInsetDivider()
                }
            }
        }
    }

    // MARK: - Plugins in This Project Section (Board 128)

    private var pluginsInProjectSection: some View {
        pluginGroupSection(
            title: lang.t("Plugins in this project", "当前项目中的插件"),
            plugins: catalog.plugins
        )
    }

    private func pluginGroupSection(title: String, plugins: [PluginCatalogItem]) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            PocketIonSectionEyebrow(title)

            PocketIonGroupedCard {
                ForEach(Array(plugins.enumerated()), id: \.element.id) { idx, plugin in
                    pluginRow(plugin)
                    if idx < plugins.count - 1 {
                        PocketIonInsetDivider()
                    }
                }
            }
        }
    }

    private func pluginRow(_ plugin: PluginCatalogItem) -> some View {
        let hasError = (plugin.mcpStartupError != nil) || plugin.description.lowercased().contains("api key")
        let componentSummary = pluginComponentSummary(plugin)
        let secondaryLine: String = {
            if let err = plugin.mcpStartupError, !err.isEmpty {
                return err
            }
            if !plugin.description.isEmpty {
                return plugin.description
            }
            return componentSummary.isEmpty ? lang.t("Installed plugin", "已安装插件") : componentSummary
        }()

        return PocketIonListRow(
            leading: .badge(
                systemName: "puzzlepiece.extension.fill",
                slot: hasError ? .coral : .cyan
            ),
            title: plugin.name,
            subtitle: secondaryLine
        ) {
            if catalog.supportsPluginToggle {
                Toggle(
                    "",
                    isOn: Binding(
                        get: { plugin.isEnabled },
                        set: { enabled in
                            handlePluginToggle(plugin: plugin, enable: enabled)
                        }
                    )
                )
                .labelsHidden()
                .tint(AntigravityTheme.switchOn)
                .accessibilityLabel(plugin.name)
                .accessibilityIdentifier("switch-plugin-\(plugin.id)")
            } else {
                PocketIonStatusChip(
                    plugin.isEnabled ? lang.t("On", "已启用") : lang.t("Off", "已停用"),
                    slot: plugin.isEnabled ? .emerald : .neutral
                )
                .accessibilityIdentifier("status-plugin-\(plugin.id)")
            }
        }
        .accessibilityIdentifier("plugin-row-\(plugin.id)")
    }

    private func handlePluginToggle(plugin: PluginCatalogItem, enable: Bool) {
        if !enable || store.isVerificationMode {
            store.togglePlugin(plugin.id, isEnabled: enable)
            return
        }
        pendingEnablePlugin = plugin
    }

    private func pluginComponentSummary(_ plugin: PluginCatalogItem) -> String {
        var parts: [String] = []
        if plugin.skillCount > 0 {
            parts.append(lang.t(
                "\(plugin.skillCount) \(plugin.skillCount == 1 ? "skill" : "skills")",
                "\(plugin.skillCount) 个技能"
            ))
        }
        if plugin.mcpServerCount > 0 {
            parts.append(lang.t(
                "\(plugin.mcpServerCount) \(plugin.mcpServerCount == 1 ? "MCP server" : "MCP servers")",
                "\(plugin.mcpServerCount) 个 MCP 服务"
            ))
        }
        if plugin.ruleCount > 0 {
            parts.append(lang.t(
                "\(plugin.ruleCount) \(plugin.ruleCount == 1 ? "rule" : "rules")",
                "\(plugin.ruleCount) 条规则"
            ))
        }
        if plugin.agentCount > 0 {
            parts.append(lang.t(
                "\(plugin.agentCount) \(plugin.agentCount == 1 ? "agent" : "agents")",
                "\(plugin.agentCount) 个智能体"
            ))
        }
        if plugin.hasHooks {
            parts.append(lang.t("hooks", "钩子"))
        }
        return parts.joined(separator: " · ")
    }

    private func scopePill(_ scope: String) -> some View {
        let lower = scope.lowercased()
        let localizedScope: String
        switch lower {
        case "global": localizedScope = lang.t("Global", "全局")
        case "plugin": localizedScope = lang.t("Plugin", "插件")
        case "built-in", "builtin": localizedScope = lang.t("Built-in", "内置")
        case "workspace", "project": localizedScope = lang.t(scope, "工作区")
        default: localizedScope = scope
        }
        return Text(localizedScope)
            .pocketIonFont(.caption1, maxPointSize: 14)
            .fontWeight(.semibold)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, PocketIonSpacing.s10)
            .frame(height: 24)
            .background(
                Capsule()
                    .fill(AntigravityTheme.surfaceWell)
            )
            .fixedSize(horizontal: true, vertical: false)
    }

    private var desktopOnlyFootnote: some View {
        Text(
            catalog.supportsPluginToggle
                ? lang.t(
                    "Turning a plugin off is instant. Turning one on gives the agent new tools, so it asks for confirmation first.",
                    "关闭插件立即生效；开启插件会为代理授予新工具，因此会先请求确认。"
                )
                : lang.t(
                    "Read-only view of plugins installed on Antigravity Desktop. Switching plugins, installing from Marketplace, editing rules or SKILL.md, and entering API keys stay in Antigravity Desktop → Plugins.",
                    "当前为只读视图，展示 Antigravity 桌面端已安装的插件。启停插件、从市场安装、编辑规则或 SKILL.md 以及配置 API 密钥，请在 Antigravity 桌面端 → 插件中操作。"
                )
        )
        .pocketIonFont(.footnote, maxPointSize: 16)
        .foregroundStyle(AntigravityTheme.inkSecondary)
        .padding(.horizontal, PocketIonSpacing.s4)
    }
}
