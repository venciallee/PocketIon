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
    @Environment(\.openURL) private var openURL
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private enum CustomizationTab: Int, CaseIterable, Identifiable, Hashable {
        case skills = 0
        case rules = 1
        case plugins = 2
        case agents = 3

        var id: Int { rawValue }
    }

    private enum CloudPluginTab: Int, CaseIterable, Identifiable, Hashable {
        case browse = 0
        case installed = 1

        var id: Int { rawValue }
    }

    /// Search shows up once the list outgrows one screen.
    private static let searchThreshold = 10

    @State private var selectedTab: CustomizationTab = .skills
    @State private var selectedCloudTab: CloudPluginTab = .installed
    /// The card whose Retry runs.
    @State private var retriedPhase: CustomizationsLoadPhase? = nil
    /// Why the skills are missing, while they are tried again: their card stays though the plugins came once more.
    @State private var retriedSkillFailure: SheetListFailure?
    /// The grey rows have the room: plugins that came in the meantime wait with them.
    @State private var isShowingBars = false
    @State private var searchQuery: String = ""
    @State private var debouncedSearchQuery: String = ""
    @State private var searchDebounceTask: Task<Void, Never>? = nil
    @State private var pendingEnablePlugin: PluginCatalogItem? = nil

    public init(
        store: AntigravitySessionStore,
        scope: CustomizationsPresentationScope,
        initialSearchQuery: String = "",
        onBack: (() -> Void)? = nil
    ) {
        self.store = store
        self.scope = scope
        self.onBack = onBack
        _searchQuery = State(initialValue: initialSearchQuery)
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

    private var isCloudGlobalMode: Bool {
        isGlobalMode && (catalog.isCloudCatalog || store.selectedHostScope == .antigravityCloud)
    }

    private var projectScopeName: String {
        switch scope {
        case .global:
            return PocketIonComputerWords.label(activeHostLabel, lang)
        case .project(_, let projectName, _, _, _):
            return projectName.isEmpty ? PocketIonWords.noProject(lang) : projectName
        }
    }

    private var activeHostLabel: String? {
        if isCloudGlobalMode {
            return "Cloud"
        }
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
                || (plugin.connectedAccount?.lowercased().contains(normalizedQuery) == true)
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
            VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                if isGlobalMode {
                    globalCustomizationsBody
                } else {
                    PocketIonPageNote("\(projectScopeName) · \(PocketIonWords.viewAndSwitch(lang))")
                    projectRulesAndSkillsBody
                }

                if let pageNote {
                    PocketIonPageNote(pageNote)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, TopBarPolicy.contentTop())
            .padding(.bottom, PocketIonSpacing.s32)
        }
        .antigravitySoftTopScrollEdge()
        .safeAreaInset(edge: .top, spacing: 0) {
            pageBar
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
        .alert(
            lang.t(
                "Enable \(pendingEnablePlugin?.name ?? "Plugin")?",
                "启用 \(pendingEnablePlugin?.name ?? "插件")？"
            ),
            isPresented: Binding(
                get: { pendingEnablePlugin != nil },
                set: { if !$0 { pendingEnablePlugin = nil } }
            ),
            presenting: pendingEnablePlugin
        ) { plugin in
            Button(lang.t("Enable plugin", "启用插件")) {
                // Its switch turns on only now.
                AntigravityHaptics.changed()
                store.togglePlugin(plugin.id, isEnabled: true)
            }
            .accessibilityIdentifier("btn-dialog-confirm")
            Button(PocketIonWords.cancel(lang), role: .cancel) {}
                .accessibilityIdentifier("btn-dialog-cancel")
        } message: { _ in
            Text(PocketIonComputerWords.fill(
                lang.t(
                    "Enabling this plugin gives the agent new tools on {name}.",
                    "启用后，Agent 会在 {name} 上获得新工具。"
                ),
                activeHostLabel,
                lang
            ))
        }
    }

    // MARK: - Page Bar (UE v2-ds-pages)

    private var pageBar: some View {
        PocketIonPageBar(
            title: isGlobalMode
                ? lang.t("Plugins", "插件")
                : lang.t("Rules & skills", "规则与技能"),
            titleAccessibilityIdentifier: "customizations-title"
        ) {
            AntigravityBackButton(
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                accessibilityLabel: PocketIonWords.back(lang),
                accessibilityIdentifier: "btn-back",
                action: goBack
            )
        } trailing: {
            if shouldShowTopRefreshButton {
                AntigravityGlassIconButton(
                    systemImage: "arrow.clockwise",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                    isLoading: store.isRefreshingCustomizations,
                    accessibilityLabel: lang.t("Refresh plugins", "刷新插件列表"),
                    accessibilityIdentifier: "btn-refresh-customizations"
                ) {
                    Task {
                        await store.refreshCustomizations(scope: scope, probeIfOffline: true)
                    }
                }
            }
        }
    }

    private func goBack() {
        if let onBack {
            onBack()
            return
        }
        store.presentedSheet = nil
        if case .rulesAndSkills = store.activeRoute {
            store.activeRoute = .tabRoot
        }
        dismiss()
    }

    // MARK: - Global Plugins Mode

    @ViewBuilder
    private var globalCustomizationsBody: some View {
        // A list that fits on one screen needs no search; an active query keeps its field.
        if catalog.plugins.count >= Self.searchThreshold || !searchQuery.isEmpty {
            globalSearchBar
        }

        if isShowingLiveStateCard || isShowingBars {
            liveStateCard
        } else if isCloudGlobalMode {
            cloudGlobalPluginsBody
        } else {
            let userInstalled = filteredPlugins.filter { !$0.isBuiltIn }
            let builtIn = filteredPlugins.filter { $0.isBuiltIn }

            if userInstalled.isEmpty && builtIn.isEmpty && filteredCustomAgents.isEmpty {
                if normalizedQuery.isEmpty {
                    nothingInTabCard("puzzlepiece.extension.fill", PocketIonWords.noneYet(lang.t("plugins", "插件"), lang))
                } else {
                    noMatchesCard
                }
            } else {
                if !userInstalled.isEmpty {
                    pluginGroupSection(
                        title: lang.t("Installed", "已安装"),
                        plugins: userInstalled
                    )
                }
                if !builtIn.isEmpty {
                    pluginGroupSection(
                        title: lang.t("Built-in", "内置"),
                        plugins: builtIn
                    )
                }
                if !filteredCustomAgents.isEmpty {
                    customAgentsCompactSection(filteredCustomAgents)
                }
            }
        }
    }

    @ViewBuilder
    private var cloudGlobalPluginsBody: some View {
        if !catalog.plugins.isEmpty {
            AntigravitySegmentedPill(
                options: CloudPluginTab.allCases,
                selected: selectedCloudTab,
                minItemHeight: PocketIonMetrics.FilterPill.height,
                cornerRadius: PocketIonSpec.Sheet.tabs / 2,
                label: { tab in
                    switch tab {
                    case .browse: return lang.t("Browse", "浏览")
                    case .installed: return lang.t("Installed", "已安装")
                    }
                },
                accessibilityId: { tab in
                    tab == .browse ? "cloud-plugins-tab-browse" : "cloud-plugins-tab-installed"
                },
                onSelect: { tab in
                    selectedCloudTab = tab
                }
            )
        }

        let displayed = selectedCloudTab == .installed
            ? filteredPlugins.filter(\.isInstalled)
            : filteredPlugins

        if displayed.isEmpty {
            if !normalizedQuery.isEmpty {
                noMatchesCard
            } else if selectedCloudTab == .installed && !catalog.plugins.isEmpty {
                PocketIonStateCard(
                    systemImage: "puzzlepiece.extension.fill",
                    title: lang.t("No plugins installed yet", "还没有已安装的插件"),
                    message: lang.t(
                        "Browse available Cloud plugins to connect them.",
                        "在「浏览」中查看并连接可用的云端插件。"
                    ),
                    actionTitle: lang.t("Browse", "浏览"),
                    actionIdentifier: "btn-browse-cloud-plugins"
                ) {
                    selectedCloudTab = .browse
                }
                .accessibilityIdentifier("customizations-empty-card")
            } else {
                nothingInTabCard("puzzlepiece.extension.fill", PocketIonWords.noneYet(lang.t("plugins", "插件"), lang))
            }
        } else {
            PocketIonGroupedCard {
                ForEach(Array(displayed.enumerated()), id: \.element.id) { idx, plugin in
                    cloudPluginRow(plugin)
                    if idx < displayed.count - 1 {
                        PocketIonInsetDivider()
                    }
                }
            }
        }
    }

    private var globalSearchBar: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkMuted)
            let placeholder = lang.t("Search plugins…", "搜索已安装插件…")
            TextField(
                placeholder,
                text: $searchQuery,
                prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted)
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
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s12)
        .background(
            Capsule()
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            Capsule()
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    // MARK: - Project Rules & Skills Mode (Board 128 1:1)

    @ViewBuilder
    private var projectRulesAndSkillsBody: some View {
        // Guard strictly so live mode never fabricates token numbers
        if !catalog.loadedTokensLabel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            tokenBudgetCard
        }

        if isShowingLiveStateCard || isShowingBars {
            liveStateCard
        } else {
            segmentedTabsBar
            if selectedTab == .plugins {
                if catalog.plugins.isEmpty {
                    nothingInTabCard("puzzlepiece.extension.fill", PocketIonWords.noneYet(lang.t("plugins", "插件"), lang))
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

    private var liveStateCard: some View {
        // While a card is tried again it stays, with a ring in its button.
        let isWaiting = store.customizationsLoadPhase == .idle || store.customizationsLoadPhase == .loading
        let phase = isWaiting ? (retriedPhase ?? .loading) : store.customizationsLoadPhase
        return PocketIonLoadingContent(
            isLoading: phase == .loading && isShowingLiveStateCard,
            says: PocketIonComputerWords.connectingTo(activeHostLabel, lang),
            wayOut: (PocketIonWords.retry(lang), retryLoad),
            isShowing: $isShowingBars
        ) {
            PocketIonSkeletonListCard(
                label: lang.t("plugins", "插件"),
                lines: 2,
                hasLead: true,
                identifier: "customizations-loading-card"
            )
        } content: {
            if isShowingLiveStateCard { stateCard(phase) }
        }
    }

    private func retryLoad() {
        retriedPhase = store.customizationsLoadPhase == .loading ? nil : store.customizationsLoadPhase
        retriedSkillFailure = catalog.skillFailure
        Task {
            await store.refreshCustomizations(scope: scope, probeIfOffline: true)
            retriedPhase = nil
            retriedSkillFailure = nil
        }
    }

    @ViewBuilder
    private func stateCard(_ phase: CustomizationsLoadPhase) -> some View {
        switch phase {
        // A sign-in that ran out, or that the computer refused, says more than that it can't be reached.
        case .disconnected where store.customizationsFailure?.kind != .signIn:
            let isCloud = PocketIonComputerWords.isCloud(store.customizationsHostName)
            let title = isCloudGlobalMode
                ? lang.t("Sign in to use Cloud plugins", "登录以使用云端插件")
                : PocketIonPluginWords.disconnectedTitle(store.customizationsHostName, lang)
            let message = store.customizationsErrorMessage ?? (
                isCloudGlobalMode
                    ? PocketIonPluginWords.cloudRequiresSignIn(lang)
                    : PocketIonPluginWords.notPaired(lang)
            )
            PocketIonStateCard(
                systemImage: isCloud ? "puzzlepiece.extension.fill" : "wifi.slash",
                title: title,
                message: message,
                actionTitle: isCloud ? nil : PocketIonWords.retry(lang),
                isWorking: retriedPhase != nil,
                onAction: retryLoad
            )
            .accessibilityIdentifier("customizations-status-card")

        case .unsupported:
            PocketIonStateCard(
                systemImage: "puzzlepiece.extension.fill",
                title: PocketIonPluginWords.unsupportedTitle(store.customizationsHostName, lang),
                message: store.customizationsErrorMessage ?? PocketIonPluginWords.unsupported(lang),
                actionTitle: PocketIonWords.retry(lang),
                isWorking: retriedPhase != nil,
                onAction: retryLoad
            )
            .accessibilityIdentifier("customizations-status-card")

        case .disconnected, .error:
            failedCard(
                what: lang.t("load plugins", "加载插件"),
                isOffline: phase == .disconnected,
                failure: store.customizationsFailure
            )

        case .loaded:
            nothingInTabCard("puzzlepiece.extension.fill", PocketIonWords.noneYet(lang.t("plugins", "插件"), lang))
                .accessibilityIdentifier("customizations-empty-card")

        case .idle, .loading:
            EmptyView()
        }
    }

    private func failedCard(what: String, isOffline: Bool = false, failure: SheetListFailure?) -> some View {
        LoadFailedCard(
            store: store,
            content: PageContent.of(
                hasContent: false,
                answered: false,
                offline: isOffline,
                failure: failure ?? SheetListFailure(kind: .noAnswer)
            ),
            computer: activeHostLabel,
            what: what,
            failure: failure,
            isWorking: retriedPhase != nil,
            onRetry: retryLoad
        )
        .accessibilityIdentifier("customizations-status-card")
    }

    private var noMatchesCard: some View {
        PocketIonStateCard(
            systemImage: "magnifyingglass",
            title: PocketIonWords.noMatches(searchQuery.trimmingCharacters(in: .whitespacesAndNewlines), lang),
            actionTitle: PocketIonWords.clearSearch(lang),
            actionIdentifier: "btn-clear-search"
        ) {
            searchQuery = ""
        }
        .accessibilityIdentifier("customizations-empty-card")
    }

    /// The plugins came and the skills didn't. The skills that are there stay under it.
    @ViewBuilder
    private func skillsMissing(_ failure: SheetListFailure) -> some View {
        let what = lang.t("load skills", "加载技能")
        if catalog.skills.isEmpty {
            failedCard(what: what, failure: failure)
        } else {
            LoadFailedLine(
                store: store,
                text: PocketIonWords.couldnt(what, lang),
                failure: failure,
                isWorking: retriedPhase != nil,
                identifier: "skills-load-failed",
                retryIdentifier: "btn-skills-retry",
                onRetry: retryLoad
            )
        }
    }

    private func nothingInTabCard(_ systemImage: String, _ title: String) -> some View {
        PocketIonStateCard(
            systemImage: systemImage,
            title: title,
            message: PocketIonComputerWords.addInAntigravity(activeHostLabel, lang)
        )
    }

    // MARK: - Token Budget Card (Board 128: Violet / Cyan / Ion Blue — Zero GeometryReader)

    private var tokenBudgetCard: some View {
        PocketIonGroupedCard {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                HStack {
                    Text(lang.t("Loaded every turn", "每轮自动加载"))
                        .pocketIonFont(.subhead, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Spacer()
                    Text(catalog.loadedTokensLabel)
                        .pocketIonFont(.subhead, maxPointSize: 18)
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

                HStack(spacing: PocketIonSpacing.s12) {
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
                .pocketIonFont(.caption1, maxPointSize: PocketIonRowText.caption)
                .foregroundStyle(AntigravityTheme.inkSecondary)
        }
    }

    // MARK: - 4-Segment Control (Board 128)

    private var segmentedTabsBar: some View {
        AntigravitySegmentedPill(
            options: CustomizationTab.allCases,
            selected: selectedTab,
            minItemHeight: 32,
            cornerRadius: PocketIonSpec.Sheet.tabs / 2,
            label: { tab in
                switch tab {
                case .skills: return lang.t("Skills \(catalog.skills.count)", "技能 \(catalog.skills.count)")
                case .rules: return lang.t("Rules \(catalog.rules.count)", "规则 \(catalog.rules.count)")
                case .plugins: return lang.t("Plugins \(catalog.plugins.count)", "插件 \(catalog.plugins.count)")
                case .agents: return lang.t("Agents \(catalog.customAgents.count)", "Agent \(catalog.customAgents.count)")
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
            let failure = catalog.skillFailure ?? retriedSkillFailure
            PocketIonLoadingContent(
                isLoading: catalog.skills.isEmpty && failure == nil && store.isRefreshingCustomizations,
                says: PocketIonComputerWords.connectingTo(activeHostLabel, lang),
                wayOut: (PocketIonWords.retry(lang), retryLoad)
            ) {
                PocketIonSkeletonListCard(
                    label: lang.t("skills", "技能"),
                    lines: 2,
                    hasLead: true,
                    identifier: "skills-loading"
                )
            } content: {
                VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                    if let failure {
                        skillsMissing(failure)
                    } else if catalog.skills.isEmpty {
                        nothingInTabCard("sparkles", PocketIonWords.noneYet(lang.t("skills", "技能"), lang))
                    }
                    if !catalog.skills.isEmpty { skillsCard }
                }
            }

        case .rules:
            if catalog.rules.isEmpty {
                nothingInTabCard("doc.text.fill", PocketIonWords.noneYet(lang.t("rules", "规则"), lang))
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
                nothingInTabCard("cpu", PocketIonWords.noneYet(lang.t("custom agents", "自定义 Agent"), lang))
            } else {
                customAgentsCard(catalog.customAgents)
            }
        }
    }

    private var skillsCard: some View {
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

    private func customAgentsCompactSection(_ agents: [String]) -> some View {
        PocketIonPageSection(lang.t("Custom agents", "自定义 Agent")) {
            customAgentsCard(agents)
        }
    }

    private func customAgentsCard(_ agents: [String]) -> some View {
        PocketIonGroupedCard {
            ForEach(Array(agents.enumerated()), id: \.element) { idx, agent in
                PocketIonListRow(
                    leading: .badge(systemName: "cpu.fill", slot: .ionBlue),
                    title: agent,
                    minHeight: PocketIonSpacing.streamCardMinHeight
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
        PocketIonPageSection(title) {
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
                slot: hasError ? .coral : (plugin.isEnabled ? .cyan : .neutral)
            ),
            title: plugin.name,
            subtitle: secondaryLine,
            subtitleLineLimit: 2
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
            } else if !plugin.isEnabled {
                // On is the normal state and gets no word.
                Text(lang.t("Off", "已停用"))
                    .pocketIonFont(.subhead, maxPointSize: 18)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .accessibilityIdentifier("status-plugin-\(plugin.id)")
            }
        }
        .accessibilityIdentifier("plugin-row-\(plugin.id)")
    }

    private func cloudPluginRow(_ plugin: PluginCatalogItem) -> some View {
        let hasError = (plugin.mcpStartupError != nil) || plugin.isAuthExpired
        let componentSummary = pluginComponentSummary(plugin)
        let secondaryLine: String = {
            if let err = plugin.mcpStartupError, !err.isEmpty {
                return err
            }
            if plugin.isAuthExpired {
                if let account = plugin.connectedAccount, !account.isEmpty {
                    return lang.t("Reconnect required · \(account)", "需要重新连接 · \(account)")
                }
                return lang.t("Reconnect required", "需要重新连接")
            }
            if !plugin.description.isEmpty {
                return plugin.description
            }
            if let account = plugin.connectedAccount, !account.isEmpty {
                return account
            }
            return componentSummary.isEmpty ? lang.t("Cloud plugin", "云端插件") : componentSummary
        }()
        let slot: PocketIonAccentSlot = {
            if hasError { return .coral }
            if plugin.authRequired && plugin.accountSignedIn { return .emerald }
            if plugin.authRequired { return .ionBlue }
            return plugin.isInstalled ? .cyan : .neutral
        }()
        let validAuthURL: URL? = {
            guard let raw = plugin.authorizeUri?.trimmingCharacters(in: .whitespacesAndNewlines),
                  raw.lowercased().hasPrefix("https://") else { return nil }
            return URL(string: raw)
        }()

        return PocketIonListRow(
            leading: .badge(systemName: "puzzlepiece.extension.fill", slot: slot),
            title: plugin.name,
            subtitle: secondaryLine,
            subtitleLineLimit: 2
        ) {
            if plugin.authRequired && plugin.accountSignedIn {
                cloudStatusPill(
                    text: lang.t("Connected", "已连接"),
                    dotSlot: .emerald,
                    systemImage: nil,
                    accessibilityIdentifier: "status-plugin-\(plugin.id)"
                )
            } else if plugin.authRequired {
                if let authURL = validAuthURL {
                    PocketIonCapsuleButton(
                        plugin.isAuthExpired ? PocketIonWords.reconnect(lang) : PocketIonWords.connect(lang),
                        role: .secondary,
                        size: .compact,
                        accessibilityIdentifier: "btn-connect-plugin-\(plugin.id)"
                    ) {
                        AntigravityHaptics.changed()
                        openURL(authURL)
                    }
                } else {
                    Text(PocketIonWords.notConnected(lang))
                        .pocketIonFont(.subhead, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .accessibilityIdentifier("status-plugin-\(plugin.id)")
                }
            } else if plugin.isInstalled {
                cloudStatusPill(
                    text: lang.t("Installed", "已安装"),
                    dotSlot: nil,
                    systemImage: "checkmark",
                    accessibilityIdentifier: "status-plugin-\(plugin.id)"
                )
            }
        }
        .accessibilityIdentifier("plugin-row-\(plugin.id)")
    }

    private func cloudStatusPill(
        text: String,
        dotSlot: PocketIonAccentSlot?,
        systemImage: String?,
        accessibilityIdentifier: String
    ) -> some View {
        HStack(spacing: PocketIonSpacing.s6) {
            if let dotSlot {
                PocketIonStatusDot(slot: dotSlot, diameter: PocketIonSpec.Row.dot)
            } else if let systemImage {
                Image(systemName: systemImage)
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            Text(text)
                .pocketIonFont(.caption1Bold, maxPointSize: PocketIonRowText.caption)
                .foregroundStyle(AntigravityTheme.inkReading)
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .padding(.vertical, PocketIonSpacing.s4)
        .background(
            Capsule()
                .fill(AntigravityTheme.surfaceWell)
        )
        .fixedSize(horizontal: true, vertical: false)
        .accessibilityIdentifier(accessibilityIdentifier)
    }

    private func handlePluginToggle(plugin: PluginCatalogItem, enable: Bool) {
        if !enable || store.isVerificationMode {
            AntigravityHaptics.changed()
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
                "\(plugin.agentCount) 个 Agent"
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
        case "plugin": localizedScope = PocketIonWords.pluginCard(lang)
        case "built-in", "builtin": localizedScope = lang.t("Built-in", "内置")
        case "workspace", "project": localizedScope = lang.t("Project", "项目")
        default: localizedScope = scope
        }
        return Text(localizedScope)
            .pocketIonFont(.caption1, maxPointSize: 14)
            .fontWeight(.semibold)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, PocketIonSpacing.s12)
            .frame(minHeight: 24)
            .background(
                Capsule()
                    .fill(AntigravityTheme.surfaceWell)
            )
            .fixedSize(horizontal: true, vertical: false)
    }

    /// The one note of the page. A page that shows a loading, offline or error card says enough already.
    private var pageNote: String? {
        if isCloudGlobalMode {
            guard !isShowingLiveStateCard else { return nil }
            return lang.t(
                "These come from Cloud. Connect or manage Cloud plugins in Antigravity.",
                "这些内容来自云端。请在 Antigravity 中连接或管理云端插件。"
            )
        }
        if catalog.supportsPluginToggle {
            return lang.t(
                "Turning a plugin off is instant. Turning one on gives the agent new tools, so it asks for confirmation first.",
                "关闭插件立即生效；开启插件会让 Agent 获得新工具，因此会先请求确认。"
            )
        }
        guard !isShowingLiveStateCard else { return nil }
        guard let host = activeHostLabel else {
            return lang.t(
                "Add plugins or change them in Antigravity on your computer.",
                "请在电脑上的 Antigravity 中添加或更改插件。"
            )
        }
        return PocketIonComputerWords.fill(
            lang.t(
                "These come from {name}. Add plugins or change them in Antigravity on that computer.",
                "这些内容来自 {name}。请在该电脑上的 Antigravity 中添加或更改插件。"
            ),
            host,
            lang
        )
    }
}
